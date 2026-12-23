package com.example.tts

import android.content.Context
import com.example.data.model.NeuralAccelProvider
import com.example.data.model.NeuralComputeMode
import com.example.data.model.NeuralDownloadState
import com.example.data.model.NeuralVoiceModelSpec
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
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
import org.json.JSONObject

data class ResolvedNeuralModelFiles(
    val modelId: String,
    val onnxPath: String,
    val lexiconPath: String,
    val tokensPath: String,
    val espeakDataDir: String,
    val voicesPath: String = "",
    val speakerCount: Int,
    val speakerNames: List<String>
)

data class NeuralBoostResolution(
    val numThreads: Int,
    val providerCandidates: List<String>
)

object NeuralComputePlanner {
    fun resolve(
        mode: NeuralComputeMode,
        provider: NeuralAccelProvider,
        availableCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
    ): NeuralBoostResolution {
        val threads = when (mode) {
            NeuralComputeMode.BALANCED -> (availableCores / 2).coerceIn(2, 4)
            NeuralComputeMode.FAST -> (availableCores - 1).coerceIn(3, 6).coerceAtLeast(minOf(availableCores, 3))
            NeuralComputeMode.TURBO -> availableCores.coerceIn(4, 8)
        }
        val candidates = when (provider) {
            NeuralAccelProvider.CPU -> listOf("cpu")
            NeuralAccelProvider.XNNPACK -> listOf("cpu")
            NeuralAccelProvider.NNAPI_GPU -> listOf("nnapi", "cpu")
        }
        return NeuralBoostResolution(
            numThreads = threads,
            providerCandidates = candidates
        )
    }

