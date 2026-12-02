package com.example.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.model.DeviceOfflineVoice
import com.example.data.model.DeviceTtsEngineInfo
import com.example.data.model.NeuralDownloadState
import com.example.data.model.PdfLine
import com.example.data.model.TtsBackendMode
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private var currentRate: Float = 1.0f
    private var currentPitch: Float = 1.0f
    private var currentPhraseMode: Boolean = true
    private var currentTimingSyncMultiplier: Float = 1.0f

    private var neuralPlaybackJob: Job? = null
    private var neuralPreviewJob: Job? = null
    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    init {
        initDeviceTts(enginePackage = "")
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

    private fun refreshEngineReadiness() {
        val label = when (currentBackendMode) {
            TtsBackendMode.NEURAL_MODEL -> {
                val spec = NeuralVoiceCatalog.findById(currentNeuralVoiceId)
                if (spec != null) "Neural Offline • ${spec.displayName}" else "Neural Offline Voice"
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
            TtsBackendMode.NEURAL_MODEL -> neuralVoiceManager.isDownloaded(currentNeuralVoiceId) || tts != null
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
        rate: Float,
        pitch: Float,
        phraseModeEnabled: Boolean = true,
        timingSyncMultiplier: Float = 1.0f
    ) {
        val engineChanged = preferredEnginePackage != (initializedEnginePackage ?: "")
        val modeChanged = backendMode != currentBackendMode
        val neuralChanged = neuralVoiceId != currentNeuralVoiceId
        val voiceChanged = rawVoiceName != currentRawVoiceName
        val phraseChanged = phraseModeEnabled != currentPhraseMode
        val clampedRate = rate.coerceIn(0.50f, 2.00f)
        val clampedPitch = pitch.coerceIn(0.85f, 1.15f)
        val rateOrPitchChanged = clampedRate != currentRate || clampedPitch != currentPitch

        currentBackendMode = backendMode
        currentPreferredEnginePkg = preferredEnginePackage
        currentRawVoiceName = rawVoiceName
        currentNeuralVoiceId = neuralVoiceId
        currentRate = clampedRate
        currentPitch = clampedPitch
        currentPhraseMode = phraseModeEnabled
        currentTimingSyncMultiplier = timingSyncMultiplier.coerceIn(0.70f, 1.40f)

        if (engineChanged) {
            initDeviceTts(preferredEnginePackage)
        } else if (voiceChanged || rateOrPitchChanged) {
            applyDeviceVoiceConfiguration()
        }
        refreshEngineReadiness()

        if ((modeChanged || neuralChanged || voiceChanged || engineChanged || phraseChanged) &&
            _state.value.playbackState == TtsPlaybackState.PLAYING
        ) {
            val page = _state.value.activePageIndex
            val line = _state.value.activeLineIndex
            val provider = currentPagesProvider
            if (provider != null) {
                startReading(page, line, totalPagesCount, provider, onPageCompletedCallback, onLineChangedCallback)
            }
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

    fun previewNeuralVoice(modelId: String, rate: Float) {
        stop()
        _state.update { it.copy(errorMessage = null) }
        val spec = NeuralVoiceCatalog.findById(modelId) ?: return
        if (!neuralVoiceManager.isDownloaded(modelId)) {
            _state.update { it.copy(errorMessage = "Download ${spec.displayName} first to preview it.") }
            return
        }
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
                val audio = offlineTts.generate(
                    text = spec.samplePhrase,
                    sid = 0,
                    speed = rate.coerceIn(0.50f, 2.00f)
                )
                if (audio.samples.isEmpty()) {
                    _state.update {
                        it.copy(errorMessage = "${spec.displayName} returned empty audio during preview.")
                    }
                    return@launch
                }
                playAudioSamples(
                    samples = audio.samples,
                    sampleRate = audio.sampleRate,
                    speechText = spec.samplePhrase,
                    segment = null,
                    emitWordTiming = false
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
            if (neuralVoiceManager.isDownloaded(currentNeuralVoiceId)) {
                startNeuralReading(startPos.first, startPos.second)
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

    private fun startNeuralReading(startPage: Int, startLine: Int) {
        tts?.stop()
        stopNeuralOnly()
        phraseSyncFallbackJob?.cancel()
        activeSegments.clear()

        val modelId = currentNeuralVoiceId
        val newSession = sessionCounter.incrementAndGet()
        activeSessionId = newSession

        val firstLine = currentPagesProvider?.invoke(startPage)?.getOrNull(startLine) ?: return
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
            var lookaheadJob: Deferred<Pair<FloatArray, Int>>? = null
            try {
                val offlineTts = neuralVoiceManager.getOrLoadTtsResult(modelId).getOrElse { err ->
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.IDLE,
                            hasWordRangeTracking = false,
                            errorMessage = err.message ?: "Unable to load neural voice model."
                        )
                    }
                    return@launch
                }

                var cursorPage = startPage
                var cursorLine = startLine
                var lookaheadKey: Pair<Int, Int>? = null

                while (isActive && activeSessionId == newSession) {
                    val segment = buildPhraseSegment(cursorPage, cursorLine)
                    if (segment == null) {
                        _state.update {
                            it.copy(
                                playbackState = TtsPlaybackState.IDLE,
                                activeCharStart = 0,
                                activeCharEnd = 0,
                                hasWordRangeTracking = false
                            )
                        }
                        break
                    }

                    val firstSlice = segment.slices.first()
                    if (firstSlice.pageIndex != cursorPage && cursorPage < firstSlice.pageIndex) {
                        onPageCompletedCallback?.invoke(firstSlice.pageIndex)
                    }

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
                            activeCharEnd = initialEnd
                        )
                    }
                    onLineChangedCallback?.invoke(firstSlice.pageIndex, firstSlice.lineIndex)

                    val cleanSpeechText = sanitizeNeuralSpeechText(segment.combinedText)
                    val currentKey = segment.firstPageIndex to segment.firstLineIndex
                    val (samples, sampleRate) = if (lookaheadKey == currentKey && lookaheadJob != null) {
                        lookaheadJob.await()
                    } else {
                        lookaheadJob?.cancel()
                        if (cleanSpeechText.isBlank()) {
                            FloatArray(0) to 22050
                        } else {
                            val generated = offlineTts.generate(
                                text = cleanSpeechText,
                                sid = 0,
                                speed = currentRate.coerceIn(0.50f, 2.00f)
                            )
                            generated.samples to generated.sampleRate
                        }
                    }

                    // Pre-synthesize the next complete phrase while current phrase plays
                    val nextPos = findNextSpeakablePosition(segment.lastPageIndex, segment.lastLineIndex + 1)
                    val nextSegment = nextPos?.let { buildPhraseSegment(it.first, it.second) }
                    val nextSpeechText = nextSegment?.let { sanitizeNeuralSpeechText(it.combinedText) }.orEmpty()
                    if (nextSegment != null && nextSpeechText.isNotBlank()) {
                        lookaheadKey = nextSegment.firstPageIndex to nextSegment.firstLineIndex
                        lookaheadJob = async {
                            val gen = offlineTts.generate(
                                text = nextSpeechText,
                                sid = 0,
                                speed = currentRate.coerceIn(0.50f, 2.00f)
                            )
                            gen.samples to gen.sampleRate
                        }
                    } else {
                        lookaheadKey = null
                        lookaheadJob = null
                    }

                    if (!isActive || activeSessionId != newSession) break

                    playAudioSamples(
                        samples = samples,
                        sampleRate = sampleRate,
                        speechText = segment.combinedText,
                        segment = segment,
                        emitWordTiming = true
                    )

                    val afterPos = findNextSpeakablePosition(segment.lastPageIndex, segment.lastLineIndex + 1)
                    if (afterPos == null) {
                        _state.update {
                            it.copy(
                                playbackState = TtsPlaybackState.IDLE,
                                activeCharStart = 0,
                                activeCharEnd = 0,
                                hasWordRangeTracking = false
                            )
                        }
                        break
                    } else {
                        if (afterPos.first > segment.lastPageIndex) {
                            onPageCompletedCallback?.invoke(afterPos.first)
                        }
                        cursorPage = afterPos.first
                        cursorLine = afterPos.second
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
                lookaheadJob?.cancel()
            }
        }
    }

    private fun sanitizeNeuralSpeechText(text: String): String {
        return text
            .replace(Regex("[\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private suspend fun playAudioSamples(
        samples: FloatArray,
        sampleRate: Int,
        speechText: String,
        segment: SpeechPhraseSegment?,
        emitWordTiming: Boolean
    ) {
        if (samples.isEmpty() || sampleRate <= 0) return

        val pcm = ShortArray(samples.size) { idx ->
            (samples[idx].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        val totalSamples = pcm.size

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
            .setBufferSizeInBytes(minBufBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeAudioTrack = track

        val wordTimeline = if (emitWordTiming) buildWeightedWordTimeline(speechText) else emptyList()

        try {
            track.play()
            val chunkSize = 1024
            var offset = 0
            while (coroutineContext.isActive && offset < totalSamples) {
                val toWrite = minOf(chunkSize, totalSamples - offset)
                val written = track.write(pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
                if (emitWordTiming && wordTimeline.isNotEmpty()) {
                    emitWordForHead(track.playbackHeadPosition, totalSamples, wordTimeline, segment)
                }
            }

            while (coroutineContext.isActive) {
                val head = track.playbackHeadPosition
                if (emitWordTiming && wordTimeline.isNotEmpty()) {
                    emitWordForHead(head, totalSamples, wordTimeline, segment)
                }
                if (head >= totalSamples - 128 || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    break
                }
                delay(22L)
            }
        } finally {
            runCatching {
                track.pause()
                track.flush()
                track.release()
            }
            if (activeAudioTrack === track) {
                activeAudioTrack = null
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
        neuralPreviewJob?.cancel()
        neuralPreviewJob = null
        neuralPlaybackJob?.cancel()
        neuralPlaybackJob = null
        runCatching {
            activeAudioTrack?.pause()
            activeAudioTrack?.flush()
            activeAudioTrack?.stop()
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
    private fun buildPhraseSegment(startPage: Int, startLine: Int): SpeechPhraseSegment? {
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
            if (!joinsHyphen && isPhraseBoundaryAfter(item, nextLine, combinedSb.length, slices.size)) {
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
        lineCount: Int
    ): Boolean {
        val trimmed = currentLine.speechText.trim()
        if (endsWithSentenceTerminator(trimmed)) return true

        // Hard safety limits so buffering stays fast and responsive
        if (accumulatedChars >= 320 || lineCount >= 6) return true

        // Break at strong clause punctuation once phrase is reasonably full
        val lastVisible = trimmed.trimEnd('”', '"', '’', '\'', ')', ']').lastOrNull()
        if (accumulatedChars >= 135 && (lastVisible == ';' || lastVisible == ':' || lastVisible == ',')) {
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
        if (verticalGap < -lineHeight * 1.4f) return true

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
