package app.irisoptic.uitv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisCinemaSlider
import app.irisoptic.designsystem.IrisDarkPalette
import app.irisoptic.designsystem.IrisMorphIsland
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.player.engine.PlayerProgress
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow
import uniffi.iris_ffi.FfiQualityOption

internal enum class TvPlayerPanel { Lines, Episodes, Quality, Settings, Cast }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvPlayerMorphIsland(
    panel: TvPlayerPanel?,
    panelFocus: FocusRequester,
    barFocus: FocusRequester,
    panelContent: @Composable (TvPlayerPanel) -> Unit,
    barContent: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val radius by animateDpAsState(
        if (panel == null) 40.dp else 18.dp,
        IrisMotion.springMorph(reduced),
        label = "Player island corners",
    )
    var lastPanel by remember { mutableStateOf(panel) }
    if (panel != null) SideEffect { lastPanel = panel }

    IrisMorphIsland(
        expanded = panel != null,
        drawerKey = panel ?: lastPanel,
        maxDrawerHeight = 360.dp,
        shape = RoundedCornerShape(radius),
        modifier = Modifier.widthIn(min = 700.dp, max = 920.dp),
        drawerContent = {
            val content = panel ?: lastPanel
            if (content != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .focusProperties {
                            canFocus = panel != null
                            exit = { if (it == FocusDirection.Down) barFocus else FocusRequester.Default }
                        }
                        .focusGroup(),
                ) {
                    panelContent(content)
                }
            }
        },
        barContent = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusProperties {
                        exit = { if (it == FocusDirection.Up && panel != null) panelFocus else FocusRequester.Default }
                    }
                    .focusGroup()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                barContent()
            }
        },
    )
}

@Composable
internal fun TvPlayerPanelHeading(
    title: String,
    closeFocus: FocusRequester,
    onClose: () -> Unit,
    subtitle: String? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = Color.White,
                style = IrisTypography.sectionTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = .70f),
                    style = IrisTypography.caption.tabularNums().copy(fontSize = 15.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailingActions != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailingActions,
            )
        }
        IrisCinemaButton(
            onClick = onClose,
            variant = IrisCinemaButtonVariant.CircleGlass,
            modifier = Modifier.focusRequester(closeFocus).size(36.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            Icon(Icons.Rounded.Close, "收起面板", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun <T> TvPlayerSegments(
    items: List<T>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    label: (T) -> String,
) {
    TvSlidingSegments(
        items = items,
        selected = selectedIndex,
        onSelect = onSelect,
        cinema = true,
        label = label,
    )
}

@Composable
internal fun TvLiveTimelineStrip(lineLatency: String?) {
    val palette = IrisTheme.palette
    Row(
        modifier = Modifier
            .widthIn(max = 920.dp)
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvLiveStatusBadge()
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 3.5.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            palette.prismStart,
                            palette.prismMid,
                            palette.prismEnd,
                            Color.White.copy(alpha = 0.24f),
                        ),
                    ),
                    CircleShape,
                ),
        )
        if (!lineLatency.isNullOrBlank()) {
            Text(
                text = "延迟 $lineLatency",
                color = IrisDarkPalette.tx2,
                fontSize = 15.sp,
                style = TabularNums,
            )
        }
    }
}

@Composable
internal fun TvTimelineRow(
    progressFlow: StateFlow<PlayerProgress>,
    timelineFocus: FocusRequester,
    scrubState: TvTimelineScrubState,
    onBumpHud: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit,
) {
    val palette = IrisTheme.palette
    val prismBrush = IrisTheme.prismBrush
    val progress by progressFlow.collectAsStateWithLifecycle()
    val duration = progress.durationMs
    if (duration <= 0L) return
    var focused by remember { mutableStateOf(false) }
    val scrubbing = scrubState.previewPositionMs != null
    val displayPosition = (scrubState.previewPositionMs ?: progress.positionMs).coerceIn(0L, duration)
    val fraction = displayPosition.toFloat() / duration
    val height by animateFloatAsState(
        when {
            scrubbing -> 7.5f
            focused -> 6.5f
            else -> 3.5f
        },
        IrisMotion.press(rememberReducedMotion()),
        label = "Timeline glow height",
    )

    Column(
        modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (scrubbing) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .background(Color.White.copy(alpha = 0.14f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "预览跳转 ${formatTvTime(displayPosition)}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TabularNums,
                )
                scrubState.stepLabel?.let { step ->
                    Text(
                        text = step,
                        color = palette.cinemaAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularNums,
                    )
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = formatTvTime(displayPosition),
                color = if (focused || scrubbing) Color.White else IrisDarkPalette.tx2,
                fontSize = 15.sp,
                fontWeight = if (focused || scrubbing) FontWeight.SemiBold else FontWeight.Normal,
                style = TabularNums,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .irisPrismFocusRing(focused = focused || scrubbing, shape = CircleShape)
                    .then(
                        if (focused || scrubbing) {
                            Modifier
                                .background(Color.White.copy(alpha = 0.10f), CircleShape)
                                .padding(horizontal = 8.dp)
                        } else {
                            Modifier.padding(horizontal = 2.dp)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IrisCinemaSlider(
                    value = fraction,
                    onValueChange = {
                        scrubState.setSliderPosition((it * duration).roundToLong().coerceIn(0L, duration))
                        onBumpHud()
                    },
                    onValueChangeFinished = {
                        scrubState.consumePreview()?.let { target ->
                            onSeek(target)
                            onSeekFinished(target)
                        }
                    },
                    timeLabel = { formatTvTime((it * duration).roundToLong()) },
                    drawTrack = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(timelineFocus)
                        .onFocusChanged { state ->
                            val wasFocused = focused
                            focused = state.hasFocus
                            if (wasFocused && !state.hasFocus && scrubState.previewPositionMs != null) {
                                scrubState.consumePreview()?.let { target ->
                                    onSeek(target)
                                    onSeekFinished(target)
                                }
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    scrubState.step(-1, progressFlow.value.positionMs, duration)
                                    onBumpHud()
                                    true
                                }
                                Key.DirectionRight -> {
                                    scrubState.step(1, progressFlow.value.positionMs, duration)
                                    onBumpHud()
                                    true
                                }
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    val target = scrubState.consumePreview()
                                    if (target != null) {
                                        onSeek(target)
                                        onSeekFinished(target)
                                        onBumpHud()
                                        true
                                    } else {
                                        false
                                    }
                                }
                                else -> false
                            }
                        }
                        .tvTimelineTrack(
                            progress = fraction,
                            buffered = progress.bufferedPercent / 100f,
                            thickness = height,
                            focused = focused || scrubbing,
                            prismBrush = prismBrush,
                            glowStart = palette.prismStart,
                            glowEnd = palette.prismEnd,
                        ),
                )
            }
            Text(
                text = "-${formatTvTime(duration - displayPosition)}",
                color = if (focused || scrubbing) IrisDarkPalette.tx else IrisDarkPalette.tx2,
                fontSize = 15.sp,
                style = TabularNums,
            )
        }
    }
}

