package app.irisoptic.uitv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.HISTORY_THUMBNAIL_DIRECTORY
import app.irisoptic.featurestate.MediaKey
import kotlinx.serialization.json.JsonObject
import java.util.Locale

private fun Modifier.preferredWidth(defaultWidth: Dp): Modifier = layout { measurable, constraints ->
    val target = if (constraints.hasBoundedWidth) constraints.maxWidth else defaultWidth.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = target, maxWidth = target))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

private val crystalRimBrush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.40f)),
    start = Offset.Zero,
    end = Offset.Infinite,
)

@Composable
internal fun TvAction(
    label: String,
    modifier: Modifier = Modifier,
    id: Any? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    description: String = "",
    artwork: Any? = null,
    artworkAspect: Float = 2f / 3f,
    artworkWidth: Dp = 140.dp,
    ambient: String? = null,
    rank: Int? = null,
    progress: Float? = null,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit,
) {
    if (artwork != null) {
        val url = artwork.toString().ifBlank { null }
        if (artworkAspect > 1.2f) {
            TvWideCard(label, description, url, id ?: label, onClick, modifier, artworkWidth.coerceAtLeast(180.dp),
                progress = progress, onFocus = onFocus)
        } else {
            TvPosterCard(label, description, url, id ?: label, onClick, modifier.width(artworkWidth), rank = rank, onFocus = onFocus)
        }
        return
    }
    val handle = rememberTvFocusHandle(id, ambient, onFocus)
    val focused by handle.focus
    val motion = IrisTheme.motion
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    val scale by animateFloatAsState(if (focused && !motion.reduced) 1.07f else 1f, motion.springOrFast(), label = "tv action scale")
    val shape = CircleShape
    val surface = if (focused) {
        Modifier.background(tokens.focusBg, shape)
    } else {
        Modifier.liquidGlass(shape, tier = LiquidGlassTier.GLASS, accentTint = if (selected) accent.tint else null)
    }
    val textColor = when {
        !enabled -> (if (focused) tokens.focusInk else tokens.textPrimary).copy(alpha = 0.45f)
        focused -> tokens.focusInk
        selected && !tokens.isDark -> accent.fg
        else -> tokens.textPrimary
    }
    Column(
        modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .then(surface)
            .then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button) {
                view.playTvSound(sound, TvSoundKind.OK)
                onClick()
            }
            .defaultMinSize(minHeight = 46.dp)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, color = textColor, style = MaterialTheme.typography.titleMedium,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (description.isNotBlank()) Text(
            description,
            color = if (focused) tokens.focusInk.copy(alpha = 0.78f) else tokens.textSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TvPosterCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    id: Any,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    rating: Double? = null,
    badge: String? = null,
    railId: String? = null,
    onFocus: (Boolean) -> Unit = {},
) {
    val handle = rememberTvFocusHandle(id, ambient = imageUrl, onFocus = onFocus, railId = railId)
    val focused by handle.focus
    val motion = IrisTheme.motion
    val tokens = IrisTheme.tokens
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    val lift by animateFloatAsState(if (focused && !motion.reduced) 1f else 0f, motion.springOrFast(), label = "poster 3d")
    val artShape = RoundedCornerShape(IrisRadius.md)
    Column(
        modifier
            .preferredWidth(198.dp)
            .zIndex(if (focused) 6f else 0f)
            .then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) {
                view.playTvSound(sound, TvSoundKind.OK)
                onClick()
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    scaleX = 1f + 0.095f * lift
                    scaleY = scaleX
                    translationY = -8.dp.toPx() * lift
                    rotationX = 2f * lift
                    rotationY = -1.5f * lift
                    cameraDistance = 12f * density
                    shadowElevation = if (focused) 22.dp.toPx() else 8.dp.toPx()
                    shape = artShape
                    clip = true
                }
                .background(tokens.elevated, artShape)
                .then(if (focused) Modifier.border(1.5.dp, crystalRimBrush, artShape) else Modifier),
        ) {
            TvArtworkContent(imageUrl, title, 1f + 0.045f * lift, isWide = false)
            rank?.takeIf { it in 1..6 }?.let { IrisRankBadge(it, Modifier.align(Alignment.TopStart).padding(8.dp), padZero = true) }
            val rightPill = rating?.takeIf { it > 0.0 }?.let { "★ ${String.format(Locale.US, "%.1f", it)}" }
                ?: badge?.takeIf { it.isNotBlank() }
            rightPill?.let { label ->
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .clip(CircleShape).background(Color(0xB8080A0E))
                        .border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) { Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold) }
            }
        }
        Column(Modifier.padding(top = 11.dp, start = 2.dp, end = 2.dp)) {
            Text(title, color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = tokens.textMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun TvWideCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    id: Any,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 316.dp,
    topLeftBadge: String? = null,
    topRightBadge: String? = null,
    progress: Float? = null,
    railId: String? = null,
    onFocus: (Boolean) -> Unit = {},
) {
    val handle = rememberTvFocusHandle(id, ambient = imageUrl, onFocus = onFocus, railId = railId)
    val focused by handle.focus
    val motion = IrisTheme.motion
    val tokens = IrisTheme.tokens
    val sound = LocalTvSoundEffects.current
    val view = LocalView.current
    val lift by animateFloatAsState(if (focused && !motion.reduced) 1f else 0f, motion.springOrFast(), label = "wide lift")
    val artShape = RoundedCornerShape(IrisRadius.md)
    Column(
        modifier
            .preferredWidth(width)
            .zIndex(if (focused) 6f else 0f)
            .then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) {
                view.playTvSound(sound, TvSoundKind.OK)
                onClick()
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer {
                    scaleX = 1f + 0.075f * lift
                    scaleY = scaleX
                    translationY = -6.dp.toPx() * lift
                    shadowElevation = if (focused) 20.dp.toPx() else 8.dp.toPx()
                    shape = artShape
                    clip = true
                }
                .background(tokens.elevated, artShape)
                .then(if (focused) Modifier.border(1.5.dp, crystalRimBrush, artShape) else Modifier),
        ) {
            TvArtworkContent(imageUrl, title, 1f + 0.04f * lift, isWide = true)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.52f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f))))
            topLeftBadge?.takeIf(String::isNotBlank)?.let {
                Box(Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape).background(Color(0xB8080A0E))
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            topRightBadge?.takeIf(String::isNotBlank)?.let {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(Color(0xB8080A0E))
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            progress?.let { value ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Color.White))
                }
            }
        }
        Column(Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp)) {
            Text(title, color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = tokens.textMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BoxScope.TvArtworkContent(imageUrl: String?, title: String, zoom: Float, isWide: Boolean) {
    IrisMediaPoster(
        model = imageUrl,
        contentDescription = title,
        modifier = Modifier.matchParentSize().graphicsLayer { scaleX = zoom; scaleY = zoom },
        aspectRatio = 0f,
        cornerRadius = 0.dp,
        fallbackTitle = title,
    )
}

@Composable
internal fun TvColumn(modifier: Modifier = Modifier, reportScroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val scope = LocalTvFocus.current
    val engine = LocalTvFocusEngine.current
    val route = scope?.route
    val initialScroll = remember(route, engine, reportScroll) {
        if (reportScroll && route != null) engine?.scrollMemory?.get(route) ?: 0 else 0
    }
    val state = rememberScrollState(initialScroll)
    val reportDepth = LocalTvDeepScroll.current
    val deep by remember(state) { derivedStateOf { state.value > 120 } }
    if (reportScroll) LaunchedEffect(deep) { reportDepth(deep) }
    if (reportScroll && route != null && engine != null) {
        LaunchedEffect(state, route, engine) {
            snapshotFlow { state.value }.collect { engine.scrollMemory[route] = it }
        }
    }
    val reduced = IrisTheme.motion.reduced
    LaunchedEffect(scope?.scrollToTopRequest) {
        if ((scope?.scrollToTopRequest ?: 0) > 0) {
            if (reduced) state.scrollTo(0) else state.animateScrollTo(0)
        }
    }
    Column(modifier.verticalScroll(state), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvActions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
internal fun TvTitle(title: String) = Text(title, style = MaterialTheme.typography.headlineSmall)

@Composable
internal fun TvField(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false) {
    val handle = rememberTvFocusHandle(TvFieldFocus(label))
    IrisCapsuleInput(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().then(handle.modifier),
        placeholder = label,
        isPassword = secret,
    )
}

@Composable
internal fun TvOverlayLayer(
    visible: Boolean,
    overPlayer: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val host = LocalTvOverlayHost.current
    val effectiveOverPlayer = overPlayer || LocalTvOverPlayer.current
    if (host != null) {
        val id = remember { Any() }
        val latestDismiss by rememberUpdatedState(onDismiss)
        val latestContent by rememberUpdatedState(content)
        DisposableEffect(host, visible, effectiveOverPlayer) {
            if (visible) {
                host.register(id, effectiveOverPlayer, { latestDismiss() }) { latestContent() }
            } else {
                host.unregister(id)
            }
            onDispose { host.unregister(id) }
        }
    } else if (visible) {
        TvOverlayScrim(effectiveOverPlayer, onDismiss, content)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvOverlayScrim(
    overPlayer: Boolean,
    onDismiss: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = overPlayer || IrisTheme.isDark
    IrisTheme(darkTheme = dark, realm = IrisTheme.realm, reducedMotion = IrisTheme.reducedMotion) {
        CompositionLocalProvider(
            LocalTvOverlayHost provides null,
            LocalTvOverPlayer provides overPlayer,
            LocalContentColor provides IrisTheme.tokens.textPrimary,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF04060C).copy(alpha = if (overPlayer) 0.56f else 0.34f))
                    .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)
                    .padding(24.dp)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup(),
                content = content,
            )
        }
    }
}

@Composable
internal fun TvDialog(
    title: String,
    dismiss: () -> Unit,
    initial: Any = "close",
    showCloseButton: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    TvOverlay(title, dismiss, initial, drawer = false, showCloseButton = showCloseButton, content = content)
}

@Composable
internal fun TvDrawer(
    title: String,
    dismiss: () -> Unit,
    initial: Any = "close",
    showCloseButton: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    TvOverlay(title, dismiss, initial, drawer = true, showCloseButton = showCloseButton, content = content)
}

@Composable
private fun TvOverlay(
    title: String,
    dismiss: () -> Unit,
    initial: Any,
    drawer: Boolean,
    showCloseButton: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    TvOverlayLayer(visible = true, onDismiss = dismiss) {
        val focus = rememberTvFocusTrap("overlay:$title", initial)
        val engine = LocalTvFocusEngine.current
        val motion = IrisTheme.motion
        val navigation = if (engine != null) tvDirectionalInput(focus, engine) else Modifier
        val enter = remember { Animatable(if (!motion.reduced) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(0f, motion.liquidTween()) }
        val alignment = if (drawer) Alignment.CenterEnd else Alignment.Center
        val sizing = if (drawer) Modifier.widthIn(max = 520.dp).fillMaxWidth(0.46f).fillMaxHeight()
        else Modifier.widthIn(max = 720.dp).fillMaxWidth(0.86f)
        val slabMotion = Modifier.graphicsLayer {
            if (drawer && !motion.reduced) translationX = size.width * enter.value
            else if (!drawer && !motion.reduced) {
                val p = 1f - enter.value
                alpha = p
                scaleX = 0.94f + 0.06f * p
                scaleY = scaleX
                translationY = 12.dp.toPx() * enter.value
            }
        }
        LiquidGlassSurface(
            sizing
                .align(alignment)
                .then(slabMotion)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .then(navigation),
            RoundedCornerShape(IrisRadius.slab),
            LiquidGlassTier.SLAB,
        ) {
            CompositionLocalProvider(LocalTvFocus provides focus, LocalTvDeepScroll provides {}) {
                TvColumn(Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(horizontal = 28.dp, vertical = 24.dp), reportScroll = false) {
                    TvTitle(title)
                    content()
                    if (showCloseButton) TvAction("关闭", id = "close", onClick = dismiss)
                }
            }
        }
    }
}

@Composable
internal fun TvHistoryAction(item: JsonObject, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    val directory = LocalContext.current.filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY)
    val thumbnail = item.text("thumbRef").takeIf { it.matches(Regex("[0-9a-f]{64}\\.jpg")) }?.let(directory::resolve)
    val poster = item.text("posterUrl", item.text("sourcePosterUrl")).ifBlank { null }
    val description = listOf(item.text("siteName", item.mediaKey().siteKey), item.text("episodeName"), tvTime(item.number("positionMs")))
        .filter(String::isNotBlank).joinToString(" · ")
    val duration = item.number("durationMs")
    val progress = if (duration > 0) (item.number("positionMs").toFloat() / duration).coerceIn(0f, 1f) else null
    TvWideCard(
        title = item.tvName(),
        subtitle = description,
        imageUrl = thumbnail?.takeIf { it.isFile }?.absolutePath ?: poster,
        id = item.mediaKey(),
        onClick = onClick,
        width = 316.dp,
        progress = progress,
        railId = "continue-watching",
        onFocus = onFocus,
    )
}

internal fun JsonObject.tvName() = text("title", text("name", text("label", "未命名")))
internal fun JsonObject.catalogKey() = child("key").takeIf { it.isNotEmpty() } ?: this
internal fun JsonObject.catalogId() = catalogKey().let { listOf(it.text("provider"), it.text("kind"), it.text("id")) }
internal fun JsonObject.mediaKey() = MediaKey.fromJson(child("mediaKey").takeIf { it.isNotEmpty() } ?: this)
internal fun JsonObject.channelId() = text("channelId", text("id", child("key").text("channelId")))
internal fun JsonObject.sourceId() = text("sourceId", text("id"))
internal fun JsonObject.roomKey() = text("platform") to text("roomId", text("id"))
