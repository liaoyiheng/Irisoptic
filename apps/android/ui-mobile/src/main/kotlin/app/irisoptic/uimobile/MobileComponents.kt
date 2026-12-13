package app.irisoptic.uimobile

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.HISTORY_THUMBNAIL_DIRECTORY
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.JsonObject

@Composable
internal fun MobilePressScale(pressed: Boolean, targetScale: Float = 0.96f): Float {
    val motion = IrisTheme.motion
    return animateFloatAsState(
        if (motion.reduced || !pressed) 1f else targetScale,
        motion.springOrFast(),
        label = "mobile press scale",
    ).value
}

@Composable
internal fun Modifier.mobilePressFeedback(targetScale: Float = 0.96f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale = MobilePressScale(pressed, targetScale)
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                pressed = true
                try {
                    waitForUpOrCancellation(pass = PointerEventPass.Main)
                } finally {
                    pressed = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileList(
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val scroll = rememberLazyListState()
    val ambient = LocalMobileAmbient.current
    val threshold = with(LocalDensity.current) { 360.dp.roundToPx() }
    LaunchedEffect(ambient, scroll, threshold) {
        snapshotFlow { scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > threshold }
            .distinctUntilChanged()
            .collect { ambient?.deepScroll = it }
    }
    if (onRefresh == null) {
        MobileListContent(scroll, content)
    } else {
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            MobileListContent(scroll, content)
        }
    }
}

@Composable
private fun MobileListContent(scroll: LazyListState, content: LazyListScope.() -> Unit) {
    val tablet = LocalMobileTablet.current
    LazyColumn(
        Modifier.fillMaxSize(),
        state = scroll,
        contentPadding = PaddingValues(
            start = if (tablet) 26.dp else 16.dp,
            end = if (tablet) 26.dp else 16.dp,
            top = 6.dp,
            bottom = if (tablet) 36.dp else 108.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun MobileTitle(text: String) = IrisSectionHeader(text)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobileActions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
internal fun MobileChip(label: String, selected: Boolean, action: () -> Unit) {
    LiquidGlassButton(
        label,
        action,
        selected = selected,
        style = if (selected) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary,
        compact = true,
    )
}

@Composable
internal fun MobileRow(title: String, description: String = "", onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = MobilePressScale(pressed, 0.98f)
    val bg = if (tokens.isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.72f)
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(bg, shape)
            .clickable(interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (description.isNotBlank()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp), tint = tokens.textSecondary)
    }
}

@Composable
internal fun MobileCatalogRow(item: JsonObject, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().mobilePressFeedback(0.98f).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = item.displayName()
        MobileArtwork(item.poster(), "$title 海报", Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.text("overview", item.text("description")).takeIf(String::isNotBlank)?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary)
            }
        }
    }
}

@Composable
internal fun MobileArtwork(
    url: Any?,
    description: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    highRes: Boolean = false,
    onError: () -> Unit = {},
) {
    val context = LocalContext.current
    val request = remember(context, url, highRes) {
        ImageRequest.Builder(context)
            .data(url)
            .allowRgb565(!highRes)
            .precision(if (highRes) Precision.AUTOMATIC else Precision.INEXACT)
            .crossfade(false)
            .build()
    }
    AsyncImage(request, description, modifier, contentScale = contentScale, onError = { onError() })
}

