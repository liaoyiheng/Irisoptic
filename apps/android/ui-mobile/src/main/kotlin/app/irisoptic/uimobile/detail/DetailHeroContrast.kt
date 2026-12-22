package app.irisoptic.uimobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun detailHeroBottomPad(height: Dp, dark: Boolean, wide: Boolean): Dp = when {
    dark -> (height * 0.08f).coerceIn(42.dp, 88.dp)
    wide -> (height * 0.16f).coerceIn(84.dp, 128.dp)
    else -> (height * 0.13f).coerceIn(76.dp, 128.dp)
}

// Keep the cast names and actions on a dark part of the artwork, even with a bright photo.
internal fun wideDetailScrim() = Brush.verticalGradient(
    0f to Color(0x70000000),
    .18f to Color.Transparent,
    .44f to Color(0x52000000),
    .68f to Color(0xAE000000),
)

// The fade starts below the foreground row. A single dissolve covers art and both scrims.
@Composable
internal fun BoxScope.WideDetailDissolve(bottomPad: Dp, background: Color) {
    val brush = remember(background) {
        Brush.verticalGradient(
            0f to background.copy(alpha = 0f),
            .15f to background.copy(alpha = .06f),
            .35f to background.copy(alpha = .27f),
            .60f to background.copy(alpha = .66f),
            .85f to background.copy(alpha = .95f),
            1f to background,
        )
    }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomPad).background(brush))
}
