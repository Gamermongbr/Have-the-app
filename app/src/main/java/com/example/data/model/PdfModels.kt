package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pdf_documents")
data class PdfDocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val uriString: String,
    val pageCount: Int,
    val lastPageIndex: Int = 0,
    val lastLineIndex: Int = 0,
    val fileSizeBytes: Long = 0L,
    val lastOpenedAt: Long = System.currentTimeMillis(),
    val isSample: Boolean = false
)

data class DevicePdfFile(
    val uriString: String,
    val title: String,
    val folderLabel: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

data class PdfCharBox(
    val leftFraction: Float,
    val rightFraction: Float
)

data class PdfLine(
    val pageIndex: Int,
    val lineIndex: Int,
    val text: String,
    val speechText: String,
    val leftFraction: Float,
    val topFraction: Float,
    val rightFraction: Float,
    val bottomFraction: Float,
    val charBoxes: List<PdfCharBox> = emptyList()
)

data class PdfPageTextData(
    val pageIndex: Int,
    val aspectRatio: Float,
    val lines: List<PdfLine>
)

enum class PdfLayoutMode {
    SCROLL,
    PAGE_BY_PAGE
}

enum class PdfColorMode {
    ORIGINAL,
    DARK_INK,
    PITCH_BLACK,
    SEPIA
}

enum class AppThemeMode {
    LIGHT,
    DARK,
    OLED_BLACK
}

enum class TtsBackendMode {
    DEVICE_PREFERRED,
    NEURAL_MODEL
}

enum class VoiceAccentFilter {
    ALL,
    AMERICAN,
    BRITISH,
    MALE,
    MULTI_SPEAKER
}

data class DeviceTtsEngineInfo(
    val packageName: String,
    val label: String,
    val isSystemDefault: Boolean
)

data class DeviceOfflineVoice(
    val voiceName: String,
    val displayLabel: String,
    val localeTag: String,
    val accentTag: String,
    val qualityLabel: String,
    val qualityScore: Int,
    val isOfflineReady: Boolean,
    val isMaleHint: Boolean
)

data class NeuralVoiceModelSpec(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val accentTag: String,
    val localeTag: String,
    val isMale: Boolean,
    val qualityTag: String,
    val approxSizeMb: Int,
    val archiveName: String,
    val samplePhrase: String,
    val expectedSpeakers: Int = 1
) {
    val isMultiSpeaker: Boolean
        get() = expectedSpeakers > 1

    val downloadUrl: String
        get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archiveName"
}

sealed interface NeuralDownloadState {
    data object NotDownloaded : NeuralDownloadState
    data class Downloading(
        val progress: Float,
        val bytesRead: Long,
        val totalBytes: Long
    ) : NeuralDownloadState
    data object Extracting : NeuralDownloadState
    data class Downloaded(
        val sizeBytes: Long,
        val speakerCount: Int = 1,
        val speakerNames: List<String> = emptyList()
    ) : NeuralDownloadState
    data class Error(val message: String) : NeuralDownloadState
}

enum class AmbientCategory {
    ALL,
    WATER,
    NATURE,
    NIGHT,
    FOCUS
}

data class AmbientSoundSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: AmbientCategory,
    val sourceLabel: String,
    val url: String
)

data class AmbientUiState(
    val activeTrackId: String = "",
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val volume: Float = 0.35f,
    val cachedIds: Set<String> = emptySet(),
    val errorMessage: String? = null
)

enum class LinerVisualStyle {
    LINE_WITH_DOT,
    WORD_HIGHLIGHT
}

enum class LinerTone {
    AUTO_THEME,
    AMBER_GOLD,
    COBALT_BLUE,
    EMERALD_TEAL,
    MONOCHROME
}

enum class NeuralComputeMode {
    BALANCED,
    FAST,
    TURBO
}

enum class NeuralAccelProvider {
    CPU,
    XNNPACK,
    NNAPI_GPU
}

data class ReaderPreferences(
    val layoutMode: PdfLayoutMode = PdfLayoutMode.SCROLL,
    val colorMode: PdfColorMode = PdfColorMode.ORIGINAL,
    val appDarkTheme: Boolean = false,
    val appThemeMode: AppThemeMode = AppThemeMode.LIGHT,
    val ttsBackendMode: TtsBackendMode = TtsBackendMode.DEVICE_PREFERRED,
    val preferredDeviceEnginePackage: String = "",
    val selectedRawVoiceName: String = "",
    val selectedNeuralVoiceId: String = "",
    val selectedNeuralSpeakerId: Int = 0,
    val neuralComputeMode: NeuralComputeMode = NeuralComputeMode.FAST,
    val neuralAccelProvider: NeuralAccelProvider = NeuralAccelProvider.CPU,
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val showLiveCaption: Boolean = true,
    val autoFollowLiner: Boolean = true,
    val phraseModeEnabled: Boolean = true,
    val linerStyle: LinerVisualStyle = LinerVisualStyle.LINE_WITH_DOT,
    val linerTone: LinerTone = LinerTone.AUTO_THEME,
    val linerStrength: Float = 0.72f,
    val showWordSpeed: Boolean = false,
    val timingSyncMultiplier: Float = 1.0f,
    val selectedAmbientTrackId: String = "",
    val ambientVolume: Float = 0.35f,
    val allowedTreeUris: Set<String> = emptySet(),
    val tapWordForDictionary: Boolean = false
)