@Composable
internal fun MobileHistoryRow(item: JsonObject, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().mobilePressFeedback(0.98f).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MobileHistoryArtwork(item, Modifier.size(104.dp, 60.dp))
        Column {
            Text(item.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(historyCaption(item), style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MobileContinueRail(records: List<JsonObject>, resume: (JsonObject) -> Unit, remove: (JsonObject) -> Unit) {
    if (records.isEmpty()) return
    val tablet = LocalMobileTablet.current
    val cardWidth = if (tablet) 264.dp else 218.dp
    val entries = remember(records) { records.distinctBy { it.mobileKey() } }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(entries, key = { it.mobileKey() }, contentType = { "history" }) { item ->
            val siteName = remember(item) { item.text("siteName", item.child("mediaKey").text("siteKey")) }
            val title = remember(item) { item.displayName() }
            Column(
                Modifier
                    .width(cardWidth)
                    .combinedClickable(
                        onClick = { resume(item) },
                        onLongClick = { remove(item) },
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    MobileHistoryArtwork(item, Modifier.matchParentSize())
                    if (siteName.isNotBlank()) {
                        Text(
                            siteName,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(7.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    val duration = item.number("durationMs")
                    val progress = if (duration > 0) (item.number("positionMs").toFloat() / duration).coerceIn(0f, 1f) else 0f
                    if (duration > 0) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.28f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progress)
                                    .clip(CircleShape)
                                    .background(IrisTheme.accent.solid),
                            )
                        }
                    }
                }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(
                    historyCaption(item),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = IrisTheme.tokens.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun MobileHistoryArtwork(item: JsonObject, modifier: Modifier) {
    val context = LocalContext.current
    val reference = item.text("thumbRef")
    val poster = item.text("posterUrl", item.text("sourcePosterUrl"))
    val candidates = remember(reference, poster) { thumbnailCandidates(reference, poster) }
    var index by remember(candidates) { mutableIntStateOf(0) }
    val candidate = candidates.getOrNull(index)
    val model = remember(context, candidate, reference) {
        candidate?.let {
            if (it == reference) context.filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY).resolve(it) else it
        }
    }
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(IrisTheme.accent.tint, IrisTheme.tokens.canvas)))) {
        if (model != null && candidate != null) {
            key(candidate) {
                MobileArtwork(model, null, Modifier.matchParentSize()) { index++ }
            }
        } else {
            Image(
                painterResource(app.irisoptic.designsystem.R.drawable.iris_brand_mark_light),
                null,
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(44.dp).graphicsLayer { alpha = .20f },
            )
            Text(
                item.displayName(),
                Modifier.align(Alignment.BottomStart).padding(8.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
internal fun MobileSlab(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    LiquidGlassSurface(modifier.fillMaxWidth(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun MobilePanel(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    MobilePanelFrame(title, dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun MobileLazyPanel(title: String, dismiss: () -> Unit, content: LazyListScope.() -> Unit) {
    MobilePanelFrame(title, dismiss) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun MobilePanelFrame(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    val reducedMotion = IrisTheme.reducedMotion
    val configuration = LocalConfiguration.current
    val side = isMobileTablet(configuration.screenWidthDp.toFloat()) ||
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val sheetShape = if (side) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val maxSheetHeight = (configuration.screenHeightDp * 0.78f).dp
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var entered by remember { mutableStateOf(reducedMotion) }
        LaunchedEffect(Unit) { entered = true }
        val progress = animateFloatAsState(
            if (entered) 1f else 0f,
            tween(if (reducedMotion) 0 else 280, easing = EaseLiquid),
            label = "glass sheet",
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.50f * progress.value))
                .imePadding(),
        ) {
            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClick = dismiss))
            val sheetModifier = if (side) {
                Modifier
                    .align(Alignment.CenterEnd)
                    .safeDrawingPadding()
                    .padding(14.dp)
                    .width(390.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        alpha = progress.value
                        translationX = (1f - progress.value) * 48.dp.toPx()
                    }
            } else {
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .graphicsLayer {
                        alpha = progress.value
                        translationY = (1f - progress.value) * 48.dp.toPx()
                    }
            }
            LiquidGlassSurface(sheetModifier, sheetShape, LiquidGlassTier.SLAB) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (side) Modifier.padding(horizontal = 20.dp, vertical = 18.dp) else Modifier.navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 24.dp)),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!side) {
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 4.dp)
                                .size(width = 38.dp, height = 4.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF80808C).copy(alpha = 0.42f)),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MobileOrb(IrisIcons.Close, "关闭", dismiss, size = 34.dp)
                    }
                    content()
                }
            }
        }
    }
}

internal fun JsonObject.displayName(): String = text("title", text("name", text("label", "未命名")))
internal fun JsonObject.poster(): String? = text("posterUrl", text("imageUrl", text("coverUrl"))).ifBlank { null }
internal fun JsonObject.backdrop(): String? = text("backdropUrl", text("bannerUrl")).ifBlank { null } ?: poster()
internal fun JsonObject.mobileKey(): String = listOf("key", "mediaKey", "channelId", "roomId", "id")
    .firstNotNullOfOrNull { field(it)?.toString() } ?: displayName()

private fun historyCaption(item: JsonObject) = listOf(
    item.text("siteName", item.child("mediaKey").text("siteKey")),
    item.text("episodeName"),
    mobileTime(item.number("positionMs")),
).filter(String::isNotBlank).joinToString(" · ")

internal fun mobileTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