private fun Modifier.tvTimelineTrack(
    progress: Float,
    buffered: Float,
    thickness: Float,
    focused: Boolean,
    prismBrush: Brush,
    glowStart: Color,
    glowEnd: Color,
): Modifier = drawBehind {
    val inset = 6.5.dp.toPx()
    val trackWidth = (size.width - inset * 2).coerceAtLeast(0f)
    val center = center.y
    val y = thickness.dp.toPx()
    val live = trackWidth * progress
    drawRoundRect(
        Color.White.copy(alpha = if (focused) .26f else .18f),
        Offset(inset, center - y / 2),
        Size(trackWidth, y),
        CornerRadius(y / 2),
    )
    drawRoundRect(
        Color.White.copy(alpha = .32f),
        Offset(inset, center - y / 2),
        Size(trackWidth * buffered.coerceIn(0f, 1f), y),
        CornerRadius(y / 2),
    )
    if (live > 0f) {
        val glow = if (focused) 12.dp.toPx() else 9.dp.toPx()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.35f to glowStart.copy(alpha = if (focused) .38f else .26f),
                0.5f to glowEnd.copy(alpha = if (focused) .46f else .30f),
                0.65f to glowStart.copy(alpha = if (focused) .38f else .26f),
                1f to Color.Transparent,
                startY = center - glow,
                endY = center + glow,
            ),
            Offset(inset, center - glow),
            Size(live, glow * 2),
        )
        drawRoundRect(prismBrush, Offset(inset, center - y / 2), Size(live, y), CornerRadius(y / 2))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvPlayerQualityPanel(
    qualityOptions: List<FfiQualityOption>,
    activeQualityIndex: Int,
    activeQualityLabel: String,
    entryFocus: FocusRequester,
    closeFocus: FocusRequester,
    onSelectQuality: (FfiQualityOption) -> Unit,
    onClose: () -> Unit,
) {
    val resolvedIndex = if (activeQualityIndex in qualityOptions.indices) {
        activeQualityIndex
    } else {
        qualityOptions.indexOfFirst {
            activeQualityLabel.isNotBlank() &&
                (it.label == activeQualityLabel || it.quality == activeQualityLabel)
        }
    }
    val initialFocusIndex = if (resolvedIndex in qualityOptions.indices) resolvedIndex else 0
    Column(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvPlayerPanelHeading(
            title = "清晰度",
            closeFocus = closeFocus,
            onClose = onClose,
            subtitle = "遥控器方向键选择后确认切换",
        )
        if (qualityOptions.isEmpty()) {
            Text(
                text = "暂无可选清晰度",
                color = IrisDarkPalette.tx2,
                style = IrisTypography.body.copy(fontSize = 15.sp),
            )
        } else {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                qualityOptions.forEachIndexed { index, option ->
                    val selected = index == resolvedIndex
                    val label = option.label.ifBlank { option.quality }.ifBlank { "默认" }
                    IrisCinemaButton(
                        onClick = { onSelectQuality(option) },
                        variant = if (selected) IrisCinemaButtonVariant.PrimaryWhite else IrisCinemaButtonVariant.CinemaGlass,
                        modifier = if (index == initialFocusIndex) Modifier.focusRequester(entryFocus) else Modifier,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = label,
                            style = IrisTypography.label.tabularNums().copy(
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }
    }
}
