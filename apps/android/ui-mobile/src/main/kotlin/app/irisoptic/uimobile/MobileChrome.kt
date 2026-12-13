package app.irisoptic.uimobile

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.CastPresenter
import app.irisoptic.featurestate.CastState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.IrisSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalMobileTablet = staticCompositionLocalOf { false }
internal val LocalMobileAmbient = staticCompositionLocalOf<MobileAmbientState?> { null }

internal class MobileAmbientState {
    var image by mutableStateOf<String?>(null)
    var deepScroll by mutableStateOf(false)
}

internal fun IrisSection.mobileRealm() = when (this) {
    IrisSection.DRAMA -> IrisRealm.DRAMA
    IrisSection.ANIME -> IrisRealm.ANIME
    IrisSection.LIVE -> IrisRealm.LIVE
    IrisSection.IPTV -> IrisRealm.TV
}

private val sectionNames = listOf("追剧", "追番", "直播", "电视")
private val sectionIcons get() = listOf(IrisIcons.Drama, IrisIcons.Anime, IrisIcons.Live, IrisIcons.Tv)

@Composable
internal fun MobileHeader(
    section: IrisSection,
    route: String?,
    tablet: Boolean,
    back: () -> Unit,
    search: () -> Unit,
    openFile: () -> Unit,
    open: (String) -> Unit,
    dark: Boolean,
    toggleTheme: () -> Unit,
) {
    if (route == "player" || (!tablet && route == "live-room")) return
    val title = when (route?.substringBefore(':')) {
        "discover" -> "分类筛选"
        "anime-discover" -> "番剧筛选"
        "catalog" -> "作品档案"
        "person" -> "人物档案"
        "live-platform" -> "平台与分区目录"
        "search" -> "搜索"
        "library" -> "收藏与历史"
        "settings" -> "设置"
        "pan-manager" -> "网盘账号管理"
        "live-room" -> "直播间"
        else -> sectionNames[section.ordinal]
    }
    Row(
        Modifier.fillMaxWidth().padding(
            start = if (tablet) 26.dp else 18.dp,
            end = if (tablet) 26.dp else 18.dp,
            top = if (tablet) 16.dp else 12.dp,
            bottom = 10.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (route != null) MobileOrb(IrisIcons.Back, "返回", back, size = 38.dp)
        else if (!tablet) MobileBrandMark(28.dp)
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.02).sp,
            color = IrisTheme.tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (route == null) {
            if (tablet) {
                TabletSearchPill(search)
                MobileOrb(IrisIcons.Folder, "打开本地媒体", openFile, size = 38.dp)
                MobileOrb(if (dark) IrisIcons.Sun else IrisIcons.Moon, "切换主题", toggleTheme, size = 38.dp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MobileOrb(IrisIcons.Bookmark, "收藏与历史", { open("library:0") }, size = 38.dp)
                    MobileOrb(IrisIcons.Settings, "设置", { open("settings") }, size = 38.dp)
                }
            }
        }
    }
}

