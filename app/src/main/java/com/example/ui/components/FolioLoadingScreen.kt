package com.example.ui.components
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
        initialValue = -0.30f,
        targetValue = 1.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beam_sweep"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        StudioSplashDeep,
                        StudioSplashMid,
                        StudioSplashDeep
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        // Subtle architectural hairline margin framing — crisp editorial lines only, no circles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topRuleY = size.height * 0.24f
            val bottomRuleY = size.height * 0.76f
            val insetX = size.width * 0.14f
            val ruleColor = Color.White.copy(alpha = 0.07f)

            drawLine(
                color = ruleColor,
                start = Offset(insetX, topRuleY),
                end = Offset(size.width - insetX, topRuleY),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = ruleColor,
                start = Offset(insetX, bottomRuleY),
                end = Offset(size.width - insetX, bottomRuleY),
                strokeWidth = 0.8.dp.toPx()
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = StudioSplashMid,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.size(84.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_folio_emblem),
                    contentDescription = "Folio studio mark",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Folio",
                fontFamily = NewsreaderFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 38.sp,
                letterSpacing = (-0.6).sp,
                color = CreamInkPrimary
            )

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(2.dp)
                    .background(LinerAmberDark.copy(alpha = 0.85f))
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "EDITORIAL PDF & AUDIO STUDIO",
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 10.5.sp,
                letterSpacing = 2.4.sp,
                color = CreamInkSecondary.copy(alpha = 0.82f)
            )

            Spacer(modifier = Modifier.height(30.dp))

            // Sharp architectural horizontal progress rule
            Canvas(
                modifier = Modifier
                    .width(136.dp)
                    .height(2.dp)
            ) {
                val w = size.width
                val h = size.height
                drawRect(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset.Zero,
                    size = Size(w, h)
                )

                val beamW = w * 0.42f
                val beamLeft = (sweepProgress * w) - (beamW * 0.5f)
                val clampedLeft = beamLeft.coerceIn(0f, w)
                val clampedRight = (beamLeft + beamW).coerceIn(0f, w)
                val visibleW = (clampedRight - clampedLeft).coerceAtLeast(0f)

                if (visibleW > 1f) {
                    drawRect(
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
                        size = Size(visibleW, h)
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

    val bgTop = when (targetMode) {
        AppThemeMode.LIGHT -> PaperSurfaceVariant
        AppThemeMode.DARK -> StudioSplashDeep
        AppThemeMode.OLED_BLACK -> PitchBlackBackground
    }
    val bgMid = when (targetMode) {
        AppThemeMode.LIGHT -> PaperBackground
        AppThemeMode.DARK -> StudioSplashMid
        AppThemeMode.OLED_BLACK -> PitchBlackSurfaceVariant
    }
    val primaryText = if (isLight) InkPrimary else CreamInkPrimary
    val secondaryText = if (isLight) InkSecondary else CreamInkSecondary
    val accentPrimary = if (isLight) EditorialCobalt else LuminousIndigo
    val accentSecondary = if (isLight) WarmGoldAccent else LinerAmberDark
    val ruleColor = (if (isLight) InkPrimary else Color.White).copy(alpha = if (isPitchBlack) 0.10f else 0.08f)
    val statusText = when (targetMode) {
        AppThemeMode.DARK -> stringResource(R.string.switching_to_dark_ink)
        AppThemeMode.OLED_BLACK -> stringResource(R.string.switching_to_pitch_black)
        AppThemeMode.LIGHT -> stringResource(R.string.switching_to_light_paper)
    }

    val transition = rememberInfiniteTransition(label = "theme_transition")
    val sweepProgress by transition.animateFloat(
        initialValue = -0.30f,
        targetValue = 1.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "theme_beam_sweep"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(bgTop, bgMid, bgTop)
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
            val topRuleY = size.height * 0.28f
            val bottomRuleY = size.height * 0.72f
            val insetX = size.width * 0.16f

            drawLine(
                color = ruleColor,
                start = Offset(insetX, topRuleY),
                end = Offset(size.width - insetX, topRuleY),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = ruleColor,
                start = Offset(insetX, bottomRuleY),
                end = Offset(size.width - insetX, bottomRuleY),
                strokeWidth = 0.8.dp.toPx()
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = bgMid,
                shadowElevation = if (isLight) 6.dp else 12.dp,
                border = BorderStroke(
                    1.dp,
                    (if (isLight) InkPrimary else Color.White).copy(alpha = 0.14f)
                ),
                modifier = Modifier.size(74.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_folio_emblem),
                    contentDescription = "Folio studio mark",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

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
                fontSize = 12.5.sp,
                letterSpacing = 0.5.sp,
                color = secondaryText.copy(alpha = 0.9f)
            )

            Spacer(modifier = Modifier.height(22.dp))

            Canvas(
                modifier = Modifier
                    .width(136.dp)
                    .height(2.dp)
            ) {
                val w = size.width
                val h = size.height
                drawRect(
                    color = (if (isLight) InkPrimary else Color.White).copy(alpha = 0.14f),
                    topLeft = Offset.Zero,
                    size = Size(w, h)
                )

                val beamW = w * 0.42f
                val beamLeft = (sweepProgress * w) - (beamW * 0.5f)
                val clampedLeft = beamLeft.coerceIn(0f, w)
                val clampedRight = (beamLeft + beamW).coerceIn(0f, w)
                val visibleW = (clampedRight - clampedLeft).coerceAtLeast(0f)

                if (visibleW > 1f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                accentSecondary.copy(alpha = 0.2f),
                                accentSecondary,
                                accentPrimary,
                                accentSecondary.copy(alpha = 0.2f)
                            ),
                            startX = clampedLeft,
                            endX = clampedLeft + visibleW
                        ),
                        topLeft = Offset(clampedLeft, 0f),
                        size = Size(visibleW, h)
                    )
                }
            }
        }
    }
}
