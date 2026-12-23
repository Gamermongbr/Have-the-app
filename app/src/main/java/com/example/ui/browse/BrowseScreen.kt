package com.example.ui.browse

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.browse.BookDownloadState
import com.example.data.browse.BookProvider
import com.example.data.browse.BrowseCategory
import com.example.data.browse.OnlineBookItem
import com.example.data.model.AppThemeMode
import com.example.ui.reader.AmbientSoundSheet
import com.example.ui.theme.NewsreaderFontFamily
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel,
    onOpenDocument: (String) -> Unit,
    onRequestThemeChange: (AppThemeMode) -> Unit,
    extraBottomContentPadding: androidx.compose.ui.unit.Dp = 24.dp
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    val saveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val selected = state.selectedBookDetail
        if (uri != null && selected != null) {
            viewModel.exportCopyToPickedUri(selected, uri)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.browse_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                actions = {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        IconButton(
                            onClick = { viewModel.refreshCatalog() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("browse_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.browse_refresh)
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.setSearchActive(!state.isSearchActive) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("browse_search_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (state.isSearchActive) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = stringResource(R.string.browse_search_books)
                        )
                    }

                    IconButton(
                        onClick = { viewModel.openAmbientSheet(true) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("browse_ambient_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Spa,
                            contentDescription = stringResource(R.string.ambient_sounds),
                            tint = if (state.ambientState.isPlaying || state.ambientState.isLoading) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            }
                        )
                    }

                    IconButton(
                        onClick = { onRequestThemeChange(viewModel.nextThemeMode()) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("browse_theme_toggle_button")
                    ) {
                        Icon(
                            imageVector = when (state.preferences.appThemeMode) {
                                AppThemeMode.LIGHT -> Icons.Filled.DarkMode
                                AppThemeMode.DARK -> Icons.Filled.Contrast
                                AppThemeMode.OLED_BLACK -> Icons.Filled.LightMode
                            },
                            contentDescription = stringResource(R.string.toggle_theme),
                            tint = if (state.preferences.appThemeMode == AppThemeMode.OLED_BLACK) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        val density = LocalDensity.current
        val topInset = innerPadding.calculateTopPadding()
        val startInset = innerPadding.calculateStartPadding(layoutDirection)
        val endInset = innerPadding.calculateEndPadding(layoutDirection)
        val fadeDistancePx = with(density) { 44.dp.toPx() }
        val bgColor = MaterialTheme.colorScheme.background
        val topFadeBrush = remember(bgColor) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to bgColor,
                    0.25f to bgColor.copy(alpha = 0.78f),
                    0.55f to bgColor.copy(alpha = 0.36f),
                    0.82f to bgColor.copy(alpha = 0.10f),
                    1.0f to Color.Transparent
                )
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = if (maxWidth >= 680.dp) 2 else 1

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 960.dp),
                    contentPadding = PaddingValues(
                        start = 18.dp + startInset,
                        end = 18.dp + endInset,
                        top = topInset + 6.dp,
                        bottom = extraBottomContentPadding + 28.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(span = { GridItemSpan(columns) }) {
                        AnimatedVisibility(visible = state.isSearchActive) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = viewModel::updateSearchQuery,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp)
                                    .testTag("browse_search_input"),
                                placeholder = {
                                    Text("Search books, authors, or topics across providers…")
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
                                leadingIcon = {
                                    Icon(Icons.Filled.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.clear_search)
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    }

                    // Category Rail
                    item(span = { GridItemSpan(columns) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp),
                                modifier = Modifier.testTag("browse_category_rail")
                            ) {
                                items(BrowseCategory.entries, key = { it.id }) { cat ->
                                    val selected = state.selectedCategory == cat
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.selectCategory(cat) },
                                        label = {
                                            Text(
                                                text = cat.label,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.testTag("category_chip_${cat.id}")
                                    )
                                }
                            }

                            // Provider Filter Strip
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.testTag("browse_provider_strip")
                            ) {
                                item {
                                    ProviderFilterPill(
                                        label = "All Sources",
                                        selected = state.selectedProvider == null,
                                        onClick = { viewModel.selectProvider(null) },
                                        modifier = Modifier.testTag("provider_pill_all")
                                    )
                                }
                                items(BookProvider.entries, key = { it.id }) { provider ->
                                    ProviderFilterPill(
                                        label = provider.displayName,
                                        selected = state.selectedProvider == provider,
                                        onClick = { viewModel.selectProvider(provider) },
                                        modifier = Modifier.testTag("provider_pill_${provider.id}")
                                    )
                                }
                            }
                        }
                    }

                    // Featured Showcase Carousel (shown when not searching and no narrow provider mismatch)
                    if (state.searchQuery.isBlank() &&
                        state.selectedCategory == BrowseCategory.ALL_TIME_POPULAR &&
                        state.selectedProvider == null
                    ) {
                        item(span = { GridItemSpan(columns) }) {
                            FeaturedShowcaseSection(
                                books = state.featuredBooks,
                                coverBitmaps = state.coverBitmaps,
                                downloadStates = state.downloadStates,
                                onRequestCover = viewModel::requestCover,
                                onDownload = viewModel::downloadBook,
                                onCancel = viewModel::cancelDownload,
                                onOpenBook = { docId -> onOpenDocument(docId) },
                                onSelectDetail = { viewModel.openBookDetail(it) }
                            )
                        }
                    }

                    // Active Section Header
                    item(span = { GridItemSpan(columns) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) {
                                        "Results for \"${state.searchQuery}\""
                                    } else {
                                        state.selectedCategory.label
                                    },
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) {
                                        "Deduplicated per library source"
                                    } else {
                                        state.selectedCategory.subtitle
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Text(
                                    text = "${state.books.size} titles",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    if (state.books.isEmpty() && state.isLoading) {
                        item(span = { GridItemSpan(columns) }) {
                            BrowseLoadingCard()
                        }
                    } else if (state.books.isEmpty()) {
                        item(span = { GridItemSpan(columns) }) {
                            BrowseEmptyCard(
                                onReset = {
                                    viewModel.selectProvider(null)
                                    viewModel.updateSearchQuery("")
                                    viewModel.refreshCatalog()
                                }
                            )
                        }
                    } else {
                        items(state.books, key = { it.id }) { book ->
                            LaunchedEffect(book.id, book.coverUrl) {
                                viewModel.requestCover(book)
                            }
                            OnlineBookCard(
                                book = book,
                                coverBitmap = state.coverBitmaps[book.id],
                                downloadState = state.downloadStates[book.id] ?: BookDownloadState.Idle,
                                formattedDownloadedSize = { bytes ->
                                    Formatter.formatShortFileSize(context, bytes)
                                },
                                onCardClick = { viewModel.openBookDetail(book) },
                                onDownload = { viewModel.downloadBook(book) },
                                onCancel = { viewModel.cancelDownload(book.id) },
                                onOpenOffline = { docId -> onOpenDocument(docId) }
                            )
                        }
                    }
                }

                // Editorial Top Scroll Fade matching LibraryScreen
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = topInset)
                        .height(26.dp)
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            alpha = if (gridState.firstVisibleItemIndex > 0) {
                                1f
                            } else {
                                (gridState.firstVisibleItemScrollOffset / fadeDistancePx).coerceIn(0f, 1f)
                            }
                        }
                        .background(topFadeBrush)
                )
            }
        }
    }

    val detailBook = state.selectedBookDetail
    if (detailBook != null) {
        val dlState = state.downloadStates[detailBook.id] ?: BookDownloadState.Idle
        BookDetailBottomSheet(
            book = detailBook,
            coverBitmap = state.coverBitmaps[detailBook.id],
            downloadState = dlState,
            formattedSize = { bytes -> Formatter.formatShortFileSize(context, bytes) },
            onDismiss = { viewModel.openBookDetail(null) },
            onDownload = { viewModel.downloadBook(detailBook) },
            onCancel = { viewModel.cancelDownload(detailBook.id) },
            onOpenOffline = { docId ->
                viewModel.openBookDetail(null)
                onOpenDocument(docId)
            },
            onSaveCopyToFolder = {
                val safeName = detailBook.title
                    .replace(Regex("[^A-Za-z0-9._ -]"), "")
                    .trim()
                    .replace(Regex("\\s+"), "_")
                    .ifBlank { "Folio_Book" } + ".pdf"
                saveCopyLauncher.launch(safeName)
            }
        )
    }

    if (state.isAmbientSheetOpen) {
        AmbientSoundSheet(
            ambientState = state.ambientState,
            onToggleTrack = viewModel::toggleAmbientTrack,
            onStopAmbient = viewModel::stopAmbient,
            onVolumeChange = viewModel::setAmbientVolume,
            onDeleteCached = viewModel::deleteCachedAmbient,
            onDismissError = viewModel::clearAmbientError,
            onDismiss = { viewModel.openAmbientSheet(false) }
        )
    }
}

