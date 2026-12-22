package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidGlassMode
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val SidebarCompactThresholdDp = 620f
private val SidebarMediumScrimColor = Color(0xFF101119).copy(alpha = 0.23f)

internal data class SidebarLayoutSizing(
    val compact: Boolean,
    val headerTopDp: Float,
    val headerBottomDp: Float,
    val headerBtnDp: Float,
    val bodyTopDp: Float,
    val bodyBottomDp: Float,
    val groupGapDp: Float,
    val rowGapDp: Float,
    val primaryRowDp: Float,
    val libraryLabelDp: Float,
    val shortcutRowDp: Float,
    val footerMinDp: Float,
    val footerVerticalDp: Float,
)

internal fun resolveSidebarSizing(availableNetHeightDp: Float): SidebarLayoutSizing {
    val compact = availableNetHeightDp <= SidebarCompactThresholdDp
    return if (compact) {
        SidebarLayoutSizing(
            compact = true,
            headerTopDp = 8f,
            headerBottomDp = 4f,
            headerBtnDp = 32f,
            bodyTopDp = 2f,
            bodyBottomDp = 4f,
            groupGapDp = 8f,
            rowGapDp = 1.5f,
            primaryRowDp = 34f,
            libraryLabelDp = 24f,
            shortcutRowDp = 30f,
            footerMinDp = 40f,
            footerVerticalDp = 5f,
        )
    } else {
        SidebarLayoutSizing(
            compact = false,
            headerTopDp = 10f,
            headerBottomDp = 8f,
            headerBtnDp = 36f,
            bodyTopDp = 3f,
            bodyBottomDp = 13f,
            groupGapDp = 14f,
            rowGapDp = 2f,
            primaryRowDp = 40f,
            libraryLabelDp = 29f,
            shortcutRowDp = 36f,
            footerMinDp = 46f,
            footerVerticalDp = 8f,
        )
    }
}

internal fun computeSidebarPrimaryTabs(): List<LiquidRootTab> =
    LiquidRootTab.PrimaryTabs.filter { it != LiquidRootTab.Library } + LiquidRootTab.Search

internal fun computeSidebarIntrinsicHeightDp(
    primaryCount: Int = computeSidebarPrimaryTabs().size,
    shortcutCount: Int = 5,
    compact: Boolean = false,
): Float {
    val sizing = resolveSidebarSizing(if (compact) 540f else 800f)
    val headerHeight = sizing.headerTopDp + sizing.headerBtnDp + sizing.headerBottomDp
    val bodyPadding = sizing.bodyTopDp + sizing.bodyBottomDp
    val primaryHeight = primaryCount * sizing.primaryRowDp +
        (primaryCount - 1).coerceAtLeast(0) * sizing.rowGapDp
    val libraryHeight = if (shortcutCount > 0) {
        sizing.groupGapDp + sizing.libraryLabelDp + sizing.rowGapDp +
            shortcutCount * sizing.shortcutRowDp +
            (shortcutCount - 1) * sizing.rowGapDp
    } else {
        0f
    }
    val footerHeight = sizing.footerMinDp + sizing.footerVerticalDp * 2f
    return headerHeight + bodyPadding + primaryHeight + libraryHeight + 1f + footerHeight
}

@Composable
internal fun ExpandedSidebarOverlay(
    open: Boolean,
    activeTab: LiquidRootTab,
    shortcuts: List<SidebarLibraryShortcut>,
    onDismiss: () -> Unit,
    onSelectTab: (LiquidRootTab) -> Unit,
    onSelectShortcut: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDarkTheme: (() -> Unit)?,
    onToggleGlassMode: (() -> Unit)?,
    activeSidebarShortcutId: String? = null,
    showScrim: Boolean = true,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    if (showScrim) {
        SidebarScrimLayer(open = open, reducedMotion = reducedMotion, onDismiss = onDismiss)
    }
    SidebarAnimatedPanel(
        open = open,
        reducedMotion = reducedMotion,
        onDismiss = onDismiss,
    ) {
        SidebarContent(
            activeTab = activeTab,
            shortcuts = shortcuts,
            activeSidebarShortcutId = activeSidebarShortcutId,
            onDismiss = onDismiss,
            onSelectTab = onSelectTab,
            onSelectShortcut = onSelectShortcut,
            onOpenSettings = onOpenSettings,
            onToggleDarkTheme = onToggleDarkTheme,
            onToggleGlassMode = onToggleGlassMode,
        )
    }
}

