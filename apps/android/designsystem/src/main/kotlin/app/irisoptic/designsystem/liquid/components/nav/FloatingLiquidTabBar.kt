package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropController
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val TabBarOrbGap: Dp = 10.dp
private val TabBarNormalHeight: Dp = 56.dp
private val TabBarMinimizedHeight: Dp = 50.dp
private val TabBarMinimizedWidth: Dp = 110.dp
private val TabBarTrackInset: Dp = 4.dp

internal fun resolveTabBarOrbSize(isMinimized: Boolean): Dp =
    if (isMinimized) TabBarMinimizedHeight else TabBarNormalHeight

/**
 * Floating Liquid Glass bottom navigation bar ported 1:1 from `shell.mjs` + `lens.mjs`.
 */
@Composable
fun FloatingLiquidTabBar(
    activeTab: LiquidRootTab,
    onSelectTab: (LiquidRootTab) -> Unit,
    scrollState: LiquidTabBarScrollState = rememberLiquidTabBarScrollState(),
    modifier: Modifier = Modifier,
    widthDpOverride: Dp? = null,
) {
    val screenWidthDp = widthDpOverride ?: LocalConfiguration.current.screenWidthDp.dp
    val slots = remember(screenWidthDp, activeTab) { resolveCompactTabSlots(screenWidthDp, activeTab) }
    var expandedGroup by remember { mutableStateOf<CompactTabSlot.Group?>(null) }
    var lastPrimaryTab by remember { mutableStateOf(LiquidRootTab.Movie) }
    LaunchedEffect(activeTab) { if (activeTab != LiquidRootTab.Search) lastPrimaryTab = activeTab }
    LaunchedEffect(scrollState.isMinimized) { if (scrollState.isMinimized) expandedGroup = null }

    val isMinimized = scrollState.isMinimized
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val short = IrisLiquidTheme.metrics.isCompactHeightLandscape
    val orbSize by animateDpAsState(
        targetValue = resolveTabBarOrbSize(isMinimized),
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring(),
        label = "tabBarOrbSize",
    )
    val selectTab: (LiquidRootTab) -> Unit = { tab ->
        expandedGroup = null
        onSelectTab(tab)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = if (short) 6.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GroupChoiceMenuHost(
            group = expandedGroup.takeUnless { isMinimized },
            activeTab = activeTab,
            onSelectTab = selectTab,
        )
        TabBarMorphRow(
            slots = slots,
            activeTab = activeTab,
            pillTab = if (activeTab == LiquidRootTab.Search) lastPrimaryTab else activeTab,
            isMinimized = isMinimized,
            orbSize = orbSize,
            reducedMotion = reducedMotion,
            onExpand = scrollState::expand,
            onSelectTab = selectTab,
            onToggleGroup = { group -> expandedGroup = if (expandedGroup?.id == group.id) null else group },
        )
    }
}

@Composable
private fun TabBarMorphRow(
    slots: List<CompactTabSlot>,
    activeTab: LiquidRootTab,
    pillTab: LiquidRootTab,
    isMinimized: Boolean,
    orbSize: Dp,
    reducedMotion: Boolean,
    onExpand: () -> Unit,
    onSelectTab: (LiquidRootTab) -> Unit,
    onToggleGroup: (CompactTabSlot.Group) -> Unit,
) {
    val expandedAlpha by animateFloatAsState(
        targetValue = if (!isMinimized) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 160),
        label = "tabBarExpandedAlpha",
    )
    val expandedScale by animateFloatAsState(
        targetValue = if (!isMinimized) 1f else 0.97f,
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring(),
        label = "tabBarExpandedScale",
    )
    val minimizedAlpha by animateFloatAsState(
        targetValue = if (isMinimized) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 160),
        label = "tabBarMinimizedAlpha",
    )
    val minimizedScale by animateFloatAsState(
        targetValue = if (isMinimized) 1f else 0.97f,
        animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring(),
        label = "tabBarMinimizedScale",
    )

    BoxWithConstraints(modifier = Modifier.fillMaxWidth().widthIn(max = 430.dp)) {
        val expandedWidth = (maxWidth - orbSize - TabBarOrbGap).coerceAtLeast(TabBarMinimizedWidth)
        val pillWidth by animateDpAsState(
            targetValue = if (isMinimized) TabBarMinimizedWidth else expandedWidth,
            animationSpec = if (reducedMotion) snap() else LiquidMotionTokens.lensRestSpring(),
            label = "tabBarPillWidth",
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TabBarPillContainer(
                pillWidth = pillWidth, orbSize = orbSize, slots = slots, activeTab = activeTab,
                pillTab = pillTab, isMinimized = isMinimized, expandedAlpha = expandedAlpha,
                expandedScale = expandedScale, minimizedAlpha = minimizedAlpha, minimizedScale = minimizedScale,
                onExpand = onExpand, onSelectTab = onSelectTab, onToggleGroup = onToggleGroup,
            )
            SearchOrbButton(orbSize, activeTab == LiquidRootTab.Search) { onSelectTab(LiquidRootTab.Search) }
        }
    }
}