    fun formatReport(
        mode: NeuralComputeMode,
        requestedProvider: NeuralAccelProvider,
        threads: Int,
        activeProvider: String?
    ): String {
        val modeLabel = when (mode) {
            NeuralComputeMode.BALANCED -> "Balanced"
            NeuralComputeMode.FAST -> "Fast"
            NeuralComputeMode.TURBO -> "Turbo"
        }
        val activeUpper = when ((activeProvider ?: "cpu").lowercase()) {
            "nnapi", "nnapi_gpu" -> "NNAPI GPU"
            else -> when {
                requestedProvider == NeuralAccelProvider.NNAPI_GPU -> "CPU (Fallback)"
                requestedProvider == NeuralAccelProvider.XNNPACK -> "CPU Boost"
                else -> "CPU"
            }
        }
        return "$modeLabel • $threads Threads • $activeUpper"
    }
}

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
        .retryOnConnectionFailure(true)
        .build()

    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()

    private val engineMutex = Mutex()
    private var loadedModelId: String? = null
    private var loadedComputeMode: NeuralComputeMode = NeuralComputeMode.FAST
    private var loadedAccelProvider: NeuralAccelProvider = NeuralAccelProvider.CPU
    private var activeNativeProvider: String = "cpu"
    private var loadedTts: OfflineTts? = null

    @Volatile
    private var desiredComputeMode: NeuralComputeMode = NeuralComputeMode.FAST

    @Volatile
    private var desiredAccelProvider: NeuralAccelProvider = NeuralAccelProvider.CPU

    private val _downloadStates = MutableStateFlow<Map<String, NeuralDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, NeuralDownloadState>> = _downloadStates.asStateFlow()

    private val _activeBackendReport = MutableStateFlow(
        NeuralComputePlanner.resolve(NeuralComputeMode.FAST, NeuralAccelProvider.CPU).let { res ->
            NeuralComputePlanner.formatReport(
                mode = NeuralComputeMode.FAST,
                requestedProvider = NeuralAccelProvider.CPU,
                threads = res.numThreads,
                activeProvider = res.providerCandidates.first()
            )
        }
    )
    val activeBackendReport: StateFlow<String> = _activeBackendReport.asStateFlow()

    init {
        refreshInstalledStates()
    }

    fun updateBoostConfig(mode: NeuralComputeMode, provider: NeuralAccelProvider) {
        val changed = mode != desiredComputeMode || provider != desiredAccelProvider
        desiredComputeMode = mode
        desiredAccelProvider = provider
        if (changed) {
            val res = NeuralComputePlanner.resolve(mode, provider)
            _activeBackendReport.value = NeuralComputePlanner.formatReport(
                mode = mode,
                requestedProvider = provider,
                threads = res.numThreads,
                activeProvider = res.providerCandidates.first()
            )
        }
    }

    suspend fun warmUpModel(modelId: String) = withContext(Dispatchers.Default) {
        if (modelId.isBlank() || !isDownloaded(modelId)) return@withContext
        getOrLoadTtsResult(modelId)
    }

    fun refreshInstalledStates() {
        // Reclaim storage from legacy heavy models removed from catalog
        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                NeuralVoiceCatalog.findById(child.name) == null &&
                downloadJobs[child.name]?.isActive != true
            ) {
                runCatching { child.deleteRecursively() }
            }
        }
        val updated = NeuralVoiceCatalog.models.associate { spec ->
            val current = _downloadStates.value[spec.id]
            if (current is NeuralDownloadState.Downloading || current is NeuralDownloadState.Extracting) {
                spec.id to current
            } else {
                val resolved = resolveModelFiles(spec.id)
                if (resolved != null) {
                    val dirSize = folderSizeBytes(modelDir(spec.id))
                    spec.id to NeuralDownloadState.Downloaded(
                        sizeBytes = dirSize,
                        speakerCount = resolved.speakerCount,
                        speakerNames = resolved.speakerNames
                    )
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

        var bestOnnxFile: File? = null
        var bestOnnxLength = 0L
        var tokensFile: File? = null
        var lexiconFile: File? = null
        var voicesFile: File? = null
        var espeakDir: File? = null
        var jsonConfigFile: File? = null

        dir.walkTopDown().forEach { file ->
            val name = file.name
            if (name.startsWith("._") || name == "__MACOSX") return@forEach
            val relPath = file.relativeToOrSelf(dir).path
            if (relPath.contains("__MACOSX")) return@forEach

            when {
                file.isFile && name.endsWith(".onnx", ignoreCase = true) -> {
                    val len = file.length()
                    if (len > bestOnnxLength) {
                        bestOnnxLength = len
                        bestOnnxFile = file
                    }
                }
                file.isFile && name == "tokens.txt" && (tokensFile == null || file.length() > (tokensFile?.length() ?: 0L)) -> {
                    tokensFile = file
                }
                file.isFile && name == "lexicon.txt" && (lexiconFile == null || file.length() > (lexiconFile?.length() ?: 0L)) -> {
                    lexiconFile = file
                }
                file.isFile && name == "voices.bin" && (voicesFile == null || file.length() > (voicesFile?.length() ?: 0L)) -> {
                    voicesFile = file
                }
                file.isDirectory && name == "espeak-ng-data" && espeakDir == null -> {
                    espeakDir = file
                }
                file.isFile && name.endsWith(".onnx.json", ignoreCase = true) && jsonConfigFile == null -> {
                    jsonConfigFile = file
                }
            }
        }

        val onnx = bestOnnxFile ?: return null
        val tokens = tokensFile ?: return null
        val hasValidVoices = voicesFile?.let { it.exists() && it.length() > 0L } == true
        val hasValidLexicon = lexiconFile?.let { it.exists() && it.length() > 0L } == true
        val hasValidEspeak = espeakDir?.let { d ->
            d.exists() && d.isDirectory && d.walkTopDown().any { it.isFile && !it.name.startsWith("._") && it.length() > 0L }
        } == true

        // Kitten models require voices.bin + espeak-ng-data; VITS models use espeak-ng-data or lexicon.txt
        if (!hasValidVoices && !hasValidEspeak && !hasValidLexicon) return null
        if (hasValidVoices && !hasValidEspeak) return null
        if (!onnx.exists() || onnx.length() < 500_000L || !tokens.exists() || tokens.length() == 0L) {
            return null
        }

        val (count, names) = readOrDiscoverSpeakerMeta(dir, modelId, jsonConfigFile, isKitten = hasValidVoices)
        return ResolvedNeuralModelFiles(
            modelId = modelId,
            onnxPath = onnx.absolutePath,
            lexiconPath = if (hasValidLexicon) lexiconFile!!.absolutePath else "",
            tokensPath = tokens.absolutePath,
            espeakDataDir = if (hasValidEspeak) espeakDir!!.absolutePath else "",
            voicesPath = if (hasValidVoices) voicesFile!!.absolutePath else "",
            speakerCount = count,
            speakerNames = names
        )
    }

    private fun readOrDiscoverSpeakerMeta(
        dir: File,
        modelId: String,
        jsonConfigFile: File?,
        isKitten: Boolean = false
    ): Pair<Int, List<String>> {
        val metaFile = File(dir, ".speakers_meta")
        if (metaFile.exists()) {
            val parsed = runCatching {
                val lines = metaFile.readLines().filter { it.isNotBlank() }
                val count = lines.firstOrNull()?.toIntOrNull()?.coerceAtLeast(1)
                val names = if (lines.size > 1) lines.drop(1) else emptyList()
                if (count != null && (!isKitten || names.size >= count)) count to names else null
            }.getOrNull()
            if (parsed != null) return parsed
        }

        if (isKitten) {
            writeSpeakerMeta(dir, KITTEN_SPEAKER_NAMES.size, KITTEN_SPEAKER_NAMES)
            return KITTEN_SPEAKER_NAMES.size to KITTEN_SPEAKER_NAMES
        }

        jsonConfigFile?.let { jf ->
            val fromJson = runCatching {
                val obj = JSONObject(jf.readText())
                val numSpeakers = obj.optInt("num_speakers", 1).coerceAtLeast(1)
                val mapObj = obj.optJSONObject("speaker_id_map")
                val namesByIdx = mutableMapOf<Int, String>()
                if (mapObj != null) {
                    val keys = mapObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val idx = mapObj.optInt(k, -1)
                        if (idx >= 0) {
                            namesByIdx[idx] = k
                        }
                    }
                }
                val finalCount = maxOf(numSpeakers, namesByIdx.size, 1)
                val orderedNames = if (namesByIdx.isNotEmpty()) {
                    (0 until finalCount).map { idx ->
                        namesByIdx[idx]?.let { raw -> formatSpeakerTag(raw, idx) } ?: "Voice ${idx + 1}"
                    }
                } else {
                    emptyList()
                }
                finalCount to orderedNames
            }.getOrNull()
            if (fromJson != null) {
                writeSpeakerMeta(dir, fromJson.first, fromJson.second)
                return fromJson
            }
        }

        val fallbackCount = NeuralVoiceCatalog.findById(modelId)?.expectedSpeakers ?: 1
        return fallbackCount to emptyList()
    }

    private fun writeSpeakerMeta(dir: File, speakerCount: Int, speakerNames: List<String>) {
        runCatching {
            val lines = buildList {
                add(speakerCount.coerceAtLeast(1).toString())
                addAll(speakerNames)
            }
            File(dir, ".speakers_meta").writeText(lines.joinToString("\n"))
        }
    }

    private fun formatSpeakerTag(raw: String, idx: Int): String {
        val clean = raw.trim().replace('_', ' ')
        return if (clean.isBlank()) "Voice ${idx + 1}" else clean
    }

    fun repairModel(spec: NeuralVoiceModelSpec, onCompleted: ((String) -> Unit)? = null) {
        scope.launch {
            deleteModel(spec.id)
            File(context.cacheDir, "${spec.id}.tar.bz2.part").delete()
            downloadModel(spec, onCompleted)
        }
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
                updateState(
                    spec.id,
                    NeuralDownloadState.Downloading(0f, tempArchive.takeIf { it.exists() }?.length() ?: 0L, spec.approxSizeMb * 1024L * 1024L)
                )
                downloadArchiveWithRetry(spec, tempArchive)

                if (!tempArchive.exists() || tempArchive.length() < 1_000_000L) {
                    throw IllegalStateException("Downloaded voice archive is incomplete.")
                }

                ensureActive()
                updateState(spec.id, NeuralDownloadState.Extracting)
                if (targetDir.exists()) targetDir.deleteRecursively()
                targetDir.mkdirs()
                extractTarBz2Safely(tempArchive, targetDir)

                File(targetDir, ".ready").writeText("ok")
                tempArchive.delete()

                val resolvedBeforeInit = resolveModelFiles(spec.id)
                    ?: throw IllegalStateException("Voice archive missing required ONNX or phoneme data files.")

                val tts = getOrLoadTtsResult(spec.id).getOrElse { err ->
                    throw IllegalStateException("Downloaded voice could not initialize: ${err.message ?: "invalid model"}")
                }
                val detectedSpeakers = runCatching { tts.numSpeakers() }.getOrDefault(1).coerceAtLeast(1)
                val existingNames = resolvedBeforeInit.speakerNames
                val finalNames = if (existingNames.size >= detectedSpeakers) {
                    existingNames.take(detectedSpeakers)
                } else {
                    existingNames
                }
                writeSpeakerMeta(targetDir, detectedSpeakers, finalNames)

                val finalSize = folderSizeBytes(targetDir)
                updateState(
                    spec.id,
                    NeuralDownloadState.Downloaded(
                        sizeBytes = finalSize,
                        speakerCount = detectedSpeakers,
                        speakerNames = finalNames
                    )
                )
                onCompleted?.invoke(spec.id)
            } catch (cancel: CancellationException) {
                tempArchive.delete()
                targetDir.deleteRecursively()
                updateState(spec.id, NeuralDownloadState.NotDownloaded)
                throw cancel
            } catch (t: Throwable) {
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
        repeat(3) { attempt ->
            try {
                val existingBytes = if (tempArchive.exists()) tempArchive.length().coerceAtLeast(0L) else 0L
                val reqBuilder = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "FolioPDFReader/1.0 Android")
                    .header("Accept-Encoding", "identity")
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }

                val call = httpClient.newCall(reqBuilder.build())
                activeCalls[spec.id] = call

                call.execute().use { response ->
                    if (response.code == 416) {
                        tempArchive.delete()
                        throw IllegalStateException("Server rejected byte range; retrying cleanly.")
                    }
                    if (!response.isSuccessful) {
                        val code = response.code
                        throw HttpStatusException(code, "Download failed (HTTP $code)")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty server response")
                    val isResuming = response.code == 206 && existingBytes > 0L
                    val offsetBase = if (isResuming) existingBytes else 0L
                    if (!isResuming && tempArchive.exists()) {
                        tempArchive.delete()
                    }

                    val bodyLen = body.contentLength()
                    val contentRangeTotal = response.header("Content-Range")
                        ?.substringAfterLast('/')
                        ?.toLongOrNull()
                    val expectedTotal = when {
                        contentRangeTotal != null && contentRangeTotal > 0L -> contentRangeTotal
                        bodyLen > 0L -> offsetBase + bodyLen
                        else -> maxOf(spec.approxSizeMb * 1024L * 1024L, offsetBase)
                    }

                    body.byteStream().use { input ->
                        FileOutputStream(tempArchive, isResuming).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var bytesReadThisAttempt = 0L
                            var totalWritten = offsetBase
                            var lastEmittedMs = 0L
                            while (true) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesReadThisAttempt += read
                                totalWritten += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmittedMs >= 110L) {
                                    lastEmittedMs = now
                                    val denom = maxOf(expectedTotal, totalWritten, 1L)
                                    val progress = (totalWritten.toFloat() / denom.toFloat()).coerceIn(0f, 0.99f)
                                    updateState(
                                        spec.id,
                                        NeuralDownloadState.Downloading(progress, totalWritten, denom)
                                    )
                                }
                            }
                            output.flush()
                            if (bodyLen > 0L && bytesReadThisAttempt < bodyLen) {
                                throw IllegalStateException("Connection paused at ${totalWritten / (1024 * 1024)} MB; resuming.")
                            }
                        }
                    }
                }
                return
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (httpErr: HttpStatusException) {
                if (httpErr.code in 400..499 && httpErr.code != 408 && httpErr.code != 429) {
                    throw httpErr
                }
                lastError = httpErr
            } catch (t: Throwable) {
                lastError = t
            }
            if (attempt < 2) {
                delay(700L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("Unable to download voice model.")
    }

    private class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    fun cancelDownload(modelId: String) {
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        File(context.cacheDir, "${modelId}.tar.bz2.part").delete()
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
        File(context.cacheDir, "${modelId}.tar.bz2.part").delete()
        updateState(modelId, NeuralDownloadState.NotDownloaded)
    }

    suspend fun getOrLoadTts(modelId: String): OfflineTts? = getOrLoadTtsResult(modelId).getOrNull()

    suspend fun getOrLoadTtsResult(
        modelId: String,
        forceCpuFallback: Boolean = false
    ): Result<OfflineTts> = withContext(Dispatchers.Default) {
        val targetMode = desiredComputeMode
        val targetProvider = if (forceCpuFallback) NeuralAccelProvider.CPU else desiredAccelProvider

        engineMutex.withLock {
            if (loadedModelId == modelId &&
                loadedTts != null &&
                loadedComputeMode == targetMode &&
                loadedAccelProvider == targetProvider
            ) {
                return@withLock Result.success(loadedTts!!)
            }

            val files = resolveModelFiles(modelId)
                ?: return@withLock Result.failure(
                    IllegalStateException("Neural voice files are missing or incomplete. Try Repair / Re-download.")
                )

            runCatching { loadedTts?.release() }
            loadedTts = null
            loadedModelId = null

            val plan = NeuralComputePlanner.resolve(targetMode, targetProvider)
            var created: OfflineTts? = null
            var chosenProvider = plan.providerCandidates.last()
            var lastError: Throwable? = null

            for (providerCandidate in plan.providerCandidates) {
                val attempt = runCatching {
                    val modelConfig = if (files.voicesPath.isNotBlank()) {
                        OfflineTtsModelConfig(
                            kitten = OfflineTtsKittenModelConfig(
                                model = files.onnxPath,
                                voices = files.voicesPath,
                                tokens = files.tokensPath,
                                dataDir = files.espeakDataDir,
                                lengthScale = 1.0f
                            ),
                            numThreads = plan.numThreads,
                            debug = false,
                            provider = providerCandidate
                        )
                    } else {
                        val vitsConfig = OfflineTtsVitsModelConfig(
                            model = files.onnxPath,
                            lexicon = files.lexiconPath,
                            tokens = files.tokensPath,
                            dataDir = files.espeakDataDir
                        )
                        OfflineTtsModelConfig(
                            vits = vitsConfig,
                            numThreads = plan.numThreads,
                            debug = false,
                            provider = providerCandidate
                        )
                    }
                    val ttsConfig = OfflineTtsConfig(
                        model = modelConfig,
                        maxNumSentences = 1,
                        silenceScale = 0.2f
                    )
                    OfflineTts(assetManager = null, config = ttsConfig)
                }
                if (attempt.isSuccess) {
                    created = attempt.getOrThrow()
                    chosenProvider = providerCandidate
                    break
                } else {
                    lastError = attempt.exceptionOrNull()
                }
            }

            val engine = created ?: return@withLock Result.failure(
                lastError ?: IllegalStateException("Could not initialize neural engine.")
            )

            val liveCount = runCatching { engine.numSpeakers() }.getOrDefault(files.speakerCount).coerceAtLeast(1)
            val resolvedNames = if (files.voicesPath.isNotBlank() && files.speakerNames.size < liveCount) {
                KITTEN_SPEAKER_NAMES.take(liveCount)
            } else {
                files.speakerNames
            }
            if (liveCount != files.speakerCount || resolvedNames != files.speakerNames) {
                writeSpeakerMeta(modelDir(modelId), liveCount, resolvedNames)
                val dirSize = folderSizeBytes(modelDir(modelId))
                updateState(
                    modelId,
                    NeuralDownloadState.Downloaded(
                        sizeBytes = dirSize,
                        speakerCount = liveCount,
                        speakerNames = resolvedNames
                    )
                )
            }

            loadedTts = engine
            loadedModelId = modelId
            loadedComputeMode = targetMode
            loadedAccelProvider = targetProvider
            activeNativeProvider = chosenProvider
            _activeBackendReport.value = NeuralComputePlanner.formatReport(
                mode = targetMode,
                requestedProvider = desiredAccelProvider,
                threads = plan.numThreads,
                activeProvider = chosenProvider
            )
            Result.success(engine)
        }
    }

    suspend fun reloadOnCpu(modelId: String): Result<OfflineTts> {
        return getOrLoadTtsResult(modelId, forceCpuFallback = true)
    }

    fun isUsingNnapi(): Boolean = activeNativeProvider == "nnapi"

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
                        val name = entry.name
                        val baseName = name.substringAfterLast('/')
                        if (name.contains("__MACOSX/") || baseName.startsWith("._")) {
                            continue
                        }
                        val outFile = File(destDir, name)
                        val outCanonical = outFile.canonicalPath
                        if (outCanonical != canonicalRoot &&
                            !outCanonical.startsWith(canonicalRoot + File.separator)
                        ) {
                            throw SecurityException("Blocked unsafe archive entry: $name")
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

    private companion object {
        val KITTEN_SPEAKER_NAMES = listOf(
            "Jasper (Male 1 • Calm)",
            "Bella (Female 1 • Warm)",
            "Bruno (Male 2 • Baritone)",
            "Luna (Female 2 • Clear)",
            "Hugo (Male 3 • Editorial)",
            "Rosie (Female 3 • Expressive)",
            "Leo / Otis (Male 4 • Smooth)",
            "Kiki (Female 4 • Crisp)"
        )
    }
}
