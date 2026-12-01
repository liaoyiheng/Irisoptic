package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme

@Composable
internal fun MobilePosterFrame(
    posterUrl: String?,
    title: String,
    toneIndex: Int,
    modifier: Modifier = Modifier,
    badge: String? = null,
    progressFraction: Float? = null,
    cornerRadius: Dp = 10.dp,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
    val baseColor = archivalToneColor(toneIndex)

    Box(
        modifier = modifier
            .clip(shape)
            .background(baseColor)
            .border(1.dp, palette.line, shape),
    ) {
        IrisPosterImage(
            url = posterUrl,
            contentDescription = title,
            fallbackTone = baseColor,
            fallbackTitle = title,
            modifier = Modifier.fillMaxSize(),
        )
        if (progressFraction != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.50f to Color.Transparent,
                                1.0f to palette.bg.copy(alpha = 0.78f),
                            ),
                        ),
                    ),
            )
        }
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.bgSunk.copy(alpha = 0.88f))
                    .border(1.dp, palette.line, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                    maxLines = 1,
                )
            }
        }
        if (progressFraction != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.fill3),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .background(palette.accent),
                )
            }
        }
    }
}
