package app.irisoptic.featurestate

import app.irisoptic.corebridge.clearTorrentCache
import app.irisoptic.corebridge.getTorrentCacheStatus
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.setTorrentCacheLimit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

internal class SettingsTorrentCache(
    private val runtime: FeatureRuntime,
    private val state: MutableStateFlow<SettingsState>,
) {
    private val requests = Mutex()
    private val mutation = Mutex()

    suspend fun refresh() {
        if (!requests.tryLock()) return
        try {
            val status = runtime.extensionPayload(runtime.gateway.getTorrentCacheStatus()) as? JsonObject ?: return
            state.update { it.withTorrentCacheStatus(status) }
        } finally {
            requests.unlock()
        }
    }

    suspend fun setLimit(limitBytes: Long) {
        if (limitBytes !in setOf(1_073_741_824L, 2_147_483_648L, 4_294_967_296L)) {
            state.update { it.copy(message = "磁力缓存上限支持 1、2 或 4 GiB") }
            return
        }
        mutate {
            val status = runtime.extensionPayload(runtime.gateway.setTorrentCacheLimit(limitBytes)) as? JsonObject
                ?: return@mutate
            state.update { it.withTorrentCacheStatus(status).copy(message = "已更新磁力缓存上限") }
        }
    }

    suspend fun clear() = mutate {
        state.update { it.copy(clearingTorrentCache = true) }
        try {
            runtime.extensionPayload(runtime.gateway.clearTorrentCache()) ?: return@mutate
            state.update { it.copy(torrentCacheUsageBytes = 0L, message = "已清理磁力缓存") }
        } finally {
            state.update { it.copy(clearingTorrentCache = false) }
        }
    }

    private suspend fun mutate(action: suspend () -> Unit) {
        if (!mutation.tryLock()) return
        try {
            requests.withLock { action() }
        } finally {
            mutation.unlock()
        }
    }

    private fun SettingsState.withTorrentCacheStatus(status: JsonObject) = copy(
        torrentCacheUsageBytes = status.number("usageBytes", torrentCacheUsageBytes),
        torrentCacheLimitBytes = status.number("limitBytes", torrentCacheLimitBytes),
    )
}
