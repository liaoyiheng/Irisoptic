package app.irisoptic.uimobile.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.irisoptic.corebridge.child
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel

@Composable
internal fun IptvGuideSettings(
    model: IrisAppViewModel,
    iptv: IptvState,
) {
    val source = iptv.sourceId?.takeIf { it.isNotBlank() }
    val epgOffsetHours = iptv.epgOffsetHours.coerceIn(-12, 12)
    var mappingVisible by remember(source) { mutableStateOf(false) }
    val refreshing = source != null && source in iptv.refreshing

    SettingsGroupCard(
        title = "节目单设置",
        footer = "时间校正和自定义频道映射按订阅源保存，刷新节目单后仍然生效。",
    ) {
        EpgOffsetStepperRow(
            hours = epgOffsetHours,
            enabled = source != null,
            onStep = { delta ->
                if (source != null) model.iptv.setEpgOffset(source, stepEpgOffset(epgOffsetHours, delta))
            },
        )
        SettingsDivider()
        SettingsActionRow(
            title = "立即刷新节目单",
            subtitle = if (source == null) "请先添加电视订阅源" else "重新拉取当前订阅频道与 XMLTV 节目单",
            value = if (refreshing) "刷新中…" else "",
            enabled = source != null && !refreshing,
            onClick = { if (source != null) model.iptv.refreshSource(source) },
        )
        SettingsDivider()
        SettingsActionRow(
            title = "频道映射",
            subtitle = "设置频道对应的 XMLTV 频道 ID",
            enabled = !source.isNullOrBlank(),
            onClick = { mappingVisible = true },
        )
    }

    if (source != null && mappingVisible) {
        ChannelMappingDialog(model, iptv, source) { mappingVisible = false }
    }
}

@Composable
private fun EpgOffsetStepperRow(
    hours: Int,
    enabled: Boolean,
    onStep: (Int) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val label = when {
        hours > 0 -> "+$hours 小时"
        else -> "$hours 小时"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "EPG 时间校正",
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "按小时微调节目单时间（-12 到 +12 小时）",
                color = colors.muted,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SettingsPillButton(label = "−", onClick = { onStep(-1) }, enabled = enabled && hours > -12, compact = true)
            Text(
                text = label,
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            SettingsPillButton(label = "+", onClick = { onStep(1) }, enabled = enabled && hours < 12, compact = true)
        }
    }
}

private data class GuideChannel(val id: String, val name: String, val original: String)

private fun guideChannels(iptv: IptvState, source: String, custom: Set<String>): List<GuideChannel> {
    val channels = iptv.snapshots[source]?.items("groups").orEmpty().flatMap { it.items("channels") }
    val entries = channels.map { item ->
        val id = item.text("channelId", item.text("id", item.child("key").text("channelId")))
        GuideChannel(id, item.text("name", id), item.text("epgChannelId"))
    }
    return (entries + custom.map { GuideChannel(it, it, "") }).filter { it.id.isNotBlank() }.distinctBy { it.id }
}

@Composable
private fun ChannelMappingDialog(model: IrisAppViewModel, iptv: IptvState, source: String, close: () -> Unit) {
    LaunchedEffect(source) { model.iptv.listChannelMappings(source) }
    val custom = remember(iptv.channelMappings, source) {
        iptv.channelMappings[source].orEmpty().associate { it.text("channelId") to it.text("epgChannelId") }
    }
    val channels = remember(iptv.snapshots, source, custom) { guideChannels(iptv, source, custom.keys) }
    var selected by remember(source) { mutableStateOf<GuideChannel?>(null) }
    val channel = selected
    if (channel != null) {
        MappingEditor(channel, custom[channel.id],
            save = { model.iptv.setChannelMapping(source, channel.id, it) },
            delete = { model.iptv.deleteChannelMapping(source, channel.id) },
            back = { selected = null },
        )
        return
    }
    var query by remember(source) { mutableStateOf("") }
    val matches = remember(channels, query) {
        channels.filter { it.name.contains(query.trim(), true) || it.id.contains(query.trim(), true) }
    }
    LiquidConfirmDialog(
        visible = true, title = "频道映射", message = "共 ${channels.size} 个频道，选择频道以编辑映射。",
        confirmLabel = "关闭", onConfirm = close, onDismiss = close,
        extraContent = {
            SettingsTextField(query, { query = it }, label = "", placeholder = "搜索频道名称或标识")
            if (matches.isEmpty()) SettingsNote("没有匹配的频道。")
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(matches, key = { it.id }) { item ->
                    SettingsActionRow(
                        title = item.name,
                        subtitle = "${item.id} · ${custom[item.id] ?: item.original.ifBlank { "未映射" }}",
                        value = if (item.id in custom) "自定义" else "编辑",
                        onClick = { selected = item },
                    )
                }
            }
        },
    )
}

@Composable
private fun MappingEditor(
    channel: GuideChannel,
    custom: String?,
    save: (String) -> Unit,
    delete: () -> Unit,
    back: () -> Unit,
) {
    var value by remember(channel.id, custom) { mutableStateOf(custom ?: channel.original) }
    LiquidConfirmDialog(
        visible = true, title = channel.name, message = "频道标识 · ${channel.id}",
        confirmLabel = "保存", confirmEnabled = value.isNotBlank() && value.trim() != custom,
        onConfirm = { save(value.trim()); back() }, onDismiss = back,
        extraContent = {
            SettingsTextField(value, { value = it }, label = "XMLTV 频道 ID", placeholder = "输入节目单中的频道 ID")
            if (custom != null) {
                SettingsPillButton("删除自定义映射", { delete(); back() }, danger = true)
            }
        },
    )
}
