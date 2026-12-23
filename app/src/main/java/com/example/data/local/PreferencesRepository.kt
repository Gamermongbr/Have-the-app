package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppThemeMode
import com.example.data.model.LinerTone
import com.example.data.model.LinerVisualStyle
import com.example.data.model.NeuralAccelProvider
import com.example.data.model.NeuralComputeMode
import com.example.data.model.PdfColorMode
import com.example.data.model.PdfLayoutMode
import com.example.data.model.ReaderPreferences
import com.example.data.model.TtsBackendMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "folio_reader_prefs"
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val LAYOUT_MODE = stringPreferencesKey("layout_mode")
        val COLOR_MODE = stringPreferencesKey("color_mode")
        val APP_DARK_THEME = booleanPreferencesKey("app_dark_theme")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val TTS_BACKEND_MODE = stringPreferencesKey("tts_backend_mode")
        val PREFERRED_DEVICE_ENGINE = stringPreferencesKey("preferred_device_engine")
        val SELECTED_RAW_VOICE = stringPreferencesKey("selected_raw_voice")
        val SELECTED_NEURAL_VOICE = stringPreferencesKey("selected_neural_voice")
        val SELECTED_NEURAL_SPEAKER_ID = intPreferencesKey("selected_neural_speaker_id")
        val NEURAL_COMPUTE_MODE = stringPreferencesKey("neural_compute_mode")
        val NEURAL_ACCEL_PROVIDER = stringPreferencesKey("neural_accel_provider")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val SHOW_LIVE_CAPTION = booleanPreferencesKey("show_live_caption")
        val AUTO_FOLLOW_LINER = booleanPreferencesKey("auto_follow_liner")
        val PHRASE_MODE_ENABLED = booleanPreferencesKey("phrase_mode_enabled")
        val LINER_STYLE = stringPreferencesKey("liner_style")
        val LINER_TONE = stringPreferencesKey("liner_tone")
        val LINER_STRENGTH = floatPreferencesKey("liner_strength")
        val SHOW_WORD_SPEED = booleanPreferencesKey("show_word_speed")
        val TIMING_SYNC_MULTIPLIER = floatPreferencesKey("timing_sync_multiplier")
        val SELECTED_AMBIENT_TRACK = stringPreferencesKey("selected_ambient_track")
        val AMBIENT_VOLUME = floatPreferencesKey("ambient_volume")
        val ALLOWED_TREE_URIS = stringSetPreferencesKey("allowed_tree_uris")
        val TAP_WORD_FOR_DICTIONARY = booleanPreferencesKey("tap_word_for_dictionary")
    }

    val preferencesFlow: Flow<ReaderPreferences> = context.readerDataStore.data.map { prefs ->
        val legacyDark = prefs[Keys.APP_DARK_THEME] ?: false
        val resolvedThemeMode = prefs[Keys.APP_THEME_MODE]?.let {
            runCatching { AppThemeMode.valueOf(it) }.getOrNull()
        } ?: if (legacyDark) AppThemeMode.DARK else AppThemeMode.LIGHT

        ReaderPreferences(
            layoutMode = prefs[Keys.LAYOUT_MODE]?.let {
                runCatching { PdfLayoutMode.valueOf(it) }.getOrNull()
            } ?: PdfLayoutMode.SCROLL,
            colorMode = prefs[Keys.COLOR_MODE]?.let {
                runCatching { PdfColorMode.valueOf(it) }.getOrNull()
            } ?: PdfColorMode.ORIGINAL,
            appDarkTheme = resolvedThemeMode != AppThemeMode.LIGHT,
            appThemeMode = resolvedThemeMode,
            ttsBackendMode = prefs[Keys.TTS_BACKEND_MODE]?.let {
                runCatching { TtsBackendMode.valueOf(it) }.getOrNull()
            } ?: TtsBackendMode.DEVICE_PREFERRED,
            preferredDeviceEnginePackage = prefs[Keys.PREFERRED_DEVICE_ENGINE] ?: "",
            selectedRawVoiceName = prefs[Keys.SELECTED_RAW_VOICE] ?: "",
            selectedNeuralVoiceId = prefs[Keys.SELECTED_NEURAL_VOICE] ?: "",
            selectedNeuralSpeakerId = (prefs[Keys.SELECTED_NEURAL_SPEAKER_ID] ?: 0).coerceAtLeast(0),
            neuralComputeMode = prefs[Keys.NEURAL_COMPUTE_MODE]?.let {
                runCatching { NeuralComputeMode.valueOf(it) }.getOrNull()
            } ?: NeuralComputeMode.FAST,
            neuralAccelProvider = prefs[Keys.NEURAL_ACCEL_PROVIDER]?.let {
                runCatching { NeuralAccelProvider.valueOf(it) }.getOrNull()
            } ?: NeuralAccelProvider.CPU,
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.50f, 2.00f),
            speechPitch = (prefs[Keys.SPEECH_PITCH] ?: 1.0f).coerceIn(0.85f, 1.15f),
            showLiveCaption = prefs[Keys.SHOW_LIVE_CAPTION] ?: true,
            autoFollowLiner = prefs[Keys.AUTO_FOLLOW_LINER] ?: true,
            phraseModeEnabled = prefs[Keys.PHRASE_MODE_ENABLED] ?: true,
            linerStyle = prefs[Keys.LINER_STYLE]?.let {
                runCatching { LinerVisualStyle.valueOf(it) }.getOrNull()
            } ?: LinerVisualStyle.LINE_WITH_DOT,
            linerTone = prefs[Keys.LINER_TONE]?.let {
                runCatching { LinerTone.valueOf(it) }.getOrNull()
            } ?: LinerTone.AUTO_THEME,
            linerStrength = (prefs[Keys.LINER_STRENGTH] ?: 0.72f).coerceIn(0.30f, 1.00f),
            showWordSpeed = prefs[Keys.SHOW_WORD_SPEED] ?: false,
            timingSyncMultiplier = (prefs[Keys.TIMING_SYNC_MULTIPLIER] ?: 1.0f).coerceIn(0.70f, 1.40f),
            selectedAmbientTrackId = prefs[Keys.SELECTED_AMBIENT_TRACK] ?: "",
            ambientVolume = (prefs[Keys.AMBIENT_VOLUME] ?: 0.35f).coerceIn(0f, 1f),
            allowedTreeUris = prefs[Keys.ALLOWED_TREE_URIS] ?: emptySet(),
            tapWordForDictionary = prefs[Keys.TAP_WORD_FOR_DICTIONARY] ?: false
        )
    }

    suspend fun setLayoutMode(mode: PdfLayoutMode) {
        context.readerDataStore.edit { it[Keys.LAYOUT_MODE] = mode.name }
    }

    suspend fun setColorMode(mode: PdfColorMode) {
        context.readerDataStore.edit {
            it[Keys.COLOR_MODE] = mode.name
            when (mode) {
                PdfColorMode.DARK_INK -> {
                    it[Keys.APP_DARK_THEME] = true
                    it[Keys.APP_THEME_MODE] = AppThemeMode.DARK.name
                }
                PdfColorMode.PITCH_BLACK -> {
                    it[Keys.APP_DARK_THEME] = true
                    it[Keys.APP_THEME_MODE] = AppThemeMode.OLED_BLACK.name
                }
                else -> Unit
            }
        }
    }

    suspend fun setAppThemeMode(mode: AppThemeMode) {
        context.readerDataStore.edit {
            it[Keys.APP_THEME_MODE] = mode.name
            it[Keys.APP_DARK_THEME] = mode != AppThemeMode.LIGHT
        }
    }

    suspend fun setAppDarkTheme(dark: Boolean) {
        setAppThemeMode(if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT)
    }

    suspend fun setTtsBackendMode(mode: TtsBackendMode) {
        context.readerDataStore.edit { it[Keys.TTS_BACKEND_MODE] = mode.name }
    }

    suspend fun setPreferredDeviceEngine(packageName: String) {
        context.readerDataStore.edit {
            it[Keys.TTS_BACKEND_MODE] = TtsBackendMode.DEVICE_PREFERRED.name
            it[Keys.PREFERRED_DEVICE_ENGINE] = packageName
            it[Keys.SELECTED_RAW_VOICE] = ""
        }
    }

    suspend fun selectDeviceVoice(rawVoiceName: String) {
        context.readerDataStore.edit {
            it[Keys.TTS_BACKEND_MODE] = TtsBackendMode.DEVICE_PREFERRED.name
            it[Keys.SELECTED_RAW_VOICE] = rawVoiceName
        }
    }

    suspend fun selectNeuralVoice(neuralVoiceId: String, speakerId: Int = 0) {
        context.readerDataStore.edit {
            it[Keys.TTS_BACKEND_MODE] = TtsBackendMode.NEURAL_MODEL.name
            it[Keys.SELECTED_NEURAL_VOICE] = neuralVoiceId
            it[Keys.SELECTED_NEURAL_SPEAKER_ID] = speakerId.coerceAtLeast(0)
        }
    }

    suspend fun setNeuralComputeMode(mode: NeuralComputeMode) {
        context.readerDataStore.edit { it[Keys.NEURAL_COMPUTE_MODE] = mode.name }
    }

    suspend fun setNeuralAccelProvider(provider: NeuralAccelProvider) {
        context.readerDataStore.edit { it[Keys.NEURAL_ACCEL_PROVIDER] = provider.name }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.readerDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.50f, 2.00f) }
    }

    suspend fun setSpeechPitch(pitch: Float) {
        context.readerDataStore.edit { it[Keys.SPEECH_PITCH] = pitch.coerceIn(0.85f, 1.15f) }
    }

    suspend fun setShowLiveCaption(show: Boolean) {
        context.readerDataStore.edit { it[Keys.SHOW_LIVE_CAPTION] = show }
    }

    suspend fun setAutoFollowLiner(follow: Boolean) {
        context.readerDataStore.edit { it[Keys.AUTO_FOLLOW_LINER] = follow }
    }

    suspend fun setPhraseModeEnabled(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.PHRASE_MODE_ENABLED] = enabled }
    }

    suspend fun setLinerStyle(style: LinerVisualStyle) {
        context.readerDataStore.edit { it[Keys.LINER_STYLE] = style.name }
    }

    suspend fun setLinerTone(tone: LinerTone) {
        context.readerDataStore.edit { it[Keys.LINER_TONE] = tone.name }
    }

    suspend fun setLinerStrength(strength: Float) {
        context.readerDataStore.edit { it[Keys.LINER_STRENGTH] = strength.coerceIn(0.30f, 1.00f) }
    }

    suspend fun setShowWordSpeed(show: Boolean) {
        context.readerDataStore.edit { it[Keys.SHOW_WORD_SPEED] = show }
    }

    suspend fun setTimingSyncMultiplier(multiplier: Float) {
        context.readerDataStore.edit {
            it[Keys.TIMING_SYNC_MULTIPLIER] = multiplier.coerceIn(0.70f, 1.40f)
        }
    }

    suspend fun setSelectedAmbientTrackId(trackId: String) {
        context.readerDataStore.edit { it[Keys.SELECTED_AMBIENT_TRACK] = trackId }
    }

    suspend fun setAmbientVolume(volume: Float) {
        context.readerDataStore.edit { it[Keys.AMBIENT_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun addAllowedTreeUri(uriString: String) {
        context.readerDataStore.edit { prefs ->
            val current = prefs[Keys.ALLOWED_TREE_URIS] ?: emptySet()
            prefs[Keys.ALLOWED_TREE_URIS] = current + uriString
        }
    }

    suspend fun setTapWordForDictionary(enabled: Boolean) {
        context.readerDataStore.edit { it[Keys.TAP_WORD_FOR_DICTIONARY] = enabled }
    }
}
