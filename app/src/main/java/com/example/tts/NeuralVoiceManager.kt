package com.example.tts

import android.content.Context
import com.example.data.model.NeuralDownloadState
import com.example.data.model.NeuralVoiceModelSpec
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

data class ResolvedNeuralModelFiles(
    val modelId: String,
    val onnxPath: String,
    val tokensPath: String,
    val espeakDataDir: String
)

class NeuralVoiceManager(private val context: Context) {

    private val rootDir: File = File(context.filesDir, "neural_voices").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()

    private val engineMutex = Mutex()
    private var loadedModelId: String? = null
    private var loadedTts: OfflineTts? = null

    private val _downloadStates = MutableStateFlow<Map<String, NeuralDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, NeuralDownloadState>> = _downloadStates.asStateFlow()

    init {
        refreshInstalledStates()
    }

    fun refreshInstalledStates() {
        val updated = NeuralVoiceCatalog.models.associate { spec ->
            val current = _downloadStates.value[spec.id]
            if (current is NeuralDownloadState.Downloading || current is NeuralDownloadState.Extracting) {
                spec.id to current
            } else {
                val resolved = resolveModelFiles(spec.id)
                if (resolved != null) {
                    val dirSize = folderSizeBytes(modelDir(spec.id))
                    spec.id to NeuralDownloadState.Downloaded(dirSize)
                } else {
                    spec.id to NeuralDownloadState.NotDownloaded
                }
            }
        }
        _downloadStates.value = updated
    }

    fun isDownloaded(modelId: String): Boolean = resolveModelFiles(modelId) != null

    fun resolveModelFiles(modelId: String): ResolvedNeuralModelFiles? {
        if (modelId.isBlank()) return null
        val dir = modelDir(modelId)
        val readyMarker = File(dir, ".ready")
        if (!dir.exists() || !readyMarker.exists()) return null

        var onnxFile: File? = null
        var tokensFile: File? = null
        var espeakDir: File? = null

        dir.walkTopDown().forEach { file ->
            if (file.isFile && file.name.endsWith(".onnx", ignoreCase = true) && onnxFile == null) {
                onnxFile = file
            } else if (file.isFile && file.name == "tokens.txt" && tokensFile == null) {
                tokensFile = file
            } else if (file.isDirectory && file.name == "espeak-ng-data" && espeakDir == null) {
                espeakDir = file
            }
        }

        val onnx = onnxFile ?: return null
        val tokens = tokensFile ?: return null
        val espeak = espeakDir ?: return null
        if (!onnx.exists() || onnx.length() < 100_000L || !tokens.exists() || tokens.length() == 0L || !espeak.exists()) {
            return null
        }

        return ResolvedNeuralModelFiles(
            modelId = modelId,
            onnxPath = onnx.absolutePath,
            tokensPath = tokens.absolutePath,
            espeakDataDir = espeak.absolutePath
        )
    }

    fun downloadModel(spec: NeuralVoiceModelSpec, onCompleted: ((String) -> Unit)? = null) {
        if (downloadJobs[spec.id]?.isActive == true) return
        if (isDownloaded(spec.id)) {
            refreshInstalledStates()
            onCompleted?.invoke(spec.id)
            return
        }

        val job = scope.launch {
            val tempArchive = File(context.cacheDir, "${spec.id}.tar.bz2.part")
            val targetDir = modelDir(spec.id)

            try {
                updateState(spec.id, NeuralDownloadState.Downloading(0f, 0L, spec.approxSizeMb * 1024L * 1024L))
                downloadArchiveWithRetry(spec, tempArchive)

                if (!tempArchive.exists() || tempArchive.length() < 1_000_000L) {
                    throw IllegalStateException("Downloaded archive appears incomplete.")
                }

                ensureActive()
                updateState(spec.id, NeuralDownloadState.Extracting)
                if (targetDir.exists()) targetDir.deleteRecursively()
                targetDir.mkdirs()
                extractTarBz2Safely(tempArchive, targetDir)

                File(targetDir, ".ready").writeText("ok")
                tempArchive.delete()

                val resolved = resolveModelFiles(spec.id)
                    ?: throw IllegalStateException("Voice archive missing required ONNX or espeak files.")

                val finalSize = folderSizeBytes(targetDir)
                updateState(spec.id, NeuralDownloadState.Downloaded(finalSize))
                if (resolved.modelId == spec.id) {
                    onCompleted?.invoke(spec.id)
                }
            } catch (cancel: CancellationException) {
                tempArchive.delete()
                targetDir.deleteRecursively()
                updateState(spec.id, NeuralDownloadState.NotDownloaded)
                throw cancel
            } catch (t: Throwable) {
                tempArchive.delete()
                targetDir.deleteRecursively()
                updateState(
                    spec.id,
                    NeuralDownloadState.Error(t.message ?: "Unable to download voice model. Check internet connection.")
                )
            } finally {
                activeCalls.remove(spec.id)
                downloadJobs.remove(spec.id)
            }
        }

        downloadJobs[spec.id] = job
    }

