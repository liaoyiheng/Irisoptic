package app.irisoptic.uitv

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.IrisEmptyState
import app.irisoptic.designsystem.IrisRadius
import app.irisoptic.designsystem.IrisStatusBanner
import app.irisoptic.designsystem.IrisStatusTone
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.LiquidGlassSurface
import app.irisoptic.designsystem.LiquidGlassTier
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SourceSearchPresenter
import app.irisoptic.featurestate.SourceSearchState
import kotlinx.serialization.json.JsonObject

@Composable
internal fun TvVodPickerDrawer(model: IrisAppViewModel, scope: String, onDismiss: () -> Unit, onPlayStarted: () -> Unit) {
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val playback by model.playback.state.collectAsStateWithLifecycle()
    val detail = source.detail
    var awaitingPlay by remember { mutableStateOf(false) }
    var pendingEngineId by remember { mutableLongStateOf(0L) }
    var hadAuth by remember { mutableStateOf(false) }
    LaunchedEffect(awaitingPlay, playback.engine.requestId, source.auth, source.files, playback.error) {
        if (!awaitingPlay) { hadAuth = source.auth != null; return@LaunchedEffect }
        if (source.auth != null) { hadAuth = true; return@LaunchedEffect }
        if (source.files.isEmpty() && playback.engine.requestId != pendingEngineId) {
            awaitingPlay = false; hadAuth = false; onPlayStarted()
        } else if (playback.error != null || (hadAuth && source.auth == null && source.files.isEmpty())) {
            awaitingPlay = false; hadAuth = false
        }
    }

    val lines = detail?.items("lines").orEmpty()
    val files = detail?.let { d ->
        source.files.takeIf { it.isNotEmpty() && source.selection?.child("mediaKey") == d.child("mediaKey") }
    }.orEmpty()
    val firstLine = lines.firstOrNull()
    val firstEp = firstLine?.items("episodes")?.firstOrNull()
    val initialFocus: Any = remember {
        when {
            detail == null && source.detailError != null && !source.loadingDetail -> "vp-retry"
            files.isNotEmpty() -> "vp-file-0"
            firstLine != null && firstEp != null -> "vp-ep-${firstLine.text("lineKey")}-${firstEp.text("episodeKey", firstEp.tvName())}"
            firstLine != null -> "vp-line-${firstLine.text("lineKey", firstLine.tvName())}"
            detail != null || source.detailSeed != null -> "vp-fav"
            else -> "vp-close"
        }
    }

    TvVodDrawerSurface(detail?.tvName() ?: source.detailSeed?.tvName() ?: "选集与线路", onDismiss, initialFocus) {
        val card = detail ?: source.detailSeed
        if (card != null && source.detailKey != null) {
            val mediaKey = source.detailKey ?: card.mediaKey()
            val favorite = library.sourceFavorites.any { it.mediaKey() == mediaKey }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val siteName = card.text("siteName").ifBlank { source.detailSeed?.text("siteName").orEmpty() }
                Text(siteName.ifBlank { mediaKey.siteKey }, color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelLarge)
                TvAction(if (favorite) "已收藏片源" else "收藏片源", id = "vp-fav", selected = favorite) {
                    model.library.setSourceFavorite(card.with("mediaKey" to mediaKey.toJson(), "siteName" to siteName), !favorite)
                }
            }
        }
        if (detail == null) {
            TvVodDetailMissing(source, model.sourceSearch::retryDetail)
            return@TvVodDrawerSurface
        }
        var lineKey by rememberSaveable(detail.mediaKey().toString()) { mutableStateOf(lines.firstOrNull()?.text("lineKey").orEmpty()) }
        val activeLine = lines.firstOrNull { it.text("lineKey") == lineKey } ?: lines.firstOrNull()
        if (lines.isNotEmpty()) {
            Text("选择线路", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelMedium)
            TvActions {
                lines.forEach { line ->
                    val key = line.text("lineKey", line.tvName())
                    TvAction(line.text("lineName", line.tvName()), id = "vp-line-$key", selected = activeLine?.text("lineKey") == key) { lineKey = key }
                }
            }
        }
        if (files.isNotEmpty()) {
            Text("网盘文件选择", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelMedium)
            files.forEachIndexed { index, file ->
                TvAction(file.text("name", file.text("fileName", file.text("id"))), Modifier.fillMaxWidth(), id = "vp-file-$index") {
                    pendingEngineId = playback.engine.requestId; awaitingPlay = true; model.sourceSearch.chooseFile(file)
                }
            }
        } else if (activeLine != null) {
            TvVodEpisodesSection(activeLine, source) { ep ->
                pendingEngineId = playback.engine.requestId
                awaitingPlay = true
                model.sourceSearch.selectEpisode(activeLine, ep, scope)
            }
        }
    }
}

