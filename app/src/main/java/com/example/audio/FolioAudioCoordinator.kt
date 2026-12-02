package com.example.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.data.local.PreferencesRepository
import com.example.tts.OfflineTtsEngine
import com.example.tts.TtsPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class BackgroundAudioSummary(
    val documentId: String = "",
    val documentTitle: String = "",
    val isTtsPlaying: Boolean = false,
    val isTtsPaused: Boolean = false,
    val isAmbientPlaying: Boolean = false,
    val isAmbientLoading: Boolean = false,
    val activeAmbientTitle: String = "",
    val voiceLabel: String = ""
) {
    val isAnyAudioActive: Boolean
        get() = isTtsPlaying || isAmbientPlaying || isAmbientLoading

    val showMiniPlayer: Boolean
        get() = isTtsPlaying || isTtsPaused || isAmbientPlaying || isAmbientLoading
}

class FolioAudioCoordinator(
    private val context: Context,
    private val ttsEngine: OfflineTtsEngine,
    private val ambientEngine: AmbientAudioEngine,
    private val preferencesRepository: PreferencesRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _currentDocId = MutableStateFlow("")
    private val _currentDocTitle = MutableStateFlow("")
    private val _summary = MutableStateFlow(BackgroundAudioSummary())
    val summary: StateFlow<BackgroundAudioSummary> = _summary.asStateFlow()

    init {
        scope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                ambientEngine.setVolume(prefs.ambientVolume)
            }
        }

        scope.launch {
            combine(
                _currentDocId,
                _currentDocTitle,
                ttsEngine.state,
                ambientEngine.state
            ) { docId, docTitle, tts, ambient ->
                val ambientSpec = AmbientAudioCatalog.findById(ambient.activeTrackId)
                BackgroundAudioSummary(
                    documentId = docId,
                    documentTitle = docTitle,
                    isTtsPlaying = tts.playbackState == TtsPlaybackState.PLAYING,
                    isTtsPaused = tts.playbackState == TtsPlaybackState.PAUSED,
                    isAmbientPlaying = ambient.isPlaying,
                    isAmbientLoading = ambient.isLoading,
                    activeAmbientTitle = ambientSpec?.title.orEmpty(),
                    voiceLabel = tts.engineLabel
                )
            }.collect { next ->
                _summary.value = next
                syncForegroundService(next)
            }
        }
    }

    fun setActiveDocument(documentId: String, title: String) {
        _currentDocId.value = documentId
        _currentDocTitle.value = title
    }

    fun togglePrimaryPlayback() {
        val current = _summary.value
        when {
            current.isTtsPlaying -> ttsEngine.pause()
            current.isTtsPaused -> {
                if (!ttsEngine.resume() && current.isAmbientPlaying) {
                    ambientEngine.pause()
                }
            }
            current.isAmbientPlaying || current.isAmbientLoading -> ambientEngine.pause()
            ambientEngine.state.value.activeTrackId.isNotBlank() -> ambientEngine.resume()
        }
    }

    fun stopAmbientOnly() {
        ambientEngine.stop()
    }

    fun stopAll() {
        ttsEngine.stop()
        ambientEngine.stop()
    }

    private fun syncForegroundService(summary: BackgroundAudioSummary) {
        if (summary.isAnyAudioActive) {
            runCatching {
                val intent = Intent(appContext, FolioAudioService::class.java).apply {
                    action = FolioAudioService.ACTION_SYNC
                }
                ContextCompat.startForegroundService(appContext, intent)
            }
        }
    }
}