@Composable
private fun TabletSearchPill(onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = MobilePressScale(pressed, 0.96f)
    val bg = if (tokens.isDark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.78f)
    Row(
        Modifier.widthIn(min = 210.dp).height(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape).background(bg, CircleShape).border(1.dp, tokens.borderSubtle, CircleShape)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(IrisIcons.Search, null, Modifier.size(14.dp), tint = tokens.textMuted)
        Text("搜电影、番剧或全站片源…", fontSize = 13.sp, color = tokens.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MobileDock(
    castPresenter: CastPresenter,
    section: IrisSection,
    route: String?,
    show: Boolean,
    tablet: Boolean,
    search: () -> Unit,
    selectSection: (IrisSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showMini by remember(castPresenter) {
        castPresenter.state.map { it.remoteActive && !it.remoteVisible }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(castPresenter.state.value.let { it.remoteActive && !it.remoteVisible })
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val ime by remember(imeInsets, density) { derivedStateOf { imeInsets.getBottom(density) > 0 } }
    val visible = show && !tablet && !ime
    val reducedMotion = IrisTheme.reducedMotion
    val opacity = animateFloatAsState(if (visible) 1f else 0f, tween(if (reducedMotion) 0 else 180), label = "dock visibility")
    val animatingDock by remember { derivedStateOf { opacity.value > 0f } }
    val steadyVisible = visible && opacity.value >= 0.999f
    val mini = showMini && !ime
    val canvas = IrisTheme.tokens.canvas
    if (!visible && !animatingDock && !mini) return
    Box(modifier.fillMaxWidth()) {
        if (tablet) {
            if (mini) {
                MobileCastMiniHost(
                    castPresenter,
                    Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 26.dp, bottom = 20.dp).width(390.dp),
                )
            }
            return@Box
        }
        if (visible || animatingDock) {
            val fade = if (steadyVisible) Modifier else Modifier.graphicsLayer { alpha = opacity.value }
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(68.dp)
                    .then(fade)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, canvas.copy(alpha = .56f), canvas.copy(alpha = .86f)))),
            )
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (mini) MobileCastMiniHost(castPresenter, Modifier.fillMaxWidth())
            if (visible || animatingDock) {
                val selectedTab = if (isMobileUtilityRoute(route)) -1 else section.ordinal
                Row(
                    if (steadyVisible) Modifier else Modifier.graphicsLayer {
                        alpha = opacity.value
                        translationY = if (reducedMotion) 0f else (1f - opacity.value) * 12.dp.toPx()
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LiquidGlassSurface(Modifier.weight(1f).height(60.dp), CircleShape, LiquidGlassTier.FROSTED_NAV) {
                        MobileSegments(
                            sectionNames,
                            selectedTab,
                            { if (visible) selectSection(IrisSection.entries[it]) },
                            Modifier.padding(5.dp),
                            sectionIcons,
                            height = 50.dp,
                        )
                    }
                    MobileOrb(
                        IrisIcons.Search,
                        "搜索",
                        search,
                        size = 58.dp,
                        enabled = visible,
                        highlighted = route?.substringBefore(':') == "search",
                        floating = true,
                    )
                }
            }
        }
    }
}

private fun CastState.dockSlice(): CastState = CastState(
    remote = obj(
        "phase" to remote.text("phase", remote.text("state")).ifBlank { null },
        "deviceName" to remote.text("deviceName", remote.text("deviceId")).ifBlank { null },
        "title" to remote.text("title").ifBlank { null },
        "episodeName" to remote.text("episodeName").ifBlank { null },
    ),
    remoteActive = remoteActive,
    remoteVisible = remoteVisible,
    reportsProgress = reportsProgress,
)

@Composable
private fun MobileCastMiniHost(castPresenter: CastPresenter, modifier: Modifier = Modifier) {
    val cast by remember(castPresenter) {
        castPresenter.state.map { it.dockSlice() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(castPresenter.state.value.dockSlice())
    MobileCastMiniBar(castPresenter, cast, modifier)
}

@Composable
internal fun MobileRail(
    section: IrisSection,
    route: String?,
    select: (IrisSection) -> Unit,
    openSearch: () -> Unit,
    open: (String) -> Unit,
) {
    val routeKind = route?.substringBefore(':')
    val isUtil = isMobileUtilityRoute(route)
    LiquidGlassSurface(
        Modifier.padding(start = 14.dp, top = 14.dp, bottom = 14.dp).navigationBarsPadding().width(82.dp).fillMaxHeight(),
        RoundedCornerShape(26.dp),
        LiquidGlassTier.SLAB,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 540.dp
            val scroll = if (compact) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()
            Column(scroll.padding(horizontal = 8.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MobileBrandMark(36.dp)
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier.fillMaxWidth().selectableGroup(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sectionNames.forEachIndexed { index, name ->
                        val itemSection = IrisSection.entries[index]
                        MobileRailButton(name, sectionIcons[index], !isUtil && section == itemSection) { select(itemSection) }
                    }
                    MobileRailButton("搜索", IrisIcons.Search, routeKind == "search", openSearch)
                    MobileRailButton("收藏", IrisIcons.Bookmark, routeKind == "library") { open("library:0") }
                }
                if (compact) Spacer(Modifier.height(10.dp)) else Spacer(Modifier.weight(1f))
                MobileRailButton("设置", IrisIcons.Settings, routeKind in setOf("settings", "pan-manager")) { open("settings") }
            }
        }
    }
}

@Composable
private fun MobileRailButton(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val accent = IrisTheme.accent
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = MobilePressScale(pressed, 0.92f)
    val shape = RoundedCornerShape(16.dp)
    val fg = if (active) accent.fg else tokens.textSecondary
    Column(
        Modifier.size(width = 62.dp, height = 54.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape).background(if (active) accent.tint else Color.Transparent, shape)
            .selectable(active, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Text(label, color = fg, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MobileSegments(
    labels: List<String>,
    selected: Int,
    select: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector>? = null,
    height: Dp = 44.dp,
    details: (@Composable (Int) -> Unit)? = null,
) {
    val lastValid = remember { mutableIntStateOf(selected.coerceAtLeast(0)) }
    if (selected >= 0) lastValid.intValue = selected
    val offset = animateFloatAsState(lastValid.intValue.toFloat(), IrisTheme.motion.springOrFast(), label = "segment position")
    val sliderAlpha = animateFloatAsState(if (selected >= 0) 1f else 0f, tween(if (IrisTheme.reducedMotion) 0 else 180), label = "slider alpha")
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val accent = IrisTheme.accent
    val dark = IrisTheme.tokens.isDark
    BoxWithConstraints(modifier.fillMaxWidth().height(height).selectableGroup()) {
        Box(
            Modifier.width(maxWidth / labels.size.coerceAtLeast(1)).fillMaxHeight()
                .graphicsLayer {
                    val opacity = sliderAlpha.value
                    if (opacity < 0.999f) alpha = opacity
                    translationX = size.width * offset.value * direction
                }
                .clip(CircleShape).background(accent.tint, CircleShape).border(1.dp, accent.rim, CircleShape)
                .drawWithContent {
                    drawContent()
                    val stroke = 1.dp.toPx()
                    val inset = size.height / 2f
                    drawLine(
                        color = Color.White.copy(alpha = if (dark) 0.44f else 0.78f),
                        start = Offset(inset, stroke * 0.5f),
                        end = Offset((size.width - inset).coerceAtLeast(inset), stroke * 0.5f),
                        strokeWidth = stroke,
                    )
                },
        )
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, name ->
                MobileSegmentLabel(name, icons?.get(index), index == selected, { select(index) }, Modifier.weight(1f).fillMaxHeight(),
                    details?.let { content -> { content(index) } })
            }
        }
    }
}

@Composable
private fun MobileSegmentLabel(
    label: String,
    icon: ImageVector?,
    active: Boolean,
    select: () -> Unit,
    modifier: Modifier,
    details: (@Composable () -> Unit)? = null,
) {
    val color = if (active) IrisTheme.accent.fg else IrisTheme.tokens.textSecondary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = MobilePressScale(pressed, 0.90f)
    Column(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .selectable(active, interactionSource = interaction, indication = null, role = Role.Tab, onClick = select),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon?.let { Icon(it, null, Modifier.size(19.dp), tint = color) }
        Text(label, color = color, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        details?.invoke()
    }
}

@Composable
internal fun MobileOrb(
    icon: ImageVector,
    label: String,
    action: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    enabled: Boolean = true,
    forceDark: Boolean = false,
    highlighted: Boolean = false,
    floating: Boolean = size >= 56.dp || forceDark,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val iconSize = if (size >= 56.dp) 22.dp else if (size <= 40.dp) 18.dp else 20.dp
    val clickModifier = Modifier.graphicsLayer { alpha = if (enabled) 1f else .46f }
        .semantics { contentDescription = label }
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = action)
    if (floating) {
        LiquidGlassOrb(modifier.then(clickModifier), size, forceDark, accentTint = if (highlighted) IrisTheme.accent.tint else null, pressed = pressed) {
            Icon(icon, null, Modifier.size(iconSize), tint = if (highlighted) IrisTheme.accent.fg else LocalContentColor.current)
        }
    } else {
        val tokens = IrisTheme.tokens
        val accent = IrisTheme.accent
        val scale = MobilePressScale(pressed, 0.90f)
        val bg = when {
            highlighted -> accent.tint
            tokens.isDark -> Color.White.copy(alpha = 0.09f)
            else -> Color.Black.copy(alpha = 0.06f)
        }
        Box(
            modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
                .background(bg, CircleShape).border(1.dp, if (highlighted) accent.rim else tokens.borderSubtle, CircleShape).then(clickModifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(iconSize), tint = if (highlighted) accent.fg else tokens.textPrimary)
        }
    }
}

@Composable
internal fun MobileBrandMark(size: Dp, modifier: Modifier = Modifier) {
    val brand = if (IrisTheme.tokens.isDark) app.irisoptic.designsystem.R.drawable.iris_brand_mark_dark
    else app.irisoptic.designsystem.R.drawable.iris_brand_mark_light
    Image(painterResource(brand), "Irisoptic", modifier.size(size))
}

@Composable
internal fun MobileGlobalFeedback(model: IrisAppViewModel, modifier: Modifier) {
    val toast by model.container.toast.collectAsStateWithLifecycle()
    val error by model.container.error.collectAsStateWithLifecycle()
    val item = toast
    val failure = error
    if (item == null && failure == null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        failure?.let {
            IrisToastBanner(it.message, IrisStatusTone.Error, onDismiss = model.container::clearError)
        }
        item?.let {
            IrisToastBanner(
                it.message,
                it.tone,
                it.actionLabel,
                it.onAction?.let { action ->
                    {
                        model.container.dismissToast()
                        action()
                    }
                },
                model.container::dismissToast,
            )
        }
    }
}

@Composable
internal fun rememberMobileFilePicker(model: IrisAppViewModel, openPlayer: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val latestOpen by rememberUpdatedState(openPlayer)
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull()
            }
            model.playback.openLocalFile(uri.toString(), name ?: "本地媒体")
            latestOpen()
        }
    }
    return { picker.launch(arrayOf("video/*", "audio/*")) }
}