@Composable
private fun TabBarPillContainer(
    pillWidth: Dp,
    orbSize: Dp,
    slots: List<CompactTabSlot>,
    activeTab: LiquidRootTab,
    pillTab: LiquidRootTab,
    isMinimized: Boolean,
    expandedAlpha: Float,
    expandedScale: Float,
    minimizedAlpha: Float,
    minimizedScale: Float,
    onExpand: () -> Unit,
    onSelectTab: (LiquidRootTab) -> Unit,
    onToggleGroup: (CompactTabSlot.Group) -> Unit,
) {
    Box(modifier = Modifier.width(pillWidth).height(orbSize)) {
        if (expandedAlpha > 0.01f) {
            ExpandedLiquidTabTrack(
                slots = slots,
                activeTab = activeTab,
                height = orbSize,
                interactive = !isMinimized,
                onSelectTab = onSelectTab,
                onToggleGroup = onToggleGroup,
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = !isMinimized }
                    .graphicsLayer { alpha = expandedAlpha; scaleX = expandedScale; scaleY = expandedScale },
            )
        }
        if (minimizedAlpha > 0.01f) {
            MinimizedActivePill(
                displayTab = pillTab,
                activeTab = activeTab,
                height = orbSize,
                enabled = isMinimized,
                onExpand = onExpand,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = minimizedAlpha; scaleX = minimizedScale; scaleY = minimizedScale },
            )
        }
    }
}

@Composable
private fun ExpandedLiquidTabTrack(
    slots: List<CompactTabSlot>,
    activeTab: LiquidRootTab,
    height: Dp,
    interactive: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    onToggleGroup: (CompactTabSlot.Group) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val controller = remember { DropletLensController() }

    val activeIndex = remember(slots, activeTab) { slots.indexOfFirst { it.contains(activeTab) } }
    val insetPx = with(density) { TabBarTrackInset.toPx() }
    val dragSlopPx = with(density) { 6.dp.toPx() }
    val slotCount = slots.size.coerceAtLeast(1)
    val slotWidthPx = ((controller.trackWidthPx - insetPx * 2f) / slotCount).coerceAtLeast(1f)

    val restCenter = {
        if (controller.trackWidthPx <= 0f || activeIndex < 0) null
        else tabSlotCenterPx(activeIndex, insetPx, slotWidthPx)
    }
    LaunchedEffect(activeIndex, slotWidthPx, insetPx, reducedMotion, controller.trackWidthPx) {
        if (!controller.isPressing) controller.restCenter(scope, restCenter(), reducedMotion)
    }

    val trackScale by animateFloatAsState(
        targetValue = if (controller.isPressing && !reducedMotion) 1f + LiquidMotionTokens.BarGrowScale else 1f,
        animationSpec = if (controller.isPressing) tween(LiquidMotionTokens.LensLiftDurationMs) else LiquidMotionTokens.LensDrop,
        label = "tabBarTrackScale",
    )
    val dropletScale = animateFloatAsState(
        targetValue = if (controller.isPressing && !reducedMotion) 1.07f else 1f,
        animationSpec = if (controller.isPressing) LiquidMotionTokens.LensLift else LiquidMotionTokens.LensDrop,
        label = "tabBarDropletScale",
    )
    val dropletAlpha = animateFloatAsState(
        targetValue = if (activeIndex >= 0 || controller.isPressing) 1f else 0f,
        animationSpec = tween(160),
        label = "tabBarDropletAlpha",
    )

    val touchGlow = !reducedMotion && (LocalLiquidBackdropController.current?.shouldRenderTouchHighlight != false)
    val gesture = if (interactive) {
        rememberTabTrackGesture(controller, slots, insetPx, dragSlopPx, reducedMotion, onSelectTab, onToggleGroup) {
            controller.restCenter(scope, restCenter(), reducedMotion)
        }
    } else {
        Modifier
    }
    LiquidGlassPill(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = trackScale
                scaleY = trackScale
            }
            .onSizeChanged { controller.trackWidthPx = it.width.toFloat() }
            .then(gesture),
    ) {
        if (touchGlow) Box(Modifier.matchParentSize().tabTrackTouchGlow(controller))
        Box(modifier = Modifier.fillMaxSize().padding(TabBarTrackInset)) {
            DropletIndicatorLayer(
                controller = controller,
                insetPx = insetPx,
                slotWidthPx = slotWidthPx,
                dropletAlpha = dropletAlpha,
                dropletScale = dropletScale,
                reducedMotion = reducedMotion,
            )
            TabSlotRow(
                slots = slots,
                activeTab = activeTab,
                controller = controller,
            )
        }
    }
}

