package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FallbackHighlightPalette = listOf(
    Color(0xFF3B444C),
    Color(0xFF3A4252),
    Color(0xFF453D4B),
    Color(0xFF384745),
    Color(0xFF4A4239),
    Color(0xFF3C3F4D),
    Color(0xFF463A3E),
    Color(0xFF36454E),
)

private val FallbackMidPalette = listOf(
    Color(0xFF16181E),
    Color(0xFF151822),
    Color(0xFF1B1620),
    Color(0xFF141C1B),
    Color(0xFF1D1915),
    Color(0xFF161720),
    Color(0xFF1D1518),
    Color(0xFF131A20),
)

internal val FallbackBaseColor = Color(0xFF101114)

/**
 * Deterministic procedural dark radial art gradient seeded by [seed],
 * anchored on the prototype `#3b444c -> #16181e -> #101114` palette.
 */
fun posterFallbackGradientColors(seed: String): List<Color> {
    var hash = 0x811C9DC5.toInt()
    for (i in seed.indices) {
        hash = hash xor seed[i].code
        hash *= 0x01000193
    }
    val unsigned = hash and Int.MAX_VALUE
    val index = unsigned % FallbackHighlightPalette.size
    return listOf(
        FallbackHighlightPalette[index],
        FallbackMidPalette[index],
        FallbackBaseColor,
    )
}

/**
 * Procedural dark radial gradient artwork used when poster/backdrop URL is blank or fails to load.
 */
@Composable
fun PosterArtFallback(
    seed: String,
    title: String,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    val stops = remember(seed) { posterFallbackGradientColors(seed) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val brush = Brush.radialGradient(
                    0f to stops[0], 0.72f to stops[1], 1f to stops[2],
                    center = Offset(size.width * 0.54f, size.height * 0.29f),
                    radius = size.maxDimension.coerceAtLeast(1f),
                )
                onDrawBehind { drawRect(brush) }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (showTitle && title.isNotBlank()) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}
