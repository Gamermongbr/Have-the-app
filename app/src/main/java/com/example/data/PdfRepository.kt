package com.example.data

import android.content.Context
import android.net.Uri
import com.example.audio.AmbientAudioEngine
import com.example.audio.FolioAudioCoordinator
import com.example.data.dictionary.EnglishDictionaryRepository
import com.example.data.local.FolioDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.model.DevicePdfFile
import com.example.data.model.PdfDocumentEntity
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.SamplePdfGenerator
import com.example.tts.OfflineTtsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class PdfRepository(
    private val context: Context,
    database: FolioDatabase,
    val pdfEngine: PdfEngine,
    val preferencesRepository: PreferencesRepository,
    val ttsEngine: OfflineTtsEngine,
    val ambientEngine: AmbientAudioEngine,
    val audioCoordinator: FolioAudioCoordinator,
    val dictionaryRepository: EnglishDictionaryRepository
) {
    private val dao = database.pdfDocumentDao()

    val documentsFlow: Flow<List<PdfDocumentEntity>> = dao.observeAllDocuments()

    suspend fun ensureStarterSamples() = withContext(Dispatchers.IO) {
        val generated = SamplePdfGenerator.generateMissingSamples(context)
        generated.forEachIndexed { idx, (spec, file) ->
            val existing = dao.getDocumentById(spec.id)
            if (existing == null) {
                val uriStr = Uri.fromFile(file).toString()
                dao.upsertDocument(
                    PdfDocumentEntity(
                        id = spec.id,
                        title = spec.title,
                        uriString = uriStr,
                        pageCount = spec.pages.size,
                        lastPageIndex = 0,
                        lastLineIndex = 0,
                        fileSizeBytes = file.length(),
                        lastOpenedAt = System.currentTimeMillis() - (idx * 60_000L),
                        isSample = true
                    )
                )
            }
        }
    }

    suspend fun scanDevicePdfs(treeUris: Set<String>): List<DevicePdfFile> {
        return pdfEngine.scanDevicePdfs(treeUris)
    }

    suspend fun addStorageTreeUri(uriString: String) {
        preferencesRepository.addAllowedTreeUri(uriString)
    }

    suspend fun importDocument(uri: Uri): Result<PdfDocumentEntity> {
        val uriString = uri.toString()
        val existing = dao.getDocumentByUri(uriString)
        if (existing != null) {
            dao.updateReadingProgress(existing.id, existing.lastPageIndex, existing.lastLineIndex)
            return Result.success(existing)
        }

        val inspected = pdfEngine.inspectPdfUri(uri)
        return inspected.map { meta ->
            val doc = PdfDocumentEntity(
                id = PdfEngine.createDocumentId(),
                title = meta.title,
                uriString = uriString,
                pageCount = meta.pageCount.coerceAtLeast(1),
                lastPageIndex = 0,
                lastLineIndex = 0,
                fileSizeBytes = meta.sizeBytes,
                lastOpenedAt = System.currentTimeMillis(),
                isSample = false
            )
            dao.upsertDocument(doc)
            doc
        }
    }

    suspend fun importLocalBookFile(file: java.io.File, displayTitle: String): Result<PdfDocumentEntity> {
        val uri = Uri.fromFile(file)
        val uriString = uri.toString()
        val existing = dao.getDocumentByUri(uriString)
        if (existing != null) {
            return Result.success(existing)
        }
        val inspected = pdfEngine.inspectPdfUri(uri)
        return inspected.map { meta ->
            val cleanTitle = displayTitle.trim().ifBlank { meta.title }
            val doc = PdfDocumentEntity(
                id = PdfEngine.createDocumentId(),
                title = cleanTitle,
                uriString = uriString,
                pageCount = meta.pageCount.coerceAtLeast(1),
                lastPageIndex = 0,
                lastLineIndex = 0,
                fileSizeBytes = file.length(),
                lastOpenedAt = System.currentTimeMillis(),
                isSample = false
            )
            dao.upsertDocument(doc)
            doc
        }
    }

    suspend fun getDocumentById(id: String): PdfDocumentEntity? = dao.getDocumentById(id)

    suspend fun saveProgress(id: String, pageIndex: Int, lineIndex: Int) {
        dao.updateReadingProgress(id, pageIndex, lineIndex, System.currentTimeMillis())
    }

    suspend fun deleteDocument(id: String) {
        pdfEngine.clearCacheForDocument(id)
        dao.deleteDocumentById(id)
    }
}
