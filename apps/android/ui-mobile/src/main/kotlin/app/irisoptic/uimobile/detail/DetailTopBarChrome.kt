package app.irisoptic.uimobile.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.media.heroCarouselHeight
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.components.nav.resolveDetailTopBarScrolled
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val DetailShareIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DetailShareIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        val ink = SolidColor(Color.White)
        listOf(
            "M12 3.5v11",
            "m8 7.5 4-4 4 4",
            "M5.5 12.5v5.8A2.2 2.2 0 0 0 7.7 20.5h8.6a2.2 2.2 0 0 0 2.2-2.2v-5.8",
        ).forEach { path ->
            addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = ink,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

@Composable
internal fun detailHeroScroll(listState: LazyListState): Pair<Dp, Boolean> {
    val density = LocalDensity.current
    val metrics = IrisLiquidTheme.metrics
    val heroHeight = heroCarouselHeight(metrics.viewportWidthDp, metrics.viewportHeightDp)

    val topBarScrolled by remember(listState, heroHeight, density) {
        derivedStateOf {
            val offsetDp = if (listState.firstVisibleItemIndex > 0) heroHeight.value
            else with(density) { listState.firstVisibleItemScrollOffset.toDp().value }
            resolveDetailTopBarScrolled(scrollOffsetDp = offsetDp, heroHeightDp = heroHeight.value, isEmpty = false)
        }
    }
    return heroHeight to topBarScrolled
}

@Composable
internal fun BoxScope.DetailTopBar(
    title: String,
    scrolled: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val titleAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(220),
        label = "detailTopBarTitleAlpha",
    )

    SubPageTopBar(
        title = "",
        onBack = onBack,
        scrolled = scrolled,
        overHero = true,
        actions = {
            DetailShareActionButton(
                adaptiveDark = !scrolled && !colors.darkTheme,
                onClick = onShare,
            )
        },
        modifier = Modifier.align(Alignment.TopCenter),
    )

    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(
                start = metrics.pageMargin + sidebarInset + 52.dp,
                end = metrics.pageMargin + 52.dp,
                top = if (metrics.isCompactHeightLandscape) 12.dp else 19.dp,
            )
            .alpha(titleAlpha),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = colors.fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailShareActionButton(adaptiveDark: Boolean, onClick: () -> Unit) {
    val tint = LocalContentColor.current
    LiquidGlassCircle(
        adaptiveDarkOnLight = adaptiveDark,
        modifier = Modifier
            .size(44.dp)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "分享作品" },
    ) {
        Icon(DetailShareIcon, null, tint = tint, modifier = Modifier.align(Alignment.Center).size(19.dp))
    }
}

@Composable
internal fun DetailWarningBanner(message: String, modifier: Modifier = Modifier) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0x26FFD60A))
            .border(0.75.dp, Color(0x52FFD60A), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(message, color = colors.fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
