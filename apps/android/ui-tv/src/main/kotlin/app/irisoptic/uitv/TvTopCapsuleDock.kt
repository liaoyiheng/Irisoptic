package app.irisoptic.uitv

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisPrismUnderline
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.NavTab

internal enum class TvMineSection {
    Library,
    Records,
}

internal enum class TvNavDestination(
    val label: String,
    val tab: NavTab?,
    val showCatalog: Boolean = false,
    val mineSection: TvMineSection? = null,
    val isConnect: Boolean = false,
) {
    Cinema("放映室", NavTab.Vod, showCatalog = false),
    Catalog("片库", NavTab.Vod, showCatalog = true),
    Live("直播", NavTab.Live),
    Library("片单", NavTab.Mine, mineSection = TvMineSection.Library),
    Records("记录", NavTab.Mine, mineSection = TvMineSection.Records),
    Connect("连接", tab = null, isConnect = true),
    Settings("设置", NavTab.Settings),
}

@Composable
internal fun TvTopCapsuleDock(
    selectedTab: NavTab,
    showCatalog: Boolean,
    mineSection: TvMineSection,
    showConnect: Boolean,
    cinema: Boolean,
    activeSiteName: String,
    activeSiteLatencyMs: Long?,
    siteHealthy: Boolean,
    sourceFocus: FocusRequester,
    onSelectDestination: (TvNavDestination) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val destinations = TvNavDestination.entries
    val selected = when {
        showConnect -> destinations.indexOf(TvNavDestination.Connect)
        selectedTab == NavTab.Search -> -1
        selectedTab == NavTab.Vod -> destinations.indexOf(
            if (showCatalog) TvNavDestination.Catalog else TvNavDestination.Cinema,
        )
        selectedTab == NavTab.Live -> destinations.indexOf(TvNavDestination.Live)
        selectedTab == NavTab.Mine -> destinations.indexOf(
            if (mineSection == TvMineSection.Library) TvNavDestination.Library else TvNavDestination.Records,
        )
        selectedTab == NavTab.Settings -> destinations.indexOf(TvNavDestination.Settings)
        else -> -1
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(86.dp)
            .padding(start = 48.dp, top = 12.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TvBrandWordmarkButton(
            cinema = cinema,
            onClick = { onSelectDestination(TvNavDestination.Cinema) },
        )

        TvNavCapsuleBar(
            destinations = destinations,
            selectedIndex = selected,
            cinema = cinema,
            onSelect = onSelectDestination,
        )

        TvTopRightActions(
            cinema = cinema,
            searchSelected = selectedTab == NavTab.Search && !showConnect,
            activeSiteName = activeSiteName,
            activeSiteLatencyMs = activeSiteLatencyMs,
            siteHealthy = siteHealthy,
            sourceFocus = sourceFocus,
            onOpenSearch = onOpenSearch,
            onOpenSourceDrawer = onOpenSourceDrawer,
        )
    }
}

@Composable
private fun TvBrandWordmarkButton(
    cinema: Boolean,
    onClick: () -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.96f)
            .irisPrismFocusRing(focused = focused, shape = shape)
            .clip(shape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvCrystalBrandIcon(cinema = cinema, size = 40.dp)
        Text(
            text = "Irisoptic",
            style = IrisTypography.modalTitle.copy(
                fontSize = 24.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.title,
            ),
            color = if (cinema) Color.White else palette.tx,
            maxLines = 1,
        )
    }
}

