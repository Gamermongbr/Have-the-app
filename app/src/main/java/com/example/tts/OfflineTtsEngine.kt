package com.example.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.model.DeviceOfflineVoice
import com.example.data.model.DeviceTtsEngineInfo
import com.example.data.model.NeuralAccelProvider
import com.example.data.model.NeuralComputeMode
import com.example.data.model.NeuralDownloadState
import com.example.data.model.PdfLine
import com.example.data.model.TtsBackendMode
import com.k2fsa.sherpa.onnx.OfflineTts
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class TtsPlaybackState {
    IDLE,
    PLAYING,
    PAUSED
}

data class TtsUiState(
    val isReady: Boolean = false,
    val isLoadingVoices: Boolean = true,
    val backendMode: TtsBackendMode = TtsBackendMode.DEVICE_PREFERRED,
    val engineLabel: String = "Device Default Reader",
    val activeEnginePackage: String = "",
    val availableEngines: List<DeviceTtsEngineInfo> = emptyList(),
    val playbackState: TtsPlaybackState = TtsPlaybackState.IDLE,
    val activePageIndex: Int = 0,
    val activeLineIndex: Int = 0,
    val activeLineText: String = "",
    val activePhraseText: String = "",
    val activeCharStart: Int = 0,
    val activeCharEnd: Int = 0,
    val hasWordRangeTracking: Boolean = false,
    val offlineVoices: List<DeviceOfflineVoice> = emptyList(),
    val boostReport: String = "",
    val errorMessage: String? = null
)

private data class PhraseSlice(
    val pageIndex: Int,
    val lineIndex: Int,
    val line: PdfLine,
    val phraseStartChar: Int,
    val phraseEndChar: Int,
    val strippedHyphen: Boolean
)

private data class SpeechPhraseSegment(
    val segmentId: Long,
    val firstPageIndex: Int,
    val firstLineIndex: Int,
    val lastPageIndex: Int,
    val lastLineIndex: Int,
    val combinedText: String,
    val slices: List<PhraseSlice>
)

class OfflineTtsEngine(private val context: Context) {

    private val appContext = context.applicationContext
    val neuralVoiceManager = NeuralVoiceManager(appContext)
    val neuralDownloadStates: StateFlow<Map<String, NeuralDownloadState>>
        get() = neuralVoiceManager.downloadStates

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var tts: TextToSpeech? = null
    private var initializedEnginePackage: String? = null
    private var systemDefaultEnginePackage: String = ""

    private var currentPagesProvider: ((Int) -> List<PdfLine>)? = null
    private var totalPagesCount: Int = 0
    private var onPageCompletedCallback: ((Int) -> Unit)? = null
    private var onLineChangedCallback: ((Int, Int) -> Unit)? = null

    private val sessionCounter = AtomicLong(0L)
    private val segmentCounter = AtomicLong(0L)
    private val activeSegments = ConcurrentHashMap<Long, SpeechPhraseSegment>()

    @Volatile
    private var activeSessionId: Long = 0L
    private var lastQueuedPageIndex: Int = 0
    private var lastQueuedLineIndex: Int = -1
    private var consecutiveErrors: Int = 0
    @Volatile
    private var isDeviceTtsInitialized: Boolean = false
    private var pendingDeviceStart: Pair<Int, Int>? = null
    private var pendingDevicePreview: Triple<DeviceOfflineVoice?, Float, Float>? = null
    private var lineAdvanceWatchdogJob: Job? = null
    private var phraseSyncFallbackJob: Job? = null
    private var delayedVoiceRefreshJob: Job? = null

    private var currentBackendMode: TtsBackendMode = TtsBackendMode.DEVICE_PREFERRED
    private var currentPreferredEnginePkg: String = ""
    private var currentRawVoiceName: String = ""
    private var currentNeuralVoiceId: String = ""
    private var currentNeuralSpeakerId: Int = 0
    private var currentComputeMode: NeuralComputeMode = NeuralComputeMode.FAST
    private var currentAccelProvider: NeuralAccelProvider = NeuralAccelProvider.CPU
    private var currentRate: Float = 1.0f
    private var currentPitch: Float = 1.0f
    private var currentPhraseMode: Boolean = true
    private var currentTimingSyncMultiplier: Float = 1.0f

    private val ttsSynthMutex = Mutex()
    private var neuralWarmupJob: Job? = null
    private var neuralPlaybackJob: Job? = null
    private var neuralPreviewJob: Job? = null
    private val neuralTrackLock = Any()
    private val neuralTrackSeq = AtomicLong(0L)
    private var activeAudioTrack: AudioTrack? = null
    private var activeFocusRequest: AudioFocusRequest? = null
    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow(TtsUiState(boostReport = neuralVoiceManager.activeBackendReport.value))
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    init {
        initDeviceTts(enginePackage = "")
        scope.launch {
            neuralVoiceManager.activeBackendReport.collect { report ->
                _state.update { it.copy(boostReport = report) }
            }
        }
    }

