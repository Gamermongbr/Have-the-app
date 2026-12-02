package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AppThemeMode
import com.example.ui.theme.CreamInkPrimary
import com.example.ui.theme.CreamInkSecondary
import com.example.ui.theme.EditorialCobalt
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.LinerAmberDark
import com.example.ui.theme.LuminousIndigo
import com.example.ui.theme.NewsreaderFontFamily
import com.example.ui.theme.PaperBackground
import com.example.ui.theme.PaperSurfaceVariant
import com.example.ui.theme.PitchBlackBackground
import com.example.ui.theme.PitchBlackSurfaceVariant
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.StudioSplashDeep
import com.example.ui.theme.StudioSplashMid
import com.example.ui.theme.WarmGoldAccent

@Composable
fun FolioLoadingScreen(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "studio_splash")

    val sweepProgress by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beam_sweep"
    )

    val pulseAlpha by transition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_pulse"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        StudioSplashMid,
                        StudioSplashDeep
                    ),
                    radius = 1200f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        // Subtle studio geometric orbital rings & fine editorial framing
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.44f
            val baseRadius = size.minDimension * 0.28f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LuminousIndigo.copy(alpha = 0.16f * pulseAlpha + 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = baseRadius * 2.1f
                ),
                radius = baseRadius * 2.1f,
                center = Offset(cx, cy)
            )

            drawCircle(
                color = LuminousIndigo.copy(alpha = 0.11f),
                radius = baseRadius * 1.15f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = LinerAmberDark.copy(alpha = 0.08f),
                radius = baseRadius * 1.55f,
                center = Offset(cx, cy),
                style = Stroke(width = 0.8.dp.toPx())
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            // Sculpted Folio Studio Emblem
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = StudioSplashMid,
                shadowElevation = 18.dp,
                border = BorderStroke(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            LuminousIndigo.copy(alpha = 0.55f),
                            LinerAmberDark.copy(alpha = 0.45f)
                        )
                    )
                ),
                modifier = Modifier
                    .size(104.dp)
                    .graphicsLayer {
                        val s = 0.985f + (pulseAlpha * 0.03f)
                        scaleX = s
                        scaleY = s
                    }
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_folio_emblem),
                    contentDescription = "Folio studio mark",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(30.dp))
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Folio",
                fontFamily = NewsreaderFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 38.sp,
                letterSpacing = (-0.6).sp,
                color = CreamInkPrimary
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "PDF STUDIO & AUDIOBOOK READER",
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                letterSpacing = 2.0.sp,
                color = CreamInkSecondary.copy(alpha = 0.85f)
            )

            Spacer(modifier = Modifier.height(34.dp))

            // Modern luminous tracking beam progress indicator
            Canvas(
                modifier = Modifier
                    .width(156.dp)
                    .height(4.dp)
            ) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.12f),
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h, h)
                )

                val beamW = w * 0.38f
                val beamLeft = (sweepProgress * w) - (beamW * 0.5f)
                val clampedLeft = beamLeft.coerceIn(0f, w)
                val clampedRight = (beamLeft + beamW).coerceIn(0f, w)
                val visibleW = (clampedRight - clampedLeft).coerceAtLeast(0f)

                if (visibleW > 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                LinerAmberDark.copy(alpha = 0.15f),
                                LinerAmberDark,
                                Color(0xFFFFE08A),
                                LinerAmberDark.copy(alpha = 0.15f)
                            ),
                            startX = clampedLeft,
                            endX = clampedLeft + visibleW
                        ),
                        topLeft = Offset(clampedLeft, 0f),
                        size = Size(visibleW, h),
                        cornerRadius = CornerRadius(h, h)
                    )
                }
            }
        }
    }
}

@Composable
fun ThemeTransitionOverlay(
    targetMode: AppThemeMode,
    modifier: Modifier = Modifier
) {
    val isLight = targetMode == AppThemeMode.LIGHT
    val isPitchBlack = targetMode == AppThemeMode.OLED_BLACK

    val bgCenter = when (targetMode) {
        AppThemeMode.LIGHT -> PaperBackground
        AppThemeMode.DARK -> StudioSplashMid
        AppThemeMode.OLED_BLACK -> PitchBlackSurfaceVariant
    }
    val bgEdge = when (targetMode) {
        AppThemeMode.LIGHT -> PaperSurfaceVariant
        AppThemeMode.DARK -> StudioSplashDeep
        AppThemeMode.OLED_BLACK -> PitchBlackBackground
    }
    val primaryText = if (isLight) InkPrimary else CreamInkPrimary
    val secondaryText = if (isLight) InkSecondary else CreamInkSecondary
    val ringPrimary = if (isLight) EditorialCobalt else LuminousIndigo
    val beamAccent = if (isLight) WarmGoldAccent else LinerAmberDark
    val statusText = when (targetMode) {
        AppThemeMode.DARK -> stringResource(R.string.switching_to_dark_ink)
        AppThemeMode.OLED_BLACK -> stringResource(R.string.switching_to_pitch_black)
        AppThemeMode.LIGHT -> stringResource(R.string.switching_to_light_paper)
    }

    val transition = rememberInfiniteTransition(label = "theme_transition")
    val sweepProgress by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "theme_beam_sweep"
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "theme_halo_pulse"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(bgCenter, bgEdge),
                    radius = 1200f
                )
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            }
            .testTag("theme_transition_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.45f
            val baseRadius = size.minDimension * 0.26f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringPrimary.copy(alpha = 0.15f * pulseAlpha + 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = baseRadius * 2.0f
                ),
                radius = baseRadius * 2.0f,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = ringPrimary.copy(alpha = if (isPitchBlack) 0.14f else 0.11f),
                radius = baseRadius * 1.12f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = bgCenter,
                shadowElevation = if (isLight) 8.dp else 16.dp,
                border = BorderStroke(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            ringPrimary.copy(alpha = 0.55f),
                            beamAccent.copy(alpha = 0.45f)
                        )
                    )
                ),
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        val s = 0.985f + (pulseAlpha * 0.03f)
                        scaleX = s
                        scaleY = s
                    }
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_folio_emblem),
                    contentDescription = "Folio studio mark",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(26.dp))
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = stringResource(R.string.app_name),
                fontFamily = NewsreaderFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 32.sp,
                letterSpacing = (-0.5).sp,
                color = primaryText
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = statusText,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                letterSpacing = 0.4.sp,
                color = secondaryText.copy(alpha = 0.9f)
            )

            Spacer(modifier = Modifier.height(24.dp))

            Canvas(
                modifier = Modifier
                    .width(148.dp)
                    .height(4.dp)
            ) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = (if (isLight) InkPrimary else Color.White).copy(alpha = 0.12f),
                    topLeft = Offset.Zero,
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h, h)
                )

                val beamW = w * 0.42f
                val beamLeft = (sweepProgress * w) - (beamW * 0.5f)
                val clampedLeft = beamLeft.coerceIn(0f, w)
                val clampedRight = (beamLeft + beamW).coerceIn(0f, w)
                val visibleW = (clampedRight - clampedLeft).coerceAtLeast(0f)

                if (visibleW > 1f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                beamAccent.copy(alpha = 0.2f),
                                beamAccent,
                                ringPrimary,
                                beamAccent.copy(alpha = 0.2f)
                            ),
                            startX = clampedLeft,
                            endX = clampedLeft + visibleW
                        ),
                        topLeft = Offset(clampedLeft, 0f),
                        size = Size(visibleW, h),
                        cornerRadius = CornerRadius(h, h)
                    )
                }
            }
        }
    }
}
