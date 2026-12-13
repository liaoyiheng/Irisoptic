package app.irisoptic.uimobile

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.CastPresenter
import app.irisoptic.featurestate.SourceSearchPresenter
import app.irisoptic.featurestate.SourceSearchState
import kotlinx.serialization.json.JsonObject

private val lanPresets = listOf(
    "中文长片名" to "潮汐之镜",
    "无资料短剧" to "城南旧事·七日回响",
    "日英混合冷门词" to "Frieren 葬送的芙莉莲",
    "日文原名" to "星空観測部の午後",
)

internal data class SourceResultRow(
    val site: String,
    val name: String,
    val status: String,
    val error: String,
    val hits: List<JsonObject>,
)

@Composable
internal fun CatalogDossierRail(hits: List<JsonObject>, openCatalog: (JsonObject) -> Unit) {
    val tokens = IrisTheme.tokens
    val single = hits.size == 1
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(hits.distinctBy { it.mobileKey() }, key = { "dossier-${it.mobileKey()}" }, contentType = { "dossier" }) { item ->
            val key = item.child("key")
            val tag = if (key.text("provider") == "bangumi") "Bangumi" else "TMDB"
            val rating = item.text("rating", item.text("score")).takeIf(String::isNotBlank)?.let { "★ $it" }
            val meta = listOfNotNull(tag, item.text("year").takeIf(String::isNotBlank), rating, item.text("category").takeIf(String::isNotBlank)).joinToString(" · ")
            val overview = item.text("synopsis", item.text("overview", item.text("description"))).ifBlank { "点击进入演职与发行资料档案。" }
            val cardMod = if (single) Modifier.fillParentMaxWidth() else Modifier.width(304.dp)
            LiquidGlassSurface(cardMod.clickable { openCatalog(key) }, RoundedCornerShape(18.dp), LiquidGlassTier.SLAB) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IrisMediaPoster(item.poster(), item.displayName(), Modifier.size(56.dp, 80.dp), aspectRatio = 0f, cornerRadius = 8.dp, fallbackTitle = item.displayName())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(meta, color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(overview, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("档案 ›", color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tokens.infoBg).padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
internal fun SourcePackGuide(
    presenter: SourceSearchPresenter,
    query: String?,
    preview: Boolean,
    installing: Boolean = false,
) {
    var url by rememberSaveable { mutableStateOf("") }
    MobileSlab("尚未配置点播源包") {
        Text(
            if (query == null) "安装订阅后即可在各站并发查找片源。" else "安装后将自动以「$query」继续多站检索。",
            color = IrisTheme.tokens.textSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        IrisCapsuleInput(url, { url = it }, placeholder = "输入源包订阅地址 (JSON)", enabled = !installing)
        MobileActions {
            LiquidGlassButton(
                if (installing) "安装中…" else "安装源包",
                { presenter.installPack(url.trim()) },
                enabled = url.isNotBlank() && !installing,
                style = LiquidGlassButtonStyle.Accent,
                compact = true,
            )
            if (preview) {
                LiquidGlassButton(
                    if (installing) "安装中…" else "安装演示源包并续搜",
                    { presenter.installPack("", fixture = true) },
                    enabled = !installing,
                    compact = true,
                )
            }
        }
    }
}

@Composable
internal fun SendToTvSheet(cast: CastPresenter, initialText: String, close: () -> Unit) {
    var word by rememberSaveable(initialText) { mutableStateOf(initialText) }
    var address by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringExtra("SCAN_RESULT")?.takeIf(String::isNotBlank)?.let { scanned ->
            address = scanned
            message = "已识别电视搜索地址，点击发送即可推送。"
        }
    }
    fun sendText(payload: String) {
        val target = address.trim()
        if (target.isBlank()) {
            message = "请先输入电视搜索页显示的局域网地址。"
            return
        }
        sending = true
        cast.submitSearchTextToTv(target, payload) { ok, feedback ->
            sending = false
            message = feedback
            if (ok) close()
        }
    }
    MobilePanel("局域网发词给客厅 TV", close) {
        Text("在手机输入冷门外语或长片名，一键推送到同局域网 Irisoptic TV 搜索框。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IrisCapsuleInput(word, { word = it }, Modifier.weight(1f), placeholder = "输入片名（支持日/英/中文）", onSubmit = { sendText(word) })
            LiquidGlassButton("发送", { sendText(word) }, enabled = word.isNotBlank() && !sending, style = LiquidGlassButtonStyle.Accent)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IrisCapsuleInput(address, { address = it }, Modifier.weight(1f), placeholder = "电视局域网地址（如 http://192.168.1.x:49152）")
            LiquidGlassButton("扫码", {
                try {
                    scanner.launch(Intent("com.google.zxing.client.android.SCAN").putExtra("SCAN_MODE", "QR_CODE_MODE"))
                } catch (_: ActivityNotFoundException) {
                    message = "未安装扫码组件，可直接在左侧输入电视局域网地址。"
                }
            }, leadingIcon = { Icon(IrisIcons.Qr, null, Modifier.size(14.dp)) }, compact = true)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lanPresets.forEach { (label, preset) ->
                LiquidGlassButton(label, { word = preset; if (address.isNotBlank()) sendText(preset) }, compact = true)
            }
        }
        if (message.isNotBlank()) IrisStatusBanner(message)
    }
}

internal fun LazyListScope.sourceSearchResults(
    presenter: SourceSearchPresenter,
    rows: List<SourceResultRow>,
    selected: String,
    sort: Int,
    searching: Boolean,
    selectSite: (String) -> Unit,
    selectSort: (Int) -> Unit,
    openVodPicker: (JsonObject) -> Unit,
) {
    if (rows.isEmpty()) return
    val totalHits = rows.sumOf { it.hits.size }
    item("source-header", "heading") {
        IrisSectionHeader(
            title = "全站片源结果 ($totalHits)",
            subtitle = if (searching) "并发检索中…" else "${rows.size} 站已返回",
            actionLabel = if (searching) "停止搜索" else null,
            onAction = if (searching) presenter::cancelSearch else null,
        )
    }
    item("source-filters", "chips") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidGlassButton("全部 ($totalHits)", { selectSite("") }, selected = selected.isBlank(),
                    style = if (selected.isBlank()) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
                rows.forEach { row ->
                    val failed = row.status == "failed" || row.status == "timedOut"
                    val summary = when {
                        row.status == "pending" -> "搜中…"
                        row.status == "timedOut" -> "超时"
                        row.status == "failed" -> "失败"
                        else -> row.hits.size.toString()
                    }
                    LiquidGlassButton("${row.name} · $summary", { selectSite(row.site) }, selected = row.site == selected,
                        style = when {
                            row.site == selected -> LiquidGlassButtonStyle.Accent
                            failed -> LiquidGlassButtonStyle.Danger
                            else -> LiquidGlassButtonStyle.Secondary
                        }, compact = true)
                }
            }
            if (totalHits > 1) {
                val labels = listOf("相关度", "最新", "最早", "片名升序", "片名降序")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEachIndexed { index, label -> LiquidGlassButton(label, { selectSort(index) }, selected = sort == index, compact = true) }
                }
            }
        }
    }
    rows.filter { selected.isBlank() || it.site == selected }.forEach { row ->
        if (selected.isNotBlank() || row.hits.isEmpty()) item("source-site-${row.site}", "heading") { MobileTitle(row.name) }
        if (row.hits.isEmpty()) {
            item("source-status-${row.site}", "status") {
                when (row.status) {
                    "pending" -> IrisLoadingState(label = "正在搜索 ${row.name}")
                    "timedOut" -> IrisErrorRetryCard(row.error.ifBlank { "${row.name} 搜索超时" }, "重试本站", { presenter.retrySite(row.site) })
                    "failed" -> IrisErrorRetryCard(row.error.ifBlank { "${row.name} 搜索失败" }, "重试本站", { presenter.retrySite(row.site) })
                    else -> if (selected.isNotBlank()) IrisEmptyState("${row.name} 暂无匹配片源")
                }
            }
        }
        items(row.hits, key = { "source-hit-${row.site}-${it.mobileKey()}" }, contentType = { "source-hit" }) { hit ->
            SourceHitRow(hit, row.name) { openVodPicker(hit) }
        }
    }
}

@Composable
private fun SourceHitRow(hit: JsonObject, fallbackSite: String, onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val siteName = hit.text("siteName", fallbackSite)
    val cover = hit.poster() ?: hit.backdrop()
    val remarks = hit.text("remarks")
    val sub = listOf(remarks, hit.text("year"), hit.text("typeName")).filter(String::isNotBlank).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tokens.infoBg).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF27221E), Color(0xFF111216)))), contentAlignment = Alignment.Center) {
            if (!cover.isNullOrBlank()) MobileArtwork(cover, hit.displayName(), Modifier.matchParentSize())
            else Text(siteName, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(siteName, color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                if (remarks.isNotBlank()) {
                    Text(remarks, color = tokens.success, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tokens.successBg).padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
            Text(hit.displayName(), color = tokens.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp), tint = tokens.textMuted)
    }
}

internal fun sourceRows(state: SourceSearchState, sort: Int): List<SourceResultRow> {
    if (!state.searching && state.siteResults.isEmpty()) return emptyList()
    val sites = state.pack.items("sites").associateBy { it.text("siteKey", it.text("key")) }
    val completed = state.siteResults.associateBy { it.text("siteKey") }
    val pending = if (state.searching) sites.filterValues { it.bool("enabled", it.child("irisMeta").bool("enabled", true)) }.keys else emptySet()
    return (completed.keys + pending).filter(String::isNotBlank).map { site ->
        val result = completed[site]
        val status = result?.child("status")
        val hits = result?.let { it.items("hits").ifEmpty { it.items("items") } }.orEmpty()
            .map { hit -> hit.child("card").takeIf { it.isNotEmpty() } ?: hit.child("item").takeIf { it.isNotEmpty() } ?: hit }
            .distinctBy { it.mobileKey() }
        val sorted = when (sort) {
            1 -> hits.sortedByDescending { it.number("year") }
            2 -> hits.sortedBy { it.number("year", Long.MAX_VALUE) }
            3 -> hits.sortedBy { it.displayName() }
            4 -> hits.sortedByDescending { it.displayName() }
            else -> hits
        }
        val name = result?.text("siteName")?.ifBlank { null } ?: sites[site]?.displayName()?.ifBlank { null } ?: site
        val rowStatus = result?.let {
            status?.text("status")?.ifBlank { null }
                ?: it.text("status").ifBlank { null }
                ?: if (sorted.isNotEmpty()) "ready" else "empty"
        } ?: "pending"
        val error = status?.child("error")?.text("message").orEmpty()
            .ifBlank { result?.child("error")?.text("message").orEmpty() }
            .ifBlank { if (rowStatus == "timedOut") "$name 搜索超时，请重试" else "" }
        SourceResultRow(site, name, rowStatus, error, sorted)
    }
}
