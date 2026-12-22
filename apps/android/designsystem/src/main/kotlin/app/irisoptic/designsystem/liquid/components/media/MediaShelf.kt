package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropController
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.coroutines.flow.distinctUntilChanged

internal fun computeMediaShelfScrollStepPx(viewportWidthPx: Int, delta: Int): Float =
    delta * viewportWidthPx * 0.78f

internal fun resolveMediaShelfArrowAlpha(enabled: Boolean): Float =
    if (enabled) 1f else 0.34f

/**
 * Horizontal media shelf aligned to `IrisLiquidTheme.metrics` responsive margins & card gaps.
 * Synchronizes `LazyListState.isScrollInProgress` with [LocalLiquidBackdropController] so touch
 * highlights pause cleanly during fast horizontal flings.
 */
@Composable
fun MediaShelf(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null,
    seeAllLabel: String = "查看全部",
    headerAccessory: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues? = null,
    inlineAccessory: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val listState = rememberLazyListState()
    val backdropController = LocalLiquidBackdropController.current
    val resolvedPadding = contentPadding ?: remember(metrics.pageMargin) {
        PaddingValues(horizontal = metrics.pageMargin)
    }

    LaunchedEffect(listState, backdropController) {
        if (backdropController == null) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                backdropController.isFastScrolling = scrolling
            }
    }

    DisposableEffect(backdropController) {
        onDispose {
            if (backdropController != null && listState.isScrollInProgress) {
                backdropController.isFastScrolling = false
            }
        }
    }

    val isInlineWide = metrics.viewportWidthDp >= 1100.dp
    val belowHeaderAccessory = headerAccessory ?: inlineAccessory?.takeIf { !isInlineWide }

    Column(modifier = modifier.fillMaxWidth()) {
        MediaShelfHeader(
            title = title,
            subtitle = subtitle,
            onSeeAllClick = onSeeAllClick,
            seeAllLabel = seeAllLabel,
            listState = listState,
            inlineAccessory = inlineAccessory.takeIf { isInlineWide },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.pageMargin),
        )

        if (belowHeaderAccessory != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.pageMargin),
            ) {
                belowHeaderAccessory()
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            state = listState,
            contentPadding = resolvedPadding,
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * Convenience [MediaShelf] overload rendering a list of [PosterCardModel] items with stable keys.
 */
@Composable
fun MediaPosterShelf(
    title: String,
    items: List<PosterCardModel>,
    onItemClick: (PosterCardModel) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null,
    seeAllLabel: String = "查看全部",
    headerAccessory: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues? = null,
    cardWidth: Dp? = null,
    inlineAccessory: (@Composable () -> Unit)? = null,
) {
    MediaShelf(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onSeeAllClick = onSeeAllClick,
        seeAllLabel = seeAllLabel,
        headerAccessory = headerAccessory,
        contentPadding = contentPadding,
        inlineAccessory = inlineAccessory,
    ) {
        items(
            items = items,
            key = { it.id },
        ) { item ->
            PosterCard(
                item = item,
                onClick = { onItemClick(item) },
                width = cardWidth,
            )
        }
    }
}

@Composable
fun MediaShelfHeader(
    title: String,
    subtitle: String?,
    onSeeAllClick: (() -> Unit)?,
    seeAllLabel: String,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null,
    inlineAccessory: (@Composable () -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val showInline = metrics.viewportWidthDp >= 1100.dp && inlineAccessory != null

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = if (showInline) Modifier else Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.fg,
                fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showInline) {
            Box(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                inlineAccessory?.invoke()
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (onSeeAllClick != null) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = metrics.minTouchTarget)
                        .tactilePress(
                            scale = TactilePressScale.Pill,
                            role = Role.Button,
                            onClick = onSeeAllClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = seeAllLabel,
                        color = colors.accent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            if (metrics.isWideLayout && listState != null) ShelfArrows(listState)
        }
    }
}

@Composable
private fun ShelfArrows(state: LazyListState) {
    if (!state.canScrollForward && !state.canScrollBackward) return
    val scope = rememberCoroutineScope()
    fun step(delta: Int) {
        val distancePx = computeMediaShelfScrollStepPx(state.layoutInfo.viewportSize.width, delta)
        if (distancePx == 0f) return
        scope.launch { state.animateScrollBy(distancePx) }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ShelfArrowCircleButton(
            icon = LiquidIcons.Back,
            contentDescription = "上一页",
            enabled = state.canScrollBackward,
            onClick = { step(-1) },
        )
        ShelfArrowCircleButton(
            icon = LiquidIcons.ChevronRight,
            contentDescription = "下一页",
            enabled = state.canScrollForward,
            onClick = { step(1) },
        )
    }
}

@Composable
private fun ShelfArrowCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Box(
        modifier = Modifier
            .size(34.dp)
            .alpha(resolveMediaShelfArrowAlpha(enabled))
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(1.dp, colors.ctrlBorder, CircleShape)
            .tactilePress(
                scale = TactilePressScale.Icon,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.fg,
            modifier = Modifier.size(15.dp),
        )
    }
}
