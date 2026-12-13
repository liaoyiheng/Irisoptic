package app.irisoptic.uitv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisSection
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val tvSections = listOf(IrisSection.DRAMA, IrisSection.ANIME, IrisSection.LIVE, IrisSection.IPTV)
internal fun IrisSection.tvRealm() = when (this) {
    IrisSection.DRAMA -> IrisRealm.DRAMA
    IrisSection.ANIME -> IrisRealm.ANIME
    IrisSection.LIVE -> IrisRealm.LIVE
    IrisSection.IPTV -> IrisRealm.TV
}

@Composable
internal fun TvDock(
    section: IrisSection,
    visible: Boolean,
    onTab: (IrisSection) -> Unit,
    search: () -> Unit,
    library: () -> Unit,
    settings: () -> Unit,
    modifier: Modifier = Modifier,
    isHomeRoute: Boolean = true,
    activeUtility: String? = null,
    deepScroll: Boolean = false,
    forceDark: Boolean = false,
) {
    val motion = IrisTheme.motion
    val dark = forceDark || IrisTheme.isDark
    val tokens = IrisTheme.tokens
    val visibility = animateFloatAsState(if (visible) 1f else 0f, motion.cinemaTween(), label = "dock visibility")
    val vignetteAlpha by animateFloatAsState(if (deepScroll) 1f else 0f, motion.cinemaTween(), label = "dock vignette")
    val vignetteColor = if (dark) Color(0xFF09090B) else Color(0xFFF2F1EE)
    val vignetteBrush = remember(dark) {
        Brush.verticalGradient(
            0f to vignetteColor.copy(alpha = if (dark) 0.88f else 0.94f),
            0.68f to vignetteColor.copy(alpha = if (dark) 0.50f else 0.62f),
            1f to Color.Transparent,
        )
    }
    if (visible || visibility.value > 0f) BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(88.dp)
            .graphicsLayer {
                alpha = visibility.value
                if (!motion.reduced) translationY = (visibility.value - 1f) * 80.dp.toPx()
            }
            .background(if (vignetteAlpha > 0f) vignetteBrush else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)), alpha = vignetteAlpha),
    ) {
        val dense = maxWidth < 780.dp
        val veryDense = maxWidth < 615.dp
        val hPad = if (dense) 20.dp else 56.dp
        Box(Modifier.fillMaxSize().padding(start = hPad, end = hPad, top = 24.dp, bottom = 8.dp)) {
        Row(
            Modifier.align(Alignment.CenterStart),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val mark = if (dark) app.irisoptic.designsystem.R.drawable.iris_brand_icon_dark
            else app.irisoptic.designsystem.R.drawable.iris_brand_icon_light
            Image(painterResource(mark), null, Modifier.size(if (veryDense) 30.dp else 36.dp))
            if (!veryDense) Text(
                "Irisoptic",
                color = tokens.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
            )
        }
        val tabWidth = when { veryDense -> 58.dp; dense -> 72.dp; else -> 90.dp }
        TvDockTabs(
            section = section,
            tabWidth = tabWidth,
            enabled = visible,
            isHomeRoute = isHomeRoute,
            showGlider = activeUtility == null,
            forceDark = forceDark,
            onTab = onTab,
            modifier = Modifier.align(Alignment.Center),
        )
        Row(
            Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(if (veryDense) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val orbSize = when { veryDense -> 32.dp; dense -> 36.dp; else -> 40.dp }
            LiquidGlassSurface(shape = CircleShape, tier = LiquidGlassTier.FROSTED_NAV, forceDark = forceDark) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvDockOrb("搜索", IrisIcons.Search, "dock-search", orbSize, active = activeUtility == "dock-search", forceDark = forceDark, enabled = visible, onClick = search)
                    TvDockOrb("收藏与历史", IrisIcons.Bookmark, "dock-library", orbSize, active = activeUtility == "dock-library", forceDark = forceDark, enabled = visible, onClick = library)
                    TvDockOrb("设置", IrisIcons.Settings, "dock-settings", orbSize, active = activeUtility == "dock-settings", forceDark = forceDark, enabled = visible, onClick = settings)
                }
            }
            TvClock(tokens.textSecondary)
        }
        }
    }
}