@Composable
internal fun DropletIndicatorLayer(
    controller: DropletLensController,
    insetPx: Float,
    slotWidthPx: Float,
    dropletAlpha: State<Float>,
    dropletScale: State<Float>,
    reducedMotion: Boolean,
    dark: Boolean = IrisLiquidTheme.colors.darkTheme,
) {
    val density = LocalDensity.current
    val material = dropletMaterial(dark, controller.isPressing)

    Box(
        modifier = Modifier
            .width(with(density) { slotWidthPx.toDp() })
            .fillMaxHeight()
            .graphicsLayer {
                val stretch = if (reducedMotion) 0f else controller.jellyStretch
                val scale = dropletScale.value
                val maxLeft = (controller.trackWidthPx - insetPx * 2f - slotWidthPx).coerceAtLeast(0f)
                translationX = (controller.dropletCenterX - tabSlotCenterPx(0, insetPx, slotWidthPx)).coerceIn(0f, maxLeft)
                translationY = -2.dp.toPx() * ((scale - 1f) / 0.07f)
                alpha = if (controller.trackWidthPx > 0f) dropletAlpha.value else 0f
                scaleX = scale * (1f + stretch)
                scaleY = scale * (1f - stretch * LiquidMotionTokens.JellyThin)
            }
            .then(material),
    )
}

@Composable
private fun TabSlotRow(
    slots: List<CompactTabSlot>,
    activeTab: LiquidRootTab,
    controller: DropletLensController,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        slots.forEachIndexed { index, slot ->
            TabSlotItem(slot, activeTab, index, controller, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabSlotItem(
    slot: CompactTabSlot,
    activeTab: LiquidRootTab,
    index: Int,
    controller: DropletLensController,
    modifier: Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val isSlotActive = slot.contains(activeTab)
    val isHovered by remember(controller, index) {
        derivedStateOf(structuralEqualityPolicy()) { controller.isDragging && controller.hoveredIndex == index }
    }
    val tint = if (isSlotActive || isHovered) colors.accent else colors.fg.copy(alpha = 0.84f)
    if (IrisLiquidTheme.metrics.isCompactHeightLandscape) {
        Row(
            modifier.fillMaxHeight().semantics { selected = isSlotActive },
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(slot.icon(activeTab), null, Modifier.size(17.dp), tint)
            Text(slot.label, color = tint, fontSize = 11.sp, maxLines = 1)
        }
        return
    }
    Column(
        modifier = modifier.fillMaxHeight().semantics {
            contentDescription = slot.label
            selected = isSlotActive
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = slot.icon(activeTab),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = slot.label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (isSlotActive) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
