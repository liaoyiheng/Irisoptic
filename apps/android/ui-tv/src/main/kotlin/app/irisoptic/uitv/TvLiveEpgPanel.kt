package app.irisoptic.uitv

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisPrismUnderline
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiLiveChannel

internal data class TvLiveDisplayItem(
    val number: String,
    val name: String,
    val group: String,
    val url: String,
    val headers: Map<String, String>,
    val epgNow: String?,
    val epgNext: String?,
    val routeHint: String,
    val isCustom: Boolean,
    val playable: Boolean,
)

@Composable
internal fun TvLiveEpgGlassPanel(
    groupLabels: List<String>,
    selectedGroupIndex: Int,
    channels: List<TvLiveDisplayItem>,
    previewIndex: Int,
    listState: LazyListState,
    loading: Boolean,
    error: String?,
    onSelectGroup: (Int) -> Unit,
    onPreviewChannel: (Int) -> Unit,
    onPlayChannel: (TvLiveDisplayItem) -> Unit,
    onOpenAddCustom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Column(
        modifier = modifier
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp)),
    ) {
        if (groupLabels.isNotEmpty()) {
            TvLiveGroupTabs(
                groupLabels = groupLabels,
                selectedGroupIndex = selectedGroupIndex.coerceIn(0, groupLabels.lastIndex),
                onSelectGroup = onSelectGroup,
            )
            HorizontalDivider(thickness = Dp.Hairline, color = Color.White.copy(alpha = 0.12f))
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.cinemaAccent)
                    Text("正在解析直播频道列表…", color = Color.White.copy(alpha = 0.78f), fontSize = 15.sp)
                }
            }
            channels.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = error ?: "当前分组暂无频道，可切换分组或添加自定义直播流。",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 15.sp,
                    )
                    IrisCinemaButton(
                        onClick = onOpenAddCustom,
                        variant = IrisCinemaButtonVariant.CinemaGlass,
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Text("添加自定义频道", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            ) {
                itemsIndexed(
                    items = channels,
                    key = { idx, item -> "${item.group}:$idx:${item.name}:${item.url}" },
                    contentType = { _, _ -> "tv_live_channel" },
                ) { idx, ch ->
                    if (idx > 0) HorizontalDivider(thickness = Dp.Hairline, color = Color.White.copy(alpha = 0.10f))
                    TvLiveEpgChannelRow(
                        channel = ch,
                        active = idx == previewIndex,
                        onFocus = { onPreviewChannel(idx) },
                        onClick = { onPlayChannel(ch) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvLiveGroupTabs(
    groupLabels: List<String>,
    selectedGroupIndex: Int,
    onSelectGroup: (Int) -> Unit,
) {
    val reduced = rememberReducedMotion()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .focusGroup()
            .selectableGroup()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        groupLabels.forEachIndexed { index, label ->
            val active = index == selectedGroupIndex
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusedAsState()
            val textColor by animateColorAsState(
                targetValue = if (active || focused) Color.White else Color.White.copy(alpha = 0.55f),
                animationSpec = IrisMotion.fast(reduced),
                label = "tvLiveGroupColor",
            )
            val focusShape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .pressScale(interactions, hoverScale = 1.03f, focusScale = 1.03f)
                    .irisPrismFocusRing(focused = focused, shape = focusShape)
                    .clip(focusShape)
                    .selectable(
                        selected = active,
                        interactionSource = interactions,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelectGroup(index) },
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = 15.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (active) {
                    IrisPrismUnderline(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        height = 2.5.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvLiveEpgChannelRow(
    channel: TvLiveDisplayItem,
    active: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactions, hoverScale = 1.01f, focusScale = 1.01f)
            .irisPrismFocusRing(focused = focused, shape = shape)
            .clip(shape)
            .background(if (focused) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .onFocusChanged { if (it.isFocused) onFocus() }
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(channel.number, style = TabularNums, fontSize = 13.5.sp, color = Color.White.copy(alpha = 0.48f))
                Text(
                    text = channel.name,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active || focused) Color.White else Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active) {
                    Box(Modifier.size(8.dp).background(IrisTheme.prismBrush, CircleShape))
                }
            }
            val epgLine = listOfNotNull(channel.epgNow, channel.epgNext).joinToString(" · ").ifBlank { channel.routeHint }
            Text(
                text = epgLine,
                fontSize = 13.5.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = channel.routeHint,
            style = TabularNums,
            fontSize = 12.5.sp,
            color = Color.White.copy(alpha = 0.55f),
            maxLines = 1,
        )
    }
}

@Composable
internal fun TvAddLiveChannelModal(
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit,
) {
    val palette = IrisTheme.palette
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        Column(
            Modifier.fillMaxWidth(0.48f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("添加自定义直播频道", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = palette.tx)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("频道名称") },
                placeholder = { Text("例如：CCTV-1 综合") },
                singleLine = true,
                colors = tvOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("直播流地址") },
                placeholder = { Text("https://...m3u8 或 rtmp://...") },
                singleLine = true,
                colors = tvOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TvFocusButton("取消", close)
                Spacer(Modifier.size(12.dp))
                TvFocusButton(
                    text = "保存",
                    primary = true,
                    enabled = name.isNotBlank() && url.isNotBlank(),
                    onClick = { onConfirm(name.trim(), url.trim()) },
                )
            }
        }
    }
}

internal fun resolveTvEpgPrograms(guide: FfiEpgGuide?, channel: FfiLiveChannel, nowMs: Long): Pair<String?, String?> {
    if (guide == null || guide.programs.isEmpty()) return null to null
    val candidates = buildSet {
        channel.tvgId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
        channel.name.trim().takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
    }
    if (candidates.isEmpty()) return null to null
    val matchedIds = guide.channels.filter { ch ->
        ch.id.lowercase() in candidates || ch.displayNames.any { it.trim().lowercase() in candidates }
    }.mapTo(HashSet()) { it.id.lowercase() }
    matchedIds.addAll(candidates)

    val channelPrograms = guide.programs
        .filter { it.channelId.lowercase() in matchedIds }
        .sortedBy { it.startMs }
    val current = channelPrograms.firstOrNull { nowMs in it.startMs..it.endMs }
    val next = channelPrograms.firstOrNull { it.startMs > (current?.endMs ?: nowMs) }
    val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    val nowLabel = current?.title?.takeIf { it.isNotBlank() }?.let { "${timeFmt.format(Date(current.startMs))} $it" }
    val nextLabel = next?.title?.takeIf { it.isNotBlank() }?.let { "${timeFmt.format(Date(next.startMs))} $it" }
    return nowLabel to nextLabel
}

internal fun extractLiveHostOrScheme(url: String): String =
    runCatching {
        val parsed = Uri.parse(url.trim())
        parsed.host?.takeIf { it.isNotBlank() } ?: parsed.scheme?.uppercase() ?: "实时流"
    }.getOrDefault("实时流")
