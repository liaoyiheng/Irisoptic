package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisPrismProgressBar
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums

@Composable
internal fun MobilePosterFrame(
    posterUrl: String?,
    title: String,
    toneIndex: Int,
    modifier: Modifier = Modifier,
    badge: String? = null,
    scoreText: String = "",
    progressFraction: Float? = null,
    cornerRadius: Dp = 10.dp,
) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
    val baseColor = archivalToneColor(toneIndex)

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceWell)
            .border(1.dp, palette.line, shape),
    ) {
        IrisPosterImage(
            url = posterUrl,
            contentDescription = title,
            fallbackTone = baseColor,
            fallbackTitle = title,
            modifier = Modifier.fillMaxSize(),
        )
        if (progressFraction != null || scoreText.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.50f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.78f),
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
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LocalTextStyle.current.merge(TabularNums),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (scoreText.isNotBlank() && progressFraction == null) {
            val formattedScore = scoreText.trim().let { if (it.endsWith("分")) it else "${it}分" }
            Text(
                text = formattedScore,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.merge(TabularNums),
                color = Color.White.copy(alpha = 0.95f),
                maxLines = 1,
            )
        }
        if (progressFraction != null) {
            IrisPrismProgressBar(
                progress = progressFraction.coerceIn(0.04f, 1f),
                height = 3.dp,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}
