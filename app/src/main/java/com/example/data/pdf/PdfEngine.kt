package com.example.data.pdf

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import com.example.data.model.DevicePdfFile
import com.example.data.model.PdfCharBox
import com.example.data.model.PdfLine
import com.example.data.model.PdfPageTextData
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

class PdfEngine(private val context: Context) {

    @Volatile
    private var pdfBoxInitialized = false
    private val renderMutex = Mutex()
    private val textMutex = Mutex()
    private val textCache = ConcurrentHashMap<String, PdfPageTextData>()

    private val maxCacheKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt() / 6
    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb.coerceIn(16 * 1024, 96 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.byteCount / 1024
        }
    }

    private fun ensurePdfBox() {
        if (!pdfBoxInitialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxInitialized = true
        }
    }

    suspend fun inspectPdfUri(uri: Uri): Result<PdfMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val title = queryDisplayName(uri) ?: "Untitled Document"
            val sizeBytes = queryFileSize(uri)
            val pfd = openParcelFileDescriptor(uri)
                ?: throw IllegalStateException("Could not open PDF file.")
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    PdfMetadata(
                        title = title.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Untitled Document" },
                        pageCount = renderer.pageCount,
                        sizeBytes = sizeBytes
                    )
                }
            }
        }
    }

    suspend fun scanDevicePdfs(treeUris: Set<String>): List<DevicePdfFile> = withContext(Dispatchers.IO) {
        val discovered = mutableListOf<DevicePdfFile>()
        val seenKeys = mutableSetOf<String>()

        // 1. Scan user-authorized storage folders (SAF OpenDocumentTree)
        for (treeUriStr in treeUris) {
            runCatching {
                val treeUri = Uri.parse(treeUriStr)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val rootFolderName = rootDocId.substringAfterLast(':', rootDocId)
                    .substringAfterLast('/')
                    .ifBlank { "Storage" }
                scanTreeFolder(
                    treeUri = treeUri,
                    parentDocId = rootDocId,
                    folderLabel = rootFolderName,
                    depth = 0,
                    out = discovered,
                    seenKeys = seenKeys
                )
            }
        }

        // 2. Scan MediaStore accessible PDFs (no broad storage permission required)
        queryMediaStorePdfs(MediaStore.Files.getContentUri("external"), "Device Files", discovered, seenKeys)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStorePdfs(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "Downloads", discovered, seenKeys)
        }

        discovered.sortedByDescending { it.lastModifiedMs }
    }

    private fun scanTreeFolder(
        treeUri: Uri,
        parentDocId: String,
        folderLabel: String,
        depth: Int,
        out: MutableList<DevicePdfFile>,
        seenKeys: MutableSet<String>
    ) {
        if (depth > 3 || out.size >= 200) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext() && out.size < 200) {
                val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                val modified = if (modIdx >= 0) cursor.getLong(modIdx) else 0L

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val subLabel = name.ifBlank { folderLabel }
                    scanTreeFolder(treeUri, docId, subLabel, depth + 1, out, seenKeys)
                } else if (
                    mime.equals("application/pdf", ignoreCase = true) ||
                    name.endsWith(".pdf", ignoreCase = true)
                ) {
                    val cleanTitle = name.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Untitled PDF" }
                    val dedupeKey = "${cleanTitle.lowercase()}:$size"
                    if (seenKeys.add(dedupeKey)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        out.add(
                            DevicePdfFile(
                                uriString = docUri.toString(),
                                title = cleanTitle,
                                folderLabel = folderLabel,
                                sizeBytes = size,
                                lastModifiedMs = modified
                            )
                        )
                    }
                }
            }
        }
    }

    private fun queryMediaStorePdfs(
        collectionUri: Uri,
        defaultFolder: String,
        out: MutableList<DevicePdfFile>,
        seenKeys: MutableSet<String>
    ) {
        runCatching {
            val projection = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.SIZE)
                add(MediaStore.MediaColumns.DATE_MODIFIED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.RELATIVE_PATH)
                }
            }.toTypedArray()

            val selection = "${MediaStore.MediaColumns.MIME_TYPE} = ?"
            val selectionArgs = arrayOf("application/pdf")

            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext() && out.size < 200) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val modifiedSec = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val relPath = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""

                    val cleanTitle = name.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "PDF Document" }
                    val dedupeKey = "${cleanTitle.lowercase()}:$size"
                    if (seenKeys.add(dedupeKey)) {
                        val contentUri = ContentUris.withAppendedId(collectionUri, id)
                        val folder = relPath.trim('/').substringAfterLast('/').ifBlank { defaultFolder }
                        out.add(
                            DevicePdfFile(
                                uriString = contentUri.toString(),
                                title = cleanTitle,
                                folderLabel = folder,
                                sizeBytes = size,
                                lastModifiedMs = modifiedSec * 1000L
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun renderPage(
        documentId: String,
        uriString: String,
        pageIndex: Int,
        targetWidthPx: Int
    ): Bitmap? = withContext(Dispatchers.IO) {
        val safeWidth = normalizeRenderWidth(targetWidthPx)
        val cacheKey = "$documentId:$pageIndex:$safeWidth"
        bitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        runCatching {
            val uri = Uri.parse(uriString)
            val pfd = openParcelFileDescriptor(uri) ?: return@runCatching null
            pfd.use { descriptor ->
                renderMutex.withLock {
                    bitmapCache.get(cacheKey)?.let { cached ->
                        if (!cached.isRecycled) return@withLock cached
                    }
                    PdfRenderer(descriptor).use { renderer ->
                        if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                        renderer.openPage(pageIndex).use { page ->
                            val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.294f
                            val targetHeight = (safeWidth * aspect).toInt().coerceIn(240, 2600)
                            val bitmap = Bitmap.createBitmap(safeWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmapCache.put(cacheKey, bitmap)
                            bitmap
                        }
                    }
                }
            }
        }.getOrNull()
    }

    private fun normalizeRenderWidth(targetWidthPx: Int): Int {
        return when {
            targetWidthPx <= 320 -> targetWidthPx.coerceIn(180, 320)
            else -> targetWidthPx.coerceIn(720, 1120)
        }
    }

    suspend fun extractPageLines(
        documentId: String,
        uriString: String,
        pageIndex: Int
    ): PdfPageTextData = withContext(Dispatchers.IO) {
        val cacheKey = "$documentId:$pageIndex"
        textCache[cacheKey]?.let { return@withContext it }

        ensurePdfBox()
        textMutex.withLock {
            textCache[cacheKey]?.let { return@withLock it }
            val result = runCatching {
                val uri = Uri.parse(uriString)
                openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream, MemoryUsageSetting.setupMixed(4L * 1024L * 1024L)).use { doc ->
                        extractSinglePageFromDoc(doc, pageIndex)
                    }
                } ?: PdfPageTextData(pageIndex, 0.7727f, emptyList())
            }.getOrElse {
                PdfPageTextData(pageIndex, 0.7727f, emptyList())
            }

            textCache[cacheKey] = result
            result
        }
    }

    suspend fun extractDocumentPages(
        documentId: String,
        uriString: String,
        totalPages: Int,
        priorityPage: Int,
        onPageReady: (PdfPageTextData) -> Unit
    ) = withContext(Dispatchers.IO) {
        val orderedPages = buildPriorityOrder(totalPages, priorityPage).filter { pageIdx ->
            !textCache.containsKey("$documentId:$pageIdx")
        }
        if (orderedPages.isEmpty()) return@withContext

        ensurePdfBox()
        textMutex.withLock {
            val remaining = orderedPages.filter { !textCache.containsKey("$documentId:$it") }
            if (remaining.isEmpty()) return@withLock

            runCatching {
                val uri = Uri.parse(uriString)
                openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream, MemoryUsageSetting.setupMixed(4L * 1024L * 1024L)).use { doc ->
                        for (pageIdx in remaining) {
                            currentCoroutineContext().ensureActive()
                            val key = "$documentId:$pageIdx"
                            val cached = textCache[key]
                            val extracted = cached ?: extractSinglePageFromDoc(doc, pageIdx).also {
                                textCache[key] = it
                            }
                            onPageReady(extracted)
                            yield()
                        }
                    }
                }
            }
        }
    }

    private fun extractSinglePageFromDoc(doc: PDDocument, pageIndex: Int): PdfPageTextData {
        if (pageIndex !in 0 until doc.numberOfPages) {
            return PdfPageTextData(pageIndex, 0.7727f, emptyList())
        }
        val pdPage = doc.getPage(pageIndex)
        val box = pdPage.cropBox ?: pdPage.mediaBox
        val rotation = pdPage.rotation
        val pageWidth = if (rotation == 90 || rotation == 270) box.height else box.width
        val pageHeight = if (rotation == 90 || rotation == 270) box.width else box.height
        val aspect = if (pageHeight > 0f) pageWidth / pageHeight else 0.7727f

        val stripper = LineBoundingBoxStripper(pageWidth, pageHeight).apply {
            startPage = pageIndex + 1
            endPage = pageIndex + 1
            sortByPosition = true
        }
        stripper.getText(doc)
        val lines = stripper.buildLines(pageIndex)
        return PdfPageTextData(pageIndex = pageIndex, aspectRatio = aspect, lines = lines)
    }

    private fun buildPriorityOrder(totalPages: Int, priorityPage: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val center = priorityPage.coerceIn(0, totalPages - 1)
        val ordered = ArrayList<Int>(totalPages)
        val seen = BooleanArray(totalPages)
        ordered.add(center)
        seen[center] = true
        var offset = 1
        while (ordered.size < totalPages) {
            val right = center + offset
            if (right < totalPages && !seen[right]) {
                ordered.add(right)
                seen[right] = true
            }
            val left = center - offset
            if (left >= 0 && !seen[left]) {
                ordered.add(left)
                seen[left] = true
            }
            offset++
        }
        return ordered
    }

    fun clearCacheForDocument(documentId: String) {
        val keysToRemove = textCache.keys.filter { it.startsWith("$documentId:") }
        keysToRemove.forEach { textCache.remove(it) }
    }

    private fun openParcelFileDescriptor(uri: Uri): ParcelFileDescriptor? {
        return when (uri.scheme) {
            "file", null -> {
                val path = uri.path ?: return null
                ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            }
            else -> context.contentResolver.openFileDescriptor(uri, "r")
        }
    }

    private fun openInputStream(uri: Uri) = when (uri.scheme) {
        "file", null -> uri.path?.let { File(it).inputStream() }
        else -> context.contentResolver.openInputStream(uri)
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
    }

    private fun queryFileSize(uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let { File(it).length() } ?: 0L
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) cursor.getLong(idx) else 0L
                } else 0L
            } ?: 0L
    }

    data class PdfMetadata(
        val title: String,
        val pageCount: Int,
        val sizeBytes: Long
    )

    companion object {
        fun createDocumentId(): String = UUID.randomUUID().toString()
    }
}