    private fun initDeviceTts(enginePackage: String) {
        isDeviceTtsInitialized = false
        lineAdvanceWatchdogJob?.cancel()
        phraseSyncFallbackJob?.cancel()
        delayedVoiceRefreshJob?.cancel()
        runCatching { tts?.shutdown() }
        tts = null
        initializedEnginePackage = enginePackage
        _state.update {
            it.copy(
                isLoadingVoices = true,
                offlineVoices = emptyList(),
                errorMessage = null
            )
        }

        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                isDeviceTtsInitialized = true
                setupDeviceTtsListener()
                refreshDeviceEnginesAndVoices()
                applyDeviceVoiceConfiguration()
                refreshEngineReadiness()
                _state.update { it.copy(isLoadingVoices = false) }

                if (_state.value.offlineVoices.isEmpty()) {
                    delayedVoiceRefreshJob?.cancel()
                    delayedVoiceRefreshJob = scope.launch {
                        delay(550L)
                        refreshDeviceEnginesAndVoices()
                    }
                }

                val pendingStart = pendingDeviceStart
                val pendingPreview = pendingDevicePreview
                if (pendingStart != null && currentBackendMode == TtsBackendMode.DEVICE_PREFERRED) {
                    pendingDeviceStart = null
                    pendingDevicePreview = null
                    startDeviceTtsReading(pendingStart.first, pendingStart.second)
                } else if (pendingPreview != null) {
                    pendingDevicePreview = null
                    previewDeviceVoice(pendingPreview.first, pendingPreview.second, pendingPreview.third)
                }
            } else if (enginePackage.isNotBlank()) {
                currentPreferredEnginePkg = ""
                initDeviceTts(enginePackage = "")
            } else {
                isDeviceTtsInitialized = false
                pendingDeviceStart = null
                pendingDevicePreview = null
                _state.update {
                    it.copy(
                        isLoadingVoices = false,
                        isReady = currentBackendMode == TtsBackendMode.NEURAL_MODEL,
                        playbackState = if (currentBackendMode == TtsBackendMode.DEVICE_PREFERRED) {
                            TtsPlaybackState.IDLE
                        } else {
                            it.playbackState
                        },
                        errorMessage = if (currentBackendMode == TtsBackendMode.DEVICE_PREFERRED) {
                            "No system Text-to-Speech engine is available on this device."
                        } else null
                    )
                }
            }
        }

        tts = if (enginePackage.isNotBlank()) {
            TextToSpeech(appContext, listener, enginePackage)
        } else {
            TextToSpeech(appContext, listener)
        }
    }

    private fun setupDeviceTtsListener() {
        val engine = tts ?: return
        if (systemDefaultEnginePackage.isBlank()) {
            systemDefaultEnginePackage = engine.defaultEngine.orEmpty()
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val parsed = parseUtteranceId(utteranceId) ?: return
                if (parsed.sessionId != activeSessionId) return
                val segment = activeSegments[parsed.segmentId] ?: return
                lineAdvanceWatchdogJob?.cancel()
                phraseSyncFallbackJob?.cancel()

                val firstSlice = segment.slices.first()
                val speechText = firstSlice.line.speechText
                val firstWordEnd = findWordBounds(speechText).firstOrNull()?.second ?: 0

                _state.update {
                    it.copy(
                        playbackState = TtsPlaybackState.PLAYING,
                        activePageIndex = firstSlice.pageIndex,
                        activeLineIndex = firstSlice.lineIndex,
                        activeLineText = speechText,
                        activePhraseText = segment.combinedText,
                        activeCharStart = 0,
                        activeCharEnd = firstWordEnd,
                        hasWordRangeTracking = false
                    )
                }
                consecutiveErrors = 0
                onLineChangedCallback?.invoke(firstSlice.pageIndex, firstSlice.lineIndex)
                topUpLookaheadQueue()
                startDevicePhraseFallbackTicker(parsed.sessionId, segment)
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val parsed = parseUtteranceId(utteranceId) ?: return
                if (parsed.sessionId != activeSessionId) return
                val segment = activeSegments[parsed.segmentId] ?: return
                if (start < 0 || end <= start) return

                // Real range callbacks arrived — disable the blind timer immediately
                phraseSyncFallbackJob?.cancel()

                val matchedSlice = segment.slices.firstOrNull { slice ->
                    start < slice.phraseEndChar && end > slice.phraseStartChar
                } ?: segment.slices.lastOrNull { start >= it.phraseStartChar }
                    ?: segment.slices.first()

                val rawLineText = matchedSlice.line.speechText
                val localStart = (start - matchedSlice.phraseStartChar).coerceIn(0, rawLineText.length)
                val localEnd = (end - matchedSlice.phraseStartChar).coerceIn(localStart, rawLineText.length)

                val prev = _state.value
                val lineChanged = prev.activePageIndex != matchedSlice.pageIndex ||
                    prev.activeLineIndex != matchedSlice.lineIndex

                if (lineChanged && matchedSlice.pageIndex > prev.activePageIndex) {
                    onPageCompletedCallback?.invoke(matchedSlice.pageIndex)
                }

                _state.update {
                    it.copy(
                        activePageIndex = matchedSlice.pageIndex,
                        activeLineIndex = matchedSlice.lineIndex,
                        activeLineText = rawLineText,
                        activePhraseText = segment.combinedText,
                        activeCharStart = localStart,
                        activeCharEnd = localEnd,
                        hasWordRangeTracking = true
                    )
                }

                if (lineChanged) {
                    onLineChangedCallback?.invoke(matchedSlice.pageIndex, matchedSlice.lineIndex)
                }
            }

            override fun onDone(utteranceId: String?) {
                val parsed = parseUtteranceId(utteranceId) ?: return
                if (parsed.sessionId != activeSessionId) return
                phraseSyncFallbackJob?.cancel()
                val segment = activeSegments.remove(parsed.segmentId) ?: return

                val nextPos = findNextSpeakablePosition(segment.lastPageIndex, segment.lastLineIndex + 1)
                if (nextPos == null) {
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.IDLE,
                            activeCharStart = 0,
                            activeCharEnd = 0,
                            hasWordRangeTracking = false
                        )
                    }
                } else {
                    if (nextPos.first > segment.lastPageIndex) {
                        onPageCompletedCallback?.invoke(nextPos.first)
                    }
                    topUpLookaheadQueue()
                    scheduleLineAdvanceRecovery(
                        sessionId = parsed.sessionId,
                        completedLastPage = segment.lastPageIndex,
                        completedLastLine = segment.lastLineIndex,
                        nextPage = nextPos.first,
                        nextLine = nextPos.second
                    )
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleUtteranceError(utteranceId, errorCode)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceError(utteranceId, null)
            }
        })
    }

    private fun startDevicePhraseFallbackTicker(
        sessionId: Long,
        segment: SpeechPhraseSegment
    ) {
        if (segment.slices.size <= 1) return
        phraseSyncFallbackJob?.cancel()
        phraseSyncFallbackJob = scope.launch {
            // Give engines like Google TTS a moment to emit real onRangeStart callbacks
            delay(280L)
            if (!isActive || activeSessionId != sessionId) return@launch
            if (_state.value.hasWordRangeTracking) return@launch

            val effectiveSpeed = (currentRate * currentTimingSyncMultiplier).coerceIn(0.45f, 2.60f)
            val msPerChar = 58f / effectiveSpeed
            var elapsedInitial = 280L

            for (idx in 0 until segment.slices.lastIndex) {
                if (!isActive || activeSessionId != sessionId) return@launch
                if (_state.value.hasWordRangeTracking) return@launch

                val slice = segment.slices[idx]
                val lineDurationMs = ((slice.line.speechText.length * msPerChar) + 90f)
                    .toLong()
                    .coerceIn(320L, 4500L)
                val waitMs = if (idx == 0) (lineDurationMs - elapsedInitial).coerceAtLeast(180L) else lineDurationMs
                elapsedInitial = 0L
                delay(waitMs)

                if (!isActive || activeSessionId != sessionId) return@launch
                if (_state.value.hasWordRangeTracking) return@launch

                val nextSlice = segment.slices[idx + 1]
                val firstWordEnd = findWordBounds(nextSlice.line.speechText).firstOrNull()?.second ?: 0
                if (nextSlice.pageIndex > slice.pageIndex) {
                    onPageCompletedCallback?.invoke(nextSlice.pageIndex)
                }
                _state.update {
                    it.copy(
                        activePageIndex = nextSlice.pageIndex,
                        activeLineIndex = nextSlice.lineIndex,
                        activeLineText = nextSlice.line.speechText,
                        activePhraseText = segment.combinedText,
                        activeCharStart = 0,
                        activeCharEnd = firstWordEnd,
                        hasWordRangeTracking = false
                    )
                }
                onLineChangedCallback?.invoke(nextSlice.pageIndex, nextSlice.lineIndex)
            }
        }
    }

    private fun handleUtteranceError(utteranceId: String?, errorCode: Int?) {
        if (utteranceId?.startsWith("preview_") == true) {
            val detail = errorCode?.let { " (code $it)" }.orEmpty()
            _state.update {
                it.copy(
                    errorMessage = "Could not preview voice on this TTS engine$detail. Try another voice or download voice data in System TTS Settings."
                )
            }
            return
        }
        val parsed = parseUtteranceId(utteranceId) ?: return
        if (parsed.sessionId != activeSessionId) return
        phraseSyncFallbackJob?.cancel()
        val segment = activeSegments.remove(parsed.segmentId) ?: return
        consecutiveErrors++
        val nextPos = if (consecutiveErrors < 3) {
            findNextSpeakablePosition(segment.lastPageIndex, segment.lastLineIndex + 1)
        } else {
            null
        }
        if (nextPos != null) {
            startDeviceTtsReading(nextPos.first, nextPos.second)
        } else {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.IDLE,
                    hasWordRangeTracking = false,
                    errorMessage = "Unable to speak phrase with the selected device voice."
                )
            }
        }
    }

    private fun scheduleLineAdvanceRecovery(
        sessionId: Long,
        completedLastPage: Int,
        completedLastLine: Int,
        nextPage: Int,
        nextLine: Int
    ) {
        lineAdvanceWatchdogJob?.cancel()
        lineAdvanceWatchdogJob = scope.launch {
            delay(650L)
            if (!isActive || activeSessionId != sessionId) return@launch
            val current = _state.value
            val stillBeforeNext = current.playbackState == TtsPlaybackState.PLAYING &&
                (current.activePageIndex < completedLastPage ||
                    (current.activePageIndex == completedLastPage && current.activeLineIndex <= completedLastLine))
            val engineIdle = runCatching { tts?.isSpeaking != true }.getOrDefault(false)
            if (stillBeforeNext && engineIdle) {
                lastQueuedPageIndex = nextPage
                lastQueuedLineIndex = nextLine - 1
                queueNextPhrases(flushFirst = true, maxToQueue = 2)
            }
        }
    }

    fun refreshDeviceEnginesAndVoices() {
        val engine = tts ?: return
        val defaultPkg = systemDefaultEnginePackage.ifBlank { engine.defaultEngine.orEmpty() }
        val activePkg = currentPreferredEnginePkg.ifBlank { defaultPkg }

        val enginesList = runCatching { engine.engines }.getOrNull().orEmpty()
            .distinctBy { it.name }
            .map { info ->
                DeviceTtsEngineInfo(
                    packageName = info.name,
                    label = resolveEngineLabel(info.name, info.label),
                    isSystemDefault = info.name == defaultPkg
                )
            }
            .sortedWith(compareByDescending<DeviceTtsEngineInfo> { it.isSystemDefault }.thenBy { it.label })

        val rawVoices = runCatching { engine.voices }.getOrNull().orEmpty().toList()
        val withFallback = if (rawVoices.isNotEmpty()) {
            rawVoices
        } else {
            listOfNotNull(runCatching { engine.defaultVoice }.getOrNull())
        }

        val englishVoices = withFallback.filter { voice ->
            val locale = voice.locale ?: return@filter false
            isEnglishLocale(locale)
        }
        val chosenPool = englishVoices.ifEmpty {
            withFallback.filter { it.locale != null }
        }.distinctBy { it.name }

        val mappedVoices = chosenPool
            .sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { accentPriority(it.locale) }
                    .thenByDescending { it.quality }
                    .thenBy { it.name }
            )
            .mapIndexed { idx, voice ->
                val accent = when {
                    voice.locale.country.equals("GB", ignoreCase = true) ||
                        voice.locale.country.equals("GBR", ignoreCase = true) -> "UK"
                    voice.locale.country.equals("US", ignoreCase = true) ||
                        voice.locale.country.equals("USA", ignoreCase = true) -> "US"
                    else -> voice.locale.country.ifBlank {
                        voice.locale.language.ifBlank { "EN" }
                    }.uppercase(Locale.US)
                }
                val offlineReady = !voice.isNetworkConnectionRequired
                val quality = when {
                    !offlineReady -> "Network"
                    voice.quality >= Voice.QUALITY_VERY_HIGH -> "Studio Offline"
                    voice.quality >= Voice.QUALITY_HIGH -> "HD Offline"
                    else -> "Offline"
                }
                val lower = voice.name.lowercase(Locale.US)
                val maleHint = listOf("male", "gbd", "gbb", "iom", "rjs", "tpd", "tpf", "sfg", "usm", "ryan", "alan", "daniel")
                    .any { lower.contains(it) } && !lower.contains("female")
                DeviceOfflineVoice(
                    voiceName = voice.name,
                    displayLabel = formatDeviceVoiceLabel(voice, idx + 1, accent),
                    localeTag = voice.locale.toLanguageTag(),
                    accentTag = accent,
                    qualityLabel = quality,
                    qualityScore = voice.quality,
                    isOfflineReady = offlineReady,
                    isMaleHint = maleHint
                )
            }

        _state.update {
            it.copy(
                activeEnginePackage = activePkg,
                availableEngines = enginesList,
                offlineVoices = mappedVoices
            )
        }
        refreshEngineReadiness()
    }

    private fun isEnglishLocale(locale: Locale): Boolean {
        val lang = locale.language.lowercase(Locale.US)
        val tag = locale.toLanguageTag().lowercase(Locale.US)
        return lang == "en" || lang == "eng" || tag.startsWith("en-") || tag.startsWith("en_") || tag == "en"
    }

    private fun resolveEffectiveNeuralVoiceId(): String {
        if (currentNeuralVoiceId.isNotBlank() && neuralVoiceManager.isDownloaded(currentNeuralVoiceId)) {
            return currentNeuralVoiceId
        }
        val firstDownloaded = NeuralVoiceCatalog.models.firstOrNull {
            neuralVoiceManager.isDownloaded(it.id)
        }?.id
        return firstDownloaded ?: currentNeuralVoiceId
    }

    private fun refreshEngineReadiness() {
        val effectiveNeuralId = resolveEffectiveNeuralVoiceId()
        val label = when (currentBackendMode) {
            TtsBackendMode.NEURAL_MODEL -> {
                val spec = NeuralVoiceCatalog.findById(effectiveNeuralId)
                if (spec != null) {
                    val downloadState = neuralDownloadStates.value[spec.id] as? NeuralDownloadState.Downloaded
                    val totalSpeakers = downloadState?.speakerCount ?: spec.expectedSpeakers
                    if (totalSpeakers > 1) {
                        val safeSid = currentNeuralSpeakerId.coerceIn(0, totalSpeakers - 1)
                        val speakerLabel = downloadState?.speakerNames?.getOrNull(safeSid)
                            ?.let { "Voice ${safeSid + 1} ($it)" }
                            ?: "Voice ${safeSid + 1}/$totalSpeakers"
                        "Neural • ${spec.displayName} • $speakerLabel"
                    } else {
                        "Neural Offline • ${spec.displayName}"
                    }
                } else {
                    "Neural Offline Voice"
                }
            }
            TtsBackendMode.DEVICE_PREFERRED -> {
                val engines = _state.value.availableEngines
                val activePkg = currentPreferredEnginePkg.ifBlank { systemDefaultEnginePackage }
                val matched = engines.firstOrNull { it.packageName == activePkg }
                if (matched != null) matched.label else "Device Default Reader"
            }
        }
        val ready = when (currentBackendMode) {
            TtsBackendMode.DEVICE_PREFERRED -> tts != null
            TtsBackendMode.NEURAL_MODEL -> neuralVoiceManager.isDownloaded(effectiveNeuralId) || tts != null
        }
        _state.update {
            it.copy(
                backendMode = currentBackendMode,
                engineLabel = label,
                isReady = ready
            )
        }
    }

    fun updateVoiceSettings(
        backendMode: TtsBackendMode,
        preferredEnginePackage: String,
        rawVoiceName: String,
        neuralVoiceId: String,
        neuralSpeakerId: Int = 0,
        rate: Float,
        pitch: Float,
        phraseModeEnabled: Boolean = true,
        timingSyncMultiplier: Float = 1.0f,
        computeMode: NeuralComputeMode = NeuralComputeMode.FAST,
        accelProvider: NeuralAccelProvider = NeuralAccelProvider.CPU
    ) {
        val engineChanged = preferredEnginePackage != (initializedEnginePackage ?: "")
        val modeChanged = backendMode != currentBackendMode
        val neuralChanged = neuralVoiceId != currentNeuralVoiceId
        val speakerChanged = neuralSpeakerId.coerceAtLeast(0) != currentNeuralSpeakerId
        val boostChanged = computeMode != currentComputeMode || accelProvider != currentAccelProvider
        val voiceChanged = rawVoiceName != currentRawVoiceName
        val phraseChanged = phraseModeEnabled != currentPhraseMode
        val clampedRate = rate.coerceIn(0.50f, 2.00f)
        val clampedPitch = pitch.coerceIn(0.85f, 1.15f)
        val rateOrPitchChanged = clampedRate != currentRate || clampedPitch != currentPitch

        currentBackendMode = backendMode
        currentPreferredEnginePkg = preferredEnginePackage
        currentRawVoiceName = rawVoiceName
        currentNeuralVoiceId = neuralVoiceId
        currentNeuralSpeakerId = neuralSpeakerId.coerceAtLeast(0)
        currentComputeMode = computeMode
        currentAccelProvider = accelProvider
        currentRate = clampedRate
        currentPitch = clampedPitch
        currentPhraseMode = phraseModeEnabled
        currentTimingSyncMultiplier = timingSyncMultiplier.coerceIn(0.70f, 1.40f)

        neuralVoiceManager.updateBoostConfig(computeMode, accelProvider)

        if (engineChanged) {
            initDeviceTts(preferredEnginePackage)
        } else if (voiceChanged || rateOrPitchChanged) {
            applyDeviceVoiceConfiguration()
        }
        refreshEngineReadiness()

        if ((modeChanged || neuralChanged || speakerChanged || boostChanged || voiceChanged || engineChanged || phraseChanged) &&
            _state.value.playbackState == TtsPlaybackState.PLAYING
        ) {
            val page = _state.value.activePageIndex
            val line = _state.value.activeLineIndex
            val provider = currentPagesProvider
            if (provider != null) {
                startReading(page, line, totalPagesCount, provider, onPageCompletedCallback, onLineChangedCallback)
            }
        } else if (backendMode == TtsBackendMode.NEURAL_MODEL &&
            (modeChanged || neuralChanged || boostChanged) &&
            neuralVoiceManager.isDownloaded(neuralVoiceId)
        ) {
            warmUpNeuralModel(neuralVoiceId)
        }
    }

    fun warmUpNeuralModel(modelId: String = currentNeuralVoiceId) {
        if (modelId.isBlank() || !neuralVoiceManager.isDownloaded(modelId)) return
        neuralWarmupJob?.cancel()
        neuralWarmupJob = scope.launch(Dispatchers.Default) {
            neuralVoiceManager.warmUpModel(modelId)
        }
    }

    private fun applyDeviceVoiceConfiguration() {
        val engine = tts ?: return
        val rawVoices = runCatching { engine.voices }.getOrNull().orEmpty()
        val englishVoices = rawVoices.filter { it.locale != null && isEnglishLocale(it.locale) }

        if (currentRawVoiceName.isNotBlank()) {
            rawVoices.firstOrNull { it.name == currentRawVoiceName }?.let { chosen ->
                engine.voice = chosen
            }
        } else {
            val defaultVoice = runCatching { engine.defaultVoice }.getOrNull()
            if (defaultVoice != null && defaultVoice.locale != null && isEnglishLocale(defaultVoice.locale)) {
                engine.voice = defaultVoice
            } else {
                val best = englishVoices.maxWithOrNull(
                    compareBy<Voice> { !it.isNetworkConnectionRequired }
                        .thenBy { accentPriority(it.locale) }
                        .thenBy { it.quality }
                )
                if (best != null) {
                    engine.voice = best
                } else if (defaultVoice != null) {
                    engine.voice = defaultVoice
                } else {
                    engine.language = Locale.US
                }
            }
        }
        engine.setSpeechRate(currentRate)
        engine.setPitch(currentPitch)
    }

    fun previewDeviceVoice(voice: DeviceOfflineVoice?, rate: Float, pitch: Float) {
        stop()
        _state.update { it.copy(errorMessage = null) }
        currentRate = rate.coerceIn(0.50f, 2.00f)
        currentPitch = pitch.coerceIn(0.85f, 1.15f)

        val engine = tts
        if (engine == null || !isDeviceTtsInitialized) {
            pendingDevicePreview = Triple(voice, currentRate, currentPitch)
            if (engine == null) {
                initDeviceTts(currentPreferredEnginePkg)
            }
            return
        }
        pendingDevicePreview = null

        if (voice != null) {
            val matched = runCatching { engine.voices }.getOrNull().orEmpty()
                .firstOrNull { it.name == voice.voiceName }
            if (matched != null) {
                engine.voice = matched
            }
        } else {
            applyDeviceVoiceConfiguration()
        }
        engine.setSpeechRate(currentRate)
        engine.setPitch(currentPitch)

        val phrase = if (voice?.accentTag == "UK") {
            "Hello. You are listening to your device text-to-speech reader in British English, reading complete phrases naturally."
        } else {
            "Hello. You are listening to your device text-to-speech reader, tuned for smooth phrase-by-phrase narration."
        }
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "preview_device")
        }
        val status = runCatching {
            engine.speak(phrase, TextToSpeech.QUEUE_FLUSH, params, "preview_device")
        }.getOrDefault(TextToSpeech.ERROR)
        if (status != TextToSpeech.SUCCESS) {
            _state.update {
                it.copy(
                    errorMessage = "Unable to preview this device voice. Make sure voice data is installed in System TTS Settings."
                )
            }
        }
    }

    private suspend fun synthesizeNeuralChunk(
        modelId: String,
        initialTts: OfflineTts,
        text: String,
        sid: Int,
        speed: Float
    ): Triple<FloatArray, Int, OfflineTts> {
        val clampedSpeed = speed.coerceIn(0.50f, 2.00f)
        val firstPass = withContext(Dispatchers.Default) {
            ttsSynthMutex.withLock {
                val maxSpeakers = runCatching { initialTts.numSpeakers() }.getOrDefault(1).coerceAtLeast(1)
                val safeSid = sid.coerceIn(0, maxSpeakers - 1)
                initialTts.generate(
                    text = text,
                    sid = safeSid,
                    speed = clampedSpeed
                )
            }
        }
        if (firstPass.samples.isNotEmpty()) {
            return Triple(firstPass.samples, firstPass.sampleRate, initialTts)
        }
        if (neuralVoiceManager.isUsingNnapi()) {
            val cpuTts = neuralVoiceManager.reloadOnCpu(modelId).getOrNull()
            if (cpuTts != null) {
                val cpuPass = withContext(Dispatchers.Default) {
                    ttsSynthMutex.withLock {
                        val maxSpeakers = runCatching { cpuTts.numSpeakers() }.getOrDefault(1).coerceAtLeast(1)
                        val safeSid = sid.coerceIn(0, maxSpeakers - 1)
                        cpuTts.generate(
                            text = text,
                            sid = safeSid,
                            speed = clampedSpeed
                        )
                    }
                }
                if (cpuPass.samples.isNotEmpty()) {
                    return Triple(cpuPass.samples, cpuPass.sampleRate, cpuTts)
                }
            }
        }
        return Triple(firstPass.samples, firstPass.sampleRate, initialTts)
    }

    fun previewNeuralVoice(modelId: String, speakerId: Int = 0, rate: Float) {
        stop()
        _state.update { it.copy(errorMessage = null) }
        val spec = NeuralVoiceCatalog.findById(modelId) ?: return
        if (!neuralVoiceManager.isDownloaded(modelId)) {
            _state.update { it.copy(errorMessage = "Download ${spec.displayName} first to preview it.") }
            return
        }
        val mySeq = neuralTrackSeq.incrementAndGet()
        neuralPreviewJob?.cancel()
        neuralPreviewJob = scope.launch {
            try {
                val offlineTts = neuralVoiceManager.getOrLoadTtsResult(modelId).getOrElse { err ->
                    _state.update {
                        it.copy(
                            errorMessage = "Could not load ${spec.displayName}: ${err.message ?: "model init failed"}."
                        )
                    }
                    return@launch
                }
                if (!isActive || neuralTrackSeq.get() != mySeq) return@launch
                val (samples, sampleRate, _) = synthesizeNeuralChunk(
                    modelId = modelId,
                    initialTts = offlineTts,
                    text = spec.samplePhrase,
                    sid = speakerId,
                    speed = rate
                )
                if (samples.isEmpty()) {
                    _state.update {
                        it.copy(errorMessage = "${spec.displayName} returned empty audio during preview.")
                    }
                    return@launch
                }
                if (!isActive || neuralTrackSeq.get() != mySeq) return@launch
                playAudioSamples(
                    samples = samples,
                    sampleRate = sampleRate,
                    speechText = spec.samplePhrase,
                    segment = null,
                    emitWordTiming = false,
                    trackSeq = mySeq
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        errorMessage = "Could not preview ${spec.displayName}: ${t.message ?: "synthesis error"}."
                    )
                }
            }
        }
    }

    fun pronounceDictionaryWord(word: String) {
        val clean = word.trim()
        if (clean.isBlank()) return
        if (_state.value.playbackState == TtsPlaybackState.PLAYING) {
            pause()
        }

        val activeNeuralId = resolveEffectiveNeuralVoiceId()
        if (currentBackendMode == TtsBackendMode.NEURAL_MODEL &&
            neuralVoiceManager.isDownloaded(activeNeuralId)
        ) {
            val mySeq = neuralTrackSeq.incrementAndGet()
            neuralPreviewJob?.cancel()
            neuralPreviewJob = scope.launch {
                runCatching {
                    val offlineTts = neuralVoiceManager.getOrLoadTtsResult(activeNeuralId).getOrNull()
                        ?: return@launch
                    val (samples, sampleRate, _) = synthesizeNeuralChunk(
                        modelId = activeNeuralId,
                        initialTts = offlineTts,
                        text = clean,
                        sid = currentNeuralSpeakerId,
                        speed = 0.95f
                    )
                    if (samples.isNotEmpty() && isActive && neuralTrackSeq.get() == mySeq) {
                        playAudioSamples(
                            samples = samples,
                            sampleRate = sampleRate,
                            speechText = clean,
                            segment = null,
                            emitWordTiming = false,
                            trackSeq = mySeq
                        )
                    }
                }
            }
            return
        }

        val engine = tts
        if (engine != null && isDeviceTtsInitialized) {
            applyDeviceVoiceConfiguration()
            engine.setSpeechRate(0.95f)
            engine.setPitch(currentPitch)
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "dict_pronounce")
            }
            runCatching {
                engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "dict_pronounce")
            }
        }
    }

    fun startReading(
        pageIndex: Int,
        lineIndex: Int,
        totalPages: Int,
        pagesProvider: (Int) -> List<PdfLine>,
        onPageCompleted: ((Int) -> Unit)? = null,
        onLineChanged: ((Int, Int) -> Unit)? = null
    ) {
        currentPagesProvider = pagesProvider
        totalPagesCount = totalPages
        onPageCompletedCallback = onPageCompleted
        onLineChangedCallback = onLineChanged

        val startPos = findNextSpeakablePosition(pageIndex, lineIndex) ?: run {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.IDLE,
                    errorMessage = "No readable text found from this page onward."
                )
            }
            return
        }

        if (currentBackendMode == TtsBackendMode.NEURAL_MODEL) {
            val effectiveModelId = resolveEffectiveNeuralVoiceId()
            if (effectiveModelId.isNotBlank() && neuralVoiceManager.isDownloaded(effectiveModelId)) {
                if (effectiveModelId != currentNeuralVoiceId) {
                    currentNeuralVoiceId = effectiveModelId
                    refreshEngineReadiness()
                }
                startNeuralReading(startPos.first, startPos.second, effectiveModelId)
                return
            } else {
                _state.update {
                    it.copy(
                        errorMessage = "Selected neural model is not downloaded. Using device TTS reader."
                    )
                }
            }
        }

        startDeviceTtsReading(startPos.first, startPos.second)
    }

    private fun startDeviceTtsReading(startPage: Int, startLine: Int) {
        val engine = tts
        if (engine == null) {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.IDLE,
                    errorMessage = "Device speech engine is not ready yet."
                )
            }
            return
        }
        stopNeuralOnly()
        lineAdvanceWatchdogJob?.cancel()
        phraseSyncFallbackJob?.cancel()

        val initialSegment = buildPhraseSegment(startPage, startLine) ?: return
        val firstLine = initialSegment.slices.first().line
        val firstWordEnd = findWordBounds(firstLine.speechText).firstOrNull()?.second ?: 0

        if (!isDeviceTtsInitialized) {
            pendingDeviceStart = startPage to startLine
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.PLAYING,
                    activePageIndex = startPage,
                    activeLineIndex = startLine,
                    activeLineText = firstLine.speechText,
                    activePhraseText = initialSegment.combinedText,
                    activeCharStart = 0,
                    activeCharEnd = firstWordEnd,
                    hasWordRangeTracking = false,
                    errorMessage = null
                )
            }
            return
        }

        pendingDeviceStart = null
        applyDeviceVoiceConfiguration()

        activeSegments.clear()
        activeSessionId = sessionCounter.incrementAndGet()
        lastQueuedPageIndex = startPage
        lastQueuedLineIndex = startLine - 1
        consecutiveErrors = 0

        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.PLAYING,
                activePageIndex = startPage,
                activeLineIndex = startLine,
                activeLineText = firstLine.speechText,
                activePhraseText = initialSegment.combinedText,
                activeCharStart = 0,
                activeCharEnd = firstWordEnd,
                hasWordRangeTracking = false,
                errorMessage = null
            )
        }
        onLineChangedCallback?.invoke(startPage, startLine)

        val queuedOk = queueNextPhrases(flushFirst = true, maxToQueue = 2)
        if (!queuedOk) {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.IDLE,
                    hasWordRangeTracking = false,
                    errorMessage = "Selected TTS engine could not start playback. Try another voice in Voice Studio."
                )
            }
        }
    }

    private data class PreparedNeuralAudio(
        val segment: SpeechPhraseSegment,
        val pcm: ShortArray,
        val totalVoiceSamples: Int,
        val sampleRate: Int,
        val wordTimeline: List<WeightedWord>
    )

    private fun startNeuralReading(
        startPage: Int,
        startLine: Int,
        modelId: String = resolveEffectiveNeuralVoiceId()
    ) {
        tts?.stop()
        stopNeuralOnly()
        phraseSyncFallbackJob?.cancel()
        activeSegments.clear()

        val requestedSpeakerId = currentNeuralSpeakerId
        val newSession = sessionCounter.incrementAndGet()
        val mySeq = neuralTrackSeq.incrementAndGet()
        activeSessionId = newSession

        val firstLine = currentPagesProvider?.invoke(startPage)?.getOrNull(startLine) ?: run {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.IDLE,
                    hasWordRangeTracking = false,
                    errorMessage = "No readable text line found on this page."
                )
            }
            return
        }
        val firstWordEnd = findWordBounds(firstLine.speechText).firstOrNull()?.second ?: 0
        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.PLAYING,
                activePageIndex = startPage,
                activeLineIndex = startLine,
                activeLineText = firstLine.speechText,
                activePhraseText = firstLine.speechText,
                activeCharStart = 0,
                activeCharEnd = firstWordEnd,
                hasWordRangeTracking = true,
                errorMessage = null
            )
        }

        neuralPlaybackJob = scope.launch {
            val channel = Channel<PreparedNeuralAudio>(capacity = 3)
            var producerJob: Job? = null
            var persistentTrack: AudioTrack? = null
            var persistentSampleRate = 0
            var cumulativeFramesWritten = 0L

            try {
                val initialTts = neuralVoiceManager.getOrLoadTtsResult(modelId).getOrElse { err ->
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.IDLE,
                            hasWordRangeTracking = false,
                            errorMessage = err.message ?: "Unable to load neural voice model."
                        )
                    }
                    return@launch
                }

                producerJob = launch(Dispatchers.Default) {
                    var activeOfflineTts = initialTts
                    var cursorPage = startPage
                    var cursorLine = startLine
                    var isFirstSegment = true
                    var consecutiveEmptySpeakable = 0
                    try {
                        while (isActive && activeSessionId == newSession && neuralTrackSeq.get() == mySeq) {
                            val segment = buildPhraseSegment(
                                startPage = cursorPage,
                                startLine = cursorLine,
                                maxCharsLimit = if (isFirstSegment) 165 else 320,
                                maxLinesLimit = if (isFirstSegment) 3 else 6
                            ) ?: break
                            isFirstSegment = false

                            val cleanSpeechText = sanitizeNeuralSpeechText(segment.combinedText)
                            val (samples, sr) = if (cleanSpeechText.isBlank()) {
                                FloatArray(0) to (if (persistentSampleRate > 0) persistentSampleRate else 22050)
                            } else {
                                val (generatedSamples, generatedSr, updatedTts) = synthesizeNeuralChunk(
                                    modelId = modelId,
                                    initialTts = activeOfflineTts,
                                    text = cleanSpeechText,
                                    sid = requestedSpeakerId,
                                    speed = currentRate
                                )
                                activeOfflineTts = updatedTts
                                if (generatedSamples.isEmpty()) {
                                    consecutiveEmptySpeakable++
                                    if (consecutiveEmptySpeakable >= 2) {
                                        val modelName = NeuralVoiceCatalog.findById(modelId)?.displayName ?: "Neural voice"
                                        _state.update {
                                            it.copy(
                                                playbackState = TtsPlaybackState.IDLE,
                                                hasWordRangeTracking = false,
                                                errorMessage = "$modelName could not generate audio. Try Repair / Re-download in Voice Studio."
                                            )
                                        }
                                        break
                                    }
                                } else {
                                    consecutiveEmptySpeakable = 0
                                }
                                generatedSamples to generatedSr
                            }

                            if (!isActive || activeSessionId != newSession || neuralTrackSeq.get() != mySeq) break

                            val tailMs = 0.032f
                            val (pcm, voiceSamples) = encodeNormalizedPcm(samples, sr, tailMs)
                            val timeline = buildWeightedWordTimeline(segment.combinedText)
                            channel.send(
                                PreparedNeuralAudio(
                                    segment = segment,
                                    pcm = pcm,
                                    totalVoiceSamples = voiceSamples,
                                    sampleRate = sr,
                                    wordTimeline = timeline
                                )
                            )

                            val afterPos = findNextSpeakablePosition(segment.lastPageIndex, segment.lastLineIndex + 1)
                                ?: break
                            cursorPage = afterPos.first
                            cursorLine = afterPos.second
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (t: Throwable) {
                        _state.update {
                            it.copy(
                                playbackState = TtsPlaybackState.IDLE,
                                hasWordRangeTracking = false,
                                errorMessage = "Neural speech interrupted: ${t.message ?: "synthesis error"}."
                            )
                        }
                    } finally {
                        channel.close()
                    }
                }

                requestSpeechAudioFocus()
                var lastRenderedPage = startPage
                var playedAnyAudio = false

                for (prepared in channel) {
                    if (!isActive || activeSessionId != newSession || neuralTrackSeq.get() != mySeq) break

                    val segment = prepared.segment
                    val firstSlice = segment.slices.first()
                    if (firstSlice.pageIndex > lastRenderedPage) {
                        onPageCompletedCallback?.invoke(firstSlice.pageIndex)
                    }
                    lastRenderedPage = firstSlice.pageIndex

                    val wordBounds = findWordBounds(firstSlice.line.speechText)
                    val initialEnd = wordBounds.firstOrNull()?.second ?: 0
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.PLAYING,
                            activePageIndex = firstSlice.pageIndex,
                            activeLineIndex = firstSlice.lineIndex,
                            activeLineText = firstSlice.line.speechText,
                            activePhraseText = segment.combinedText,
                            activeCharStart = 0,
                            activeCharEnd = initialEnd,
                            hasWordRangeTracking = true
                        )
                    }
                    onLineChangedCallback?.invoke(firstSlice.pageIndex, firstSlice.lineIndex)

                    if (prepared.pcm.isEmpty() || prepared.sampleRate <= 0 || prepared.totalVoiceSamples <= 0) {
                        continue
                    }

                    var initialPrimeOffset = 0
                    if (persistentTrack == null || persistentSampleRate != prepared.sampleRate) {
                        persistentTrack?.let { old -> releaseAudioTrackSafely(old) }
                        persistentTrack = createStreamingAudioTrack(prepared.sampleRate).also { newTrack ->
                            synchronized(neuralTrackLock) {
                                if (neuralTrackSeq.get() != mySeq) {
                                    runCatching { newTrack.release() }
                                    return@launch
                                }
                                activeAudioTrack = newTrack
                            }
                            newTrack.setVolume(1.0f)
                            // Prime first small slice before starting playback so the audio stream opens without underrun
                            val primeSize = minOf(1024, prepared.pcm.size)
                            val primed = newTrack.write(prepared.pcm, 0, primeSize, AudioTrack.WRITE_BLOCKING)
                            if (primed > 0) {
                                initialPrimeOffset = primed
                                cumulativeFramesWritten = primed.toLong()
                            } else {
                                cumulativeFramesWritten = 0L
                            }
                            newTrack.play()
                        }
                        persistentSampleRate = prepared.sampleRate
                    }

                    val track = persistentTrack ?: break
                    val segmentStartFrame = cumulativeFramesWritten - initialPrimeOffset
                    val totalVoiceSamples = prepared.totalVoiceSamples
                    val expectedDurationMs = (totalVoiceSamples * 1000L) / prepared.sampleRate.coerceAtLeast(8000)
                    val segStartMs = SystemClock.elapsedRealtime()

                    val chunkSize = 1024
                    var offset = initialPrimeOffset
                    while (isActive && activeSessionId == newSession && neuralTrackSeq.get() == mySeq && offset < prepared.pcm.size) {
                        val toWrite = minOf(chunkSize, prepared.pcm.size - offset)
                        val written = track.write(prepared.pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) {
                            throw IllegalStateException("AudioTrack write failed (code $written)")
                        }
                        if (written == 0) {
                            delay(8L)
                            continue
                        }
                        offset += written
                        cumulativeFramesWritten += written

                        if (prepared.wordTimeline.isNotEmpty()) {
                            val localHead = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - segmentStartFrame
                            emitWordForHead(
                                playbackHeadSamples = localHead.toInt().coerceAtLeast(0),
                                totalSamples = totalVoiceSamples,
                                timeline = prepared.wordTimeline,
                                segment = segment
                            )
                        }
                    }

                    playedAnyAudio = true

                    // Keep active phrase highlight aligned until voice samples reach playback head
                    while (isActive && activeSessionId == newSession && neuralTrackSeq.get() == mySeq) {
                        val localHead = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - segmentStartFrame
                        val elapsed = SystemClock.elapsedRealtime() - segStartMs
                        if (prepared.wordTimeline.isNotEmpty()) {
                            emitWordForHead(
                                playbackHeadSamples = localHead.toInt().coerceAtLeast(0),
                                totalSamples = totalVoiceSamples,
                                timeline = prepared.wordTimeline,
                                segment = segment
                            )
                        }
                        val finishedByHead = localHead >= totalVoiceSamples
                        val finishedByClock = elapsed >= expectedDurationMs + 140L
                        if (finishedByHead || finishedByClock || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            break
                        }
                        delay(16L)
                    }
                }

                if (isActive && activeSessionId == newSession && neuralTrackSeq.get() == mySeq) {
                    val drainingTrack = persistentTrack
                    if (drainingTrack != null && cumulativeFramesWritten > 0L) {
                        val drainDeadline = SystemClock.elapsedRealtime() + 450L
                        while (isActive && activeSessionId == newSession && neuralTrackSeq.get() == mySeq) {
                            val head = drainingTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                            if (head >= cumulativeFramesWritten ||
                                SystemClock.elapsedRealtime() >= drainDeadline ||
                                drainingTrack.playState != AudioTrack.PLAYSTATE_PLAYING
                            ) {
                                break
                            }
                            delay(20L)
                        }
                    } else if (playedAnyAudio) {
                        delay(120L)
                    }
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.IDLE,
                            activeCharStart = 0,
                            activeCharEnd = 0,
                            hasWordRangeTracking = false
                        )
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        playbackState = TtsPlaybackState.IDLE,
                        hasWordRangeTracking = false,
                        errorMessage = "Neural speech interrupted: ${t.message ?: "synthesis error"}."
                    )
                }
            } finally {
                channel.close()
                producerJob?.cancel()
                abandonSpeechAudioFocus()
                persistentTrack?.let { tr -> releaseAudioTrackSafely(tr) }
            }
        }
    }

    private fun encodeNormalizedPcm(
        samples: FloatArray,
        sampleRate: Int,
        tailSeconds: Float
    ): Pair<ShortArray, Int> {
        if (samples.isEmpty() || sampleRate <= 0) return ShortArray(0) to 0
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        val gain = if (peak in 0.002f..0.68f) {
            (0.86f / peak).coerceIn(1.0f, 3.0f)
        } else {
            1.0f
        }
        val tailSamples = (sampleRate * tailSeconds).toInt().coerceAtLeast(256)
        val totalSamples = samples.size
        val paddedPcm = ShortArray(totalSamples + tailSamples)
        for (idx in 0 until totalSamples) {
            val scaled = (samples[idx] * gain).coerceIn(-0.98f, 0.98f)
            paddedPcm[idx] = (scaled * 32767f).toInt().toShort()
        }
        return paddedPcm to totalSamples
    }

    private fun createStreamingAudioTrack(sampleRate: Int): AudioTrack {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBufBytes * 3, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            throw IllegalStateException("Audio output track failed to initialize (${sampleRate}Hz)")
        }
        return track
    }

    private fun releaseAudioTrackSafely(track: AudioTrack) {
        synchronized(neuralTrackLock) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
            if (activeAudioTrack === track) {
                activeAudioTrack = null
            }
        }
    }

    private fun sanitizeNeuralSpeechText(text: String): String {
        return text
            .replace(Regex("[\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun requestSpeechAudioFocus() {
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .build()
            activeFocusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonSpeechAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { am.abandonAudioFocusRequest(req) }
            }
            activeFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
    }

    private suspend fun playAudioSamples(
        samples: FloatArray,
        sampleRate: Int,
        speechText: String,
        segment: SpeechPhraseSegment?,
        emitWordTiming: Boolean,
        trackSeq: Long
    ) {
        if (samples.isEmpty() || sampleRate <= 0) return

        // Measure peak amplitude so softer VITS models (like VCTK / Piper medium) play at clear, loud volume
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        val gain = if (peak in 0.002f..0.68f) {
            (0.86f / peak).coerceIn(1.0f, 3.0f)
        } else {
            1.0f
        }

        // Pad 75ms of clean silence at the end so HAL audio buffer drains completely without clipping final syllable
        val tailSamples = (sampleRate * 0.075f).toInt().coerceAtLeast(512)
        val totalSamples = samples.size
        val paddedPcm = ShortArray(totalSamples + tailSamples)
        for (idx in 0 until totalSamples) {
            val scaled = (samples[idx] * gain).coerceIn(-0.98f, 0.98f)
            paddedPcm[idx] = (scaled * 32767f).toInt().toShort()
        }

        val track = createStreamingAudioTrack(sampleRate)

        synchronized(neuralTrackLock) {
            if (neuralTrackSeq.get() != trackSeq) {
                runCatching { track.release() }
                return
            }
            activeAudioTrack?.let { old ->
                runCatching {
                    old.pause()
                    old.flush()
                    old.stop()
                    old.release()
                }
            }
            activeAudioTrack = track
        }

        val wordTimeline = if (emitWordTiming) buildWeightedWordTimeline(speechText) else emptyList()
        requestSpeechAudioFocus()

        val expectedDurationMs = (totalSamples * 1000L) / sampleRate.coerceAtLeast(8000)
        val startMs = SystemClock.elapsedRealtime()

        try {
            track.setVolume(1.0f)
            val primeSize = minOf(1024, paddedPcm.size)
            val primed = track.write(paddedPcm, 0, primeSize, AudioTrack.WRITE_BLOCKING)
            var offset = if (primed > 0) primed else 0
            track.play()
            val chunkSize = 1024
            while (coroutineContext.isActive && neuralTrackSeq.get() == trackSeq && offset < paddedPcm.size) {
                val toWrite = minOf(chunkSize, paddedPcm.size - offset)
                val written = track.write(paddedPcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                if (written < 0) break
                if (written == 0) {
                    delay(8L)
                    continue
                }
                offset += written
                if (emitWordTiming && wordTimeline.isNotEmpty()) {
                    emitWordForHead(track.playbackHeadPosition, totalSamples, wordTimeline, segment)
                }
            }

            while (coroutineContext.isActive && neuralTrackSeq.get() == trackSeq) {
                val head = track.playbackHeadPosition
                val elapsed = SystemClock.elapsedRealtime() - startMs
                if (emitWordTiming && wordTimeline.isNotEmpty()) {
                    emitWordForHead(head, totalSamples, wordTimeline, segment)
                }
                val finishedByHead = head >= totalSamples + (tailSamples / 3)
                val finishedByClock = elapsed >= expectedDurationMs + 140L
                if (finishedByHead || finishedByClock || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    break
                }
                delay(20L)
            }
        } finally {
            abandonSpeechAudioFocus()
            synchronized(neuralTrackLock) {
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                }
                if (activeAudioTrack === track) {
                    activeAudioTrack = null
                }
            }
        }
    }

    private fun emitWordForHead(
        playbackHeadSamples: Int,
        totalSamples: Int,
        timeline: List<WeightedWord>,
        segment: SpeechPhraseSegment?
    ) {
        if (totalSamples <= 0 || timeline.isEmpty()) return
        val progress = (playbackHeadSamples.toFloat() / totalSamples.toFloat()).coerceIn(0f, 0.9999f)
        val matched = timeline.firstOrNull { progress < it.endFraction } ?: timeline.last()
        val current = _state.value

        if (segment != null) {
            val matchedSlice = segment.slices.firstOrNull { slice ->
                matched.startChar < slice.phraseEndChar && matched.endChar > slice.phraseStartChar
            } ?: segment.slices.lastOrNull { matched.startChar >= it.phraseStartChar }
                ?: segment.slices.first()

            val lineText = matchedSlice.line.speechText
            val localStart = (matched.startChar - matchedSlice.phraseStartChar).coerceIn(0, lineText.length)
            val localEnd = (matched.endChar - matchedSlice.phraseStartChar).coerceIn(localStart, lineText.length)

            val lineChanged = current.activePageIndex != matchedSlice.pageIndex ||
                current.activeLineIndex != matchedSlice.lineIndex

            if (lineChanged && matchedSlice.pageIndex > current.activePageIndex) {
                onPageCompletedCallback?.invoke(matchedSlice.pageIndex)
            }

            if (lineChanged ||
                current.activeCharStart != localStart ||
                current.activeCharEnd != localEnd ||
                !current.hasWordRangeTracking
            ) {
                _state.update {
                    it.copy(
                        activePageIndex = matchedSlice.pageIndex,
                        activeLineIndex = matchedSlice.lineIndex,
                        activeLineText = lineText,
                        activePhraseText = segment.combinedText,
                        activeCharStart = localStart,
                        activeCharEnd = localEnd,
                        hasWordRangeTracking = true
                    )
                }
            }
            if (lineChanged) {
                onLineChangedCallback?.invoke(matchedSlice.pageIndex, matchedSlice.lineIndex)
            }
        } else if (current.activeCharStart != matched.startChar ||
            current.activeCharEnd != matched.endChar ||
            !current.hasWordRangeTracking
        ) {
            _state.update {
                it.copy(
                    activeCharStart = matched.startChar,
                    activeCharEnd = matched.endChar,
                    hasWordRangeTracking = true
                )
            }
        }
    }

    private data class WeightedWord(
        val startChar: Int,
        val endChar: Int,
        val endFraction: Float
    )

    private fun buildWeightedWordTimeline(speechText: String): List<WeightedWord> {
        val bounds = findWordBounds(speechText)
        if (bounds.isEmpty()) return emptyList()

        val weights = bounds.map { (start, end) ->
            val word = speechText.substring(start, end)
            val baseWeight = word.length.coerceAtLeast(2).toFloat()
            val punctPause = when (word.lastOrNull()) {
                '.', '!', '?' -> 3.5f
                ',', ';', ':' -> 2.0f
                else -> 0.8f
            }
            baseWeight + punctPause
        }
        val totalWeight = weights.sum().coerceAtLeast(1f)
        var cumulative = 0f
        return bounds.mapIndexed { idx, (start, end) ->
            cumulative += weights[idx]
            WeightedWord(
                startChar = start,
                endChar = end,
                endFraction = (cumulative / totalWeight).coerceIn(0f, 1f)
            )
        }
    }

    private fun findWordBounds(text: String): List<Pair<Int, Int>> {
        val result = mutableListOf<Pair<Int, Int>>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val start = i
            while (i < text.length && !text[i].isWhitespace()) i++
            result.add(start to i)
        }
        return result
    }

    fun pause() {
        activeSessionId = sessionCounter.incrementAndGet()
        pendingDeviceStart = null
        lineAdvanceWatchdogJob?.cancel()
        phraseSyncFallbackJob?.cancel()
        activeSegments.clear()
        tts?.stop()
        stopNeuralOnly()
        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.PAUSED,
                activeCharStart = 0,
                activeCharEnd = 0,
                hasWordRangeTracking = false
            )
        }
    }

    fun resume(): Boolean {
        val provider = currentPagesProvider ?: return false
        if (totalPagesCount <= 0) return false
        val st = _state.value
        startReading(
            pageIndex = st.activePageIndex,
            lineIndex = st.activeLineIndex,
            totalPages = totalPagesCount,
            pagesProvider = provider,
            onPageCompleted = onPageCompletedCallback,
            onLineChanged = onLineChangedCallback
        )
        return true
    }

    fun stop() {
        activeSessionId = sessionCounter.incrementAndGet()
        pendingDeviceStart = null
        lineAdvanceWatchdogJob?.cancel()
        phraseSyncFallbackJob?.cancel()
        activeSegments.clear()
        tts?.stop()
        stopNeuralOnly()
        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.IDLE,
                activeCharStart = 0,
                activeCharEnd = 0,
                hasWordRangeTracking = false
            )
        }
    }

    private fun stopNeuralOnly() {
        neuralTrackSeq.incrementAndGet()
        neuralPreviewJob?.cancel()
        neuralPreviewJob = null
        neuralPlaybackJob?.cancel()
        neuralPlaybackJob = null
        abandonSpeechAudioFocus()
        synchronized(neuralTrackLock) {
            activeAudioTrack?.let { tr ->
                runCatching {
                    tr.pause()
                    tr.flush()
                    tr.stop()
                    tr.release()
                }
            }
            activeAudioTrack = null
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun buildSystemTtsSettingsIntent(): Intent {
        return Intent("com.android.settings.TTS_SETTINGS")
    }

    fun buildInstallOfflineVoicesIntent(): Intent {
        return Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        scope.launch {
            neuralVoiceManager.releaseEngine()
        }
    }

    private fun topUpLookaheadQueue() {
        queueNextPhrases(flushFirst = false, maxToQueue = 2)
    }

    private fun queueNextPhrases(flushFirst: Boolean, maxToQueue: Int): Boolean {
        val engine = tts ?: return false
        var queued = 0
        var searchPage = lastQueuedPageIndex
        var searchLine = lastQueuedLineIndex + 1

        while (queued < maxToQueue && searchPage < totalPagesCount) {
            val nextStart = findNextSpeakablePosition(searchPage, searchLine) ?: break
            val segment = buildPhraseSegment(nextStart.first, nextStart.second) ?: break

            val queueMode = if (flushFirst && queued == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = "${activeSessionId}:${segment.segmentId}"
            activeSegments[segment.segmentId] = segment

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, uttId)
            }
            val status = engine.speak(segment.combinedText, queueMode, params, uttId)
            if (status != TextToSpeech.SUCCESS) {
                activeSegments.remove(segment.segmentId)
                if (queued == 0 && flushFirst) {
                    return false
                }
                break
            }

            lastQueuedPageIndex = segment.lastPageIndex
            lastQueuedLineIndex = segment.lastLineIndex
            searchPage = segment.lastPageIndex
            searchLine = segment.lastLineIndex + 1
            queued++
        }
        return true
    }

    /**
     * Groups wrapped PDF lines into natural, complete phrases so TTS voices only pause at
     * genuine sentence or paragraph ends rather than taking awkward breaths after every line wrap.
     */
    private fun buildPhraseSegment(
        startPage: Int,
        startLine: Int,
        maxCharsLimit: Int = 320,
        maxLinesLimit: Int = 6
    ): SpeechPhraseSegment? {
        val provider = currentPagesProvider ?: return null
        val firstPos = findNextSpeakablePosition(startPage, startLine) ?: return null

        val slices = mutableListOf<PhraseSlice>()
        val combinedSb = StringBuilder()

        var curPage = firstPos.first
        var curLineIdx = firstPos.second

        while (curPage < totalPagesCount) {
            val pageLines = provider(curPage)
            if (curLineIdx >= pageLines.size) {
                curPage++
                curLineIdx = 0
                continue
            }
            val item = pageLines[curLineIdx]
            if (!isSpeakableLine(item)) {
                curLineIdx++
                continue
            }

            var lineSpeech = item.speechText.trim()
            if (lineSpeech.isEmpty()) {
                curLineIdx++
                continue
            }

            // Single-line mode if user toggled phrase combining off
            if (!currentPhraseMode) {
                val slice = PhraseSlice(
                    pageIndex = item.pageIndex,
                    lineIndex = item.lineIndex,
                    line = item,
                    phraseStartChar = 0,
                    phraseEndChar = lineSpeech.length,
                    strippedHyphen = false
                )
                return SpeechPhraseSegment(
                    segmentId = segmentCounter.incrementAndGet(),
                    firstPageIndex = item.pageIndex,
                    firstLineIndex = item.lineIndex,
                    lastPageIndex = item.pageIndex,
                    lastLineIndex = item.lineIndex,
                    combinedText = lineSpeech,
                    slices = listOf(slice)
                )
            }

            // Look ahead to decide how to join this line & whether phrase ends here
            val nextPos = findNextSpeakablePosition(item.pageIndex, item.lineIndex + 1)
            val nextLine = nextPos?.let { provider(it.first).getOrNull(it.second) }

            val joinsHyphen = nextLine != null && shouldJoinHyphenatedWrap(lineSpeech, nextLine.speechText)
            val spokenPortion = if (joinsHyphen) {
                lineSpeech.dropLast(1)
            } else {
                lineSpeech
            }

            val startChar = combinedSb.length
            combinedSb.append(spokenPortion)
            val endChar = combinedSb.length

            slices.add(
                PhraseSlice(
                    pageIndex = item.pageIndex,
                    lineIndex = item.lineIndex,
                    line = item,
                    phraseStartChar = startChar,
                    phraseEndChar = endChar,
                    strippedHyphen = joinsHyphen
                )
            )

            // Stop accumulating if phrase naturally ends on this line
            if (nextPos == null || nextLine == null) break
            if (!joinsHyphen && isPhraseBoundaryAfter(item, nextLine, combinedSb.length, slices.size, maxCharsLimit, maxLinesLimit)) {
                break
            }

            if (!joinsHyphen) {
                combinedSb.append(' ')
            }

            curPage = nextPos.first
            curLineIdx = nextPos.second
        }

        if (slices.isEmpty()) return null
        val first = slices.first()
        val last = slices.last()
        return SpeechPhraseSegment(
            segmentId = segmentCounter.incrementAndGet(),
            firstPageIndex = first.pageIndex,
            firstLineIndex = first.lineIndex,
            lastPageIndex = last.pageIndex,
            lastLineIndex = last.lineIndex,
            combinedText = combinedSb.toString(),
            slices = slices
        )
    }

    private fun shouldJoinHyphenatedWrap(currentText: String, nextText: String): Boolean {
        if (currentText.length < 2) return false
        if (!currentText.endsWith("-")) return false
        val beforeHyphen = currentText[currentText.length - 2]
        val nextFirst = nextText.trimStart().firstOrNull() ?: return false
        return beforeHyphen.isLetter() && nextFirst.isLowerCase()
    }

    private fun isPhraseBoundaryAfter(
        currentLine: PdfLine,
        nextLine: PdfLine,
        accumulatedChars: Int,
        lineCount: Int,
        maxCharsLimit: Int = 320,
        maxLinesLimit: Int = 6
    ): Boolean {
        val trimmed = currentLine.speechText.trim()
        if (endsWithSentenceTerminator(trimmed)) return true

        // Hard safety limits so buffering stays fast and responsive
        if (accumulatedChars >= maxCharsLimit || lineCount >= maxLinesLimit) return true

        // Break at strong clause punctuation once phrase is reasonably full
        val lastVisible = trimmed.trimEnd('”', '"', '’', '\'', ')', ']').lastOrNull()
        if (accumulatedChars >= (maxCharsLimit * 0.45f).toInt() && (lastVisible == ';' || lastVisible == ':' || lastVisible == ',')) {
            return true
        }

        // Cross-page layout check: if page changed, keep flowing only if sentence clearly continues
        if (nextLine.pageIndex > currentLine.pageIndex) {
            val nextTrimmed = nextLine.speechText.trimStart()
            val nextStartsLower = nextTrimmed.firstOrNull()?.isLowerCase() == true
            val endsWithCommaOrConjunction = lastVisible == ',' || lastVisible == '-'
            if (!nextStartsLower && !endsWithCommaOrConjunction) {
                return true
            }
            return false
        }

        // Paragraph / heading / column jump detection via PDF bounding box geometry
        val lineHeight = (currentLine.bottomFraction - currentLine.topFraction).coerceAtLeast(0.012f)
        val verticalGap = nextLine.topFraction - currentLine.bottomFraction

        // Column jump (next line is far higher up on the same page)
        if (verticalGap < -lineHeight * 1.4f) {
            val nextTrimmed = nextLine.speechText.trimStart()
            val nextStartsLower = nextTrimmed.firstOrNull()?.isLowerCase() == true
            val endsWithContinue = lastVisible == ',' || lastVisible == '-'
            if (!nextStartsLower && !endsWithContinue) return true
            return false
        }

        // Clear paragraph spacing gap
        if (verticalGap > lineHeight * 1.15f) return true

        // Standalone short heading or section title followed by vertical space
        if (trimmed.length <= 48 && verticalGap > lineHeight * 0.55f) {
            val nextStartsLower = nextLine.speechText.trimStart().firstOrNull()?.isLowerCase() == true
            if (!nextStartsLower) return true
        }

        return false
    }

    private fun endsWithSentenceTerminator(text: String): Boolean {
        val stripped = text.trimEnd('”', '"', '’', '\'', ')', ']', ' ')
        if (stripped.isEmpty()) return false
        val lastChar = stripped.last()
        if (lastChar == '!' || lastChar == '?' || lastChar == '…') return true
        if (lastChar != '.') return false

        // Guard against decimals (e.g., "3."), ellipses ("..."), and abbreviations ("Dr.", "U.S.")
        if (stripped.endsWith("..")) return true
        val lastToken = stripped.substringAfterLast(' ').lowercase(Locale.US)
        if (COMMON_ABBREVIATIONS.contains(lastToken)) return false
        // Single-letter initials like "J." or multi-dot initials like "U.S."
        if (lastToken.length == 2 && lastToken[0].isLetter() && lastToken[1] == '.') return false
        val beforeDot = stripped.getOrNull(stripped.length - 2)
        if (beforeDot != null && beforeDot.isDigit() && lastToken.length <= 3) return false
        return true
    }

    private fun isSpeakableLine(line: PdfLine): Boolean {
        return line.speechText.any { it.isLetterOrDigit() }
    }

    private fun findNextSpeakablePosition(startPage: Int, startLine: Int): Pair<Int, Int>? {
        val provider = currentPagesProvider ?: return null
        var p = startPage.coerceAtLeast(0)
        var l = startLine.coerceAtLeast(0)
        while (p < totalPagesCount) {
            val lines = provider(p)
            while (l < lines.size) {
                if (isSpeakableLine(lines[l])) {
                    return p to l
                }
                l++
            }
            p++
            l = 0
        }
        return null
    }

    private fun accentPriority(locale: Locale): Int {
        return when {
            locale.country.equals("US", ignoreCase = true) -> 3
            locale.country.equals("GB", ignoreCase = true) -> 3
            else -> 1
        }
    }

    private fun resolveEngineLabel(packageName: String, engineLabel: String?): String {
        if (!engineLabel.isNullOrBlank()) return engineLabel
        val pm = appContext.packageManager
        val appLabel = runCatching {
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrNull()
        if (!appLabel.isNullOrBlank()) return appLabel
        return when {
            packageName.contains("google", ignoreCase = true) -> "Google Speech Services"
            packageName.contains("samsung", ignoreCase = true) -> "Samsung Text-to-Speech"
            else -> packageName.substringAfterLast('.')
        }
    }

    private fun formatDeviceVoiceLabel(voice: Voice, index: Int, accent: String): String {
        val cleanCode = voice.name
            .removePrefix("en-gb-x-")
            .removePrefix("en-us-x-")
            .removePrefix("en-US-language")
            .removePrefix("en-GB-language")
            .removeSuffix("-local")
            .removeSuffix("-network")
            .replace('_', ' ')
            .trim()
            .uppercase(Locale.US)
            .take(22)
            .ifBlank { "VOICE $index" }
        return "$accent • $cleanCode"
    }

    private data class ParsedUtterance(
        val sessionId: Long,
        val segmentId: Long
    )

    private fun parseUtteranceId(id: String?): ParsedUtterance? {
        if (id.isNullOrBlank()) return null
        val parts = id.split(':')
        if (parts.size != 2) return null
        val s = parts[0].toLongOrNull() ?: return null
        val seg = parts[1].toLongOrNull() ?: return null
        return ParsedUtterance(s, seg)
    }

    private companion object {
        val COMMON_ABBREVIATIONS = setOf(
            "mr.", "mrs.", "ms.", "dr.", "prof.", "sr.", "jr.", "vs.", "etc.",
            "e.g.", "i.e.", "fig.", "eq.", "no.", "vol.", "ch.", "sec.", "p.", "pp.",
            "st.", "rev.", "gen.", "col.", "lt.", "sgt.", "capt.", "u.s.", "u.k."
        )
    }
}
