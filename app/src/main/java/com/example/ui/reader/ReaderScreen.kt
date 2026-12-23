package com.example.ui.reader

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.dictionary.EnglishLemmatizer
import com.example.data.model.LinerTone
import com.example.data.model.LinerVisualStyle
import com.example.data.model.PdfColorMode
import com.example.data.model.PdfLayoutMode
import com.example.data.model.PdfLine
import com.example.data.model.TtsBackendMode
import com.example.tts.NeuralVoiceCatalog
import com.example.tts.TtsPlaybackState
import com.example.ui.theme.EditorialCobalt
import com.example.ui.theme.LinerAmberDark
import com.example.ui.theme.LinerAmberLight
import com.example.ui.theme.LuminousIndigo
import com.example.ui.theme.NewsreaderFontFamily
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PaperSurface
import com.example.ui.theme.PitchBlackBackground
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Foreground audio service works even if notification permission is declined */ }

    val ensureNotificationPermission = remember(context) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    BackHandler { onBack() }

    val isDarkInk = state.preferences.colorMode == PdfColorMode.DARK_INK ||
        state.preferences.colorMode == PdfColorMode.PITCH_BLACK
    val isPitchBlack = state.preferences.colorMode == PdfColorMode.PITCH_BLACK
    val canvasBackground = when (state.preferences.colorMode) {
        PdfColorMode.PITCH_BLACK -> PitchBlackBackground
        PdfColorMode.DARK_INK -> ObsidianBackground
        PdfColorMode.SEPIA -> MaterialTheme.colorScheme.surfaceVariant
        PdfColorMode.ORIGINAL -> MaterialTheme.colorScheme.background
    }

    val activeVoiceLabel = remember(
        state.preferences.ttsBackendMode,
        state.preferences.selectedNeuralVoiceId,
        state.preferences.selectedRawVoiceName,
        state.ttsState.offlineVoices,
        state.ttsState.engineLabel
    ) {
        if (state.preferences.ttsBackendMode == TtsBackendMode.NEURAL_MODEL) {
            val neural = NeuralVoiceCatalog.findById(state.preferences.selectedNeuralVoiceId)
            if (neural != null) {
                "${neural.accentTag} • ${neural.displayName}"
            } else {
                "Neural Voices"
            }
        } else if (state.preferences.selectedRawVoiceName.isNotBlank()) {
            state.ttsState.offlineVoices.firstOrNull {
                it.voiceName == state.preferences.selectedRawVoiceName
            }?.displayLabel ?: state.ttsState.engineLabel
        } else {
            state.ttsState.engineLabel
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        val doc = state.document
        when {
            state.isLoading -> {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }

            state.errorMessage != null || doc == null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = state.errorMessage ?: "Unable to load PDF.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onBack)
                    ) {
                        Text(
                            text = stringResource(R.string.back_to_library),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            else -> {
                var zoomScale by remember { mutableFloatStateOf(1f) }
                var panX by remember { mutableFloatStateOf(0f) }

                val pageCount = doc.pageCount.coerceAtLeast(1)
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = state.currentPageIndex.coerceIn(0, pageCount - 1)
                )
                val pagerState = rememberPagerState(
                    initialPage = state.currentPageIndex.coerceIn(0, pageCount - 1),
                    pageCount = { pageCount }
                )

                LaunchedEffect(state.preferences.layoutMode) {
                    if (state.preferences.layoutMode == PdfLayoutMode.SCROLL) {
                        snapshotFlow { listState.firstVisibleItemIndex }
                            .distinctUntilChanged()
                            .collect { idx -> viewModel.onVisiblePageChanged(idx) }
                    } else {
                        snapshotFlow { pagerState.currentPage }
                            .distinctUntilChanged()
                            .collect { idx -> viewModel.onVisiblePageChanged(idx) }
                    }
                }

                val activeTtsPage = state.ttsState.activePageIndex
                val activeTtsLine = state.ttsState.activeLineIndex
                val isPlaying = state.ttsState.playbackState == TtsPlaybackState.PLAYING

                LaunchedEffect(
                    activeTtsPage,
                    activeTtsLine,
                    isPlaying,
                    state.preferences.layoutMode,
                    state.preferences.autoFollowLiner
                ) {
                    if (isPlaying && state.preferences.autoFollowLiner) {
                        if (state.preferences.layoutMode == PdfLayoutMode.PAGE_BY_PAGE) {
                            if (pagerState.currentPage != activeTtsPage && activeTtsPage in 0 until pageCount) {
                                pagerState.animateScrollToPage(activeTtsPage)
                            }
                        } else if (activeTtsPage in 0 until pageCount) {
                            val pageData = state.pageTextMap[activeTtsPage]
                            val lineTop = pageData?.lines?.getOrNull(activeTtsLine)?.topFraction ?: 0f
                            val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                it.index == activeTtsPage
                            }
                            if (visibleItem == null) {
                                listState.animateScrollToItem(activeTtsPage)
                            } else {
                                val linePixelY = visibleItem.offset + (visibleItem.size * lineTop)
                                val viewportHeight = listState.layoutInfo.viewportSize.height
                                if (linePixelY < viewportHeight * 0.16f || linePixelY > viewportHeight * 0.62f) {
                                    val desiredOffset = (visibleItem.size * lineTop - viewportHeight * 0.28f)
                                        .roundToInt()
                                        .coerceAtLeast(0)
                                    listState.animateScrollToItem(activeTtsPage, desiredOffset)
                                }
                            }
                        }
                    }
                }

                val pageColorFilter = remember(state.preferences.colorMode) {
                    buildPdfColorFilter(state.preferences.colorMode)
                }

                val activePageForLiner = if (state.ttsState.playbackState != TtsPlaybackState.IDLE) {
                    state.ttsState.activePageIndex
                } else {
                    state.selectedLinePageIndex
                }
                val activeLineForLiner = if (state.ttsState.playbackState != TtsPlaybackState.IDLE) {
                    state.ttsState.activeLineIndex
                } else {
                    state.selectedLineIndex
                }

                val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
                    val nextZoom = (zoomScale * zoomChange).coerceIn(1f, 2.8f)
                    zoomScale = nextZoom
                    panX = if (nextZoom > 1.02f) {
                        (panX + panChange.x).coerceIn(-450f, 450f)
                    } else {
                        0f
                    }
                }

                val density = LocalDensity.current

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(
                            state = transformableState,
                            canPan = { zoomScale > 1.02f },
                            lockRotationOnZoomPan = true
                        )
                ) {
                    val containerWidthPx = with(density) { maxWidth.toPx().roundToInt() }
                    val targetRenderWidth = containerWidthPx.coerceIn(720, 1120)

                    if (state.preferences.layoutMode == PdfLayoutMode.SCROLL) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panX
                                },
                            contentPadding = PaddingValues(
                                top = 92.dp,
                                bottom = 210.dp,
                                start = 10.dp,
                                end = 10.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            items(
                                count = pageCount,
                                key = { it },
                                contentType = { "pdf_page" }
                            ) { pageIndex ->
                                val pageBitmap = state.pageBitmaps[pageIndex]
                                LaunchedEffect(pageIndex, pageBitmap == null) {
                                    if (pageBitmap == null || pageBitmap.isRecycled) {
                                        viewModel.ensurePageLoaded(pageIndex, targetRenderWidth)
                                    }
                                }
                                val pageText = state.pageTextMap[pageIndex]
                                val aspect = state.pageAspectRatios[pageIndex] ?: pageText?.aspectRatio ?: 0.7727f

                                PdfPageCard(
                                    pageIndex = pageIndex,
                                    aspectRatio = aspect,
                                    bitmap = pageBitmap,
                                    lines = pageText?.lines.orEmpty(),
                                    hasLoadedText = pageText != null,
                                    colorFilter = pageColorFilter,
                                    isDarkInk = isDarkInk,
                                    isPitchBlack = isPitchBlack,
                                    activeLine = if (activePageForLiner == pageIndex) {
                                        pageText?.lines?.getOrNull(activeLineForLiner)
                                    } else {
                                        null
                                    },
                                    isPlaying = isPlaying,
                                    speechRate = state.preferences.speechRate,
                                    timingSyncMultiplier = state.preferences.timingSyncMultiplier,
                                    linerStyle = state.preferences.linerStyle,
                                    linerTone = state.preferences.linerTone,
                                    linerStrength = state.preferences.linerStrength,
                                    showWordSpeed = state.preferences.showWordSpeed,
                                    charStart = if (activePageForLiner == pageIndex) state.ttsState.activeCharStart else 0,
                                    charEnd = if (activePageForLiner == pageIndex) state.ttsState.activeCharEnd else 0,
                                    hasWordRangeTracking = if (activePageForLiner == pageIndex) state.ttsState.hasWordRangeTracking else false,
                                    highlightedWord = state.highlightedDictWord?.takeIf { it.pageIndex == pageIndex },
                                    tapWordForDictionary = state.preferences.tapWordForDictionary,
                                    onTapLine = { lineIdx -> viewModel.onLineTapped(pageIndex, lineIdx) },
                                    onLookupWord = { word, sourceLine, wordRange, highlight ->
                                        viewModel.lookupWordInDictionary(
                                            rawWord = word,
                                            contextLineText = sourceLine.text,
                                            highlight = highlight,
                                            sourceLine = sourceLine,
                                            wordCharRangeInLine = wordRange
                                        )
                                    },
                                    onTapBlank = { viewModel.toggleChrome() },
                                    onDoubleTap = {
                                        zoomScale = if (zoomScale > 1.2f) 1f else 1.75f
                                        if (zoomScale == 1f) panX = 0f
                                    }
                                )
                            }
                        }
                    } else {
                        HorizontalPager(
                            state = pagerState,
                            key = { it },
                            beyondViewportPageCount = 1,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panX
                                },
                            contentPadding = PaddingValues(
                                top = 84.dp,
                                bottom = 190.dp,
                                start = 12.dp,
                                end = 12.dp
                            ),
                            pageSpacing = 14.dp
                        ) { pageIndex ->
                            val pageBitmap = state.pageBitmaps[pageIndex]
                            LaunchedEffect(pageIndex, pageBitmap == null) {
                                if (pageBitmap == null || pageBitmap.isRecycled) {
                                    viewModel.ensurePageLoaded(pageIndex, targetRenderWidth)
                                }
                            }
                            val pageText = state.pageTextMap[pageIndex]
                            val aspect = state.pageAspectRatios[pageIndex] ?: pageText?.aspectRatio ?: 0.7727f

                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                PdfPageCard(
                                    pageIndex = pageIndex,
                                    aspectRatio = aspect,
                                    bitmap = state.pageBitmaps[pageIndex],
                                    lines = pageText?.lines.orEmpty(),
                                    hasLoadedText = pageText != null,
                                    colorFilter = pageColorFilter,
                                    isDarkInk = isDarkInk,
                                    isPitchBlack = isPitchBlack,
                                    activeLine = if (activePageForLiner == pageIndex) {
                                        pageText?.lines?.getOrNull(activeLineForLiner)
                                    } else {
                                        null
                                    },
                                    isPlaying = isPlaying,
                                    speechRate = state.preferences.speechRate,
                                    timingSyncMultiplier = state.preferences.timingSyncMultiplier,
                                    linerStyle = state.preferences.linerStyle,
                                    linerTone = state.preferences.linerTone,
                                    linerStrength = state.preferences.linerStrength,
                                    showWordSpeed = state.preferences.showWordSpeed,
                                    charStart = if (activePageForLiner == pageIndex) state.ttsState.activeCharStart else 0,
                                    charEnd = if (activePageForLiner == pageIndex) state.ttsState.activeCharEnd else 0,
                                    hasWordRangeTracking = if (activePageForLiner == pageIndex) state.ttsState.hasWordRangeTracking else false,
                                    highlightedWord = state.highlightedDictWord?.takeIf { it.pageIndex == pageIndex },
                                    tapWordForDictionary = state.preferences.tapWordForDictionary,
                                    onTapLine = { lineIdx -> viewModel.onLineTapped(pageIndex, lineIdx) },
                                    onLookupWord = { word, sourceLine, wordRange, highlight ->
                                        viewModel.lookupWordInDictionary(
                                            rawWord = word,
                                            contextLineText = sourceLine.text,
                                            highlight = highlight,
                                            sourceLine = sourceLine,
                                            wordCharRangeInLine = wordRange
                                        )
                                    },
                                    onTapBlank = { viewModel.toggleChrome() },
                                    onDoubleTap = {
                                        zoomScale = if (zoomScale > 1.2f) 1f else 1.75f
                                        if (zoomScale == 1f) panX = 0f
                                    }
                                )
                            }
                        }
                    }
                }

                // Top Floating Toolbar
                AnimatedVisibility(
                    visible = state.showChrome || isPlaying,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    ReaderTopToolbar(
                        title = doc.title,
                        currentPage = state.currentPageIndex + 1,
                        totalPages = doc.pageCount,
                        layoutMode = state.preferences.layoutMode,
                        colorMode = state.preferences.colorMode,
                        onBack = onBack,
                        onPagePillClick = { viewModel.openPageScrubber(true) },
                        onToggleLayout = { viewModel.toggleLayoutMode() },
                        onCycleColorMode = { viewModel.cycleColorMode() }
                    )
                }

                // Bottom Audiobook Player Dock + Live Caption Strip
                AnimatedVisibility(
                    visible = state.showChrome ||
                        state.ttsState.playbackState != TtsPlaybackState.IDLE ||
                        state.ambientState.isPlaying,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    ReaderBottomPlayerDock(
                        ttsPlaybackState = state.ttsState.playbackState,
                        activeLineKey = "${state.ttsState.activePageIndex}:${state.ttsState.activeLineIndex}:${state.ttsState.activeLineText}",
                        activeLineText = state.ttsState.activeLineText,
                        activePhraseText = state.ttsState.activePhraseText,
                        charStart = state.ttsState.activeCharStart,
                        charEnd = state.ttsState.activeCharEnd,
                        hasWordRangeTracking = state.ttsState.hasWordRangeTracking,
                        showLiveCaption = state.preferences.showLiveCaption,
                        showWordSpeed = state.preferences.showWordSpeed,
                        linerTone = state.preferences.linerTone,
                        isDarkInk = isDarkInk,
                        voiceLabel = activeVoiceLabel,
                        speechRate = state.preferences.speechRate,
                        timingSyncMultiplier = state.preferences.timingSyncMultiplier,
                        isAmbientActive = state.ambientState.isPlaying || state.ambientState.isLoading,
                        ttsError = state.ttsState.errorMessage,
                        onDismissTtsError = viewModel::clearTtsError,
                        showRecenter = isPlaying && state.currentPageIndex != activeTtsPage,
                        onRecenter = {
                            scope.launch {
                                if (state.preferences.layoutMode == PdfLayoutMode.SCROLL) {
                                    listState.animateScrollToItem(activeTtsPage)
                                } else {
                                    pagerState.animateScrollToPage(activeTtsPage)
                                }
                            }
                        },
                        onPlayPause = {
                            ensureNotificationPermission()
                            viewModel.togglePlayPause()
                        },
                        onPreviousLine = { viewModel.stepPreviousLine() },
                        onNextLine = { viewModel.stepNextLine() },
                        onOpenVoiceStudio = { viewModel.openVoiceSheet(true) },
                        onOpenAmbientStudio = { viewModel.openAmbientSheet(true) },
                        onCycleSpeed = { viewModel.cycleSpeechSpeed() },
                        onRateChange = viewModel::updateSpeechRate,
                        onLookupCaptionWord = { word, lineText ->
                            viewModel.lookupWordInDictionary(word, lineText, null)
                        }
                    )
                }

                if (state.isVoiceSheetOpen) {
                    VoiceStudioSheet(
                        neuralCatalog = viewModel.neuralCatalog,
                        neuralDownloadStates = state.neuralDownloadStates,
                        availableEngines = state.ttsState.availableEngines,
                        activeEnginePackage = state.ttsState.activeEnginePackage,
                        offlineVoices = state.ttsState.offlineVoices,
                        isLoadingDeviceVoices = state.ttsState.isLoadingVoices,
                        engineLabel = state.ttsState.engineLabel,
                        boostReport = state.ttsState.boostReport,
                        ttsError = state.ttsState.errorMessage,
                        onDismissTtsError = viewModel::clearTtsError,
                        preferences = state.preferences,
                        onSelectBackendMode = viewModel::setTtsBackendMode,
                        onSelectPreferredEngine = viewModel::selectPreferredDeviceEngine,
                        onSelectDefaultDeviceVoice = viewModel::selectDefaultDeviceVoice,
                        onSelectRawVoice = viewModel::selectRawDeviceVoice,
                        onPreviewDeviceVoice = viewModel::previewDeviceVoice,
                        onDownloadNeuralVoice = viewModel::downloadNeuralVoice,
                        onRepairNeuralVoice = viewModel::repairNeuralVoice,
                        onCancelNeuralDownload = viewModel::cancelNeuralDownload,
                        onDeleteNeuralVoice = viewModel::deleteNeuralVoice,
                        onSelectNeuralVoice = { spec, speakerId -> viewModel.selectNeuralVoice(spec, speakerId) },
                        onPreviewNeuralVoice = { spec, speakerId -> viewModel.previewNeuralVoice(spec, speakerId) },
                        onSelectNeuralComputeMode = viewModel::setNeuralComputeMode,
                        onSelectNeuralAccelProvider = viewModel::setNeuralAccelProvider,
                        onRateChange = viewModel::updateSpeechRate,
                        onPitchChange = viewModel::updateSpeechPitch,
                        onToggleLiveCaption = viewModel::toggleLiveCaption,
                        onToggleAutoFollow = viewModel::toggleAutoFollowLiner,
                        onTogglePhraseMode = viewModel::togglePhraseMode,
                        onSelectLinerStyle = viewModel::setLinerStyle,
                        onSelectLinerTone = viewModel::setLinerTone,
                        onLinerStrengthChange = viewModel::updateLinerStrength,
                        onToggleShowWordSpeed = viewModel::toggleShowWordSpeed,
                        onTimingSyncChange = viewModel::updateTimingSyncMultiplier,
                        onOpenSystemTtsSettings = {
                            runCatching {
                                context.startActivity(viewModel.getSystemTtsSettingsIntent())
                            }
                        },
                        onInstallMoreVoices = {
                            runCatching {
                                context.startActivity(viewModel.getInstallOfflineVoicesIntent())
                            }
                        },
                        onDismiss = { viewModel.openVoiceSheet(false) }
                    )
                }

                if (state.isAmbientSheetOpen) {
                    AmbientSoundSheet(
                        ambientState = state.ambientState,
                        onToggleTrack = { spec ->
                            ensureNotificationPermission()
                            viewModel.toggleAmbientTrack(spec)
                        },
                        onStopAmbient = viewModel::stopAmbient,
                        onVolumeChange = viewModel::setAmbientVolume,
                        onDeleteCached = viewModel::deleteCachedAmbient,
                        onDismissError = viewModel::clearAmbientError,
                        onDismiss = { viewModel.openAmbientSheet(false) }
                    )
                }

                if (state.isPageScrubberOpen) {
                    PageScrubberSheet(
                        currentPage = state.currentPageIndex,
                        pageCount = doc.pageCount,
                        onSelectPage = { target ->
                            viewModel.jumpToPage(target)
                            scope.launch {
                                if (state.preferences.layoutMode == PdfLayoutMode.SCROLL) {
                                    listState.scrollToItem(target)
                                } else {
                                    pagerState.scrollToPage(target)
                                }
                            }
                        },
                        onDismiss = { viewModel.openPageScrubber(false) }
                    )
                }

                if (state.dictionaryState.isOpen) {
                    DictionarySheet(
                        state = state.dictionaryState,
                        tapWordForDictionary = state.preferences.tapWordForDictionary,
                        onQueryChange = viewModel::updateDictionarySearchQuery,
                        onLookupWord = { word ->
                            viewModel.lookupWordInDictionary(word, null, null)
                        },
                        onPronounceWord = viewModel::pronounceDictionaryWord,
                        onToggleTapWordMode = viewModel::setTapWordForDictionary,
                        onDismiss = viewModel::dismissDictionary
                    )
                }
            }
        }
    }
}