private class LineBoundingBoxStripper(
    private val pageWidth: Float,
    private val pageHeight: Float
) : PDFTextStripper() {

    private data class RawSpan(
        val text: String,
        val positions: List<TextPosition>,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val baselineY: Float,
        val avgHeight: Float
    )

    private val spans = mutableListOf<RawSpan>()

    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
        if (text.isBlank() || textPositions.isEmpty()) return

        var minX = Float.MAX_VALUE
        var maxRight = 0f
        var minTop = Float.MAX_VALUE
        var maxBottom = 0f
        var baselineSum = 0f
        var heightSum = 0f

        for (tp in textPositions) {
            val x = tp.xDirAdj
            val y = tp.yDirAdj
            val w = tp.widthDirAdj
            val h = tp.heightDir.coerceAtLeast(6f)
            minX = min(minX, x)
            maxRight = max(maxRight, x + w)
            minTop = min(minTop, y - h * 1.12f)
            maxBottom = max(maxBottom, y + h * 0.28f)
            baselineSum += y
            heightSum += h
        }

        val count = textPositions.size.toFloat()
        spans.add(
            RawSpan(
                text = text,
                positions = textPositions.toList(),
                left = minX,
                top = minTop,
                right = maxRight,
                bottom = maxBottom,
                baselineY = baselineSum / count,
                avgHeight = (heightSum / count).coerceAtLeast(8f)
            )
        )
    }

    fun buildLines(pageIndex: Int): List<PdfLine> {
        if (spans.isEmpty() || pageWidth <= 0f || pageHeight <= 0f) return emptyList()

        val sortedSpans = spans.sortedWith(compareBy<RawSpan> { it.baselineY }.thenBy { it.left })
        val mergedLines = mutableListOf<MutableList<RawSpan>>()

        for (span in sortedSpans) {
            val targetGroup = mergedLines.lastOrNull()?.let { lastGroup ->
                val ref = lastGroup.first()
                val tolerance = max(ref.avgHeight, span.avgHeight) * 0.55f
                if (abs(span.baselineY - ref.baselineY) <= tolerance) lastGroup else null
            }
            if (targetGroup != null) {
                targetGroup.add(span)
            } else {
                mergedLines.add(mutableListOf(span))
            }
        }

        val result = mutableListOf<PdfLine>()
        var lineIdx = 0

        for (group in mergedLines) {
            val ordered = group.sortedBy { it.left }
            val rawSb = StringBuilder()
            val speechSb = StringBuilder()
            val charBoxes = mutableListOf<PdfCharBox>()

            var prevRightPx: Float? = null
            var minX = Float.MAX_VALUE
            var minTop = Float.MAX_VALUE
            var maxRight = 0f
            var maxBottom = 0f

            for (span in ordered) {
                if (prevRightPx != null && span.left - prevRightPx > span.avgHeight * 0.20f) {
                    if (speechSb.isNotEmpty() && !speechSb.last().isWhitespace()) {
                        rawSb.append(' ')
                        speechSb.append(' ')
                        val gapLeft = (prevRightPx / pageWidth).coerceIn(0f, 1f)
                        val gapRight = (span.left / pageWidth).coerceIn(gapLeft, 1f)
                        charBoxes.add(PdfCharBox(gapLeft, gapRight))
                    }
                }

                for (tp in span.positions) {
                    val tpLeft = (tp.xDirAdj / pageWidth).coerceIn(0f, 1f)
                    val tpRight = ((tp.xDirAdj + tp.widthDirAdj) / pageWidth).coerceIn(tpLeft, 1f)
                    val unicode = tp.unicode.orEmpty()
                    if (unicode.isEmpty()) continue

                    rawSb.append(unicode)
                    val normalized = normalizeGlyphForSpeech(unicode)
                    for (ch in normalized) {
                        if (ch.isWhitespace()) {
                            if (speechSb.isNotEmpty() && !speechSb.last().isWhitespace()) {
                                speechSb.append(' ')
                                charBoxes.add(PdfCharBox(tpLeft, tpRight))
                            }
                        } else {
                            speechSb.append(ch)
                            charBoxes.add(PdfCharBox(tpLeft, tpRight))
                        }
                    }
                }

                prevRightPx = span.right
                minX = min(minX, span.left)
                minTop = min(minTop, span.top)
                maxRight = max(maxRight, span.right)
                maxBottom = max(maxBottom, span.bottom)
            }

            // Trim trailing space so speechText matches charBoxes 1:1
            while (speechSb.isNotEmpty() && speechSb.last().isWhitespace()) {
                speechSb.deleteCharAt(speechSb.length - 1)
                if (charBoxes.isNotEmpty()) charBoxes.removeAt(charBoxes.lastIndex)
            }

            val rawLine = rawSb.toString().replace(Regex("\\s+"), " ").trim()
            val speech = speechSb.toString()
            if (rawLine.isEmpty() || speech.isBlank()) continue

            val leftF = (minX / pageWidth).coerceIn(0f, 1f)
            val topF = (minTop / pageHeight).coerceIn(0f, 1f)
            val rightF = (maxRight / pageWidth).coerceIn(leftF, 1f)
            val bottomF = (maxBottom / pageHeight).coerceIn(topF, 1f)

            result.add(
                PdfLine(
                    pageIndex = pageIndex,
                    lineIndex = lineIdx++,
                    text = rawLine,
                    speechText = speech,
                    leftFraction = leftF,
                    topFraction = topF,
                    rightFraction = rightF,
                    bottomFraction = bottomF,
                    charBoxes = charBoxes
                )
            )
        }
        return result
    }

    private fun normalizeGlyphForSpeech(unicode: String): String {
        return unicode
            .replace("\uFB01", "fi")
            .replace("\uFB02", "fl")
            .replace("\uFB00", "ff")
            .replace("\uFB03", "ffi")
            .replace("\uFB04", "ffl")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace("•", ", ")
    }
}
