package app.irisoptic.uitv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

private enum class LibraryTab(val label: String) { WORKS("作品收藏"), SOURCES("片源收藏"), HISTORY("全部历史") }

@Composable
internal fun TvLibraryScreen(
    model: IrisAppViewModel,
    openCatalog: (JsonObject) -> Unit,
    openVodPicker: (JsonObject) -> Unit,
    reSearch: (String) -> Unit,
    resume: (JsonObject) -> Unit,
) {
    val state by model.library.state.collectAsStateWithLifecycle()
    val hidden = remember { mutableStateMapOf<MediaKey, Boolean>() }
    var tab by rememberSaveable { mutableStateOf(LibraryTab.WORKS) }
    val visibleHistory = state.history.filterNot { hidden.containsKey(it.mediaKey()) }
    LaunchedEffect(Unit) { model.library.refreshFavorites(); model.library.refreshHistory() }

    TvLazyColumn(Modifier.fillMaxSize().padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 24.dp)) {
        item(key = "library-tabs", contentType = "tabs") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val counts = mapOf(LibraryTab.WORKS to state.catalogFavorites.size, LibraryTab.SOURCES to state.sourceFavorites.size, LibraryTab.HISTORY to visibleHistory.size)
                    LibraryTab.entries.forEach { entry ->
                        TvAction("${entry.label} (${counts[entry] ?: 0})", id = "lib-tab-$entry", selected = tab == entry) { tab = entry }
                    }
                }
                if (tab == LibraryTab.HISTORY && visibleHistory.isNotEmpty()) TvAction("清空全部历史", id = "clear-history", onClick = model.library::requestClearHistory)
            }
        }
        when (tab) {
            LibraryTab.WORKS -> tvWorksItems(state.catalogFavorites, openCatalog)
            LibraryTab.SOURCES -> tvSourceItems(state.sourceFavorites, openVodPicker, reSearch) { model.library.setSourceFavorite(it, false) }
            LibraryTab.HISTORY -> tvHistoryItems(model.library, state.copy(history = visibleHistory), resume) { media ->
                hidden[media] = true
                val delete = model.viewModelScope.launch {
                    delay(4000)
                    model.library.removeHistory(media).join()
                    withTimeoutOrNull(3_000) { model.library.state.first { s -> s.history.none { it.mediaKey() == media } } }
                    hidden.remove(media)
                }
                model.container.showToast("已从观看历史移除", actionLabel = "撤销") { delete.cancel(); hidden.remove(media) }
            }
        }
    }
    if (state.confirmClearHistory) TvDialog("清空全部观看历史？", model.library::cancelClearHistory, initial = "confirm-clear") {
        Text("作品收藏与片源收藏会完整保留。", color = IrisTheme.tokens.textSecondary)
        TvAction("确认清空", id = "confirm-clear", onClick = model.library::confirmClearHistory)
    }
}

