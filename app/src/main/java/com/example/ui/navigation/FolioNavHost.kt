package com.example.ui.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.FolioContainer
import com.example.R
import com.example.data.model.AppThemeMode
import com.example.ui.browse.BrowseScreen
import com.example.ui.browse.BrowseViewModel
import com.example.ui.components.BackgroundAudioMiniBar
import com.example.ui.library.LibraryScreen
import com.example.ui.library.LibraryViewModel
import com.example.ui.reader.ReaderScreen
import com.example.ui.reader.ReaderViewModel
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data class ReaderRoute(val documentId: String)

private enum class HomeTab {
    LIBRARY,
    BROWSE
}

@Composable
fun FolioNavHost(
    container: FolioContainer,
    incomingPdfUri: Uri? = null,
    onIncomingUriHandled: () -> Unit = {},
    onRequestThemeChange: (AppThemeMode) -> Unit = {}
) {
    val navController = rememberNavController()
    val libraryViewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.Factory(container.pdfRepository)
    )
    val browseViewModel: BrowseViewModel = viewModel(
        factory = BrowseViewModel.Factory(
            onlineBookRepository = container.onlineBookRepository,
            coverLoader = container.bookCoverLoader,
            downloadManager = container.bookDownloadManager,
            pdfRepository = container.pdfRepository
        )
    )

    LaunchedEffect(incomingPdfUri) {
        if (incomingPdfUri != null) {
            libraryViewModel.importPdf(incomingPdfUri) { docId ->
                navController.navigate(ReaderRoute(docId))
            }
            onIncomingUriHandled()
        }
    }

    NavHost(
        navController = navController,
        startDestination = LibraryRoute
    ) {
        composable<LibraryRoute> {
            FolioHomeShell(
                libraryViewModel = libraryViewModel,
                browseViewModel = browseViewModel,
                onOpenDocument = { docId ->
                    navController.navigate(ReaderRoute(docId))
                },
                onRequestThemeChange = onRequestThemeChange
            )
        }
        composable<ReaderRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ReaderRoute>()
            val readerViewModel: ReaderViewModel = viewModel(
                key = "reader_${route.documentId}",
                factory = ReaderViewModel.Factory(route.documentId, container.pdfRepository)
            )
            ReaderScreen(
                viewModel = readerViewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

@Composable
private fun FolioHomeShell(
    libraryViewModel: LibraryViewModel,
    browseViewModel: BrowseViewModel,
    onOpenDocument: (String) -> Unit,
    onRequestThemeChange: (AppThemeMode) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
    val audioSummary by libraryViewModel.uiState.collectAsStateWithLifecycle()

    BackHandler(enabled = selectedTab != HomeTab.LIBRARY) {
        selectedTab = HomeTab.LIBRARY
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    NavigationRailItem(
                        selected = selectedTab == HomeTab.LIBRARY,
                        onClick = { selectedTab = HomeTab.LIBRARY },
                        icon = {
                            Icon(
                                imageVector = if (selectedTab == HomeTab.LIBRARY) {
                                    Icons.AutoMirrored.Filled.MenuBook
                                } else {
                                    Icons.AutoMirrored.Outlined.MenuBook
                                },
                                contentDescription = null
                            )
                        },
                        label = { Text(stringResource(R.string.library_tab)) },
                        modifier = Modifier.testTag("nav_tab_library")
                    )
                    NavigationRailItem(
                        selected = selectedTab == HomeTab.BROWSE,
                        onClick = { selectedTab = HomeTab.BROWSE },
                        icon = {
                            Icon(
                                imageVector = if (selectedTab == HomeTab.BROWSE) {
                                    Icons.Filled.Explore
                                } else {
                                    Icons.Outlined.Explore
                                },
                                contentDescription = null
                            )
                        },
                        label = { Text(stringResource(R.string.browse_tab)) },
                        modifier = Modifier.testTag("nav_tab_browse")
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Scaffold(
                    modifier = Modifier.weight(1f),
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        AnimatedVisibility(visible = audioSummary.audioSummary.showMiniPlayer) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(bottom = 8.dp)
                            ) {
                                BackgroundAudioMiniBar(
                                    summary = audioSummary.audioSummary,
                                    onTogglePlayPause = { libraryViewModel.toggleBackgroundPlayback() },
                                    onOpenAmbient = {
                                        if (selectedTab == HomeTab.BROWSE) {
                                            browseViewModel.openAmbientSheet(true)
                                        } else {
                                            libraryViewModel.openAmbientSheet(true)
                                        }
                                    },
                                    onStopAll = { libraryViewModel.stopAllBackgroundAudio() },
                                    onOpenDocument = {
                                        val docId = audioSummary.audioSummary.documentId
                                        if (docId.isNotBlank()) onOpenDocument(docId)
                                    }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    val bottomPad = innerPadding.calculateBottomPadding()
                    Box(modifier = Modifier.fillMaxSize()) {
                        Crossfade(targetState = selectedTab, label = "home_tab_crossfade") { tab ->
                            when (tab) {
                                HomeTab.LIBRARY -> LibraryScreen(
                                    viewModel = libraryViewModel,
                                    onOpenDocument = onOpenDocument,
                                    onRequestThemeChange = onRequestThemeChange,
                                    showInternalMiniBar = false,
                                    extraBottomContentPadding = bottomPad
                                )
                                HomeTab.BROWSE -> BrowseScreen(
                                    viewModel = browseViewModel,
                                    onOpenDocument = onOpenDocument,
                                    onRequestThemeChange = onRequestThemeChange,
                                    extraBottomContentPadding = bottomPad
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AnimatedVisibility(visible = audioSummary.audioSummary.showMiniPlayer) {
                            BackgroundAudioMiniBar(
                                summary = audioSummary.audioSummary,
                                onTogglePlayPause = { libraryViewModel.toggleBackgroundPlayback() },
                                onOpenAmbient = {
                                    if (selectedTab == HomeTab.BROWSE) {
                                        browseViewModel.openAmbientSheet(true)
                                    } else {
                                        libraryViewModel.openAmbientSheet(true)
                                    }
                                },
                                onStopAll = { libraryViewModel.stopAllBackgroundAudio() },
                                onOpenDocument = {
                                    val docId = audioSummary.audioSummary.documentId
                                    if (docId.isNotBlank()) onOpenDocument(docId)
                                }
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == HomeTab.LIBRARY,
                                onClick = { selectedTab = HomeTab.LIBRARY },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HomeTab.LIBRARY) {
                                            Icons.AutoMirrored.Filled.MenuBook
                                        } else {
                                            Icons.AutoMirrored.Outlined.MenuBook
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.library_tab)) },
                                modifier = Modifier.testTag("nav_tab_library")
                            )
                            NavigationBarItem(
                                selected = selectedTab == HomeTab.BROWSE,
                                onClick = { selectedTab = HomeTab.BROWSE },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == HomeTab.BROWSE) {
                                            Icons.Filled.Explore
                                        } else {
                                            Icons.Outlined.Explore
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.browse_tab)) },
                                modifier = Modifier.testTag("nav_tab_browse")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                val bottomPad = innerPadding.calculateBottomPadding()
                Box(modifier = Modifier.fillMaxSize()) {
                    Crossfade(targetState = selectedTab, label = "home_tab_crossfade") { tab ->
                        when (tab) {
                            HomeTab.LIBRARY -> LibraryScreen(
                                viewModel = libraryViewModel,
                                onOpenDocument = onOpenDocument,
                                onRequestThemeChange = onRequestThemeChange,
                                showInternalMiniBar = false,
                                extraBottomContentPadding = bottomPad
                            )
                            HomeTab.BROWSE -> BrowseScreen(
                                viewModel = browseViewModel,
                                onOpenDocument = onOpenDocument,
                                onRequestThemeChange = onRequestThemeChange,
                                extraBottomContentPadding = bottomPad
                            )
                        }
                    }
                }
            }
        }
    }
}