@Composable
internal fun TvCrystalBrandIcon(
    cinema: Boolean,
    size: Dp,
) {
    val palette = IrisTheme.palette
    val tileShape = RoundedCornerShape(10.dp)
    val darkSurface = cinema || palette.bg.red < 0.2f
    val bgBrush = if (darkSurface) {
        Brush.linearGradient(listOf(Color(0xFF1A1D2EL), Color(0xFF0E101BL)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFFFFFFFL), Color(0xFFEEF2FFL)))
    }
    val prismRing = Brush.sweepGradient(
        listOf(palette.prismStart, palette.prismMid, palette.prismEnd, palette.prismStart),
    )

    Box(
        modifier = Modifier
            .size(size)
            .shadow(8.dp, tileShape, clip = false, ambientColor = palette.prismStart.copy(alpha = 0.3f))
            .clip(tileShape)
            .background(bgBrush)
            .border(
                1.dp,
                if (darkSurface) Color.White.copy(alpha = 0.22f) else palette.prismStart.copy(alpha = 0.35f),
                tileShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.68f)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = w * 0.42f
            drawCircle(
                brush = prismRing,
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = w * 0.12f),
            )
            val facet = Path().apply {
                moveTo(cx, cy - r * 0.56f)
                lineTo(cx + r * 0.52f, cy)
                lineTo(cx, cy + r * 0.56f)
                lineTo(cx - r * 0.52f, cy)
                close()
            }
            drawPath(
                path = facet,
                brush = Brush.linearGradient(listOf(palette.prismStart, palette.prismEnd)),
                alpha = 0.32f,
            )
            drawPath(
                path = facet,
                color = if (darkSurface) Color.White.copy(alpha = 0.85f) else palette.accent,
                style = Stroke(width = w * 0.06f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
private fun TvNavCapsuleBar(
    destinations: List<TvNavDestination>,
    selectedIndex: Int,
    cinema: Boolean,
    onSelect: (TvNavDestination) -> Unit,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val focusShape = RoundedCornerShape(10.dp)

    Row(
        modifier = Modifier
            .height(48.dp)
            .irisGlass(
                variant = if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface,
                shape = CircleShape,
            )
            .padding(horizontal = 24.dp)
            .focusGroup()
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        destinations.forEachIndexed { index, destination ->
            val active = index == selectedIndex
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusedAsState()
            val targetColor = when {
                cinema && (active || focused) -> Color.White
                cinema -> Color.White.copy(alpha = 0.68f)
                active || focused -> palette.tx
                else -> palette.tx3
            }
            val textColor by animateColorAsState(
                targetValue = targetColor,
                animationSpec = IrisMotion.fast(reduced),
                label = "tvNavTextColor",
            )

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(IntrinsicSize.Max)
                    .pressScale(interactions, hoverScale = 1.04f, focusScale = 1.04f, pressedScale = 0.96f)
                    .irisPrismFocusRing(focused = focused, shape = focusShape)
                    .clip(focusShape)
                    .selectable(
                        selected = active,
                        interactionSource = interactions,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(destination) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = destination.label,
                    color = textColor,
                    style = IrisTypography.label.copy(
                        fontSize = 17.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
                if (active) {
                    IrisPrismUnderline(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                        height = 3.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvTopRightActions(
    cinema: Boolean,
    searchSelected: Boolean,
    activeSiteName: String,
    activeSiteLatencyMs: Long?,
    siteHealthy: Boolean,
    sourceFocus: FocusRequester,
    onOpenSearch: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
) {
    val palette = IrisTheme.palette
    val searchInteractions = remember { MutableInteractionSource() }
    val searchFocused by searchInteractions.collectIsFocusedAsState()
    val siteInteractions = remember { MutableInteractionSource() }
    val siteFocused by siteInteractions.collectIsFocusedAsState()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val searchBgModifier = if (searchSelected) {
            Modifier.background(if (cinema) Color.White else palette.priBg, CircleShape)
        } else {
            Modifier.irisGlass(
                variant = if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface,
                shape = CircleShape,
            )
        }
        val searchIconTint = when {
            searchSelected && cinema -> Color(0xFF0B0D14L)
            searchSelected -> palette.priTx
            cinema -> Color.White
            else -> palette.tx
        }

        Box(
            modifier = Modifier
                .size(44.dp)
                .pressScale(searchInteractions, hoverScale = 1.04f, focusScale = 1.04f, pressedScale = 0.96f)
                .irisPrismFocusRing(focused = searchFocused || searchSelected, shape = CircleShape, isCta = true)
                .then(searchBgModifier)
                .clip(CircleShape)
                .clickable(
                    interactionSource = searchInteractions,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenSearch,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "打开 TV 检索",
                tint = searchIconTint,
                modifier = Modifier.size(18.dp),
            )
        }

        Row(
            modifier = Modifier
                .height(44.dp)
                .focusRequester(sourceFocus)
                .pressScale(siteInteractions, hoverScale = 1.03f, focusScale = 1.03f, pressedScale = 0.96f)
                .irisPrismFocusRing(focused = siteFocused, shape = CircleShape)
                .irisGlass(
                    variant = if (cinema) IrisGlassVariant.Cinema else IrisGlassVariant.Surface,
                    shape = CircleShape,
                )
                .clip(CircleShape)
                .clickable(
                    interactionSource = siteInteractions,
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenSourceDrawer,
                )
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(if (siteHealthy) palette.ok else palette.warn, CircleShape),
            )
            Text(
                text = activeSiteName,
                modifier = Modifier.widthIn(max = 136.dp),
                style = IrisTypography.label.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (cinema) Color.White else palette.tx,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            activeSiteLatencyMs?.let { latency ->
                val label = if (latency >= 0L) "${latency}ms" else "超时"
                val muted = if (cinema) Color.White.copy(alpha = 0.70f) else palette.tx3
                Text(
                    text = label,
                    style = IrisTypography.micro.copy(fontSize = 12.5.sp).tabularNums(),
                    color = if (latency >= 0L) muted else palette.warn,
                    maxLines = 1,
                )
            }
        }
    }
}