private fun LazyListScope.tvWorksItems(items: List<JsonObject>, openCatalog: (JsonObject) -> Unit) {
    val entries = items.distinctBy { it.catalogId() }
    if (entries.isEmpty()) {
        item(key = "works-empty", contentType = "empty") {
            IrisEmptyState("暂无作品收藏", description = "在追剧或追番档案页点击收藏即可保存在此")
        }
        return
    }
    items(entries.chunked(5), key = { row -> "work-row-${row.first().catalogId()}" }, contentType = { "work-row" }) { rowItems ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            rowItems.forEach { item -> TvLibraryPosterCard(item, Modifier.weight(1f)) { openCatalog(item) } }
            repeat(5 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun TvLibraryPosterCard(item: JsonObject, modifier: Modifier, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle("lib-work" to item.catalogId(), ambient = item.tvBackdrop())
    val focused by handle.focus
    val lift by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1f else 0f, IrisTheme.motion.springOrFast(), label = "lib poster")
    val shape = RoundedCornerShape(14.dp)
    val glint = remember { Brush.linearGradient(listOf(Color.White, Color.White.copy(0.28f), Color.White.copy(0.76f)), Offset.Zero, Offset.Infinite) }
    val provider = if (item.catalogKey().text("provider") == "bangumi") "Bangumi" else "TMDB"
    val sub = listOfNotNull(provider, item.text("year").takeIf(String::isNotBlank)).joinToString(" · ")
    Column(modifier.then(handle.modifier).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.fillMaxWidth().graphicsLayer {
                scaleX = 1f + 0.095f * lift; scaleY = scaleX; translationY = -8.dp.toPx() * lift
                rotationX = 2f * lift; rotationY = -1.5f * lift; cameraDistance = 12f * density
                shadowElevation = if (focused) 18.dp.toPx() else 0f; this.shape = shape
            }.then(if (focused) Modifier.border(1.5.dp, glint, shape) else Modifier),
        ) {
            IrisMediaPoster(item.text("posterUrl", item.text("imageUrl")).ifBlank { null }, item.tvName(),
                Modifier.fillMaxWidth(), aspectRatio = 2f / 3f, cornerRadius = 14.dp, fallbackTitle = item.tvName())
        }
        Text(item.tvName(), color = IrisTheme.tokens.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.tvSourceItems(
    items: List<JsonObject>,
    openVodPicker: (JsonObject) -> Unit,
    reSearch: (String) -> Unit,
    removeFavorite: (JsonObject) -> Unit,
) {
    val entries = items.distinctBy { it.mediaKey() }
    if (entries.isEmpty()) {
        item(key = "sources-empty", contentType = "empty") {
            IrisEmptyState("暂无片源收藏", description = "在搜索结果打开任意片源抽屉即可收藏")
        }
        return
    }
    items(entries, key = { "src-${it.mediaKey()}" }, contentType = { "source-row" }) { entry ->
        val key = entry.mediaKey()
        val broken = entry.bool("broken")
        val sub = listOfNotNull(entry.text("siteName", key.siteKey), entry.text("remarks").takeIf(String::isNotBlank),
            if (broken) "条目已失效，点击重新搜索" else null).joinToString(" · ")
        LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvRowCard(entry.tvName(), sub, "lib-src" to key, Modifier.weight(1f),
                    badge = if (broken) "重搜" else "选集", badgeTone = if (broken) IrisTheme.tokens.warning else IrisTheme.tokens.success) {
                    if (broken) reSearch(entry.tvName()) else openVodPicker(entry)
                }
                TvAction("取消收藏", id = "lib-src-del" to key) { removeFavorite(entry) }
            }
        }
    }
}

private fun LazyListScope.tvHistoryItems(presenter: LibraryPresenter, state: LibraryState, resume: (JsonObject) -> Unit, remove: (MediaKey) -> Unit) {
    val items = state.history.distinctBy { it.mediaKey() }
    if (items.isEmpty()) {
        item(key = "history-empty", contentType = "empty") {
            IrisEmptyState("暂无观看历史", description = "本机播放记录将显示在此（作品与片源收藏完整保留）")
        }
    }
    items(items, key = { "hist-${it.mediaKey()}" }, contentType = { "history-row" }) { item ->
        val directory = LocalContext.current.filesDir.resolve(HISTORY_THUMBNAIL_DIRECTORY)
        val key = item.mediaKey()
        val thumb = item.text("thumbRef").takeIf { it.matches(Regex("[0-9a-f]{64}\\.jpg")) }?.let(directory::resolve)?.takeIf { it.isFile }
        val poster = item.text("posterUrl", item.text("sourcePosterUrl")).ifBlank { null }
        val pos = item.number("positionMs"); val dur = item.number("durationMs")
        val progressText = if (dur > 0) "${tvTime(pos)} / ${tvTime(dur)}" else tvTime(pos)
        val title = listOf(item.tvName(), item.text("episodeName")).filter(String::isNotBlank).joinToString(" · ")
        val sub = listOf(item.text("siteName", key.siteKey), item.text("lineName"), progressText).filter(String::isNotBlank).joinToString(" · ")
        LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvRowCard(title, sub, "lib-hist" to key, Modifier.weight(1f),
                    badge = if (item.text("historyScope") == "anime") "追番" else "追剧", badgeTone = IrisTheme.accent.fg,
                    leading = { IrisMediaPoster(thumb ?: poster, item.tvName(), Modifier.width(88.dp), aspectRatio = 16f / 9f, cornerRadius = 10.dp, fallbackTitle = item.tvName()) }) { resume(item) }
                TvAction("删除", id = "lib-hist-del" to key) { remove(key) }
            }
        }
    }
    if (state.hasMoreHistory) {
        item(key = "load-more", contentType = "action") {
            TvAction("加载更多历史", id = "load-more", onClick = presenter::loadMoreHistory)
        }
    }
}
