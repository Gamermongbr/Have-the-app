package com.example.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.FolioContainer
import com.example.data.model.AppThemeMode
import com.example.ui.library.LibraryScreen
import com.example.ui.library.LibraryViewModel
import com.example.ui.reader.ReaderScreen
import com.example.ui.reader.ReaderViewModel
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data class ReaderRoute(val documentId: String)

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
            LibraryScreen(
                viewModel = libraryViewModel,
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