@Composable
private fun SidebarScrimLayer(open: Boolean, reducedMotion: Boolean, onDismiss: () -> Unit) {
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(if (reducedMotion) 0 else 220)),
        exit = fadeOut(tween(if (reducedMotion) 0 else 220)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SidebarMediumScrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
    }
}

@Composable
private fun SidebarAnimatedPanel(
    open: Boolean,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val density = LocalDensity.current
    val slideOffsetPx = with(density) { 24.dp.roundToPx() }
    val origin = TransformOrigin(0f, 0.5f)
    val dragOffsetPx = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(open) {
        if (!open) dragOffsetPx.floatValue = 0f
    }

    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(if (reducedMotion) 0 else 240)) +
            slideInHorizontally(
                tween(if (reducedMotion) 0 else 320, easing = LiquidMotionTokens.StandardEasing),
            ) { -slideOffsetPx } +
            scaleIn(
                tween(if (reducedMotion) 0 else 320, easing = LiquidMotionTokens.StandardEasing),
                initialScale = 0.97f,
                transformOrigin = origin,
            ),
        exit = fadeOut(tween(if (reducedMotion) 0 else 180)) +
            slideOutHorizontally(tween(if (reducedMotion) 0 else 220)) { -slideOffsetPx } +
            scaleOut(tween(if (reducedMotion) 0 else 220), targetScale = 0.97f, transformOrigin = origin),
    ) {
        val sidebarWidthPx = with(density) { metrics.sidebarWidth.toPx() }
        val touchSlopPx = with(density) { 10.dp.toPx() }
        LiquidGlassSheet(
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .padding(12.dp)
                .width(metrics.sidebarWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = dragOffsetPx.floatValue }
                .sidebarSwipeDismiss(
                    enabled = open,
                    sidebarWidthPx = sidebarWidthPx,
                    touchSlopPx = touchSlopPx,
                    density = density.density,
                    reducedMotion = reducedMotion,
                    onDragPx = { dragOffsetPx.floatValue = it },
                    onSnapBack = {
                        scope.launch {
                            Animatable(dragOffsetPx.floatValue).animateTo(
                                targetValue = 0f,
                                animationSpec = if (reducedMotion) tween(0) else LiquidMotionTokens.lensRestSpring(),
                            ) { dragOffsetPx.floatValue = value }
                        }
                    },
                    onDismiss = {
                        dragOffsetPx.floatValue = 0f
                        onDismiss()
                    },
                ),
        ) {
            content()
        }
    }
}

private fun Modifier.sidebarSwipeDismiss(
    enabled: Boolean,
    sidebarWidthPx: Float,
    touchSlopPx: Float,
    density: Float,
    reducedMotion: Boolean,
    onDragPx: (Float) -> Unit,
    onSnapBack: () -> Unit,
    onDismiss: () -> Unit,
): Modifier = pointerInput(enabled, sidebarWidthPx, touchSlopPx, reducedMotion) {
    if (!enabled || sidebarWidthPx <= 0f) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var totalDx = 0f
        var totalDy = 0f
        var locked = false
        var settledByRelease = false
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    settledByRelease = true
                    break
                }
                val delta = change.positionChange()
                totalDx += delta.x
                totalDy += delta.y
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!locked) {
                    if (abs(totalDy) > touchSlopPx && abs(totalDy) * 1.2f >= abs(totalDx)) break
                    if (totalDx < -touchSlopPx && abs(totalDx) >= abs(totalDy) * 1.25f) locked = true
                }
                if (locked) {
                    change.consume()
                    onDragPx(totalDx.coerceIn(-sidebarWidthPx, 0f))
                }
            }
        } finally {
            if (locked) {
                val vx = tracker.calculateVelocity().x
                val dismiss = settledByRelease &&
                    (totalDx < -sidebarWidthPx * 0.28f || vx < -450f * density)
                if (dismiss) onDismiss() else onSnapBack()
            }
        }
    }
}