    private suspend fun downloadArchiveWithRetry(
        spec: NeuralVoiceModelSpec,
        tempArchive: File
    ) {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            tempArchive.delete()
            try {
                val request = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "FolioPDFReader/1.0 Android")
                    .build()

                val call = httpClient.newCall(request)
                activeCalls[spec.id] = call

                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val code = response.code
                        throw HttpStatusException(code, "Download failed (HTTP $code)")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty server response")
                    val contentLen = body.contentLength()
                    val fallbackTotal = spec.approxSizeMb * 1024L * 1024L

                    body.byteStream().use { input ->
                        FileOutputStream(tempArchive).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            var bytesReadTotal = 0L
                            var lastEmittedMs = 0L
                            while (true) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesReadTotal += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmittedMs >= 120L) {
                                    lastEmittedMs = now
                                    val totalBytes = if (contentLen > 0L) {
                                        contentLen
                                    } else {
                                        maxOf(fallbackTotal, bytesReadTotal)
                                    }
                                    val progress = (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                    updateState(
                                        spec.id,
                                        NeuralDownloadState.Downloading(progress, bytesReadTotal, totalBytes)
                                    )
                                }
                            }
                            if (contentLen > 0L && bytesReadTotal < contentLen) {
                                throw IllegalStateException("Connection interrupted before download finished.")
                            }
                        }
                    }
                }
                return
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (httpErr: HttpStatusException) {
                if (httpErr.code in 400..499) throw httpErr
                lastError = httpErr
            } catch (t: Throwable) {
                lastError = t
            }
            if (attempt == 0) {
                delay(600L)
            }
        }
        throw lastError ?: IllegalStateException("Unable to download voice model.")
    }

    private class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    fun cancelDownload(modelId: String) {
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        updateState(modelId, NeuralDownloadState.NotDownloaded)
    }

    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
        cancelDownload(modelId)
        engineMutex.withLock {
            if (loadedModelId == modelId) {
                runCatching { loadedTts?.release() }
                loadedTts = null
                loadedModelId = null
            }
        }
        modelDir(modelId).deleteRecursively()
        updateState(modelId, NeuralDownloadState.NotDownloaded)
    }

    suspend fun getOrLoadTts(modelId: String): OfflineTts? = getOrLoadTtsResult(modelId).getOrNull()

    suspend fun getOrLoadTtsResult(modelId: String): Result<OfflineTts> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (loadedModelId == modelId && loadedTts != null) {
                return@withLock Result.success(loadedTts!!)
            }
            val files = resolveModelFiles(modelId)
                ?: return@withLock Result.failure(
                    IllegalStateException("Neural voice files are missing or incomplete. Try downloading again.")
                )
            runCatching { loadedTts?.release() }
            loadedTts = null
            loadedModelId = null

            runCatching {
                val vitsConfig = OfflineTtsVitsModelConfig(
                    model = files.onnxPath,
                    lexicon = "",
                    tokens = files.tokensPath,
                    dataDir = files.espeakDataDir
                )
                val modelConfig = OfflineTtsModelConfig(
                    vits = vitsConfig,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu"
                )
                val ttsConfig = OfflineTtsConfig(
                    model = modelConfig,
                    maxNumSentences = 1
                )
                val created = OfflineTts(assetManager = null, config = ttsConfig)
                loadedTts = created
                loadedModelId = modelId
                created
            }.onFailure {
                loadedTts = null
                loadedModelId = null
            }
        }
    }

    suspend fun releaseEngine() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            runCatching { loadedTts?.release() }
            loadedTts = null
            loadedModelId = null
        }
    }

    private fun extractTarBz2Safely(archive: File, destDir: File) {
        val canonicalRoot = destDir.canonicalPath
        BufferedInputStream(FileInputStream(archive), 64 * 1024).use { rawIn ->
            BZip2CompressorInputStream(rawIn, true).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val entry = tarIn.nextEntry ?: break
                        if (entry.isSymbolicLink || entry.isLink) {
                            continue
                        }
                        val outFile = File(destDir, entry.name)
                        val outCanonical = outFile.canonicalPath
                        if (outCanonical != canonicalRoot &&
                            !outCanonical.startsWith(canonicalRoot + File.separator)
                        ) {
                            throw SecurityException("Blocked unsafe archive entry: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { out ->
                                while (true) {
                                    val count = tarIn.read(buffer)
                                    if (count == -1) break
                                    out.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun modelDir(modelId: String): File = File(rootDir, modelId)

    private fun folderSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun updateState(modelId: String, state: NeuralDownloadState) {
        _downloadStates.update { it + (modelId to state) }
    }
}
