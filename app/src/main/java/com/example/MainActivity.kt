package com.example

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppThemeMode
import com.example.data.model.ReaderPreferences
import com.example.ui.components.FolioLoadingScreen
import com.example.ui.components.ThemeTransitionOverlay
import com.example.ui.navigation.FolioNavHost
import com.example.ui.theme.FolioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var pendingPdfUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        val container = FolioContainer.getInstance(applicationContext)

        setContent {
            var initialPrefs by remember { mutableStateOf<ReaderPreferences?>(null) }
            var isBootstrapReady by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                val startedAt = SystemClock.elapsedRealtime()
                val loaded = container.preferencesRepository.preferencesFlow.first()
                withContext(Dispatchers.IO) {
                    container.pdfRepository.ensureStarterSamples()
                }
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                val remaining = (1150L - elapsed).coerceAtLeast(0L)
                if (remaining > 0L) delay(remaining)
                initialPrefs = loaded
                isBootstrapReady = true
            }

            val activeThemeMode = if (isBootstrapReady && initialPrefs != null) {
                val livePrefs by container.preferencesRepository.preferencesFlow
                    .collectAsStateWithLifecycle(initialValue = initialPrefs!!)
                livePrefs.appThemeMode
            } else {
                AppThemeMode.DARK
            }

            var pendingThemeTransition by remember { mutableStateOf<AppThemeMode?>(null) }

            LaunchedEffect(pendingThemeTransition) {
                val target = pendingThemeTransition ?: return@LaunchedEffect
                delay(450L)
                container.preferencesRepository.setAppThemeMode(target)
                delay(550L)
                pendingThemeTransition = null
            }

            // Synchronize status & navigation bar icon luminance dynamically with active screen theme
            val effectiveBarTheme = pendingThemeTransition ?: activeThemeMode
            val useDarkSystemBars = !isBootstrapReady || effectiveBarTheme != AppThemeMode.LIGHT
            DisposableEffect(useDarkSystemBars) {
                val barStyle = if (useDarkSystemBars) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            FolioTheme(themeMode = activeThemeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Crossfade(
                            targetState = isBootstrapReady && initialPrefs != null,
                            animationSpec = tween(durationMillis = 260),
                            label = "app_bootstrap"
                        ) { ready ->
                            if (!ready) {
                                FolioLoadingScreen()
                            } else {
                                FolioNavHost(
                                    container = container,
                                    incomingPdfUri = pendingPdfUri,
                                    onIncomingUriHandled = { pendingPdfUri = null },
                                    onRequestThemeChange = { nextMode ->
                                        if (pendingThemeTransition == null) {
                                            pendingThemeTransition = nextMode
                                        }
                                    }
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = pendingThemeTransition != null,
                            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
                            exit = fadeOut(animationSpec = tween(durationMillis = 260)),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            ThemeTransitionOverlay(
                                targetMode = pendingThemeTransition ?: activeThemeMode
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                pendingPdfUri = uri
            }
        }
    }
}
