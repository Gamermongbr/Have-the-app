package com.example.data.browse

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.PdfRepository
import com.example.data.model.PdfDocumentEntity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class BookDownloadManager(
    context: Context,
    private val httpClient: OkHttpClient,
    private val pdfRepository: PdfRepository
) {
    private val appContext = context.applicationContext
    private val booksDir = File(appContext.filesDir, "downloaded_books").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloadStates = MutableStateFlow<Map<String, BookDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, BookDownloadState>> = _downloadStates.asStateFlow()

    @Volatile
    private var latestDocs: List<PdfDocumentEntity> = emptyList()

    init {
        // Keep Browse download badges synchronized with Folio's local library shelf
        scope.launch {
            pdfRepository.documentsFlow.collect { docs ->
                latestDocs = docs
                syncWithLibraryDocuments(docs)
            }
        }
    }

    private fun syncWithLibraryDocuments(docs: List<PdfDocumentEntity>) {
        val docsByPath = docs.associateBy { doc ->
            Uri.parse(doc.uriString).path.orEmpty()
        }
        val files = booksDir.listFiles()?.associateBy { it.name }.orEmpty()

        _downloadStates.update { current ->
            val updated = current.toMutableMap()
            // Restore offline badges if a matching file exists in booksDir and Room
            files.values.forEach { file ->
                if (file.extension.equals("pdf", ignoreCase = true) && file.length() > MIN_PDF_BYTES) {
                    val bookId = readTagBookId(file.nameWithoutExtension)
                    val matchingDoc = docsByPath[file.absolutePath]
                    if (bookId != null && matchingDoc != null) {
                        val existing = updated[bookId]
                        if (existing !is BookDownloadState.Downloading && existing !is BookDownloadState.Resolving) {
                            updated[bookId] = BookDownloadState.Downloaded(
                                localDocumentId = matchingDoc.id,
                                localFilePath = file.absolutePath,
                                exportedToPublicDownloads = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                                sizeBytes = file.length()
                            )
                        }
                    }
                }
            }
            // If user deleted a downloaded book from Library, clear its Downloaded badge cleanly
            val deadKeys = updated.entries.filter { (_, st) ->
                st is BookDownloadState.Downloaded && !docsByPath.containsKey(st.localFilePath)
            }.map { it.key }
            deadKeys.forEach { updated.remove(it) }
            updated
        }
    }

    fun startDownload(book: OnlineBookItem) {
        val existingState = _downloadStates.value[book.id]
        if (existingState is BookDownloadState.Downloading || existingState is BookDownloadState.Resolving) {
            return
        }

        val job = scope.launch {
            try {
                updateState(book.id, BookDownloadState.Resolving)
                val destFile = targetFileFor(book)
                val partFile = File(booksDir, "${destFile.name}.part")

                if (destFile.exists() && isValidPdfFile(destFile)) {
                    finalizeImportedFile(book, destFile)
                    return@launch
                }

                val candidateUrls = resolveCandidatePdfUrls(book)
                if (candidateUrls.isEmpty()) {
                    updateState(
                        book.id,
                        BookDownloadState.Error("No open-access PDF file is available for this edition.")
                    )
                    return@launch
                }

                var lastFailure: String? = null
                var succeeded = false

                for (pdfUrl in candidateUrls) {
                    if (partFile.exists()) partFile.delete()
                    val downloadResult = streamAndValidatePdf(book.id, pdfUrl, partFile)
                    if (downloadResult.isSuccess) {
                        if (destFile.exists()) destFile.delete()
                        if (partFile.renameTo(destFile) && isValidPdfFile(destFile)) {
                            succeeded = true
                            break
                        } else {
                            partFile.delete()
                            lastFailure = "Downloaded file could not be verified as a PDF."
                        }
                    } else {
                        partFile.delete()
                        lastFailure = downloadResult.exceptionOrNull()?.localizedMessage
                    }
                }

                if (!succeeded) {
                    updateState(
                        book.id,
                        BookDownloadState.Error(lastFailure ?: "Download failed. Try again.")
                    )
                    return@launch
                }

                finalizeImportedFile(book, destFile)
            } catch (ce: CancellationException) {
                File(booksDir, "${targetFileFor(book).name}.part").delete()
                updateState(book.id, BookDownloadState.Idle)
                throw ce
            } catch (t: Throwable) {
                File(booksDir, "${targetFileFor(book).name}.part").delete()
                updateState(
                    book.id,
                    BookDownloadState.Error(t.localizedMessage ?: "Download interrupted.")
                )
            } finally {
                activeJobs.remove(book.id)
            }
        }
        activeJobs[book.id] = job
    }

    fun cancelDownload(bookId: String) {
        activeJobs.remove(bookId)?.cancel()
        updateState(bookId, BookDownloadState.Idle)
    }

    fun clearError(bookId: String) {
        if (_downloadStates.value[bookId] is BookDownloadState.Error) {
            updateState(bookId, BookDownloadState.Idle)
        }
    }

    private suspend fun finalizeImportedFile(book: OnlineBookItem, destFile: File) {
        val importResult = pdfRepository.importLocalBookFile(destFile, book.title)
        val doc = importResult.getOrElse { err ->
            destFile.delete()
            updateState(
                book.id,
                BookDownloadState.Error(err.localizedMessage ?: "PDF failed integrity inspection.")
            )
            return
        }

        val exportedToDownloads = copyToLocalDownloads(destFile, sanitizePublicFileName(book.title) + ".pdf")
        updateState(
            book.id,
            BookDownloadState.Downloaded(
                localDocumentId = doc.id,
                localFilePath = destFile.absolutePath,
                exportedToPublicDownloads = exportedToDownloads,
                sizeBytes = destFile.length()
            )
        )
    }

    private fun resolveCandidatePdfUrls(book: OnlineBookItem): List<String> {
        val urls = linkedSetOf<String>()
        book.directPdfUrl?.takeIf { it.startsWith("http") }?.let { urls.add(it) }
        book.fallbackPdfUrls.filter { it.startsWith("http") }.forEach { urls.add(it) }

        val iaId = book.iaIdentifier?.trim()?.takeIf { it.isNotBlank() }
        if (iaId != null) {
            fetchArchivePdfCandidates(iaId).forEach { urls.add(it) }
        }
        return urls.toList()
    }

    private fun fetchArchivePdfCandidates(iaIdentifier: String): List<String> {
        val metadataUrl = "https://archive.org/metadata/${encodeSegment(iaIdentifier)}/files"
        val req = Request.Builder()
            .url(metadataUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        val candidates = mutableListOf<Triple<Int, Long, String>>()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string() ?: return@use
                val files = JSONObject(body).optJSONArray("result") ?: return@use
                for (i in 0 until files.length()) {
                    val obj = files.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val format = obj.optString("format").trim()
                    val size = obj.optString("size").toLongOrNull() ?: 0L
                    val lower = name.lowercase(Locale.ROOT)
                    if (!lower.endsWith(".pdf")) continue
                    if (lower.endsWith("_encrypted.pdf")) continue
                    if (size in 1L..2048L) continue

                    val priority = when {
                        format.equals("Text PDF", ignoreCase = true) && !lower.endsWith("_bw.pdf") -> 0
                        format.equals("Additional Text PDF", ignoreCase = true) && !lower.endsWith("_bw.pdf") -> 1
                        !lower.endsWith("_bw.pdf") && !lower.contains("jp2") -> 2
                        format.equals("Text PDF", ignoreCase = true) -> 3
                        else -> 4
                    }
                    val encodedPath = name.split('/').joinToString("/") { encodeSegment(it) }
                    val downloadUrl = "https://archive.org/download/${encodeSegment(iaIdentifier)}/$encodedPath"
                    candidates.add(Triple(priority, size, downloadUrl))
                }
            }
        }
        return candidates
            .sortedWith(compareBy<Triple<Int, Long, String>> { it.first }.thenBy {
                // Prefer compact readable Text PDFs (< 80 MB) before massive raw scans
                if (it.second in 1L..(80L * 1024L * 1024L)) it.second else Long.MAX_VALUE / 2
            })
            .map { it.third }
            .take(3)
    }

    private fun streamAndValidatePdf(
        bookId: String,
        url: String,
        partFile: File
    ): Result<Unit> = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/pdf,application/octet-stream,*/*")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Server returned HTTP ${resp.code}")
            }
            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
            if (contentType.contains("text/html")) {
                error("Provider returned a web page instead of a direct PDF.")
            }

            val body = resp.body ?: error("Empty download response.")
            val totalBytes = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var bytesReadTotal = 0L
                    var firstPacketChecked = false
                    var lastEmitTime = 0L

                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (!firstPacketChecked && read >= 4) {
                            firstPacketChecked = true
                            val header = String(buffer, 0, minOf(read, 16), Charsets.US_ASCII)
                            val pdfMagicAt = header.indexOf("%PDF-")
                            if (pdfMagicAt < 0 && (header.trimStart().startsWith("<") || header.contains("html", ignoreCase = true))) {
                                error("Source file is not a valid PDF document.")
                            }
                        }
                        output.write(buffer, 0, read)
                        bytesReadTotal += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitTime >= 120L) {
                            lastEmitTime = now
                            val progress = if (totalBytes > 0L) {
                                (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                            } else {
                                0f
                            }
                            updateState(
                                bookId,
                                BookDownloadState.Downloading(
                                    progress = progress,
                                    bytesRead = bytesReadTotal,
                                    totalBytes = totalBytes
                                )
                            )
                        }
                    }
                    output.flush()
                }
            }
        }
        if (!isValidPdfFile(partFile)) {
            error("Downloaded file failed PDF signature verification.")
        }
    }

    private fun isValidPdfFile(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_PDF_BYTES) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val head = ByteArray(64)
                val n = fis.read(head)
                if (n < 5) return@runCatching false
                String(head, 0, n, Charsets.US_ASCII).contains("%PDF-")
            }
        }.getOrDefault(false)
    }

    /**
     * Saves a zero-permission copy into public Downloads/Folio/ on Android 10+ via MediaStore.Downloads,
     * and into scoped external Downloads on API 24-28 so users always have local storage access.
     */
    private fun copyToLocalDownloads(sourceFile: File, publicDisplayName: String): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = appContext.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, publicDisplayName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Folio")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: return@runCatching false
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
                true
            }.getOrDefault(false)
        } else {
            runCatching {
                val extDownloads = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: return@runCatching false
                val folioDir = File(extDownloads, "Folio").apply { mkdirs() }
                val dest = File(folioDir, publicDisplayName)
                sourceFile.copyTo(dest, overwrite = true)
                true
            }.getOrDefault(false)
        }
    }

    private fun targetFileFor(book: OnlineBookItem): File {
        val hash = shortHash(book.id)
        val slug = sanitizePublicFileName(book.title).take(44)
        return File(booksDir, "${slug}__${hash}.pdf")
    }

    private fun readTagBookId(fileNameNoExt: String): String? {
        val hash = fileNameNoExt.substringAfterLast("__", "")
        if (hash.length != 12) return null
        return knownBookIdByHash[hash]
    }

    private val knownBookIdByHash = ConcurrentHashMap<String, String>()

    fun registerCatalogForSync(items: List<OnlineBookItem>) {
        items.forEach { item ->
            knownBookIdByHash[shortHash(item.id)] = item.id
        }
        syncWithLibraryDocuments(latestDocs)
    }

    suspend fun exportCopyToUri(localFilePath: String, targetUri: Uri): Boolean {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val src = File(localFilePath)
                if (!src.exists()) return@runCatching false
                appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                } ?: return@runCatching false
                true
            }.getOrDefault(false)
        }
    }

    private fun sanitizePublicFileName(title: String): String {
        return title.replace(Regex("[^A-Za-z0-9._ -]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .ifBlank { "Folio_Book" }
    }

    private fun shortHash(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }.take(12)
    }

    private fun encodeSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }

    private fun updateState(bookId: String, state: BookDownloadState) {
        _downloadStates.update { it + (bookId to state) }
    }

    companion object {
        private const val MIN_PDF_BYTES = 4096L
        private const val USER_AGENT = "FolioReader/1.0 (Android; Legal Open Library Client)"
    }
}
