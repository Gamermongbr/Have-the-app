package com.example.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DeviceOfflineVoice
import com.example.data.model.DeviceTtsEngineInfo
import com.example.data.model.LinerTone
import com.example.data.model.LinerVisualStyle
import com.example.data.model.NeuralAccelProvider
import com.example.data.model.NeuralComputeMode
import com.example.data.model.NeuralDownloadState
import com.example.data.model.NeuralVoiceModelSpec
import com.example.data.model.ReaderPreferences
import com.example.data.model.TtsBackendMode
import com.example.data.model.VoiceAccentFilter
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceStudioSheet(
    neuralCatalog: List<NeuralVoiceModelSpec>,
    neuralDownloadStates: Map<String, NeuralDownloadState>,
    availableEngines: List<DeviceTtsEngineInfo>,
    activeEnginePackage: String,
    offlineVoices: List<DeviceOfflineVoice>,
    isLoadingDeviceVoices: Boolean,
    engineLabel: String,
    boostReport: String,
    ttsError: String?,
    onDismissTtsError: () -> Unit,
    preferences: ReaderPreferences,
    onSelectBackendMode: (TtsBackendMode) -> Unit,
    onSelectPreferredEngine: (String) -> Unit,
    onSelectDefaultDeviceVoice: () -> Unit,
    onSelectRawVoice: (DeviceOfflineVoice) -> Unit,
    onPreviewDeviceVoice: (DeviceOfflineVoice?) -> Unit,
    onDownloadNeuralVoice: (NeuralVoiceModelSpec) -> Unit,
    onRepairNeuralVoice: (NeuralVoiceModelSpec) -> Unit,
    onCancelNeuralDownload: (String) -> Unit,
    onDeleteNeuralVoice: (String) -> Unit,
    onSelectNeuralVoice: (NeuralVoiceModelSpec, Int) -> Unit,
    onPreviewNeuralVoice: (NeuralVoiceModelSpec, Int) -> Unit,
    onSelectNeuralComputeMode: (NeuralComputeMode) -> Unit,
    onSelectNeuralAccelProvider: (NeuralAccelProvider) -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onToggleLiveCaption: (Boolean) -> Unit,
    onToggleAutoFollow: (Boolean) -> Unit,
    onTogglePhraseMode: (Boolean) -> Unit,
    onSelectLinerStyle: (LinerVisualStyle) -> Unit,
    onSelectLinerTone: (LinerTone) -> Unit,
    onLinerStrengthChange: (Float) -> Unit,
    onToggleShowWordSpeed: (Boolean) -> Unit,
    onTimingSyncChange: (Float) -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onInstallMoreVoices: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableStateOf(preferences.ttsBackendMode) }
    var filter by remember { mutableStateOf(VoiceAccentFilter.ALL) }
    var expandedModelId by remember(preferences.selectedNeuralVoiceId) {
        mutableStateOf(preferences.selectedNeuralVoiceId)
    }

    LaunchedEffect(preferences.ttsBackendMode) {
        activeTab = preferences.ttsBackendMode
    }

    val filteredNeuralModels = remember(neuralCatalog, filter) {
        when (filter) {
            VoiceAccentFilter.ALL -> neuralCatalog
            VoiceAccentFilter.AMERICAN -> neuralCatalog.filter { it.accentTag == "US" }
            VoiceAccentFilter.BRITISH -> neuralCatalog.filter { it.accentTag == "UK" }
            VoiceAccentFilter.MALE -> neuralCatalog.filter { it.isMale }
            VoiceAccentFilter.MULTI_SPEAKER -> neuralCatalog.filter { it.isMultiSpeaker }
        }
    }

    val downloadedNeuralModels = remember(filteredNeuralModels, neuralDownloadStates) {
        filteredNeuralModels.filter { spec ->
            neuralDownloadStates[spec.id] is NeuralDownloadState.Downloaded
        }
    }

    val onlineNeuralModels = remember(filteredNeuralModels, neuralDownloadStates) {
        filteredNeuralModels.filter { spec ->
            neuralDownloadStates[spec.id] !is NeuralDownloadState.Downloaded
        }
    }

    val totalDownloadedPacks = remember(neuralCatalog, neuralDownloadStates) {
        neuralCatalog.count { neuralDownloadStates[it.id] is NeuralDownloadState.Downloaded }
    }
    val totalCatalogVoices = remember(neuralCatalog) {
        neuralCatalog.sumOf { it.expectedSpeakers }
    }
    val totalDownloadedVoices = remember(neuralCatalog, neuralDownloadStates) {
        neuralCatalog.sumOf { spec ->
            val st = neuralDownloadStates[spec.id] as? NeuralDownloadState.Downloaded
            st?.speakerCount ?: 0
        }
    }

    val filteredDeviceVoices = remember(offlineVoices, filter) {
        when (filter) {
            VoiceAccentFilter.ALL, VoiceAccentFilter.MULTI_SPEAKER -> offlineVoices
            VoiceAccentFilter.AMERICAN -> offlineVoices.filter { it.accentTag == "US" }
            VoiceAccentFilter.BRITISH -> offlineVoices.filter { it.accentTag == "UK" }
            VoiceAccentFilter.MALE -> offlineVoices.filter { it.isMaleHint }
        }
    }
    val deviceOfflineReadyCount = remember(offlineVoices) {
        offlineVoices.count { it.isOfflineReady }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.voice_studio),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Active Engine: $engineLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!ttsError.isNullOrBlank()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onDismissTtsError),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = ttsError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss error",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Mode Switcher: Device-Preferred TTS Reader vs Downloadable Neural Voices
            item {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_mode_switcher")
                ) {
                    SegmentedButton(
                        selected = activeTab == TtsBackendMode.DEVICE_PREFERRED,
                        onClick = {
                            activeTab = TtsBackendMode.DEVICE_PREFERRED
                            onSelectBackendMode(TtsBackendMode.DEVICE_PREFERRED)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("tab_device_reader")
                    ) {
                        Text(text = stringResource(R.string.device_reader_tab))
                    }
                    SegmentedButton(
                        selected = activeTab == TtsBackendMode.NEURAL_MODEL,
                        onClick = {
                            activeTab = TtsBackendMode.NEURAL_MODEL
                            onSelectBackendMode(TtsBackendMode.NEURAL_MODEL)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("tab_neural_voices")
                    ) {
                        Text(text = stringResource(R.string.neural_voices_tab))
                    }
                }
            }

            // Accent / Voice Filter Row
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val filters = listOf(
                        VoiceAccentFilter.ALL to "All",
                        VoiceAccentFilter.MULTI_SPEAKER to "Multi-Voice Packs",
                        VoiceAccentFilter.AMERICAN to "American (US)",
                        VoiceAccentFilter.BRITISH to "British (UK)",
                        VoiceAccentFilter.MALE to "Male Voices"
                    )
                    items(filters) { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (activeTab == TtsBackendMode.NEURAL_MODEL) {
                // Summary Inventory Card: Downloaded vs Total Packs & Voices
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "$totalDownloadedPacks / ${neuralCatalog.size} Packs Downloaded • $totalDownloadedVoices / $totalCatalogVoices Voices Ready",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (totalDownloadedPacks > 0) {
                                        "Tap your downloaded Kitten TTS Nano pack to pick Otis, Jasper, Leo, Bella, or any voice line by line."
                                    } else {
                                        "Download lightweight Kitten TTS Nano (~25–30 MB) once to unlock fast offline speech."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Neural Engine Boost (CPU loading strength & hardware accelerator)
                item {
                    NeuralEngineBoostCard(
                        computeMode = preferences.neuralComputeMode,
                        accelProvider = preferences.neuralAccelProvider,
                        boostReport = boostReport,
                        onSelectComputeMode = onSelectNeuralComputeMode,
                        onSelectAccelProvider = onSelectNeuralAccelProvider
                    )
                }

                // DEDICATED DOWNLOADED SECTION WITH LINE-BY-LINE VOICES FROM FILE
                if (downloadedNeuralModels.isNotEmpty()) {
                    item {
                        Text(
                            text = "DOWNLOADED ON DEVICE (${downloadedNeuralModels.size} / ${filteredNeuralModels.size} PACKS • $totalDownloadedVoices VOICES READY)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    items(downloadedNeuralModels, key = { "dl_${it.id}" }) { spec ->
                        val downloadState = neuralDownloadStates[spec.id] as? NeuralDownloadState.Downloaded
                        val isPackSelected = preferences.ttsBackendMode == TtsBackendMode.NEURAL_MODEL &&
                            preferences.selectedNeuralVoiceId == spec.id
                        val isExpanded = expandedModelId == spec.id

                        DownloadedNeuralModelCard(
                            spec = spec,
                            downloadState = downloadState ?: NeuralDownloadState.Downloaded(0L, spec.expectedSpeakers),
                            isPackSelected = isPackSelected,
                            selectedSpeakerId = if (isPackSelected) preferences.selectedNeuralSpeakerId else -1,
                            isExpanded = isExpanded,
                            onToggleExpand = {
                                expandedModelId = if (isExpanded) "" else spec.id
                            },
                            onSelectSpeaker = { sid ->
                                expandedModelId = spec.id
                                onSelectNeuralVoice(spec, sid)
                            },
                            onPreviewSpeaker = { sid ->
                                onPreviewNeuralVoice(spec, sid)
                            },
                            onRepair = { onRepairNeuralVoice(spec) },
                            onDelete = { onDeleteNeuralVoice(spec.id) }
                        )
                    }
                }

                if (onlineNeuralModels.isNotEmpty()) {
                    item {
                        Text(
                            text = "ONLINE VOICE PACKS (${onlineNeuralModels.size} AVAILABLE • ${onlineNeuralModels.sumOf { it.expectedSpeakers }} VOICES)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(onlineNeuralModels, key = { "online_${it.id}" }) { spec ->
                        val downloadState = neuralDownloadStates[spec.id] ?: NeuralDownloadState.NotDownloaded
                        OnlineNeuralModelCard(
                            spec = spec,
                            downloadState = downloadState,
                            onDownload = { onDownloadNeuralVoice(spec) },
                            onCancelDownload = { onCancelNeuralDownload(spec.id) }
                        )
                    }
                }
            } else {
                // DEVICE-PREFERRED / DEFAULT TTS ENGINE SECTION
                item {
                    Text(
                        text = "PREFERRED DEVICE TTS ENGINE",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    val isSystemDefaultSelected = preferences.preferredDeviceEnginePackage.isBlank()
                    EngineOptionCard(
                        title = "System Default Reader (Recommended)",
                        subtitle = if (activeEnginePackage.isNotBlank() && isSystemDefaultSelected) {
                            "Follows Android setting ($activeEnginePackage)"
                        } else {
                            "Uses your device's preferred speech reader"
                        },
                        isSelected = isSystemDefaultSelected,
                        onClick = { onSelectPreferredEngine("") }
                    )
                }

                items(availableEngines, key = { it.packageName }) { engine ->
                    val isSelected = preferences.preferredDeviceEnginePackage == engine.packageName
                    EngineOptionCard(
                        title = engine.label,
                        subtitle = if (engine.isSystemDefault) {
                            "${engine.packageName} • System Default"
                        } else {
                            engine.packageName
                        },
                        isSelected = isSelected,
                        onClick = { onSelectPreferredEngine(engine.packageName) }
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenSystemTtsSettings,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("open_system_tts_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.open_tts_settings),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onInstallMoreVoices,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("install_offline_voices_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.install_offline_voices),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "ENGINE VOICES ($deviceOfflineReadyCount Downloaded / ${offlineVoices.size} Total • Showing ${filteredDeviceVoices.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    val isDefaultVoiceSelected = preferences.ttsBackendMode == TtsBackendMode.DEVICE_PREFERRED &&
                        preferences.selectedRawVoiceName.isBlank()
                    DeviceVoiceCard(
                        title = "Engine Default Voice",
                        subtitle = "Natural system-preferred voice",
                        statusTag = "Default",
                        isSelected = isDefaultVoiceSelected,
                        onSelect = onSelectDefaultDeviceVoice,
                        onPreview = { onPreviewDeviceVoice(null) }
                    )
                }

                if (isLoadingDeviceVoices) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.2.dp
                                )
                                Text(
                                    text = "Loading voices from selected TTS engine…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (filteredDeviceVoices.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = if (offlineVoices.isEmpty()) {
                                    "This TTS engine did not expose individual voice profiles yet. You can still use Engine Default Voice above, install voice data, or download Neural Voices."
                                } else {
                                    "No voices match the selected accent filter. Tap All above to view all ${offlineVoices.size} engine voices."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                } else {
                    items(filteredDeviceVoices, key = { it.voiceName }) { voice ->
                        val isSelected = preferences.ttsBackendMode == TtsBackendMode.DEVICE_PREFERRED &&
                            preferences.selectedRawVoiceName == voice.voiceName
                        val dlStatus = if (voice.isOfflineReady) "Downloaded" else "Online Only"
                        DeviceVoiceCard(
                            title = voice.displayLabel,
                            subtitle = "${voice.localeTag} • ${voice.qualityLabel}",
                            statusTag = dlStatus,
                            isSelected = isSelected,
                            onSelect = { onSelectRawVoice(voice) },
                            onPreview = { onPreviewDeviceVoice(voice) }
                        )
                    }
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Reading Pace",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", preferences.speechRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = preferences.speechRate,
                        onValueChange = onRateChange,
                        valueRange = 0.50f..2.00f
                    )

                    if (activeTab == TtsBackendMode.DEVICE_PREFERRED) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Voice Pitch (1.00 = Natural)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = String.format(Locale.US, "%.2f", preferences.speechPitch),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = preferences.speechPitch,
                            onValueChange = onPitchChange,
                            valueRange = 0.85f..1.15f
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Text(
                        text = "LINE EDITOR & PHRASE SYNC",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    LineEditorPreviewCard(
                        style = preferences.linerStyle,
                        tone = preferences.linerTone,
                        strength = preferences.linerStrength,
                        showWordSpeed = preferences.showWordSpeed
                    )

                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("liner_style_selector")
                    ) {
                        SegmentedButton(
                            selected = preferences.linerStyle == LinerVisualStyle.LINE_WITH_DOT,
                            onClick = { onSelectLinerStyle(LinerVisualStyle.LINE_WITH_DOT) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text("Line + Circle")
                        }
                        SegmentedButton(
                            selected = preferences.linerStyle == LinerVisualStyle.WORD_HIGHLIGHT,
                            onClick = { onSelectLinerStyle(LinerVisualStyle.WORD_HIGHLIGHT) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("Word Pill")
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Line Tone",
                            style = MaterialTheme.typography.titleSmall
                        )
                        val autoSwatch = MaterialTheme.colorScheme.primary
                        val tones = listOf(
                            Triple(LinerTone.AUTO_THEME, "Auto", autoSwatch),
                            Triple(LinerTone.AMBER_GOLD, "Amber", Color(0xFFD99018)),
                            Triple(LinerTone.COBALT_BLUE, "Cobalt", Color(0xFF3366CC)),
                            Triple(LinerTone.EMERALD_TEAL, "Teal", Color(0xFF0E9F83)),
                            Triple(LinerTone.MONOCHROME, "Ink", Color(0xFF6B7280))
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(tones) { (tone, label, swatchColor) ->
                                val selected = preferences.linerTone == tone
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onSelectLinerTone(tone) }
                                        .minimumInteractiveComponentSize(),
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) {
                                        swatchColor.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) swatchColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                                .border(0.8.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(8.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) swatchColor else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Lining Strength",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${(preferences.linerStrength * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = preferences.linerStrength,
                        onValueChange = onLinerStrengthChange,
                        valueRange = 0.30f..1.00f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "External TTS Pace Match",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", preferences.timingSyncMultiplier),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = preferences.timingSyncMultiplier,
                        onValueChange = onTimingSyncChange,
                        valueRange = 0.70f..1.40f
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Phrase-Combined Narration",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Pause only at natural phrase ends instead of every line wrap",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.phraseModeEnabled,
                            onCheckedChange = onTogglePhraseMode
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Phrase Caption Bar",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Turn off to cut out the caption bar above the player",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.showLiveCaption,
                            onCheckedChange = onToggleLiveCaption
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Word-by-Word Speed Marker",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Off for calm reading without letter/word speed jumping",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.showWordSpeed,
                            onCheckedChange = onToggleShowWordSpeed
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Follow Active Line",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Automatically scroll & turn pages with narration",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.autoFollowLiner,
                            onCheckedChange = onToggleAutoFollow
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NeuralEngineBoostCard(
    computeMode: NeuralComputeMode,
    accelProvider: NeuralAccelProvider,
    boostReport: String,
    onSelectComputeMode: (NeuralComputeMode) -> Unit,
    onSelectAccelProvider: (NeuralAccelProvider) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("neural_engine_boost_card"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.neural_engine_boost),
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (boostReport.isNotBlank()) {
                        Text(
                            text = boostReport,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.cpu_strength_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_cpu_selector")
                ) {
                    val modes = listOf(
                        NeuralComputeMode.BALANCED to "Balanced",
                        NeuralComputeMode.FAST to "Fast",
                        NeuralComputeMode.TURBO to "Turbo"
                    )
                    modes.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = computeMode == mode,
                            onClick = { onSelectComputeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                            modifier = Modifier.testTag("boost_cpu_${mode.name.lowercase(Locale.US)}")
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.hardware_accel_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_accel_selector")
                ) {
                    val providers = listOf(
                        NeuralAccelProvider.CPU to "CPU",
                        NeuralAccelProvider.XNNPACK to "CPU Boost",
                        NeuralAccelProvider.NNAPI_GPU to "NNAPI GPU"
                    )
                    providers.forEachIndexed { idx, (prov, label) ->
                        SegmentedButton(
                            selected = accelProvider == prov,
                            onClick = { onSelectAccelProvider(prov) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = providers.size),
                            modifier = Modifier.testTag("boost_accel_${prov.name.lowercase(Locale.US)}")
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.boost_hint_copy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DownloadedNeuralModelCard(
    spec: NeuralVoiceModelSpec,
    downloadState: NeuralDownloadState.Downloaded,
    isPackSelected: Boolean,
    selectedSpeakerId: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectSpeaker: (Int) -> Unit,
    onPreviewSpeaker: (Int) -> Unit,
    onRepair: () -> Unit,
    onDelete: () -> Unit
) {
    val totalSpeakers = downloadState.speakerCount.coerceAtLeast(1)
    val sizeMb = downloadState.sizeBytes / (1024f * 1024f)
    val defaultSid = if (isPackSelected) selectedSpeakerId.coerceIn(0, totalSpeakers - 1) else 0

    // Keep line-by-line speaker browsing snappy even for 109 or 904 voice models
    val pageSize = 25
    val totalPages = (totalSpeakers + pageSize - 1) / pageSize
    var pageIdx by remember(spec.id, selectedSpeakerId) {
        mutableIntStateOf((defaultSid / pageSize).coerceIn(0, (totalPages - 1).coerceAtLeast(0)))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (totalSpeakers == 1 || !isPackSelected) {
                    onSelectSpeaker(0)
                } else {
                    onToggleExpand()
                }
            }
            .testTag("downloaded_neural_${spec.id}"),
        shape = RoundedCornerShape(16.dp),
        color = if (isPackSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = if (isPackSelected) 1.5.dp else 1.dp,
            color = if (isPackSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (isPackSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = spec.accentTag,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isPackSelected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = spec.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isPackSelected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Active voice pack",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "Downloaded %d / %d voices from file • %.1f MB",
                            totalSpeakers,
                            totalSpeakers,
                            sizeMb
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (totalSpeakers > 1) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse voices" else "Expand all $totalSpeakers voices"
                        )
                    }
                } else {
                    IconButton(
                        onClick = { onPreviewSpeaker(0) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Preview ${spec.displayName}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(
                    onClick = onRepair,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("repair_neural_${spec.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Re-download & repair ${spec.displayName}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_neural_${spec.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.delete_voice),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (totalSpeakers > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeTag = if (isPackSelected) {
                        val name = downloadState.speakerNames.getOrNull(defaultSid)
                        if (name != null) "Active: Voice ${defaultSid + 1} ($name)" else "Active: Voice ${defaultSid + 1} of $totalSpeakers"
                    } else {
                        "Tap to expand & use any of $totalSpeakers voices"
                    }
                    Text(
                        text = activeTag,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isExpanded) {
                        FilledTonalButton(
                            onClick = onToggleExpand,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("All $totalSpeakers Voices")
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded && totalSpeakers > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    if (totalPages > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(totalPages) { p ->
                                val startNum = p * pageSize + 1
                                val endNum = minOf((p + 1) * pageSize, totalSpeakers)
                                FilterChip(
                                    selected = pageIdx == p,
                                    onClick = { pageIdx = p },
                                    label = { Text("$startNum–$endNum") }
                                )
                            }
                        }
                    }

                    val rangeStart = pageIdx * pageSize
                    val rangeEnd = minOf(rangeStart + pageSize, totalSpeakers)
                    for (sid in rangeStart until rangeEnd) {
                        val isVoiceActive = isPackSelected && selectedSpeakerId == sid
                        val discoveredName = downloadState.speakerNames.getOrNull(sid)
                        val lineTitle = if (!discoveredName.isNullOrBlank()) {
                            "Voice ${sid + 1} • $discoveredName"
                        } else {
                            "Voice ${sid + 1} of $totalSpeakers"
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectSpeaker(sid) }
                                .testTag("neural_speaker_${spec.id}_$sid"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isVoiceActive) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            },
                            border = BorderStroke(
                                width = if (isVoiceActive) 1.2.dp else 0.75.dp,
                                color = if (isVoiceActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = if (isVoiceActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lineTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isVoiceActive) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isVoiceActive) {
                                        Text(
                                            text = "Active Voice",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onPreviewSpeaker(sid) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = "Preview $lineTitle",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineNeuralModelCard(
    spec: NeuralVoiceModelSpec,
    downloadState: NeuralDownloadState,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .testTag("neural_voice_${spec.id}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = spec.accentTag,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${spec.subtitle} • ${spec.expectedSpeakers} ${if (spec.expectedSpeakers == 1) "voice" else "voices"} • ${spec.approxSizeMb} MB",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when (downloadState) {
                    is NeuralDownloadState.Downloading,
                    is NeuralDownloadState.Extracting -> {
                        IconButton(
                            onClick = onCancelDownload,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cancel_download),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is NeuralDownloadState.NotDownloaded,
                    is NeuralDownloadState.Error,
                    is NeuralDownloadState.Downloaded -> {
                        FilledTonalButton(
                            onClick = onDownload,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.download_voice))
                        }
                    }
                }
            }

            when (downloadState) {
                is NeuralDownloadState.Downloading -> {
                    val readMb = downloadState.bytesRead / (1024f * 1024f)
                    val totalMb = downloadState.totalBytes / (1024f * 1024f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = String.format(Locale.US, "Downloading %.1f / %.1f MB…", readMb, totalMb),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is NeuralDownloadState.Extracting -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Unpacking neural voice file & checking voices inside…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is NeuralDownloadState.Error -> {
                    Text(
                        text = downloadState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun LineEditorPreviewCard(
    style: LinerVisualStyle,
    tone: LinerTone,
    strength: Float,
    showWordSpeed: Boolean
) {
    val resolvedColor = when (tone) {
        LinerTone.AUTO_THEME -> MaterialTheme.colorScheme.primary
        LinerTone.AMBER_GOLD -> Color(0xFFE08E0B)
        LinerTone.COBALT_BLUE -> Color(0xFF3366CC)
        LinerTone.EMERALD_TEAL -> Color(0xFF0E9F83)
        LinerTone.MONOCHROME -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Smooth phrase narration without choppy pauses.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                ) {
                    val y = size.height * 0.5f
                    val startX = 8.dp.toPx()
                    val endX = size.width - 4.dp.toPx()
                    if (style == LinerVisualStyle.LINE_WITH_DOT) {
                        val dotX = if (showWordSpeed) size.width * 0.42f else startX
                        val strokeW = (1.6f + 2.2f * strength).dp.toPx()
                        val radius = (3.6f + 2.2f * strength).dp.toPx()
                        drawLine(
                            color = resolvedColor.copy(alpha = 0.30f + 0.55f * strength),
                            start = Offset(startX, y),
                            end = Offset(endX, y),
                            strokeWidth = strokeW,
                            cap = StrokeCap.Round
                        )
                        if (showWordSpeed) {
                            drawLine(
                                color = resolvedColor,
                                start = Offset(startX, y),
                                end = Offset(dotX, y),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                        }
                        drawCircle(
                            color = resolvedColor.copy(alpha = 0.20f * strength),
                            radius = radius * 1.65f,
                            center = Offset(dotX, y)
                        )
                        drawCircle(
                            color = resolvedColor,
                            radius = radius,
                            center = Offset(dotX, y)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = radius * 0.38f,
                            center = Offset(dotX, y)
                        )
                    } else {
                        val pillW = if (showWordSpeed) size.width * 0.24f else size.width * 0.92f
                        drawRoundRect(
                            color = resolvedColor.copy(alpha = 0.14f + 0.22f * strength),
                            topLeft = Offset(startX, y - 5.dp.toPx()),
                            size = Size(pillW, 10.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawLine(
                            color = resolvedColor.copy(alpha = 0.70f + 0.30f * strength),
                            start = Offset(startX, y + 6.dp.toPx()),
                            end = Offset(startX + pillW, y + 6.dp.toPx()),
                            strokeWidth = (1.6f + 2.0f * strength).dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineOptionCard(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Selected TTS engine",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DeviceVoiceCard(
    title: String,
    subtitle: String,
    statusTag: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.RecordVoiceOver,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$subtitle • $statusTag",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onPreview,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Preview $title",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
