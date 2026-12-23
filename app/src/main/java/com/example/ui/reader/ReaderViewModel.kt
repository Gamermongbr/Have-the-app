package com.example.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.PdfRepository
import com.example.data.dictionary.DictionaryLookupResult
import com.example.data.dictionary.EnglishLemmatizer
import com.example.data.dictionary.PdfSentenceExtractor
import com.example.data.model.AmbientSoundSpec
import com.example.data.model.AmbientUiState
import com.example.data.model.DeviceOfflineVoice
import com.example.data.model.LinerTone
import com.example.data.model.LinerVisualStyle
import com.example.data.model.NeuralAccelProvider
import com.example.data.model.NeuralComputeMode
import com.example.data.model.NeuralDownloadState
import com.example.data.model.NeuralVoiceModelSpec
import com.example.data.model.PdfColorMode
import com.example.data.model.PdfDocumentEntity
import com.example.data.model.PdfLayoutMode
import com.example.data.model.PdfLine
import com.example.data.model.PdfPageTextData
import com.example.data.model.ReaderPreferences
import com.example.data.model.TtsBackendMode
import com.example.tts.NeuralVoiceCatalog
import com.example.tts.TtsPlaybackState
import com.example.tts.TtsUiState
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DictionaryWordHighlight(
    val pageIndex: Int,
    val topFraction: Float,
    val bottomFraction: Float,
    val leftFraction: Float,
    val rightFraction: Float
)

data class ReaderUiState(
    val document: PdfDocumentEntity? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val currentPageIndex: Int = 0,
    val selectedLinePageIndex: Int = 0,
    val selectedLineIndex: Int = 0,
    val pageAspectRatios: Map<Int, Float> = emptyMap(),
    val pageTextMap: Map<Int, PdfPageTextData> = emptyMap(),
    val pageBitmaps: Map<Int, Bitmap> = emptyMap(),
    val preferences: ReaderPreferences = ReaderPreferences(),
    val ttsState: TtsUiState = TtsUiState(),
    val ambientState: AmbientUiState = AmbientUiState(),
    val neuralDownloadStates: Map<String, NeuralDownloadState> = emptyMap(),
    val showChrome: Boolean = true,
    val isVoiceSheetOpen: Boolean = false,
    val isAmbientSheetOpen: Boolean = false,
    val isPageScrubberOpen: Boolean = false,
    val dictionaryState: DictionaryUiState = DictionaryUiState(),
    val highlightedDictWord: DictionaryWordHighlight? = null
)