private fun resolveLinerColor(tone: LinerTone, isDarkInk: Boolean): Color {
    return when (tone) {
        LinerTone.AUTO_THEME -> if (isDarkInk) LuminousIndigo else EditorialCobalt
        LinerTone.AMBER_GOLD -> if (isDarkInk) LinerAmberDark else LinerAmberLight
        LinerTone.COBALT_BLUE -> Color(0xFF3366CC)
        LinerTone.EMERALD_TEAL -> Color(0xFF0E9F83)
        LinerTone.MONOCHROME -> if (isDarkInk) Color(0xFFE2E6EE) else Color(0xFF20252E)
    }
}

@Composable
private fun PdfPageCard(
    pageIndex: Int,
    aspectRatio: Float,
    bitmap: Bitmap?,
    lines: List<PdfLine>,
    hasLoadedText: Boolean,
    colorFilter: ColorFilter?,
    isDarkInk: Boolean,
    isPitchBlack: Boolean,
    activeLine: PdfLine?,
    isPlaying: Boolean,
    speechRate: Float,
    timingSyncMultiplier: Float,
    linerStyle: LinerVisualStyle,
    linerTone: LinerTone,
    linerStrength: Float,
    showWordSpeed: Boolean,
    charStart: Int,
    charEnd: Int,
    hasWordRangeTracking: Boolean,
    highlightedWord: DictionaryWordHighlight?,
    tapWordForDictionary: Boolean,
    onTapLine: (Int) -> Unit,
    onLookupWord: (String, PdfLine, IntRange, DictionaryWordHighlight) -> Unit,
    onTapBlank: () -> Unit,
    onDoubleTap: () -> Unit
) {
    val safeAspect = aspectRatio.coerceIn(0.45f, 1.8f)

    val wordSpans = remember(activeLine, showWordSpeed) {
        if (activeLine == null || !showWordSpeed) emptyList() else buildWordSpans(activeLine)
    }

    var fallbackWordIdx by remember(activeLine?.pageIndex, activeLine?.lineIndex, showWordSpeed) {
        mutableIntStateOf(0)
    }

    LaunchedEffect(
        activeLine?.pageIndex,
        activeLine?.lineIndex,
        showWordSpeed,
        hasWordRangeTracking,
        if (hasWordRangeTracking) charStart else -1,
        if (hasWordRangeTracking) charEnd else -1,
        isPlaying,
        speechRate,
        timingSyncMultiplier,
        wordSpans
    ) {
        if (!showWordSpeed || activeLine == null || wordSpans.isEmpty()) {
            fallbackWordIdx = 0
            return@LaunchedEffect
        }
        if (hasWordRangeTracking && charEnd > charStart) {
            val matched = wordSpans.indexOfFirst { span ->
                charStart < span.endChar && charEnd > span.startChar
            }
            if (matched >= 0) {
                fallbackWordIdx = matched
            }
            return@LaunchedEffect
        }
        if (!isPlaying) {
            fallbackWordIdx = 0
            return@LaunchedEffect
        }

        // Only run word-level fallback stepping if user opted into Word Speed Marker
        fallbackWordIdx = 0
        val effectiveRate = (speechRate * timingSyncMultiplier).coerceIn(0.40f, 2.50f)
        for (idx in 1 until wordSpans.size) {
            val wordLen = (wordSpans[idx - 1].endChar - wordSpans[idx - 1].startChar).coerceAtLeast(2)
            val wordMs = ((wordLen * 56f + 85f) / effectiveRate).toLong().coerceIn(95L, 700L)
            delay(wordMs)
            fallbackWordIdx = idx
        }
    }

    val activeWord = remember(
        showWordSpeed,
        wordSpans,
        charStart,
        charEnd,
        hasWordRangeTracking,
        fallbackWordIdx
    ) {
        if (!showWordSpeed || wordSpans.isEmpty()) {
            null
        } else if (hasWordRangeTracking && charEnd > charStart) {
            wordSpans.firstOrNull { span ->
                charStart < span.endChar && charEnd > span.startChar
            } ?: wordSpans[fallbackWordIdx.coerceIn(0, wordSpans.lastIndex)]
        } else {
            wordSpans[fallbackWordIdx.coerceIn(0, wordSpans.lastIndex)]
        }
    }

    // Smooth Draw-phase active line Animatables
    val lineLeftAnim = remember { Animatable(0f) }
    val lineRightAnim = remember { Animatable(0f) }
    val lineTopAnim = remember { Animatable(0f) }
    val lineBottomAnim = remember { Animatable(0f) }
    var hadPreviousLine by remember(pageIndex) { mutableStateOf(false) }

    LaunchedEffect(activeLine?.pageIndex, activeLine?.lineIndex) {
        val line = activeLine
        if (line == null) {
            hadPreviousLine = false
            return@LaunchedEffect
        }
        if (!hadPreviousLine) {
            hadPreviousLine = true
            lineLeftAnim.snapTo(line.leftFraction)
            lineRightAnim.snapTo(line.rightFraction)
            lineTopAnim.snapTo(line.topFraction)
            lineBottomAnim.snapTo(line.bottomFraction)
        } else {
            val lineGlide = tween<Float>(durationMillis = 125, easing = FastOutSlowInEasing)
            launch { lineLeftAnim.animateTo(line.leftFraction, lineGlide) }
            launch { lineRightAnim.animateTo(line.rightFraction, lineGlide) }
            launch { lineTopAnim.animateTo(line.topFraction, lineGlide) }
            launch { lineBottomAnim.animateTo(line.bottomFraction, lineGlide) }
        }
    }

    // Optional Draw-phase word Animatables (active only when showWordSpeed is enabled)
    val wordLeftAnim = remember { Animatable(0f) }
    val wordRightAnim = remember { Animatable(0f) }
    val wordTopAnim = remember { Animatable(0f) }
    val wordBottomAnim = remember { Animatable(0f) }
    var hadPreviousWord by remember(pageIndex) { mutableStateOf(false) }

    LaunchedEffect(
        showWordSpeed,
        activeLine?.pageIndex,
        activeLine?.lineIndex,
        activeWord?.startChar,
        activeWord?.endChar
    ) {
        val line = activeLine
        val word = activeWord
        if (!showWordSpeed || line == null || word == null) {
            hadPreviousWord = false
            return@LaunchedEffect
        }
        if (!hadPreviousWord) {
            hadPreviousWord = true
            wordLeftAnim.snapTo(word.leftFraction)
            wordRightAnim.snapTo(word.rightFraction)
            wordTopAnim.snapTo(line.topFraction)
            wordBottomAnim.snapTo(line.bottomFraction)
        } else {
            val glideSpec = tween<Float>(durationMillis = 85, easing = FastOutSlowInEasing)
            launch { wordLeftAnim.animateTo(word.leftFraction, glideSpec) }
            launch { wordRightAnim.animateTo(word.rightFraction, glideSpec) }
            launch { wordTopAnim.animateTo(line.topFraction, glideSpec) }
            launch { wordBottomAnim.animateTo(line.bottomFraction, glideSpec) }
        }
    }

    val linerColor = resolveLinerColor(linerTone, isDarkInk)
    val strength = linerStrength.coerceIn(0.30f, 1.00f)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 780.dp)
            .aspectRatio(safeAspect)
            .testTag("pdf_page_$pageIndex"),
        shape = RoundedCornerShape(10.dp),
        color = when {
            isPitchBlack -> PitchBlackBackground
            isDarkInk -> ObsidianBackground
            else -> PaperSurface
        },
        shadowElevation = if (isDarkInk) 0.dp else 4.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(
                alpha = when {
                    isPitchBlack -> 0.25f
                    isDarkInk -> 0.45f
                    else -> 0.35f
                }
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(lines, tapWordForDictionary) {
                    detectTapGestures(
                        onDoubleTap = { onDoubleTap() },
                        onLongPress = { offset ->
                            if (lines.isNotEmpty()) {
                                val normX = (offset.x / size.width).coerceIn(0f, 1f)
                                val normY = (offset.y / size.height).coerceIn(0f, 1f)
                                val resolved = resolveWordAtPoint(pageIndex, lines, normX, normY)
                                if (resolved != null) {
                                    onLookupWord(resolved.word, resolved.line, resolved.wordCharRange, resolved.highlight)
                                }
                            }
                        },
                        onTap = { offset ->
                            if (lines.isEmpty()) {
                                onTapBlank()
                            } else {
                                val normX = (offset.x / size.width).coerceIn(0f, 1f)
                                val normY = (offset.y / size.height).coerceIn(0f, 1f)
                                if (tapWordForDictionary) {
                                    val resolved = resolveWordAtPoint(pageIndex, lines, normX, normY)
                                    if (resolved != null) {
                                        onLookupWord(resolved.word, resolved.line, resolved.wordCharRange, resolved.highlight)
                                    } else {
                                        onTapBlank()
                                    }
                                } else {
                                    val hit = findLineAtPoint(lines, normX, normY)
                                    if (hit != null) {
                                        onTapLine(hit.lineIndex)
                                    } else {
                                        onTapBlank()
                                    }
                                }
                            }
                        }
                    )
                }
        ) {
            val imageBitmap = remember(bitmap) {
                bitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
            }
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "PDF Page ${pageIndex + 1}",
                    contentScale = ContentScale.FillBounds,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val skeletonTint = if (isDarkInk) {
                        Color.White.copy(alpha = 0.06f)
                    } else {
                        Color.Black.copy(alpha = 0.05f)
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val padX = size.width * 0.11f
                        val startY = size.height * 0.14f
                        val stepY = size.height * 0.055f
                        for (row in 0..10) {
                            val y = startY + row * stepY
                            val endX = if (row % 4 == 3) size.width * 0.64f else size.width - padX
                            drawLine(
                                color = skeletonTint,
                                start = Offset(padX, y),
                                end = Offset(endX, y),
                                strokeWidth = 4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            }

            if (activeLine != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val hPad = 3.dp.toPx()
                    val vPad = 1.5.dp.toPx()

                    val lineLeftX = (lineLeftAnim.value * w - hPad).coerceIn(0f, w)
                    val minLineRightX = (lineLeftX + 12.dp.toPx()).coerceAtMost(w)
                    val lineRightX = (lineRightAnim.value * w + hPad).coerceIn(minLineRightX, w)
                    val lineTopY = (lineTopAnim.value * h - vPad).coerceIn(0f, h)
                    val minLineBottomY = (lineTopY + 6.dp.toPx()).coerceAtMost(h)
                    val lineBottomY = (lineBottomAnim.value * h + vPad).coerceIn(minLineBottomY, h)

                    if (linerStyle == LinerVisualStyle.LINE_WITH_DOT) {
                        // Subtle wash behind active line for clean focus without visual clutter
                        drawRoundRect(
                            color = linerColor.copy(
                                alpha = if (isDarkInk) 0.06f + 0.10f * strength else 0.05f + 0.08f * strength
                            ),
                            topLeft = Offset(lineLeftX, lineTopY),
                            size = Size(lineRightX - lineLeftX, lineBottomY - lineTopY),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )

                        val underlineY = (lineBottomY + 2.dp.toPx()).coerceAtMost(h - 3.dp.toPx())
                        val strokeW = (1.5f + 2.2f * strength).dp.toPx()
                        val dotRadius = (3.4f + 2.2f * strength).dp.toPx()

                        if (showWordSpeed && activeWord != null) {
                            val dotX = ((wordLeftAnim.value + wordRightAnim.value) * 0.5f * w)
                                .coerceIn(lineLeftX, lineRightX)
                            drawLine(
                                color = linerColor.copy(alpha = 0.28f + 0.32f * strength),
                                start = Offset(lineLeftX, underlineY),
                                end = Offset(lineRightX, underlineY),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = linerColor.copy(alpha = 0.65f + 0.35f * strength),
                                start = Offset(lineLeftX, underlineY),
                                end = Offset(dotX, underlineY),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                            drawCircle(
                                color = linerColor.copy(alpha = 0.20f * strength),
                                radius = dotRadius * 1.65f,
                                center = Offset(dotX, underlineY)
                            )
                            drawCircle(
                                color = linerColor,
                                radius = dotRadius,
                                center = Offset(dotX, underlineY)
                            )
                            drawCircle(
                                color = if (isDarkInk) Color(0xFF101216) else Color.White,
                                radius = dotRadius * 0.38f,
                                center = Offset(dotX, underlineY)
                            )
                        } else {
                            // Calm straight line with steady leading circle node (no letter-speed jumping)
                            val dotX = lineLeftX
                            drawLine(
                                color = linerColor.copy(alpha = 0.42f + 0.54f * strength),
                                start = Offset(lineLeftX, underlineY),
                                end = Offset(lineRightX, underlineY),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                            drawCircle(
                                color = linerColor.copy(alpha = 0.20f * strength),
                                radius = dotRadius * 1.65f,
                                center = Offset(dotX, underlineY)
                            )
                            drawCircle(
                                color = linerColor,
                                radius = dotRadius,
                                center = Offset(dotX, underlineY)
                            )
                            drawCircle(
                                color = if (isDarkInk) Color(0xFF101216) else Color.White,
                                radius = dotRadius * 0.38f,
                                center = Offset(dotX, underlineY)
                            )
                        }
                    } else {
                        // WORD_HIGHLIGHT style (respects showWordSpeed toggle)
                        val strokeW = (1.6f + 2.0f * strength).dp.toPx()
                        if (showWordSpeed && activeWord != null) {
                            val wordLeftX = (wordLeftAnim.value * w - hPad).coerceIn(0f, w)
                            val minRightX = (wordLeftX + 6.dp.toPx()).coerceAtMost(w)
                            val wordRightX = (wordRightAnim.value * w + hPad).coerceIn(minRightX, w)
                            val wordTopY = (wordTopAnim.value * h - vPad).coerceIn(0f, h)
                            val minBottomY = (wordTopY + 6.dp.toPx()).coerceAtMost(h)
                            val wordBottomY = (wordBottomAnim.value * h + vPad).coerceIn(minBottomY, h)

                            drawRoundRect(
                                color = linerColor.copy(alpha = 0.14f + 0.22f * strength),
                                topLeft = Offset(wordLeftX, wordTopY),
                                size = Size(wordRightX - wordLeftX, wordBottomY - wordTopY),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                            val underlineY = (wordBottomY + 1.dp.toPx()).coerceAtMost(h - 2.dp.toPx())
                            drawLine(
                                color = linerColor.copy(alpha = 0.65f + 0.35f * strength),
                                start = Offset(wordLeftX, underlineY),
                                end = Offset(wordRightX, underlineY),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                        } else {
                            drawRoundRect(
                                color = linerColor.copy(alpha = 0.12f + 0.18f * strength),
                                topLeft = Offset(lineLeftX, lineTopY),
                                size = Size(lineRightX - lineLeftX, lineBottomY - lineTopY),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                            val underlineY = (lineBottomY + 1.dp.toPx()).coerceAtMost(h - 2.dp.toPx())
                            drawLine(
                                color = linerColor.copy(alpha = 0.60f + 0.38f * strength),
                                start = Offset(lineLeftX, underlineY),
                                end = Offset(lineRightX, underlineY),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            if (highlightedWord != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val padX = 3.dp.toPx()
                    val padY = 2.dp.toPx()
                    val left = (highlightedWord.leftFraction * w - padX).coerceIn(0f, w)
                    val right = (highlightedWord.rightFraction * w + padX).coerceIn(left + 4.dp.toPx(), w)
                    val top = (highlightedWord.topFraction * h - padY).coerceIn(0f, h)
                    val bottom = (highlightedWord.bottomFraction * h + padY).coerceIn(top + 6.dp.toPx(), h)
                    drawRoundRect(
                        color = linerColor.copy(alpha = 0.28f),
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    )
                    drawLine(
                        color = linerColor,
                        start = Offset(left, bottom),
                        end = Offset(right, bottom),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            if (hasLoadedText && lines.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = stringResource(R.string.no_text_layer_notice),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderTopToolbar(
    title: String,
    currentPage: Int,
    totalPages: Int,
    layoutMode: PdfLayoutMode,
    colorMode: PdfColorMode,
    onBack: () -> Unit,
    onPagePillClick: () -> Unit,
    onToggleLayout: () -> Unit,
    onCycleColorMode: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back_to_library)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onPagePillClick)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("reader_page_pill")
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Page $currentPage of $totalPages",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Layout Mode Pill (Scroll vs Page-by-Page)
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggleLayout)
                    .minimumInteractiveComponentSize()
                    .testTag("layout_mode_toggle"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (layoutMode == PdfLayoutMode.SCROLL) {
                            Icons.Filled.ViewAgenda
                        } else {
                            Icons.AutoMirrored.Filled.MenuBook
                        },
                        contentDescription = "Switch layout mode",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (layoutMode == PdfLayoutMode.SCROLL) {
                            stringResource(R.string.mode_scroll)
                        } else {
                            stringResource(R.string.mode_page)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Color Mode Pill (Original -> Dark Ink -> Pitch Black -> Warm Sepia)
            val isDarkPill = colorMode == PdfColorMode.DARK_INK || colorMode == PdfColorMode.PITCH_BLACK
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCycleColorMode)
                    .minimumInteractiveComponentSize()
                    .testTag("color_mode_toggle"),
                shape = RoundedCornerShape(12.dp),
                color = if (isDarkPill) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Contrast,
                        contentDescription = "Switch PDF color mode",
                        modifier = Modifier.size(16.dp),
                        tint = if (isDarkPill) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = when (colorMode) {
                            PdfColorMode.ORIGINAL -> stringResource(R.string.color_original)
                            PdfColorMode.DARK_INK -> stringResource(R.string.color_dark_ink)
                            PdfColorMode.PITCH_BLACK -> stringResource(R.string.color_pitch_black)
                            PdfColorMode.SEPIA -> stringResource(R.string.color_sepia)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderBottomPlayerDock(
    ttsPlaybackState: TtsPlaybackState,
    activeLineKey: String,
    activeLineText: String,
    activePhraseText: String,
    charStart: Int,
    charEnd: Int,
    hasWordRangeTracking: Boolean,
    showLiveCaption: Boolean,
    showWordSpeed: Boolean,
    linerTone: LinerTone,
    isDarkInk: Boolean,
    voiceLabel: String,
    speechRate: Float,
    timingSyncMultiplier: Float,
    isAmbientActive: Boolean,
    ttsError: String?,
    onDismissTtsError: () -> Unit,
    showRecenter: Boolean,
    onRecenter: () -> Unit,
    onPlayPause: () -> Unit,
    onPreviousLine: () -> Unit,
    onNextLine: () -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onOpenAmbientStudio: () -> Unit,
    onCycleSpeed: () -> Unit,
    onRateChange: (Float) -> Unit,
    onLookupCaptionWord: (String, String) -> Unit
) {
    val isPlaying = ttsPlaybackState == TtsPlaybackState.PLAYING
    var showSpeedPopup by remember { mutableStateOf(false) }

    val displayCaption = if (showWordSpeed) {
        activeLineText.ifBlank { activePhraseText }
    } else {
        activePhraseText.ifBlank { activeLineText }
    }

    val captionWordBounds = remember(displayCaption, showWordSpeed) {
        if (!showWordSpeed) {
            emptyList()
        } else {
            val bounds = mutableListOf<Pair<Int, Int>>()
            var i = 0
            while (i < displayCaption.length) {
                while (i < displayCaption.length && displayCaption[i].isWhitespace()) i++
                if (i >= displayCaption.length) break
                val s = i
                while (i < displayCaption.length && !displayCaption[i].isWhitespace()) i++
                bounds.add(s to i)
            }
            bounds
        }
    }

    var captionFallbackIdx by remember(activeLineKey, showWordSpeed) { mutableIntStateOf(0) }
    LaunchedEffect(
        activeLineKey,
        displayCaption,
        showWordSpeed,
        isPlaying,
        hasWordRangeTracking,
        speechRate,
        timingSyncMultiplier,
        captionWordBounds
    ) {
        if (!showWordSpeed || !isPlaying || hasWordRangeTracking || captionWordBounds.isEmpty()) {
            captionFallbackIdx = 0
            return@LaunchedEffect
        }
        captionFallbackIdx = 0
        val effectiveRate = (speechRate * timingSyncMultiplier).coerceIn(0.40f, 2.50f)
        for (idx in 1 until captionWordBounds.size) {
            val wordLen = (captionWordBounds[idx - 1].second - captionWordBounds[idx - 1].first).coerceAtLeast(2)
            val wordMs = ((wordLen * 56f + 85f) / effectiveRate).toLong().coerceIn(95L, 700L)
            delay(wordMs)
            captionFallbackIdx = idx
        }
    }

    val captionAccent = resolveLinerColor(linerTone, isDarkInk)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!ttsError.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onDismissTtsError),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shadowElevation = 4.dp
            ) {
                Text(
                    text = ttsError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        if (showRecenter) {
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onRecenter),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CenterFocusStrong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = stringResource(R.string.follow_liner),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        AnimatedVisibility(visible = showLiveCaption && displayCaption.isNotBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.98f),
                tonalElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = captionAccent
                    )
                    val (effectiveStart, effectiveEnd) = if (!showWordSpeed) {
                        0 to 0
                    } else if (hasWordRangeTracking && charEnd > charStart) {
                        charStart to charEnd
                    } else if (isPlaying && captionWordBounds.isNotEmpty()) {
                        captionWordBounds[captionFallbackIdx.coerceIn(0, captionWordBounds.lastIndex)]
                    } else {
                        0 to 0
                    }
                    val captionAnnotated = buildAnnotatedString {
                        val safeStart = effectiveStart.coerceIn(0, displayCaption.length)
                        val safeEnd = effectiveEnd.coerceIn(safeStart, displayCaption.length)
                        if (showWordSpeed && isPlaying && safeEnd > safeStart) {
                            append(displayCaption.substring(0, safeStart))
                            withStyle(
                                SpanStyle(
                                    color = captionAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            ) {
                                append(displayCaption.substring(safeStart, safeEnd))
                            }
                            append(displayCaption.substring(safeEnd))
                        } else {
                            append(displayCaption)
                        }
                    }
                    var captionLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                    Text(
                        text = captionAnnotated,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { captionLayout = it },
                        modifier = Modifier.pointerInput(displayCaption) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val layout = captionLayout ?: return@detectTapGestures
                                    val idx = layout.getOffsetForPosition(offset)
                                    val word = extractWordAtIndex(displayCaption, idx)
                                    if (!word.isNullOrBlank()) {
                                        onLookupCaptionWord(word, displayCaption)
                                    }
                                },
                                onLongPress = { offset ->
                                    val layout = captionLayout ?: return@detectTapGestures
                                    val idx = layout.getOffsetForPosition(offset)
                                    val word = extractWordAtIndex(displayCaption, idx)
                                    if (!word.isNullOrBlank()) {
                                        onLookupCaptionWord(word, displayCaption)
                                    }
                                }
                            )
                        }
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.98f),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenVoiceStudio)
                        .minimumInteractiveComponentSize()
                        .testTag("voice_studio_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RecordVoiceOver,
                            contentDescription = stringResource(R.string.voice_studio),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = voiceLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onPreviousLine,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("prev_line_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = stringResource(R.string.previous_line)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("play_pause_button"),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) {
                                stringResource(R.string.pause_narration)
                            } else {
                                stringResource(R.string.play_narration)
                            },
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    IconButton(
                        onClick = onNextLine,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("next_line_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = stringResource(R.string.next_line)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenAmbientStudio)
                        .minimumInteractiveComponentSize()
                        .testTag("ambient_sounds_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isAmbientActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Spa,
                            contentDescription = stringResource(R.string.ambient_sounds),
                            modifier = Modifier.size(18.dp),
                            tint = if (isAmbientActive) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                Box {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = onCycleSpeed,
                                onLongClick = { showSpeedPopup = true }
                            )
                            .minimumInteractiveComponentSize()
                            .testTag("speed_pill_button"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (showSpeedPopup) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2gx", speechRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (showSpeedPopup) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }

                    if (showSpeedPopup) {
                        val density = LocalDensity.current
                        val popupOffsetY = with(density) { (-74).dp.roundToPx() }
                        Popup(
                            alignment = Alignment.BottomEnd,
                            offset = IntOffset(0, popupOffsetY),
                            onDismissRequest = { showSpeedPopup = false },
                            properties = PopupProperties(focusable = true)
                        ) {
                            SpeedSliderPopupCard(
                                speechRate = speechRate,
                                onRateChange = onRateChange,
                                onClose = { showSpeedPopup = false }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedSliderPopupCard(
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    onClose: () -> Unit
) {
    val clampedRate = speechRate.coerceIn(0.50f, 2.00f)

    Surface(
        modifier = Modifier
            .width(296.dp)
            .testTag("speed_slider_popup"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 8.dp,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.narration_speed_title),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = String.format(Locale.US, "%.2fx", clampedRate),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = (((clampedRate - 0.05f) * 20f).roundToInt() / 20f).coerceIn(0.50f, 2.00f)
                        onRateChange(next)
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Decrease speed"
                    )
                }

                Slider(
                    value = clampedRate,
                    onValueChange = { raw ->
                        val stepped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.50f, 2.00f)
                        onRateChange(stepped)
                    },
                    valueRange = 0.50f..2.00f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_speed_slider")
                )

                IconButton(
                    onClick = {
                        val next = (((clampedRate + 0.05f) * 20f).roundToInt() / 20f).coerceIn(0.50f, 2.00f)
                        onRateChange(next)
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Increase speed"
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(0.75f, 1.00f, 1.25f, 1.50f, 1.75f).forEach { preset ->
                    val isSelected = abs(clampedRate - preset) < 0.02f
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onRateChange(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2gx", preset),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onClose) {
                    Text(text = "Done")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageScrubberSheet(
    currentPage: Int,
    pageCount: Int,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var sliderValue by remember(currentPage) { mutableFloatStateOf(currentPage.toFloat()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.jump_to_page),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Page ${sliderValue.roundToInt() + 1} of $pageCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (pageCount > 1) {
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    valueRange = 0f..(pageCount - 1).toFloat(),
                    steps = (pageCount - 2).coerceAtLeast(0),
                    onValueChangeFinished = {
                        onSelectPage(sliderValue.roundToInt())
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

private data class ResolvedWordLookup(
    val word: String,
    val line: PdfLine,
    val wordCharRange: IntRange,
    val highlight: DictionaryWordHighlight
)

private fun findLineAtPoint(
    lines: List<PdfLine>,
    normX: Float,
    normY: Float
): PdfLine? {
    return lines.firstOrNull { line ->
        normY in (line.topFraction - 0.014f)..(line.bottomFraction + 0.014f) &&
            normX in (line.leftFraction - 0.016f)..(line.rightFraction + 0.016f)
    } ?: lines.minByOrNull { line ->
        val midY = (line.topFraction + line.bottomFraction) / 2f
        val dy = abs(midY - normY)
        val dx = when {
            normX < line.leftFraction -> line.leftFraction - normX
            normX > line.rightFraction -> normX - line.rightFraction
            else -> 0f
        }
        dy + dx * 0.6f
    }?.takeIf { line ->
        val midY = (line.topFraction + line.bottomFraction) / 2f
        abs(midY - normY) <= 0.032f
    }
}

private fun resolveWordAtPoint(
    pageIndex: Int,
    lines: List<PdfLine>,
    normX: Float,
    normY: Float
): ResolvedWordLookup? {
    val line = findLineAtPoint(lines, normX, normY) ?: return null
    val spans = buildWordSpans(line)
    if (spans.isEmpty()) return null

    val matchedSpan = spans.firstOrNull { span ->
        normX in (span.leftFraction - 0.012f)..(span.rightFraction + 0.012f)
    } ?: spans.minByOrNull { span ->
        val center = (span.leftFraction + span.rightFraction) / 2f
        abs(center - normX)
    }?.takeIf { span ->
        val center = (span.leftFraction + span.rightFraction) / 2f
        abs(center - normX) <= 0.08f
    } ?: return null

    val start = matchedSpan.startChar.coerceIn(0, line.speechText.length)
    val end = matchedSpan.endChar.coerceIn(start, line.speechText.length)
    val rawToken = line.speechText.substring(start, end)
    val cleaned = EnglishLemmatizer.cleanToken(rawToken)
    if (cleaned.isBlank()) return null

    return ResolvedWordLookup(
        word = cleaned,
        line = line,
        wordCharRange = if (end > start) start until end else 0 until 0,
        highlight = DictionaryWordHighlight(
            pageIndex = pageIndex,
            topFraction = line.topFraction,
            bottomFraction = line.bottomFraction,
            leftFraction = matchedSpan.leftFraction,
            rightFraction = matchedSpan.rightFraction
        )
    )
}

private fun extractWordAtIndex(text: String, offset: Int): String? {
    if (text.isEmpty()) return null
    val safeOffset = offset.coerceIn(0, text.lastIndex)
    var start = safeOffset
    var end = safeOffset
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    while (end < text.length && !text[end].isWhitespace()) end++
    if (start >= end) return null
    val cleaned = EnglishLemmatizer.cleanToken(text.substring(start, end))
    return cleaned.takeIf { it.isNotBlank() }
}

private data class PdfWordSpan(
    val startChar: Int,
    val endChar: Int,
    val leftFraction: Float,
    val rightFraction: Float
)

private fun buildWordSpans(line: PdfLine): List<PdfWordSpan> {
    val text = line.speechText
    if (text.isBlank()) return emptyList()
    val boxes = line.charBoxes
    val spans = mutableListOf<PdfWordSpan>()
    var i = 0
    while (i < text.length) {
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length) break
        val start = i
        while (i < text.length && !text[i].isWhitespace()) i++
        val end = i

        val (leftF, rightF) = if (boxes.size > start) {
            val sub = boxes.subList(start, min(end, boxes.size))
            var minL = Float.MAX_VALUE
            var maxR = 0f
            for (b in sub) {
                minL = min(minL, b.leftFraction)
                maxR = max(maxR, b.rightFraction)
            }
            minL.coerceIn(0f, 1f) to maxR.coerceIn(minL, 1f)
        } else {
            val total = text.length.coerceAtLeast(1).toFloat()
            val spanW = (line.rightFraction - line.leftFraction).coerceAtLeast(0.01f)
            val l = line.leftFraction + spanW * (start / total)
            val r = line.leftFraction + spanW * (end / total)
            l.coerceIn(0f, 1f) to r.coerceIn(l, 1f)
        }
        spans.add(PdfWordSpan(start, end, leftF, rightF))
    }
    return spans
}

private fun buildPdfColorFilter(mode: PdfColorMode): ColorFilter? {
    return when (mode) {
        PdfColorMode.ORIGINAL -> null
        PdfColorMode.SEPIA -> ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    1.0f, 0f, 0f, 0f, 0f,
                    0f, 0.94f, 0f, 0f, 0f,
                    0f, 0f, 0.84f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        PdfColorMode.DARK_INK -> {
            val d = 0.28f
            val o = -0.56f
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        d, o, o, 0f, 234f,
                        o, d, o, 0f, 236f,
                        o, o, d, 0f, 241f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        PdfColorMode.PITCH_BLACK -> {
            // Pure #000000 OLED pitch-black paper with crisp high-legibility off-white ink
            val d = 0.18f
            val o = -0.55f
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        d, o, o, 0f, 232f,
                        o, d, o, 0f, 232f,
                        o, o, d, 0f, 236f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }
}