@Composable
private fun TvVodDrawerSurface(title: String, dismiss: () -> Unit, initial: Any, content: @Composable ColumnScope.() -> Unit) {
    TvOverlayLayer(visible = true, onDismiss = dismiss) {
        val focus = rememberTvFocusTrap("overlay:vod-picker", initial)
        val engine = LocalTvFocusEngine.current
        val motion = IrisTheme.motion
        val enter = remember { Animatable(if (motion.reduced) 0f else 1f) }
        LaunchedEffect(Unit) { enter.animateTo(0f, motion.liquidTween()) }
        LiquidGlassSurface(
            Modifier.align(Alignment.CenterEnd).widthIn(max = 520.dp).fillMaxWidth(0.46f).fillMaxHeight()
                .graphicsLayer { if (!motion.reduced) translationX = size.width * enter.value }
                .clickable(remember { MutableInteractionSource() }, null) {}
                .then(if (engine != null) tvDirectionalInput(focus, engine) else Modifier),
            RoundedCornerShape(IrisRadius.slab), LiquidGlassTier.SLAB,
        ) {
            CompositionLocalProvider(LocalTvFocus provides focus, LocalTvDeepScroll provides {}) {
                TvColumn(Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(horizontal = 28.dp, vertical = 24.dp), reportScroll = false) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { TvTitle(title) }
                        TvAction("关闭", id = "vp-close", onClick = dismiss)
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun TvVodDetailMissing(source: SourceSearchState, onRetry: () -> Unit) {
    val error = source.detailError
    val focus = LocalTvFocus.current
    when {
        source.loadingDetail -> TvVodPickerSkeleton()
        error != null -> {
            IrisStatusBanner(error.message.ifBlank { "获取片源线路与集数失败，请重试" }, tone = IrisStatusTone.Error)
            TvAction("重试读取", Modifier.fillMaxWidth(), id = "vp-retry") {
                focus?.request(if (source.detailSeed != null) "vp-fav" else "vp-close")
                onRetry()
            }
        }
        else -> IrisEmptyState("暂无片源线路与集数", description = "未获取到该片源的详情信息，可返回后选择其他站点。")
    }
}

@Composable
private fun TvVodEpisodesSection(activeLine: JsonObject, source: SourceSearchState, onSelectEpisode: (JsonObject) -> Unit) {
    val episodes = activeLine.items("episodes")
    val activeLineId = activeLine.text("lineKey")
    var descending by rememberSaveable(activeLineId) { mutableStateOf(false) }
    var page by rememberSaveable(activeLineId) { mutableIntStateOf(0) }
    val pages = ((episodes.size + 23) / 24).coerceAtLeast(1)
    val safePage = page.coerceIn(0, pages - 1)
    val visible = (if (descending) episodes.asReversed() else episodes).drop(safePage * 24).take(24)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("选择集数（共 ${episodes.size} 集）", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelMedium)
        if (episodes.size > 4) TvAction(if (descending) "倒序 ↓" else "正序 ↑", id = "vp-rev", selected = descending) { descending = !descending; page = 0 }
    }
    if (pages > 1) TvActions {
        repeat(pages) { idx ->
            val start = idx * 24 + 1
            TvAction("$start–${minOf(start + 23, episodes.size)}", id = "vp-chunk-$idx", selected = idx == safePage) { page = idx }
        }
    }
    val selectedEp = source.selection?.text("episodeKey")
    visible.chunked(4).forEach { epRow ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            epRow.forEach { ep ->
                val epKey = ep.text("episodeKey", ep.tvName())
                TvAction(ep.text("episodeName", ep.tvName()), Modifier.weight(1f), id = "vp-ep-$activeLineId-$epKey", selected = epKey == selectedEp) {
                    onSelectEpisode(ep)
                }
            }
            repeat(4 - epRow.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun TvPanFileDialog(presenter: SourceSearchPresenter, files: List<JsonObject>, dismiss: () -> Unit) {
    TvDialog("网盘文件", dismiss, initial = "file" to 0) {
        files.forEachIndexed { index, file ->
            TvAction(file.text("name", file.text("fileName", file.text("fileId", file.text("id")))), id = "file" to index) {
                presenter.chooseFile(file)
            }
        }
    }
}

@Composable
internal fun TvFileChoices(presenter: SourceSearchPresenter, files: List<JsonObject>, dismiss: () -> Unit) {
    TvDialog("网盘文件", dismiss, initial = "file" to 0) {
        LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(files) { index, file ->
                TvAction(file.text("name", file.text("fileName", file.text("fileId", file.text("id")))), id = "file" to index) { presenter.chooseFile(file) }
            }
        }
    }
}