class ReaderViewModel(
    private val documentId: String,
    private val repository: PdfRepository
) : ViewModel() {

    private data class InternalState(
        val document: PdfDocumentEntity? = null,
        val isLoading: Boolean = true,
        val errorMessage: String? = null,
        val currentPageIndex: Int = 0,
        val selectedLinePageIndex: Int = 0,
        val selectedLineIndex: Int = 0,
        val pageAspectRatios: Map<Int, Float> = emptyMap(),
        val pageTextMap: Map<Int, PdfPageTextData> = emptyMap(),
        val pageBitmaps: Map<Int, Bitmap> = emptyMap(),
        val showChrome: Boolean = true,
        val isVoiceSheetOpen: Boolean = false,
        val isAmbientSheetOpen: Boolean = false,
        val isPageScrubberOpen: Boolean = false,
        val highlightedDictWord: DictionaryWordHighlight? = null
    )

    private val _internal = MutableStateFlow(InternalState())
    private val _dictionaryState = MutableStateFlow(DictionaryUiState())
    private var activeDictSourceLine: PdfLine? = null
    private var activeDictSentenceText: String? = null
    private var dictLookupJob: Job? = null
    private var dictSuggestJob: Job? = null
    private val inFlightRenderPages = mutableSetOf<Int>()
    private val inFlightTextPages = mutableSetOf<Int>()

    companion object {
        private const val DEFAULT_RENDER_WIDTH_PX = 1120
        private const val BITMAP_WINDOW_RADIUS = 7
    }

    val neuralCatalog: List<NeuralVoiceModelSpec> = NeuralVoiceCatalog.models

    val uiState: StateFlow<ReaderUiState> = combine(
        _internal,
        repository.preferencesRepository.preferencesFlow,
        repository.ttsEngine.state,
        repository.ambientEngine.state,
        repository.ttsEngine.neuralDownloadStates
    ) { internal, prefs, tts, ambient, neuralStates ->
        ReaderUiState(
            document = internal.document,
            isLoading = internal.isLoading,
            errorMessage = internal.errorMessage,
            currentPageIndex = internal.currentPageIndex,
            selectedLinePageIndex = internal.selectedLinePageIndex,
            selectedLineIndex = internal.selectedLineIndex,
            pageAspectRatios = internal.pageAspectRatios,
            pageTextMap = internal.pageTextMap,
            pageBitmaps = internal.pageBitmaps,
            preferences = prefs,
            ttsState = tts,
            ambientState = ambient,
            neuralDownloadStates = neuralStates,
            showChrome = internal.showChrome,
            isVoiceSheetOpen = internal.isVoiceSheetOpen,
            isAmbientSheetOpen = internal.isAmbientSheetOpen,
            isPageScrubberOpen = internal.isPageScrubberOpen,
            highlightedDictWord = internal.highlightedDictWord
        )
    }.combine(_dictionaryState) { state, dict ->
        state.copy(dictionaryState = dict)
    }.combine(repository.dictionaryRepository.recentWords) { state, recent ->
        state.copy(dictionaryState = state.dictionaryState.copy(recentWords = recent))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ReaderUiState()
    )

    init {
        loadDocument()
        observePreferencesForTts()
    }

    private fun observePreferencesForTts() {
        viewModelScope.launch {
            repository.preferencesRepository.preferencesFlow.collect { prefs ->
                repository.ttsEngine.updateVoiceSettings(
                    backendMode = prefs.ttsBackendMode,
                    preferredEnginePackage = prefs.preferredDeviceEnginePackage,
                    rawVoiceName = prefs.selectedRawVoiceName,
                    neuralVoiceId = prefs.selectedNeuralVoiceId,
                    neuralSpeakerId = prefs.selectedNeuralSpeakerId,
                    rate = prefs.speechRate,
                    pitch = prefs.speechPitch,
                    phraseModeEnabled = prefs.phraseModeEnabled,
                    timingSyncMultiplier = prefs.timingSyncMultiplier,
                    computeMode = prefs.neuralComputeMode,
                    accelProvider = prefs.neuralAccelProvider
                )
            }
        }
    }

    private fun loadDocument() {
        viewModelScope.launch {
            _internal.update { it.copy(isLoading = true, errorMessage = null) }
            val doc = repository.getDocumentById(documentId)
            if (doc == null) {
                _internal.update {
                    it.copy(isLoading = false, errorMessage = "Document could not be found.")
                }
                return@launch
            }

            val startPage = doc.lastPageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
            repository.audioCoordinator.setActiveDocument(doc.id, doc.title)
            _internal.update {
                it.copy(
                    document = doc,
                    isLoading = false,
                    currentPageIndex = startPage,
                    selectedLinePageIndex = startPage,
                    selectedLineIndex = doc.lastLineIndex.coerceAtLeast(0)
                )
            }

            preloadPagesWindow(doc, startPage)
            preloadAllTextInBackground(doc, startPage)
        }
    }

    private fun preloadAllTextInBackground(doc: PdfDocumentEntity, priorityPage: Int) {
        viewModelScope.launch {
            val pendingBatch = mutableMapOf<Int, PdfPageTextData>()
            val pendingAspects = mutableMapOf<Int, Float>()
            repository.pdfEngine.extractDocumentPages(
                documentId = doc.id,
                uriString = doc.uriString,
                totalPages = doc.pageCount,
                priorityPage = priorityPage
            ) { pageData ->
                pendingBatch[pageData.pageIndex] = pageData
                pendingAspects[pageData.pageIndex] = pageData.aspectRatio
                // Batch UI state updates to avoid flooding main thread with 100+ state emissions
                if (pendingBatch.size >= 4 || pageData.pageIndex == priorityPage) {
                    val flushText = pendingBatch.toMap()
                    val flushAspects = pendingAspects.toMap()
                    pendingBatch.clear()
                    pendingAspects.clear()
                    _internal.update { state ->
                        state.copy(
                            pageTextMap = state.pageTextMap + flushText,
                            pageAspectRatios = state.pageAspectRatios + flushAspects
                        )
                    }
                }
            }
            if (pendingBatch.isNotEmpty()) {
                val flushText = pendingBatch.toMap()
                val flushAspects = pendingAspects.toMap()
                _internal.update { state ->
                    state.copy(
                        pageTextMap = state.pageTextMap + flushText,
                        pageAspectRatios = state.pageAspectRatios + flushAspects
                    )
                }
            }
        }
    }

    private fun preloadPagesWindow(doc: PdfDocumentEntity, centerPage: Int) {
        viewModelScope.launch {
            val start = (centerPage - 2).coerceAtLeast(0)
            val end = (centerPage + 3).coerceAtMost(doc.pageCount - 1)
            (start..end).map { idx ->
                async {
                    ensurePageLoaded(idx, targetWidthPx = DEFAULT_RENDER_WIDTH_PX)
                }
            }.awaitAll()
            trimBitmapWindow(centerPage)
        }
    }

    private fun trimBitmapWindow(centerPage: Int) {
        _internal.update { state ->
            if (state.pageBitmaps.size <= BITMAP_WINDOW_RADIUS * 2 + 2) {
                state
            } else {
                val kept = state.pageBitmaps.filterKeys { pageIdx ->
                    abs(pageIdx - centerPage) <= BITMAP_WINDOW_RADIUS
                }
                if (kept.size == state.pageBitmaps.size) state else state.copy(pageBitmaps = kept)
            }
        }
    }

    fun ensurePageLoaded(pageIndex: Int, targetWidthPx: Int = DEFAULT_RENDER_WIDTH_PX) {
        val doc = _internal.value.document ?: return
        if (pageIndex !in 0 until doc.pageCount) return

        val existingBmp = _internal.value.pageBitmaps[pageIndex]
        val needsBitmap = existingBmp == null || existingBmp.isRecycled
        val needsText = !_internal.value.pageTextMap.containsKey(pageIndex)

        if (needsBitmap && inFlightRenderPages.add(pageIndex)) {
            viewModelScope.launch {
                try {
                    val bmp = repository.pdfEngine.renderPage(
                        doc.id,
                        doc.uriString,
                        pageIndex,
                        targetWidthPx.coerceIn(720, DEFAULT_RENDER_WIDTH_PX)
                    )
                    if (bmp != null && !bmp.isRecycled) {
                        _internal.update { state ->
                            val center = state.currentPageIndex
                            val updated = (state.pageBitmaps + (pageIndex to bmp)).filterKeys { idx ->
                                idx == pageIndex || abs(idx - center) <= BITMAP_WINDOW_RADIUS
                            }
                            state.copy(pageBitmaps = updated)
                        }
                    }
                } finally {
                    inFlightRenderPages.remove(pageIndex)
                }
            }
        }

        if (needsText && inFlightTextPages.add(pageIndex)) {
            viewModelScope.launch {
                try {
                    val textData = repository.pdfEngine.extractPageLines(doc.id, doc.uriString, pageIndex)
                    _internal.update { state ->
                        state.copy(
                            pageTextMap = state.pageTextMap + (pageIndex to textData),
                            pageAspectRatios = state.pageAspectRatios + (pageIndex to textData.aspectRatio)
                        )
                    }
                } finally {
                    inFlightTextPages.remove(pageIndex)
                }
            }
        }
    }

    fun onVisiblePageChanged(pageIndex: Int) {
        val doc = _internal.value.document ?: return
        val clamped = pageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
        if (_internal.value.currentPageIndex == clamped) return
        _internal.update { it.copy(currentPageIndex = clamped) }
        preloadPagesWindow(doc, clamped)
        viewModelScope.launch {
            repository.saveProgress(doc.id, clamped, _internal.value.selectedLineIndex)
        }
    }

    fun toggleChrome() {
        _internal.update { it.copy(showChrome = !it.showChrome) }
    }

    fun toggleLayoutMode() {
        viewModelScope.launch {
            val next = if (uiState.value.preferences.layoutMode == PdfLayoutMode.SCROLL) {
                PdfLayoutMode.PAGE_BY_PAGE
            } else {
                PdfLayoutMode.SCROLL
            }
            repository.preferencesRepository.setLayoutMode(next)
        }
    }

    fun cycleColorMode() {
        viewModelScope.launch {
            val next = when (uiState.value.preferences.colorMode) {
                PdfColorMode.ORIGINAL -> PdfColorMode.DARK_INK
                PdfColorMode.DARK_INK -> PdfColorMode.PITCH_BLACK
                PdfColorMode.PITCH_BLACK -> PdfColorMode.SEPIA
                PdfColorMode.SEPIA -> PdfColorMode.ORIGINAL
            }
            repository.preferencesRepository.setColorMode(next)
        }
    }

    fun togglePlayPause() {
        val playback = uiState.value.ttsState.playbackState
        if (playback == TtsPlaybackState.PLAYING) {
            repository.ttsEngine.pause()
        } else {
            val state = _internal.value
            val startPage = if (playback == TtsPlaybackState.PAUSED) {
                uiState.value.ttsState.activePageIndex
            } else {
                state.currentPageIndex
            }
            val startLine = if (playback == TtsPlaybackState.PAUSED) {
                uiState.value.ttsState.activeLineIndex
            } else if (startPage == state.selectedLinePageIndex) {
                state.selectedLineIndex
            } else {
                0
            }
            startNarrationAt(startPage, startLine)
        }
    }

    fun onLineTapped(pageIndex: Int, lineIndex: Int) {
        _internal.update {
            it.copy(
                selectedLinePageIndex = pageIndex,
                selectedLineIndex = lineIndex
            )
        }
        startNarrationAt(pageIndex, lineIndex)
    }

    fun stepPreviousLine() {
        val page = uiState.value.ttsState.activePageIndex
        val line = uiState.value.ttsState.activeLineIndex
        if (line > 0) {
            startNarrationAt(page, line - 1)
        } else if (page > 0) {
            val prevPageLines = _internal.value.pageTextMap[page - 1]?.lines.orEmpty()
            val targetLine = (prevPageLines.size - 1).coerceAtLeast(0)
            startNarrationAt(page - 1, targetLine)
        }
    }

    fun stepNextLine() {
        val doc = _internal.value.document ?: return
        val page = uiState.value.ttsState.activePageIndex
        val line = uiState.value.ttsState.activeLineIndex
        val currentLines = _internal.value.pageTextMap[page]?.lines.orEmpty()
        if (line + 1 < currentLines.size) {
            startNarrationAt(page, line + 1)
        } else if (page + 1 < doc.pageCount) {
            startNarrationAt(page + 1, 0)
        }
    }

    fun jumpToPage(pageIndex: Int) {
        val doc = _internal.value.document ?: return
        val clamped = pageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
        _internal.update {
            it.copy(
                currentPageIndex = clamped,
                selectedLinePageIndex = clamped,
                selectedLineIndex = 0,
                isPageScrubberOpen = false
            )
        }
        preloadPagesWindow(doc, clamped)
        if (uiState.value.ttsState.playbackState == TtsPlaybackState.PLAYING) {
            startNarrationAt(clamped, 0)
        }
    }

    private fun startNarrationAt(pageIndex: Int, lineIndex: Int) {
        val doc = _internal.value.document ?: return
        viewModelScope.launch {
            val maxScanPage = (pageIndex + 8).coerceAtMost(doc.pageCount - 1)
            var foundSpeakablePage = false
            var p = pageIndex.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
            while (p <= maxScanPage) {
                val cached = _internal.value.pageTextMap[p]
                val data = if (cached != null) {
                    cached
                } else {
                    val extracted = repository.pdfEngine.extractPageLines(doc.id, doc.uriString, p)
                    _internal.update {
                        it.copy(
                            pageTextMap = it.pageTextMap + (p to extracted),
                            pageAspectRatios = it.pageAspectRatios + (p to extracted.aspectRatio)
                        )
                    }
                    extracted
                }
                val startLineOnPage = if (p == pageIndex) lineIndex.coerceAtLeast(0) else 0
                val hasSpeakable = data.lines.drop(startLineOnPage).any { line ->
                    line.speechText.any { it.isLetterOrDigit() }
                }
                if (hasSpeakable) {
                    if (foundSpeakablePage) break
                    foundSpeakablePage = true
                }
                p++
            }

            repository.ttsEngine.startReading(
                pageIndex = pageIndex,
                lineIndex = lineIndex,
                totalPages = doc.pageCount,
                pagesProvider = { p -> getLinesForPageSync(p) },
                onPageCompleted = { nextPage ->
                    _internal.update { it.copy(currentPageIndex = nextPage) }
                    preloadPagesWindow(doc, nextPage)
                },
                    onLineChanged = { activePage, activeLine ->
                        _internal.update {
                            it.copy(
                                currentPageIndex = activePage,
                                selectedLinePageIndex = activePage,
                                selectedLineIndex = activeLine
                            )
                        }
                        viewModelScope.launch {
                            for (upcoming in (activePage + 1)..(activePage + 2).coerceAtMost(doc.pageCount - 1)) {
                                if (!_internal.value.pageTextMap.containsKey(upcoming)) {
                                    val upcomingData = repository.pdfEngine.extractPageLines(doc.id, doc.uriString, upcoming)
                                    _internal.update { state ->
                                        state.copy(
                                            pageTextMap = state.pageTextMap + (upcoming to upcomingData),
                                            pageAspectRatios = state.pageAspectRatios + (upcoming to upcomingData.aspectRatio)
                                        )
                                    }
                                }
                            }
                            repository.saveProgress(doc.id, activePage, activeLine)
                        }
                    }
            )
        }
    }

    private fun getLinesForPageSync(pageIndex: Int): List<PdfLine> {
        return _internal.value.pageTextMap[pageIndex]?.lines.orEmpty()
    }

    fun openVoiceSheet(open: Boolean) {
        if (open) {
            repository.ttsEngine.refreshDeviceEnginesAndVoices()
            repository.ttsEngine.neuralVoiceManager.refreshInstalledStates()
        }
        _internal.update { it.copy(isVoiceSheetOpen = open) }
    }

    fun openAmbientSheet(open: Boolean) {
        if (open) {
            repository.ambientEngine.refreshCachedIds()
        }
        _internal.update { it.copy(isAmbientSheetOpen = open) }
    }

    fun toggleAmbientTrack(spec: AmbientSoundSpec) {
        viewModelScope.launch {
            repository.preferencesRepository.setSelectedAmbientTrackId(spec.id)
        }
        repository.ambientEngine.toggleTrack(spec)
    }

    fun stopAmbient() {
        repository.ambientEngine.stop()
    }

    fun setAmbientVolume(volume: Float) {
        repository.ambientEngine.setVolume(volume)
        viewModelScope.launch {
            repository.preferencesRepository.setAmbientVolume(volume)
        }
    }

    fun deleteCachedAmbient(trackId: String) {
        repository.ambientEngine.deleteCachedTrack(trackId)
    }

    fun clearAmbientError() {
        repository.ambientEngine.clearError()
    }

    fun openPageScrubber(open: Boolean) {
        _internal.update { it.copy(isPageScrubberOpen = open) }
    }

    fun setTtsBackendMode(mode: TtsBackendMode) {
        viewModelScope.launch {
            if (mode == TtsBackendMode.NEURAL_MODEL) {
                val prefs = repository.preferencesRepository.preferencesFlow.first()
                val selectedId = prefs.selectedNeuralVoiceId
                val downloadedFirst = NeuralVoiceCatalog.models.firstOrNull {
                    repository.ttsEngine.neuralVoiceManager.isDownloaded(it.id)
                }?.id
                if (selectedId.isBlank() || !repository.ttsEngine.neuralVoiceManager.isDownloaded(selectedId)) {
                    if (downloadedFirst != null) {
                        repository.preferencesRepository.selectNeuralVoice(downloadedFirst, 0)
                    }
                    return@launch
                }
            }
            repository.preferencesRepository.setTtsBackendMode(mode)
        }
    }

    fun selectPreferredDeviceEngine(packageName: String) {
        viewModelScope.launch {
            repository.preferencesRepository.setPreferredDeviceEngine(packageName)
        }
    }

    fun selectDefaultDeviceVoice() {
        viewModelScope.launch {
            repository.preferencesRepository.selectDeviceVoice("")
        }
    }

    fun selectRawDeviceVoice(voice: DeviceOfflineVoice) {
        viewModelScope.launch {
            repository.preferencesRepository.selectDeviceVoice(voice.voiceName)
        }
    }

    fun previewDeviceVoice(voice: DeviceOfflineVoice?) {
        val prefs = uiState.value.preferences
        repository.ttsEngine.previewDeviceVoice(voice, prefs.speechRate, prefs.speechPitch)
    }

    fun downloadNeuralVoice(spec: NeuralVoiceModelSpec) {
        repository.ttsEngine.neuralVoiceManager.downloadModel(spec) { completedId ->
            viewModelScope.launch {
                val prefs = repository.preferencesRepository.preferencesFlow.first()
                if (prefs.selectedNeuralVoiceId.isBlank() ||
                    prefs.ttsBackendMode != TtsBackendMode.NEURAL_MODEL ||
                    !repository.ttsEngine.neuralVoiceManager.isDownloaded(prefs.selectedNeuralVoiceId)
                ) {
                    repository.preferencesRepository.selectNeuralVoice(completedId, speakerId = 0)
                }
            }
        }
    }

    fun repairNeuralVoice(spec: NeuralVoiceModelSpec) {
        if (uiState.value.ttsState.playbackState == TtsPlaybackState.PLAYING &&
            uiState.value.preferences.ttsBackendMode == TtsBackendMode.NEURAL_MODEL &&
            uiState.value.preferences.selectedNeuralVoiceId == spec.id
        ) {
            repository.ttsEngine.stop()
        }
        repository.ttsEngine.neuralVoiceManager.repairModel(spec) { completedId ->
            viewModelScope.launch {
                val prefs = repository.preferencesRepository.preferencesFlow.first()
                if (prefs.selectedNeuralVoiceId == completedId || prefs.selectedNeuralVoiceId.isBlank()) {
                    repository.preferencesRepository.selectNeuralVoice(completedId, speakerId = 0)
                }
            }
        }
    }

    fun setNeuralComputeMode(mode: NeuralComputeMode) {
        viewModelScope.launch {
            repository.preferencesRepository.setNeuralComputeMode(mode)
        }
    }

    fun setNeuralAccelProvider(provider: NeuralAccelProvider) {
        viewModelScope.launch {
            repository.preferencesRepository.setNeuralAccelProvider(provider)
        }
    }

    fun cancelNeuralDownload(modelId: String) {
        repository.ttsEngine.neuralVoiceManager.cancelDownload(modelId)
    }

    fun deleteNeuralVoice(modelId: String) {
        viewModelScope.launch {
            val prefs = repository.preferencesRepository.preferencesFlow.first()
            if (uiState.value.ttsState.playbackState == TtsPlaybackState.PLAYING &&
                prefs.ttsBackendMode == TtsBackendMode.NEURAL_MODEL &&
                prefs.selectedNeuralVoiceId == modelId
            ) {
                repository.ttsEngine.stop()
            }
            repository.ttsEngine.neuralVoiceManager.deleteModel(modelId)
            if (prefs.selectedNeuralVoiceId == modelId) {
                val fallback = NeuralVoiceCatalog.models.firstOrNull {
                    it.id != modelId && repository.ttsEngine.neuralVoiceManager.isDownloaded(it.id)
                }
                if (fallback != null) {
                    repository.preferencesRepository.selectNeuralVoice(fallback.id, speakerId = 0)
                } else {
                    repository.preferencesRepository.setTtsBackendMode(TtsBackendMode.DEVICE_PREFERRED)
                }
            }
        }
    }

    fun selectNeuralVoice(spec: NeuralVoiceModelSpec, speakerId: Int = 0) {
        viewModelScope.launch {
            if (repository.ttsEngine.neuralVoiceManager.isDownloaded(spec.id)) {
                repository.preferencesRepository.selectNeuralVoice(spec.id, speakerId.coerceAtLeast(0))
            }
        }
    }

    fun previewNeuralVoice(spec: NeuralVoiceModelSpec, speakerId: Int = 0) {
        val prefs = uiState.value.preferences
        repository.ttsEngine.previewNeuralVoice(spec.id, speakerId.coerceAtLeast(0), prefs.speechRate)
    }

    fun updateSpeechRate(rate: Float) {
        viewModelScope.launch {
            repository.preferencesRepository.setSpeechRate(rate)
        }
    }

    fun cycleSpeechSpeed() {
        val current = uiState.value.preferences.speechRate
        val next = when {
            current < 0.9f -> 1.0f
            current < 1.15f -> 1.25f
            current < 1.45f -> 1.5f
            else -> 0.85f
        }
        updateSpeechRate(next)
    }

    fun updateSpeechPitch(pitch: Float) {
        viewModelScope.launch {
            repository.preferencesRepository.setSpeechPitch(pitch)
        }
    }

    fun toggleLiveCaption(show: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setShowLiveCaption(show)
        }
    }

    fun toggleAutoFollowLiner(follow: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setAutoFollowLiner(follow)
        }
    }

    fun togglePhraseMode(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setPhraseModeEnabled(enabled)
        }
    }

    fun setLinerStyle(style: LinerVisualStyle) {
        viewModelScope.launch {
            repository.preferencesRepository.setLinerStyle(style)
        }
    }

    fun setLinerTone(tone: LinerTone) {
        viewModelScope.launch {
            repository.preferencesRepository.setLinerTone(tone)
        }
    }

    fun updateLinerStrength(strength: Float) {
        viewModelScope.launch {
            repository.preferencesRepository.setLinerStrength(strength)
        }
    }

    fun toggleShowWordSpeed(show: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setShowWordSpeed(show)
        }
    }

    fun updateTimingSyncMultiplier(multiplier: Float) {
        viewModelScope.launch {
            repository.preferencesRepository.setTimingSyncMultiplier(multiplier)
        }
    }

    fun getSystemTtsSettingsIntent(): Intent {
        return repository.ttsEngine.buildSystemTtsSettingsIntent()
    }

    fun getInstallOfflineVoicesIntent(): Intent {
        return repository.ttsEngine.buildInstallOfflineVoicesIntent()
    }

    fun clearTtsError() {
        repository.ttsEngine.clearError()
    }

    fun lookupWordInDictionary(
        rawWord: String,
        contextLineText: String? = null,
        highlight: DictionaryWordHighlight? = null,
        sourceLine: PdfLine? = null,
        wordCharRangeInLine: IntRange? = null
    ) {
        val cleaned = EnglishLemmatizer.cleanToken(rawWord)

        val resolvedSourceLine: PdfLine? = when {
            sourceLine != null -> sourceLine
            contextLineText != null -> {
                val activePage = uiState.value.ttsState.activePageIndex
                val activeLineIdx = uiState.value.ttsState.activeLineIndex
                _internal.value.pageTextMap[activePage]?.lines?.getOrNull(activeLineIdx)
            }
            else -> activeDictSourceLine
        }

        val isFollowUpInSameSentence =
            sourceLine == null &&
                contextLineText == null &&
                activeDictSentenceText != null &&
                _dictionaryState.value.contextWords.any { it.equals(cleaned, ignoreCase = true) }

        val extractedSentence = when {
            resolvedSourceLine != null -> {
                PdfSentenceExtractor.extractSentenceAtLine(
                    pageIndex = resolvedSourceLine.pageIndex,
                    targetLineIndex = resolvedSourceLine.lineIndex,
                    wordCharRangeInLine = wordCharRangeInLine,
                    pageTextMap = _internal.value.pageTextMap
                )
            }
            isFollowUpInSameSentence -> {
                val existing = activeDictSentenceText!!
                val range = findWordRangeInSentence(existing, cleaned)
                com.example.data.dictionary.ExtractedSentenceContext(
                    sentenceText = existing,
                    wordRangeInSentence = range,
                    sentenceWords = _dictionaryState.value.contextWords
                )
            }
            else -> null
        }

        if (resolvedSourceLine != null) {
            activeDictSourceLine = resolvedSourceLine
            activeDictSentenceText = extractedSentence?.sentenceText ?: resolvedSourceLine.text
        } else if (!isFollowUpInSameSentence) {
            activeDictSourceLine = null
            activeDictSentenceText = contextLineText?.takeIf { it.isNotBlank() }
        }

        val effectiveSentence = extractedSentence?.sentenceText ?: activeDictSentenceText
        val wordRangeInSentence = extractedSentence?.wordRangeInSentence
            ?: effectiveSentence?.let { findWordRangeInSentence(it, cleaned) }
            ?: (0 until 0)
        val contextWords = extractedSentence?.sentenceWords
            ?.takeIf { it.isNotEmpty() }
            ?: if (isFollowUpInSameSentence) _dictionaryState.value.contextWords else extractContextWords(effectiveSentence)

        val resolvedHighlight = highlight ?: activeDictSourceLine?.let { line ->
            findHighlightForWordInLine(line, cleaned)
        }
        if (resolvedHighlight != null) {
            _internal.update { it.copy(highlightedDictWord = resolvedHighlight) }
        } else if (!isFollowUpInSameSentence && sourceLine == null) {
            _internal.update { it.copy(highlightedDictWord = null) }
        }

        val hasSentenceToScan = !effectiveSentence.isNullOrBlank()
        _dictionaryState.update { current ->
            current.copy(
                isOpen = true,
                searchQuery = cleaned.ifBlank { rawWord.trim() },
                isSearching = true,
                isScanningSentence = hasSentenceToScan,
                contextualAnalysis = null,
                autocompleteSuggestions = emptyList(),
                contextSentenceText = effectiveSentence,
                contextWords = contextWords
            )
        }

        dictLookupJob?.cancel()
        dictLookupJob = viewModelScope.launch {
            val startedMs = android.os.SystemClock.elapsedRealtime()
            val lookupResult = repository.dictionaryRepository.lookup(rawWord)
            val entry = (lookupResult as? DictionaryLookupResult.Found)?.entry

            val analysis = if (!effectiveSentence.isNullOrBlank()) {
                repository.dictionaryRepository.sentenceAnalyzer.analyze(
                    sentence = effectiveSentence,
                    targetWord = cleaned.ifBlank { rawWord.trim() },
                    wordRangeInSentence = wordRangeInSentence,
                    entry = entry
                )
            } else {
                null
            }

            if (hasSentenceToScan) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - startedMs
                val minScanMs = 260L
                if (elapsed < minScanMs) {
                    delay(minScanMs - elapsed)
                }
            }

            _dictionaryState.update {
                it.copy(
                    isSearching = false,
                    isScanningSentence = false,
                    result = lookupResult,
                    contextualAnalysis = analysis
                )
            }
        }
    }

    fun updateDictionarySearchQuery(query: String) {
        _dictionaryState.update { it.copy(searchQuery = query) }
        dictSuggestJob?.cancel()
        if (query.trim().length < 2) {
            _dictionaryState.update { it.copy(autocompleteSuggestions = emptyList()) }
            return
        }
        dictSuggestJob = viewModelScope.launch {
            delay(140L)
            val prefixes = repository.dictionaryRepository.suggestPrefixes(query)
            _dictionaryState.update { it.copy(autocompleteSuggestions = prefixes) }
        }
    }

    fun pronounceDictionaryWord(word: String) {
        repository.ttsEngine.pronounceDictionaryWord(word)
    }

    fun setTapWordForDictionary(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setTapWordForDictionary(enabled)
        }
    }

    fun dismissDictionary() {
        activeDictSourceLine = null
        activeDictSentenceText = null
        _internal.update { it.copy(highlightedDictWord = null) }
        _dictionaryState.update {
            it.copy(
                isOpen = false,
                isScanningSentence = false,
                contextualAnalysis = null,
                autocompleteSuggestions = emptyList(),
                contextSentenceText = null,
                contextWords = emptyList()
            )
        }
    }

    private fun findWordRangeInSentence(sentence: String, cleanWord: String): IntRange {
        if (cleanWord.isBlank() || sentence.isBlank()) return 0 until 0
        val regex = Regex("\\b${Regex.escape(cleanWord)}\\b", RegexOption.IGNORE_CASE)
        return regex.find(sentence)?.range ?: (0 until 0)
    }

    private fun findHighlightForWordInLine(line: PdfLine, targetCleanWord: String): DictionaryWordHighlight? {
        if (targetCleanWord.isBlank()) return null
        val text = line.speechText
        val boxes = line.charBoxes
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val start = i
            while (i < text.length && !text[i].isWhitespace()) i++
            val end = i
            val token = EnglishLemmatizer.cleanToken(text.substring(start, end))
            if (token.equals(targetCleanWord, ignoreCase = true)) {
                val (leftF, rightF) = if (boxes.size > start) {
                    val sub = boxes.subList(start, minOf(end, boxes.size))
                    var minL = Float.MAX_VALUE
                    var maxR = 0f
                    for (b in sub) {
                        if (b.leftFraction < minL) minL = b.leftFraction
                        if (b.rightFraction > maxR) maxR = b.rightFraction
                    }
                    minL.coerceIn(0f, 1f) to maxR.coerceIn(minL, 1f)
                } else {
                    val total = text.length.coerceAtLeast(1).toFloat()
                    val spanW = (line.rightFraction - line.leftFraction).coerceAtLeast(0.01f)
                    val l = line.leftFraction + spanW * (start / total)
                    val r = line.leftFraction + spanW * (end / total)
                    l.coerceIn(0f, 1f) to r.coerceIn(l, 1f)
                }
                return DictionaryWordHighlight(
                    pageIndex = line.pageIndex,
                    topFraction = line.topFraction,
                    bottomFraction = line.bottomFraction,
                    leftFraction = leftF,
                    rightFraction = rightF
                )
            }
        }
        return null
    }

    private fun extractContextWords(lineText: String?): List<String> {
        if (lineText.isNullOrBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        lineText.split(Regex("\\s+")).forEach { raw ->
            val clean = EnglishLemmatizer.cleanToken(raw)
            if (clean.length >= 2) seen.add(clean)
        }
        return seen.toList().take(16)
    }

    class Factory(
        private val documentId: String,
        private val repository: PdfRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReaderViewModel(documentId, repository) as T
        }
    }
}
