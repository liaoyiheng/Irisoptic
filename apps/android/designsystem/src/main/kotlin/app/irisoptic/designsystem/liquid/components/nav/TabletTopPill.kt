package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun TabletFloatingTopPill(
    activeTab: LiquidRootTab,
    adaptiveDarkOnLight: Boolean,
    compactMode: Boolean,
    interactive: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = LiquidRootTab.PrimaryTabs
    val activeIndex = tabs.indexOf(activeTab)
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val density = LocalDensity.current
    val tabPaddingH = if (compactMode) 12.dp else 16.dp
    val labelSize = if (compactMode) 13.sp else 14.sp

    val controller = remember { DropletLensController() }
    val scope = rememberCoroutineScope()
    val slots = remember(tabs) { tabs.map { CompactTabSlot.Single(it) } }
    val active = controller.bounds[activeIndex]
    val center = active?.let { it.first + it.second / 2 }
    val target = if (controller.isPressing) controller.bounds[controller.hoveredIndex] else active
    val width = animateFloatAsState(
        target?.second ?: 0f,
        if (reducedMotion) tween(0) else LiquidMotionTokens.LensRest,
        label = "tabletPillWidth",
    ).value
    val scale = animateFloatAsState(
        if (controller.isPressing && !reducedMotion) 1.07f else 1f,
        if (controller.isPressing) LiquidMotionTokens.LensLift else LiquidMotionTokens.LensDrop,
        label = "tabletPillScale",
    )
    val alpha = animateFloatAsState(
        if (active != null || controller.isPressing) 1f else 0f,
        label = "tabletPillAlpha",
    )
    LaunchedEffect(center, reducedMotion) {
        if (!controller.isPressing) controller.restCenter(scope, center, reducedMotion)
    }
    val gesture = if (interactive) {
        rememberTabTrackGesture(
            controller, slots, 0f, with(density) { 6.dp.toPx() }, reducedMotion, onSelectTab, {},
        ) { controller.restCenter(scope, center, reducedMotion) }
    } else {
        Modifier
    }
    LiquidGlassPill(adaptiveDarkOnLight = adaptiveDarkOnLight, modifier = modifier.height(42.dp)) {
        Box(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(3.dp)
                .onSizeChanged { controller.trackWidthPx = it.width.toFloat() }
                .then(gesture),
        ) {
            if (width > 0f) {
                DropletIndicatorLayer(
                    controller, 0f, width, alpha, scale, reducedMotion, colors.darkTheme || adaptiveDarkOnLight,
                )
            }
            TabletTabItems(activeTab, tabPaddingH, labelSize, controller.bounds, interactive, onSelectTab)
        }
    }
}

@Composable
private fun TabletTabItems(
    activeTab: LiquidRootTab,
    tabPaddingH: Dp,
    labelSize: TextUnit,
    slotBounds: MutableMap<Int, Pair<Float, Float>>,
    interactive: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
) {
    val tabs = LiquidRootTab.PrimaryTabs
    Row(verticalAlignment = Alignment.CenterVertically) {
        val baseFg = LocalContentColor.current
        tabs.forEachIndexed { index, tab ->
            val activate: () -> Boolean = {
                if (interactive) onSelectTab(tab)
                interactive
            }
            val isSelected = tab == activeTab
            val textColor = if (isSelected) baseFg else baseFg.copy(alpha = 0.82f)
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .onPlaced { coords ->
                        slotBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                    }
                    .clip(RoundedCornerShape(percent = 50))
                    .semantics {
                        role = Role.Tab
                        selected = isSelected
                        if (interactive) onClick(action = activate)
                    }
                    .padding(horizontal = tabPaddingH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = tab.label,
                    color = textColor,
                    fontSize = labelSize,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
