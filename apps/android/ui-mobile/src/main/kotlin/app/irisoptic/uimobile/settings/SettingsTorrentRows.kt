package app.irisoptic.uimobile.settings

import androidx.compose.runtime.Composable
import app.irisoptic.featurestate.SettingsPresenter
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.uimobile.player.formatTorrentCacheBytes

internal val torrentCacheLimits = listOf(1L, 2L, 4L).map { it shl 30 }

internal fun torrentCacheLabel(bytes: Long) = formatTorrentCacheBytes(bytes)

@Composable
internal fun TorrentCacheRows(settings: SettingsState, presenter: SettingsPresenter) {
    SettingsSegmentRow(
        title = "磁力缓存上限",
        items = torrentCacheLimits.map(::torrentCacheLabel),
        selectedIndex = torrentCacheLimits.indexOf(settings.torrentCacheLimitBytes),
        onSelect = { presenter.setTorrentCacheLimit(torrentCacheLimits[it]) },
    )
    SettingsDivider()
    SettingsActionRow(
        title = "清理磁力缓存",
        subtitle = "当前占用 " + torrentCacheLabel(settings.torrentCacheUsageBytes),
        value = if (settings.clearingTorrentCache) "清理中…" else "",
        enabled = !settings.clearingTorrentCache,
        onClick = presenter::clearTorrentCache,
    )
}