@Composable
private fun TvDockTabs(
    section: IrisSection,
    tabWidth: Dp,
    enabled: Boolean,
    isHomeRoute: Boolean,
    showGlider: Boolean,
    forceDark: Boolean,
    onTab: (IrisSection) -> Unit,
    modifier: Modifier,
) {
    val motion = IrisTheme.motion
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(section.tvRealm())
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    var hovered by remember { mutableStateOf<IrisSection?>(null) }
    val target = tvSections.indexOf(hovered ?: section).toFloat()
    val position = animateFloatAsState(target, motion.springOrFast(), label = "dock glider")
    val gliderAlpha by animateFloatAsState(if (showGlider) 1f else 0f, motion.cinemaTween(motion.fastMs), label = "glider alpha")
    val labels = listOf("追剧", "追番", "直播", "电视")
    val tabGap = 2.dp
    val dropletRim = remember(accent.rim) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.72f), accent.rim, Color.White.copy(alpha = 0.24f)))
    }
    LiquidGlassSurface(modifier, CircleShape, LiquidGlassTier.FROSTED_NAV, forceDark = forceDark) {
        Box(Modifier.padding(4.dp)) {
            if (gliderAlpha > 0f) {
                Box(
                    Modifier
                        .width(tabWidth)
                        .height(40.dp)
                        .graphicsLayer {
                            alpha = gliderAlpha
                            translationX = (tabWidth + tabGap).toPx() * position.value
                            val stretch = kotlin.math.abs(target - position.value).coerceIn(0f, 1f)
                            scaleX = if (motion.reduced) 1f else 1f + stretch * 0.16f
                            scaleY = if (motion.reduced) 1f else 1f - stretch * 0.08f
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.30f),
                                0.65f to accent.tint,
                                1f to accent.tint,
                            ),
                            CircleShape,
                        )
                        .border(1.dp, dropletRim, CircleShape),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(tabGap), verticalAlignment = Alignment.CenterVertically) {
                tvSections.forEachIndexed { index, tab ->
                    val handle = rememberTvFocusHandle(tab, onFocus = { focused ->
                        if (focused) hovered = tab else if (hovered == tab) hovered = null
                    })
                    val focused by handle.focus
                    val scale by animateFloatAsState(if (focused && !motion.reduced) 1.06f else 1f, motion.springOrFast(), label = "dock tab scale")
                    TvFocusDwell(enabled && focused, isHomeRoute && tab == section, 85) { onTab(tab) }
                    val active = showGlider && tab == section
                    val textColor = when {
                        focused -> tokens.focusInk
                        active && !tokens.isDark -> accent.fg
                        active -> tokens.textPrimary
                        else -> tokens.textSecondary
                    }
                    Box(
                        Modifier
                            .width(tabWidth)
                            .height(40.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .then(if (focused) Modifier.background(tokens.focusBg, CircleShape) else Modifier)
                            .clip(CircleShape)
                            .then(handle.modifier)
                            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Tab) {
                                view.playTvSound(sound, TvSoundKind.OK)
                                onTab(tab)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            labels[index],
                            color = textColor,
                            fontSize = 16.sp,
                            fontWeight = if (focused || active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvDockOrb(
    label: String,
    icon: ImageVector,
    id: Any,
    size: Dp,
    active: Boolean,
    forceDark: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val motion = IrisTheme.motion
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    val handle = rememberTvFocusHandle(id)
    val focused by handle.focus
    val scale by animateFloatAsState(if (focused && !motion.reduced) 1.12f else 1f, motion.springOrFast(), label = "dock orb scale")
    val bg = when {
        focused -> tokens.focusBg
        active -> accent.tint
        else -> Color.Transparent
    }
    val tint = when {
        focused -> tokens.focusInk
        active -> accent.fg
        else -> tokens.textSecondary
    }
    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.42f
            }
            .clip(CircleShape)
            .background(bg, CircleShape)
            .then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button) {
                view.playTvSound(sound, TvSoundKind.OK)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(size * 0.45f), tint = tint)
    }
}

@Composable
internal fun TvOrb(
    label: String,
    icon: ImageVector,
    id: Any,
    size: Dp,
    modifier: Modifier = Modifier,
    forceDark: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val handle = rememberTvFocusHandle(id)
    val focused by handle.focus
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    LiquidGlassOrb(
        modifier
            .then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button) {
                view.playTvSound(sound, TvSoundKind.OK)
                onClick()
            },
        size,
        forceDark,
        focused = focused,
    ) {
        Icon(icon, label, Modifier.size(size * 0.43f).graphicsLayer { alpha = if (enabled) 1f else 0.42f })
    }
}

@Composable
private fun TvClock(color: Color) {
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var label by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(formatter) {
        while (true) {
            label = formatter.format(Date())
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    Text(
        label,
        color = color,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
    )
}
