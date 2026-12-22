package app.irisoptic.uimobile.detail

import coil.compose.AsyncImage
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons

private val DetailHeroRankColor = Color(0xFF5AC8FA)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailMetaRow(ui: DetailUiModel) {
    val hasAny = ui.certification != null || ui.metaItems.isNotEmpty() || ui.ratingText != null || ui.rank != null
    if (!hasAny) return

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ui.certification?.let {
            Text(it, color = Color.White, fontSize = 12.sp, modifier = Modifier
                .border(0.75.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp))
        }
        if (ui.metaItems.isNotEmpty()) {
            Text(
                text = ui.metaItems.joinToString(" · "),
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.5.sp,
                    shadow = DetailHeroTextShadow,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (ui.ratingText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = LiquidIcons.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFD60A),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = ui.ratingText,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        shadow = DetailHeroTextShadow,
                    ),
                )
                if (!ui.ratingVotesText.isNullOrBlank()) {
                    Text(
                        text = ui.ratingVotesText,
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.5.sp,
                            shadow = DetailHeroTextShadow,
                        ),
                    )
                }
            }
        }
        if (ui.rank != null) {
            Text(
                text = "#${ui.rank}",
                style = TextStyle(
                    color = DetailHeroRankColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = DetailHeroTextShadow,
                ),
            )
        }
    }
}

@Composable
internal fun DetailLead(ui: DetailUiModel) {
    if (!IrisLiquidTheme.metrics.isWideLayout || ui.overview.isBlank()) return
    var expanded by rememberSaveable(ui.id) { mutableStateOf(false) }
    Text(
        ui.overview, color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp, lineHeight = 25.6.sp,
        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 600.dp).clickable { expanded = !expanded },
    )
}

@Composable
internal fun DetailPosterAtmosphere(url: String) {
    val request = buildIrisImageRequest(context = LocalContext.current, url = url, usage = IrisImageUsage.PosterCard)
    AsyncImage(
        model = request, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().blur(36.dp), alpha = 0.42f,
    )
}

internal fun detailFloatingPosterWidthDp(viewportWidthDp: Float): Float =
    (viewportWidthDp * 0.25f).coerceAtMost(285f)

internal fun detailFloatingPosterMaxHeightDp(
    heroHeightDp: Float,
    viewportWidthDp: Float,
    isCompactHeightLandscape: Boolean,
): Float = if (viewportWidthDp >= 1100f && !isCompactHeightLandscape) {
    (heroHeightDp - 192f).coerceAtLeast(180f)
} else {
    ((heroHeightDp * 0.87f) - 65f).coerceIn(180f, 420f)
}

@Composable
internal fun DetailFloatingPoster(
    url: String,
    heroHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val request = buildIrisImageRequest(context = LocalContext.current, url = url, usage = IrisImageUsage.HeroPortrait)
    val maxHeightDp = detailFloatingPosterMaxHeightDp(
        heroHeightDp = heroHeight.value,
        viewportWidthDp = metrics.viewportWidthDp.value,
        isCompactHeightLandscape = metrics.isCompactHeightLandscape,
    ).dp
    val widthDp = minOf(detailFloatingPosterWidthDp(metrics.viewportWidthDp.value).dp, maxHeightDp * (2f / 3f))
    val shape = RoundedCornerShape(18.dp)
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .width(widthDp)
            .aspectRatio(2f / 3f)
            .shadow(14.dp, shape)
            .clip(shape),
    )
}