@Composable
private fun ProviderFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun FeaturedShowcaseSection(
    books: List<OnlineBookItem>,
    coverBitmaps: Map<String, Bitmap>,
    downloadStates: Map<String, BookDownloadState>,
    onRequestCover: (OnlineBookItem) -> Unit,
    onDownload: (OnlineBookItem) -> Unit,
    onCancel: (String) -> Unit,
    onOpenBook: (String) -> Unit,
    onSelectDetail: (OnlineBookItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "World Landmark Editions",
                style = MaterialTheme.typography.titleMedium
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
            modifier = Modifier.testTag("browse_featured_carousel")
        ) {
            items(books, key = { "featured_${it.id}" }) { book ->
                LaunchedEffect(book.id, book.coverUrl) {
                    onRequestCover(book)
                }
                val dlState = downloadStates[book.id] ?: BookDownloadState.Idle
                FeaturedBookCard(
                    book = book,
                    coverBitmap = coverBitmaps[book.id],
                    downloadState = dlState,
                    onClick = { onSelectDetail(book) },
                    onDownload = { onDownload(book) },
                    onCancel = { onCancel(book.id) },
                    onOpenOffline = onOpenBook
                )
            }
        }
    }
}

@Composable
private fun FeaturedBookCard(
    book: OnlineBookItem,
    coverBitmap: Bitmap?,
    downloadState: BookDownloadState,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenOffline: (String) -> Unit
) {
    Card(
        modifier = Modifier
            .width(268.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("featured_book_${book.id}"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                BookCoverArt(
                    book = book,
                    bitmap = coverBitmap,
                    modifier = Modifier
                        .width(74.dp)
                        .aspectRatio(0.68f)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProviderBadge(provider = book.provider)
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = NewsreaderFontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    book.retailValueHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            BookActionBar(
                bookId = book.id,
                downloadState = downloadState,
                compact = true,
                onDownload = onDownload,
                onCancel = onCancel,
                onOpenOffline = onOpenOffline
            )
        }
    }
}

@Composable
private fun OnlineBookCard(
    book: OnlineBookItem,
    coverBitmap: Bitmap?,
    downloadState: BookDownloadState,
    formattedDownloadedSize: (Long) -> String,
    onCardClick: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenOffline: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onCardClick)
            .testTag("online_book_card_${book.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (downloadState is BookDownloadState.Downloaded) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            BookCoverArt(
                book = book,
                bitmap = coverBitmap,
                modifier = Modifier
                    .width(78.dp)
                    .aspectRatio(0.68f)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProviderBadge(provider = book.provider)

                    val metaRight = buildString {
                        book.year?.let { append(it) }
                        if (book.popularityScore > 0L) {
                            if (isNotEmpty()) append(" • ")
                            append(formatMetric(book.popularityScore, book.provider))
                        }
                    }
                    if (metaRight.isNotBlank()) {
                        Text(
                            text = metaRight,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = if (downloadState is BookDownloadState.Downloaded) {
                        val dlNote = if (downloadState.exportedToPublicDownloads) {
                            "Offline in Folio & Downloads/Folio (${formattedDownloadedSize(downloadState.sizeBytes)})"
                        } else {
                            "Saved offline in Folio (${formattedDownloadedSize(downloadState.sizeBytes)})"
                        }
                        dlNote
                    } else {
                        book.description
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (downloadState is BookDownloadState.Downloaded) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                BookActionBar(
                    bookId = book.id,
                    downloadState = downloadState,
                    compact = false,
                    onDownload = onDownload,
                    onCancel = onCancel,
                    onOpenOffline = onOpenOffline
                )
            }
        }
    }
}

@Composable
private fun BookActionBar(
    bookId: String,
    downloadState: BookDownloadState,
    compact: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenOffline: (String) -> Unit
) {
    when (downloadState) {
        is BookDownloadState.Idle -> {
            Button(
                onClick = onDownload,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = if (compact) 8.dp else 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("download_book_$bookId")
            ) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.browse_download_offline),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }

        is BookDownloadState.Resolving -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = "Finding verified PDF…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel_download))
                }
            }
        }

        is BookDownloadState.Downloading -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val pct = (downloadState.progress * 100).toInt()
                    val mbRead = String.format(Locale.US, "%.1f MB", downloadState.bytesRead / (1024f * 1024f))
                    Text(
                        text = if (downloadState.totalBytes > 0L) "Downloading $pct% ($mbRead)" else "Downloading $mbRead…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("cancel_book_$bookId")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cancel_download),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (downloadState.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { downloadState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }
            }
        }

        is BookDownloadState.Downloaded -> {
            Button(
                onClick = { onOpenOffline(downloadState.localDocumentId) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = if (compact) 8.dp else 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_downloaded_book_$bookId")
            ) {
                Icon(
                    imageVector = Icons.Filled.Headphones,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Read & Listen Offline",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }

        is BookDownloadState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = downloadState.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(
                    onClick = onDownload,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Retry Download", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ProviderBadge(provider: BookProvider) {
    val bgColor = when (provider) {
        BookProvider.INTERNET_ARCHIVE -> MaterialTheme.colorScheme.primaryContainer
        BookProvider.OPEN_LIBRARY -> MaterialTheme.colorScheme.secondaryContainer
        BookProvider.OPEN_PRESS -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = when (provider) {
        BookProvider.INTERNET_ARCHIVE -> MaterialTheme.colorScheme.onPrimaryContainer
        BookProvider.OPEN_LIBRARY -> MaterialTheme.colorScheme.onSecondaryContainer
        BookProvider.OPEN_PRESS -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor
    ) {
        Text(
            text = provider.shortBadge,
            style = MaterialTheme.typography.labelSmall,
            color = fgColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun BookCoverArt(
    book: OnlineBookItem,
    bitmap: Bitmap?,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(bitmap) {
        bitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val paletteIndex = remember(book.id) { abs(book.id.hashCode()) % 4 }
    val spineColors = when (paletteIndex) {
        0 -> listOf(Color(0xFF1F3A5F), Color(0xFF102036))
        1 -> listOf(Color(0xFF5A3718), Color(0xFF2D1B0B))
        2 -> listOf(Color(0xFF1F473E), Color(0xFF0E241F))
        else -> listOf(Color(0xFF3E294D), Color(0xFF1E1327))
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shadowElevation = 3.dp
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "${book.title} cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Bespoke editorial hardcover design when external thumbnail is absent
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(spineColors))
                    .padding(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(2.dp)
                        .height(64.dp)
                        .background(Color(0xFFE6C57A).copy(alpha = 0.55f))
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = book.provider.shortBadge.uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFE6C57A),
                        maxLines = 1
                    )
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = NewsreaderFontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color(0xFFF6F2E9),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFD0C9BC),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BookDetailBottomSheet(
    book: OnlineBookItem,
    coverBitmap: Bitmap?,
    downloadState: BookDownloadState,
    formattedSize: (Long) -> String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenOffline: (String) -> Unit,
    onSaveCopyToFolder: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                BookCoverArt(
                    book = book,
                    bitmap = coverBitmap,
                    modifier = Modifier
                        .width(96.dp)
                        .aspectRatio(0.68f)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProviderBadge(provider = book.provider)
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val meta = buildList {
                        book.year?.let { add(it.toString()) }
                        book.pageEstimate?.let { add("~$it pages") }
                        if (book.popularityScore > 0L) add(formatMetric(book.popularityScore, book.provider))
                    }.joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    book.retailValueHint?.let { hint ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (book.subjects.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    book.subjects.forEach { topic ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Text(
                                text = topic,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            Text(
                text = book.description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (downloadState is BookDownloadState.Downloaded) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Available Offline (${formattedSize(downloadState.sizeBytes)})",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (downloadState.exportedToPublicDownloads) {
                                    "Saved in Folio Library & Downloads/Folio/"
                                } else {
                                    "Saved inside Folio offline library"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            BookActionBar(
                bookId = book.id,
                downloadState = downloadState,
                compact = false,
                onDownload = onDownload,
                onCancel = onCancel,
                onOpenOffline = onOpenOffline
            )

            if (downloadState is BookDownloadState.Downloaded) {
                OutlinedButton(
                    onClick = onSaveCopyToFolder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Copy to Chosen Folder")
                }
            }
        }
    }
}

@Composable
private fun BrowseLoadingCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            Text(
                text = "Collecting verified books across library sources…",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun BrowseEmptyCard(onReset: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = "No matching editions found",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Try switching back to All Sources or clearing the search filter.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onReset, shape = RoundedCornerShape(12.dp)) {
                Text("Show All Sources")
            }
        }
    }
}

private fun formatMetric(score: Long, provider: BookProvider): String {
    val compact = when {
        score >= 1_000_000L -> String.format(Locale.US, "%.1fM", score / 1_000_000f)
        score >= 1_000L -> String.format(Locale.US, "%.1fK", score / 1_000f)
        else -> score.toString()
    }
    return when (provider) {
        BookProvider.OPEN_PRESS -> "$compact citations"
        BookProvider.INTERNET_ARCHIVE, BookProvider.OPEN_LIBRARY -> "$compact reads"
    }
}