@Composable
private fun SidebarContent(
    activeTab: LiquidRootTab,
    shortcuts: List<SidebarLibraryShortcut>,
    activeSidebarShortcutId: String?,
    onDismiss: () -> Unit,
    onSelectTab: (LiquidRootTab) -> Unit,
    onSelectShortcut: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDarkTheme: (() -> Unit)?,
    onToggleGlassMode: (() -> Unit)?,
) {
    val colors = IrisLiquidTheme.colors
    val config = IrisLiquidTheme.config
    val primaryTabs = remember { computeSidebarPrimaryTabs() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val sizing = resolveSidebarSizing(maxHeight.value)
        Column(modifier = Modifier.fillMaxSize()) {
            SidebarHeader(
                onDismiss = onDismiss,
                topPaddingDp = sizing.headerTopDp,
                bottomPaddingDp = sizing.headerBottomDp,
                buttonSizeDp = sizing.headerBtnDp,
            )

            SidebarBodyColumn(
                modifier = Modifier.weight(1f),
                sizing = sizing,
                primaryTabs = primaryTabs,
                activeTab = activeTab,
                shortcuts = shortcuts,
                activeSidebarShortcutId = activeSidebarShortcutId,
                darkTheme = colors.darkTheme,
                onSelectTab = onSelectTab,
                onSelectShortcut = onSelectShortcut,
            )

            HorizontalDivider(color = colors.hairline)

            SidebarFooter(
                darkTheme = config.darkTheme,
                tintedMode = config.effectiveMode == LiquidGlassMode.Tinted,
                onOpenSettings = onOpenSettings,
                onToggleDarkTheme = onToggleDarkTheme,
                onToggleGlassMode = onToggleGlassMode,
                minHeightDp = sizing.footerMinDp,
                verticalPaddingDp = sizing.footerVerticalDp,
            )
        }
    }
}

@Composable
private fun SidebarBodyColumn(
    modifier: Modifier,
    sizing: SidebarLayoutSizing,
    primaryTabs: List<LiquidRootTab>,
    activeTab: LiquidRootTab,
    shortcuts: List<SidebarLibraryShortcut>,
    activeSidebarShortcutId: String?,
    darkTheme: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    onSelectShortcut: (String) -> Unit,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 10.dp, end = 10.dp, top = sizing.bodyTopDp.dp, bottom = sizing.bodyBottomDp.dp),
        verticalArrangement = Arrangement.spacedBy(sizing.groupGapDp.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(sizing.rowGapDp.dp)) {
            primaryTabs.forEach { tab ->
                val isSelected = activeSidebarShortcutId == null && tab == activeTab
                SidebarNavRow(
                    icon = tab.icon(isSelected),
                    iconSize = if (sizing.compact) 18.dp else 20.dp,
                    iconColor = sidebarIconColor(tab, darkTheme),
                    label = tab.label,
                    selected = isSelected,
                    count = null,
                    rowHeight = sizing.primaryRowDp.dp,
                    onClick = { onSelectTab(tab) },
                )
            }
        }

        if (shortcuts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(sizing.rowGapDp.dp)) {
                SidebarLibraryHeaderButton(
                    selected = activeSidebarShortcutId == null && activeTab == LiquidRootTab.Library,
                    minHeight = sizing.libraryLabelDp.dp,
                    onClick = { onSelectTab(LiquidRootTab.Library) },
                )
                shortcuts.forEach { shortcut ->
                    SidebarNavRow(
                        icon = shortcut.icon,
                        iconSize = if (sizing.compact) 16.dp else 17.dp,
                        label = shortcut.label,
                        selected = shortcut.id == activeSidebarShortcutId,
                        count = shortcut.count,
                        rowHeight = sizing.shortcutRowDp.dp,
                        onClick = { onSelectShortcut(shortcut.id) },
                    )
                }
            }
        }
    }
}
