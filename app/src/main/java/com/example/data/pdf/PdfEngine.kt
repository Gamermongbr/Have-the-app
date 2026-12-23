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
    private val priorityTextWaiters = java.util.concurrent.atomic.AtomicInteger(0)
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
        priorityTextWaiters.incrementAndGet()
        try {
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
        } finally {
            priorityTextWaiters.decrementAndGet()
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
        var cursor = 0
        while (cursor < orderedPages.size) {
            currentCoroutineContext().ensureActive()
            if (priorityTextWaiters.get() > 0) {
                yield()
                continue
            }
            textMutex.withLock {
                val uri = Uri.parse(uriString)
                runCatching {
                    openInputStream(uri)?.use { stream ->
                        PDDocument.load(stream, MemoryUsageSetting.setupMixed(4L * 1024L * 1024L)).use { doc ->
                            while (cursor < orderedPages.size) {
                                currentCoroutineContext().ensureActive()
                                val pageIdx = orderedPages[cursor]
                                cursor++
                                val key = "$documentId:$pageIdx"
                                val cached = textCache[key]
                                val extracted = cached ?: extractSinglePageFromDoc(doc, pageIdx).also {
                                    textCache[key] = it
                                }
                                onPageReady(extracted)
                                if (priorityTextWaiters.get() > 0) {
                                    // Yield lock immediately so user's Play / Tap / Lookup runs without delay
                                    break
                                }
                                yield()
                            }
                        }
                    }
                }
            }
            if (cursor < orderedPages.size) {
                yield()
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

data class LayoutAtom<T>(
    val payload: T,
    val leftF: Float,
    val topF: Float,
    val rightF: Float,
    val bottomF: Float,
    val baselineF: Float,
    val heightF: Float,
    val charCount: Int,
    val textPreview: String = "",
    val isTallDropCap: Boolean = false
)

data class LayoutSegment<T>(
    val atoms: List<LayoutAtom<T>>,
    val leftF: Float,
    val topF: Float,
    val rightF: Float,
    val bottomF: Float,
    val heightF: Float,
    val charCount: Int
)

object PdfColumnLayoutAnalyzer {

    private data class VisualRow<T>(
        val atoms: MutableList<LayoutAtom<T>>,
        var refBaselineF: Float,
        var maxHeightF: Float
    )

    private data class AnalyzedRow<T>(
        val chunks: List<LayoutSegment<T>>,
        val topF: Float,
        val bottomF: Float,
        val heightF: Float,
        val isFullWidthBridge: Boolean,
        val splitCandidates: List<Float>
    )

    fun <T> orderSegments(atoms: List<LayoutAtom<T>>): List<LayoutSegment<T>> {
        if (atoms.isEmpty()) return emptyList()

        // Step 1: Adjust tall single-letter drop caps onto the top line they open (e.g., "V" + "isual")
        val normalizedAtoms = adjustDropCapBaselines(atoms)

        // Step 2: Group into horizontal visual rows by baseline
        val sortedByY = normalizedAtoms.sortedWith(compareBy<LayoutAtom<T>> { it.baselineF }.thenBy { it.leftF })
        val visualRows = mutableListOf<VisualRow<T>>()
        for (atom in sortedByY) {
            val target = visualRows.lastOrNull()?.takeIf { row ->
                val tol = max(row.maxHeightF, atom.heightF) * 0.52f
                abs(atom.baselineF - row.refBaselineF) <= tol
            }
            if (target != null) {
                target.atoms.add(atom)
                if (!atom.isTallDropCap && atom.heightF < target.maxHeightF * 1.45f) {
                    target.maxHeightF = max(target.maxHeightF, atom.heightF)
                }
            } else {
                visualRows.add(
                    VisualRow(
                        atoms = mutableListOf(atom),
                        refBaselineF = atom.baselineF,
                        maxHeightF = atom.heightF
                    )
                )
            }
        }

        // Step 3: Build row chunk analyses over full page width [0f..1f]
        val orderedSegments = mutableListOf<LayoutSegment<T>>()
        partitionBand(
            rawRows = visualRows.map { row ->
                row.atoms.sortBy { it.leftF }
                row.atoms
            },
            minX = 0f,
            maxX = 1f,
            depth = 0,
            out = orderedSegments
        )
        return orderedSegments
    }

    private fun <T> adjustDropCapBaselines(atoms: List<LayoutAtom<T>>): List<LayoutAtom<T>> {
        val heights = atoms.filter { it.charCount >= 2 }.map { it.heightF }.sorted()
        if (heights.isEmpty()) return atoms
        val medianHeight = heights[heights.size / 2].coerceAtLeast(0.008f)

        return atoms.map { atom ->
            if (!atom.isTallDropCap &&
                !(atom.charCount == 1 &&
                    atom.textPreview.firstOrNull()?.isLetter() == true &&
                    atom.heightF >= medianHeight * 1.55f)
            ) {
                return@map atom
            }
            val partner = atoms.firstOrNull { cand ->
                cand !== atom &&
                    cand.charCount >= 2 &&
                    cand.textPreview.firstOrNull()?.isLowerCase() == true &&
                    abs(cand.topF - atom.topF) <= cand.heightF * 0.90f &&
                    (cand.leftF - atom.rightF) in (-0.006f)..(atom.heightF * 1.15f)
            }
            if (partner != null) {
                atom.copy(
                    baselineF = partner.baselineF,
                    isTallDropCap = true
                )
            } else {
                atom
            }
        }
    }

    private fun <T> analyzeRow(
        sortedAtoms: List<LayoutAtom<T>>,
        minX: Float,
        maxX: Float,
        gapScale: Float = 1.18f
    ): AnalyzedRow<T> {
        val nonDropHeights = sortedAtoms.filter { !it.isTallDropCap }.map { it.heightF }
        val rowHeight = (nonDropHeights.maxOrNull() ?: sortedAtoms.maxOf { it.heightF }).coerceAtLeast(0.008f)
        val splitGapThresh = max(rowHeight * gapScale, 0.011f)
        val bandWidth = (maxX - minX).coerceAtLeast(0.1f)

        val chunks = mutableListOf<LayoutSegment<T>>()
        var curAtoms = mutableListOf<LayoutAtom<T>>()
        for (atom in sortedAtoms) {
            if (curAtoms.isNotEmpty()) {
                val prevRight = curAtoms.last().rightF
                if (atom.leftF - prevRight > splitGapThresh) {
                    chunks.add(buildSegment(curAtoms))
                    curAtoms = mutableListOf()
                }
            }
            curAtoms.add(atom)
        }
        if (curAtoms.isNotEmpty()) {
            chunks.add(buildSegment(curAtoms))
        }

        val leftInterior = minX + bandWidth * 0.25f
        val rightInterior = maxX - bandWidth * 0.25f
        val splitCandidates = mutableListOf<Float>()
        for (i in 0 until chunks.lastIndex) {
            val leftChunk = chunks[i]
            val rightChunk = chunks[i + 1]
            val gapMid = (leftChunk.rightF + rightChunk.leftF) * 0.5f
            if (gapMid in leftInterior..rightInterior) {
                val leftOk = (leftChunk.rightF - leftChunk.leftF) >= bandWidth * 0.06f || leftChunk.charCount >= 6
                val rightOk = (rightChunk.rightF - rightChunk.leftF) >= bandWidth * 0.06f || rightChunk.charCount >= 6
                if (leftOk && rightOk) {
                    splitCandidates.add(gapMid)
                }
            }
        }

        val spanLeft = minX + bandWidth * 0.34f
        val spanRight = maxX - bandWidth * 0.34f
        val hasBridgingChunk = chunks.any { c ->
            c.leftF <= spanLeft &&
                c.rightF >= spanRight &&
                (c.rightF - c.leftF) >= bandWidth * 0.28f
        }

        return AnalyzedRow(
            chunks = chunks,
            topF = sortedAtoms.minOf { it.topF },
            bottomF = sortedAtoms.maxOf { it.bottomF },
            heightF = rowHeight,
            isFullWidthBridge = hasBridgingChunk,
            splitCandidates = splitCandidates
        )
    }

    private fun <T> partitionBand(
        rawRows: List<List<LayoutAtom<T>>>,
        minX: Float,
        maxX: Float,
        depth: Int,
        out: MutableList<LayoutSegment<T>>
    ) {
        if (rawRows.isEmpty()) return
        val bandWidth = maxX - minX
        if (depth >= 2 || bandWidth < 0.28f || rawRows.size < 3) {
            for (rowAtoms in rawRows) {
                out.add(buildSegment(rowAtoms))
            }
            return
        }

        val initialAnalyzed = rawRows.map { analyzeRow(it, minX, maxX, gapScale = 1.18f) }

        // Check global dominant gutter for this band before finalizing bridging barriers
        // so one tight gutter row (e.g. ~0.85 * lineHeight) inside a 2-column block does not split columns.
        val dominantGutter = findBestGutter(initialAnalyzed, minX, maxX)
        val analyzed = if (dominantGutter != null) {
            initialAnalyzed.mapIndexed { idx, row ->
                if (!row.isFullWidthBridge) row
                else refineRowWithKnownGutter(rawRows[idx], dominantGutter, minX, maxX) ?: row
            }
        } else {
            initialAnalyzed
        }

        // Split vertically around full-width bridging rows (e.g. Title / Authors above 2-column body)
        var cursor = 0
        while (cursor < analyzed.size) {
            if (analyzed[cursor].isFullWidthBridge) {
                out.add(buildSegment(rawRows[cursor]))
                cursor++
                continue
            }
            val subStart = cursor
            while (cursor < analyzed.size && !analyzed[cursor].isFullWidthBridge) {
                cursor++
            }
            val subAnalyzed = analyzed.subList(subStart, cursor)
            val subRaw = rawRows.subList(subStart, cursor)

            val gutterX = findBestGutter(subAnalyzed, minX, maxX)
            if (gutterX == null) {
                for (rowAtoms in subRaw) {
                    out.add(buildSegment(rowAtoms))
                }
            } else {
                val leftRows = mutableListOf<List<LayoutAtom<T>>>()
                val rightRows = mutableListOf<List<LayoutAtom<T>>>()
                for (row in subAnalyzed) {
                    val leftAtoms = mutableListOf<LayoutAtom<T>>()
                    val rightAtoms = mutableListOf<LayoutAtom<T>>()
                    for (chunk in row.chunks) {
                        val center = (chunk.leftF + chunk.rightF) * 0.5f
                        if (center < gutterX) {
                            leftAtoms.addAll(chunk.atoms)
                        } else {
                            rightAtoms.addAll(chunk.atoms)
                        }
                    }
                    if (leftAtoms.isNotEmpty()) {
                        leftAtoms.sortBy { it.leftF }
                        leftRows.add(leftAtoms)
                    }
                    if (rightAtoms.isNotEmpty()) {
                        rightAtoms.sortBy { it.leftF }
                        rightRows.add(rightAtoms)
                    }
                }
                partitionBand(leftRows, minX = minX, maxX = gutterX, depth = depth + 1, out = out)
                partitionBand(rightRows, minX = gutterX, maxX = maxX, depth = depth + 1, out = out)
            }
        }
    }

    private fun <T> refineRowWithKnownGutter(
        rowAtoms: List<LayoutAtom<T>>,
        gutterX: Float,
        minX: Float,
        maxX: Float
    ): AnalyzedRow<T>? {
        val rowHeight = rowAtoms.maxOf { it.heightF }.coerceAtLeast(0.008f)
        val gutterZone = ((gutterX - 0.025f).coerceAtLeast(minX))..((gutterX + 0.025f).coerceAtMost(maxX))
        val hasGutterBreak = (0 until rowAtoms.lastIndex).any { idx ->
            val l = rowAtoms[idx]
            val r = rowAtoms[idx + 1]
            val mid = (l.rightF + r.leftF) * 0.5f
            mid in gutterZone && (r.leftF - l.rightF) >= rowHeight * 0.72f
        }
        return if (hasGutterBreak) analyzeRow(rowAtoms, minX, maxX, gapScale = 0.72f) else null
    }

    private fun <T> findBestGutter(
        rows: List<AnalyzedRow<T>>,
        minX: Float,
        maxX: Float
    ): Float? {
        val bandWidth = maxX - minX
        val candidateXs = rows.flatMap { it.splitCandidates }.distinct().sorted()
        if (candidateXs.isEmpty()) return null

        var bestGutter: Float? = null
        var bestScore = Int.MIN_VALUE

        for (gx in candidateXs) {
            var coexistingCount = 0
            var crossingCount = 0
            var maxLeftWidth = 0f
            var maxRightWidth = 0f

            for (row in rows) {
                var hasLeft = false
                var hasRight = false
                var crosses = false
                for (chunk in row.chunks) {
                    val width = chunk.rightF - chunk.leftF
                    val crossesTightly = chunk.leftF < gx - 0.004f && chunk.rightF > gx + 0.004f
                    if (crossesTightly) {
                        crosses = true
                    } else if ((chunk.leftF + chunk.rightF) * 0.5f < gx) {
                        hasLeft = true
                        if (width > maxLeftWidth) maxLeftWidth = width
                    } else {
                        hasRight = true
                        if (width > maxRightWidth) maxRightWidth = width
                    }
                }
                if (crosses) {
                    crossingCount++
                } else if (hasLeft && hasRight) {
                    coexistingCount++
                }
            }

            // Require at least 3 truly side-by-side rows and real prose width on both sides
            // (prevents short right-hand page numbers in TOC or single-column paragraph tails from splitting)
            val realColumnWidths = maxLeftWidth >= bandWidth * 0.12f && maxRightWidth >= bandWidth * 0.12f
            val lowCrossing = crossingCount == 0 || (coexistingCount >= crossingCount * 4)
            if (coexistingCount >= 3 && realColumnWidths && lowCrossing) {
                val score = coexistingCount * 10 - crossingCount * 30
                if (score > bestScore) {
                    bestScore = score
                    bestGutter = gx
                }
            }
        }
        return bestGutter
    }

    private fun <T> buildSegment(atoms: List<LayoutAtom<T>>): LayoutSegment<T> {
        val left = atoms.minOf { it.leftF }
        val top = atoms.minOf { it.topF }
        val right = atoms.maxOf { it.rightF }
        val bottom = atoms.maxOf { it.bottomF }
        val height = atoms.filter { !it.isTallDropCap }.maxOfOrNull { it.heightF }
            ?: atoms.maxOf { it.heightF }
        return LayoutSegment(
            atoms = atoms.toList(),
            leftF = left,
            topF = top,
            rightF = right,
            bottomF = bottom,
            heightF = height,
            charCount = atoms.sumOf { it.charCount }
        )
    }
}

private class LineBoundingBoxStripper(
    private val pageWidth: Float,
    private val pageHeight: Float
) : PDFTextStripper() {

    private data class RawAtom(
        val positions: List<TextPosition>,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val baselineY: Float,
        val avgHeight: Float,
        val trimmedText: String
    )

    private val atoms = mutableListOf<RawAtom>()

    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
        if (text.isBlank() || textPositions.isEmpty()) return

        var currentPositions = mutableListOf<TextPosition>()
        var prevRightPx = -1f
        var prevHeight = 0f

        fun flushCurrent() {
            if (currentPositions.isEmpty()) return
            var minX = Float.MAX_VALUE
            var maxRight = 0f
            var minTop = Float.MAX_VALUE
            var maxBottom = 0f
            var baselineSum = 0f
            var heightSum = 0f
            val sb = StringBuilder()

            for (tp in currentPositions) {
                val u = tp.unicode.orEmpty()
                if (u.isEmpty()) continue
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
                sb.append(u)
            }
            val clean = sb.toString().trim()
            if (clean.isNotEmpty() && minX < Float.MAX_VALUE) {
                val count = currentPositions.size.toFloat()
                atoms.add(
                    RawAtom(
                        positions = currentPositions.toList(),
                        left = minX,
                        top = minTop,
                        right = maxRight,
                        bottom = maxBottom,
                        baselineY = baselineSum / count,
                        avgHeight = (heightSum / count).coerceAtLeast(8f),
                        trimmedText = clean
                    )
                )
            }
            currentPositions = mutableListOf()
        }

        for (tp in textPositions) {
            val unicode = tp.unicode.orEmpty()
            if (unicode.isBlank()) {
                flushCurrent()
                prevRightPx = -1f
                continue
            }
            val h = tp.heightDir.coerceAtLeast(6f)
            val x = tp.xDirAdj
            val r = x + tp.widthDirAdj
            if (currentPositions.isNotEmpty() && prevRightPx >= 0f) {
                val gap = x - prevRightPx
                val wordBreakThresh = max(prevHeight, h) * 0.22f
                if (gap > wordBreakThresh) {
                    flushCurrent()
                }
            }
            currentPositions.add(tp)
            prevRightPx = r
            prevHeight = h
        }
        flushCurrent()
    }

    fun buildLines(pageIndex: Int): List<PdfLine> {
        if (atoms.isEmpty() || pageWidth <= 0f || pageHeight <= 0f) return emptyList()

        val layoutAtoms = atoms.map { atom ->
            LayoutAtom(
                payload = atom,
                leftF = (atom.left / pageWidth).coerceIn(0f, 1f),
                topF = (atom.top / pageHeight).coerceIn(0f, 1f),
                rightF = (atom.right / pageWidth).coerceIn(0f, 1f),
                bottomF = (atom.bottom / pageHeight).coerceIn(0f, 1f),
                baselineF = (atom.baselineY / pageHeight).coerceIn(0f, 1f),
                heightF = (atom.avgHeight / pageHeight).coerceIn(0.004f, 0.25f),
                charCount = atom.trimmedText.length,
                textPreview = atom.trimmedText
            )
        }

        val orderedSegments = PdfColumnLayoutAnalyzer.orderSegments(layoutAtoms)
        val result = mutableListOf<PdfLine>()
        var lineIdx = 0

        for (segment in orderedSegments) {
            val ordered = segment.atoms
            val rawSb = StringBuilder()
            val speechSb = StringBuilder()
            val charBoxes = mutableListOf<PdfCharBox>()

            var prevAtom: LayoutAtom<RawAtom>? = null
            var minX = Float.MAX_VALUE
            var minTop = Float.MAX_VALUE
            var maxRight = 0f
            var maxBottom = 0f

            for (layoutAtom in ordered) {
                val rawAtom = layoutAtom.payload
                val prev = prevAtom
                if (prev != null) {
                    val gapPx = rawAtom.left - prev.payload.right
                    val isDropCapWordJoin = prev.isTallDropCap &&
                        prev.charCount == 1 &&
                        rawAtom.trimmedText.firstOrNull()?.isLowerCase() == true
                    if (!isDropCapWordJoin && gapPx > rawAtom.avgHeight * 0.16f) {
                        if (speechSb.isNotEmpty() && !speechSb.last().isWhitespace()) {
                            rawSb.append(' ')
                            speechSb.append(' ')
                            val gapLeft = (prev.payload.right / pageWidth).coerceIn(0f, 1f)
                            val gapRight = (rawAtom.left / pageWidth).coerceIn(gapLeft, 1f)
                            charBoxes.add(PdfCharBox(gapLeft, gapRight))
                        }
                    }
                }

                for (tp in rawAtom.positions) {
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

                prevAtom = layoutAtom
                minX = min(minX, rawAtom.left)
                minTop = min(minTop, rawAtom.top)
                maxRight = max(maxRight, rawAtom.right)
                maxBottom = max(maxBottom, rawAtom.bottom)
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
