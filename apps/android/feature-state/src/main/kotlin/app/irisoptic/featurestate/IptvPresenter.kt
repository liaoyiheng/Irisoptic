package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

data class IptvState(
    val sources: List<JsonObject> = emptyList(),
    val sourceId: String? = null,
    val snapshots: Map<String, JsonObject> = emptyMap(),
    val selection: JsonObject? = null,
    val lastConfirmed: JsonObject? = null,
    val epg: JsonObject = obj(),
    val loading: Boolean = false,
    val refreshing: Set<String> = emptySet(),
    val refreshError: CoreError? = null,
    val refreshErrors: Map<String, CoreError> = emptyMap(),
    val lastRefreshedAt: Map<String, Long> = emptyMap(),
) {
    val groups: List<JsonObject> get() = snapshots[sourceId]?.items("groups").orEmpty()
}

class IptvPresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(IptvState())
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    private var selectionJob: Job? = null
    private var pendingSelectionSourceId: String? = null
    private var epgJob: Job? = null
    private var generation = 0L

    fun cancelPendingSelection() {
        generation++
        selectionJob?.cancel()
        selectionJob = null
        pendingSelectionSourceId = null
        epgJob?.cancel()
        epgJob = null
    }

    fun leave() {
        cancelPendingSelection()
        playback.stopScene(PlaybackScene.IPTV)
    }

    fun load(restore: Boolean = true) {
        if (loadJob?.isActive == true) return
        val loadGeneration = generation
        mutable.update { it.copy(loading = true) }
        loadJob = runtime.launch {
            try {
                val (sourcesResponse, lastChannelResponse) = coroutineScope {
                    val sources = async { runtime.request("iptv.list_sources") }
                    val lastChannel = async { runtime.request("iptv.get_last_channel") }
                    sources.await() to lastChannel.await()
                }
                val sources = sourcesResponse?.items("sources") ?: return@launch
                val rawRecord = lastChannelResponse?.child("record")?.takeIf { it.isNotEmpty() }
                val record = rawRecord?.let { JsonObject(it.child("key") + it) }
                val sourceId = state.value.sourceId ?: record?.text("sourceId") ?: sources.firstOrNull()?.sourceId()
                mutable.update { it.copy(sources = sources, sourceId = sourceId, lastConfirmed = record, refreshError = it.refreshErrors[sourceId]) }
                if (sourceId != null) loadSnapshot(sourceId)
                if (restore && loadGeneration == generation && record != null && state.value.selection == null && sourceId == record.text("sourceId")) {
                    restoreChannel(record)
                }
            } finally {
                mutable.update { it.copy(loading = false) }
            }
        }
    }

    private suspend fun restoreChannel(record: JsonObject) {
        val sourceId = record.text("sourceId")
        val channelId = record.text("channelId")
        val groupName = record.text("groupName")
        val snapshot = state.value.snapshots[sourceId] ?: return
        val activeGeneration = generation
        val lineIndex = runtime.offMain {
            val channel = snapshot.items("groups").asSequence().flatMap { it.items("channels").asSequence() }
                .firstOrNull { it.channelId() == channelId } ?: return@offMain null
            val index = channel.items("lines").indexOfFirst { it.text("lineId") == record.text("lineId") }
            record.number("lineIndex", index.coerceAtLeast(0).toLong()).toInt()
        } ?: return
        if (generation == activeGeneration && state.value.sourceId == sourceId) {
            selectChannel(sourceId, groupName, channelId, lineIndex)
        }
    }

    fun showSource(sourceId: String) {
        if (selectionJob?.isActive == true && pendingSelectionSourceId != sourceId) cancelPendingSelection()
        mutable.update { it.copy(sourceId = sourceId, refreshError = it.refreshErrors[sourceId]) }
        runtime.launch { loadSnapshot(sourceId) }
    }

    private suspend fun loadSnapshot(sourceId: String) {
        if (sourceId in state.value.snapshots) return
        val snapshot = runtime.request("iptv.get_snapshot", obj("sourceId" to sourceId))?.child("snapshot") ?: return
        if (snapshot.isEmpty()) return
        val normalized = normalizeSnapshot(snapshot)
        mutable.update { current ->
            if (sourceId in current.snapshots || current.sources.none { it.sourceId() == sourceId }) current
            else current.copy(snapshots = current.snapshots + (sourceId to normalized))
        }
    }

    fun addSource(name: String, url: String, epgUrl: String = "") = runtime.launch {
        if (name.isBlank() || url.isBlank()) return@launch
        val response = runtime.request("iptv.add_source", obj("name" to name.trim(), "url" to url.trim(), "epgUrl" to epgUrl.trim().ifBlank { null })) ?: return@launch
        val source = response.child("source")
        val id = source.sourceId()
        val snapshot = normalizeSnapshot(response.child("snapshot"))
        mutable.update {
            val snapshots = if (snapshot.isEmpty()) it.snapshots else it.snapshots + (id to snapshot)
            it.copy(sources = (it.sources + source).distinctBy { item -> item.sourceId() }, sourceId = id,
                snapshots = snapshots, refreshError = it.refreshErrors[id])
        }
        runtime.toast("已添加电视订阅源", "success")
    }

    fun removeSource(sourceId: String) = runtime.launch {
        runtime.request("iptv.remove_source", obj("sourceId" to sourceId)) ?: return@launch
        val clearSelection = state.value.selection?.text("sourceId") == sourceId ||
            (selectionJob?.isActive == true && pendingSelectionSourceId == sourceId)
        if (clearSelection) leave()
        val remaining = state.value.sources.filterNot { it.sourceId() == sourceId }
        mutable.update {
            val visibleSource = it.sourceId?.takeUnless { id -> id == sourceId }
            val errors = it.refreshErrors - sourceId
            it.copy(sources = remaining, snapshots = it.snapshots - sourceId, sourceId = visibleSource,
                refreshing = it.refreshing - sourceId, refreshErrors = errors, refreshError = errors[visibleSource],
                selection = if (clearSelection) null else it.selection, epg = if (clearSelection) obj() else it.epg,
                lastRefreshedAt = it.lastRefreshedAt - sourceId)
        }
        runtime.toast("已移除电视订阅源", "info")
        if (state.value.sourceId == null) remaining.firstOrNull()?.sourceId()?.let(::showSource)
    }

    fun refreshSource(sourceId: String) {
        if (sourceId in state.value.refreshing) return
        mutable.update { it.copy(refreshing = it.refreshing + sourceId) }
        runtime.launch {
            try {
                val response = runtime.request("iptv.refresh_source", obj("sourceId" to sourceId)) { error ->
                    recordRefreshError(sourceId, error)
                } ?: return@launch
                if (sourceId !in state.value.refreshing) return@launch
                if (response.bool("refreshed")) {
                    val snapshot = normalizeSnapshot(response.child("snapshot"))
                    if (sourceId !in state.value.refreshing) return@launch
                    cacheRefresh(sourceId, snapshot, System.currentTimeMillis())
                    runtime.toast("频道列表已刷新", "success")
                } else {
                    val error = response.child("error")
                    recordRefreshError(sourceId, CoreError(error.text("code", "REFRESH_FAILED"), error.text("message", "刷新失败"), error.bool("retryable", true)))
                }
            } finally { mutable.update { it.copy(refreshing = it.refreshing - sourceId) } }
        }
    }

    private fun recordRefreshError(sourceId: String, error: CoreError) {
        mutable.update {
            if (sourceId !in it.refreshing) return@update it
            val errors = it.refreshErrors + (sourceId to error)
            it.copy(refreshErrors = errors, refreshError = errors[it.sourceId])
        }
    }

    fun selectChannel(sourceId: String, groupName: String, channelId: String, lineIndex: Int = 0) {
        cancelPendingSelection()
        val id = generation
        pendingSelectionSourceId = sourceId
        val target = obj("sourceId" to sourceId, "groupName" to groupName, "channelId" to channelId, "lineIndex" to lineIndex)
        selectionJob = runtime.launch {
            val response = runtime.request("iptv.select_channel", target) ?: return@launch
            if (id != generation) return@launch
            val channel = response.child("channel")
            val line = channel.items("lines").getOrNull(lineIndex)
            val selection = target.with("channelName" to channel.text("name"), "title" to channel.text("name"),
                "lineName" to line?.text("name", "线路 ${lineIndex + 1}"), "sourceName" to state.value.sources.find { it.sourceId() == sourceId }?.text("name"))
            val request = response.child("playRequest")
            if (request.isEmpty()) return@launch
            mutable.update { it.copy(sourceId = sourceId, selection = selection, epg = obj(), refreshError = it.refreshErrors[sourceId]) }
            playback.playExternal(PlaybackScene.IPTV, selection, request) {
                val params = target.with("channelName" to channel.text("name"), "requestId" to request.number("requestId"))
                if (id == generation && runtime.request("iptv.confirm_first_frame", params)?.bool("committed") == true && id == generation) {
                    mutable.update { it.copy(lastConfirmed = selection) }
                }
            }
            loadEpg(sourceId, groupName, channelId, id)
        }
    }

    fun selectLine(lineIndex: Int) {
        val choice = state.value.selection ?: return
        selectChannel(choice.text("sourceId"), choice.text("groupName"), choice.text("channelId"), lineIndex)
    }

    fun stepChannel(delta: Int) {
        val choice = state.value.selection
        val source = choice?.text("sourceId") ?: state.value.sourceId ?: return
        val channels = channels(source)
        if (channels.isEmpty()) return
        val index = channels.indexOfFirst { (group, channel) ->
            choice != null && group == choice.text("groupName") && channel.channelId() == choice.text("channelId")
        }
        val (group, channel) = channels[if (index < 0) 0 else Math.floorMod(index + delta, channels.size)]
        selectChannel(source, group, channel.channelId())
    }

    fun selectNumber(number: Int) {
        val current = state.value
        val source = current.selection?.text("sourceId")?.ifBlank { null } ?: current.sourceId ?: return
        val (group, channel) = channels(source).firstOrNull { (_, item) -> item.number("number", -1) == number.toLong() } ?: return
        selectChannel(source, group, channel.channelId())
    }

    private fun loadEpg(sourceId: String, groupName: String, channelId: String, id: Long) {
        epgJob = runtime.launch {
            val epg = runtime.request("iptv.get_epg", obj("sourceId" to sourceId, "groupName" to groupName, "channelId" to channelId), onFailure = { _: CoreError -> Unit }) ?: return@launch
            if (id == generation) mutable.update { it.copy(epg = epg) }
        }
    }

    private suspend fun normalizeSnapshot(snapshot: JsonObject): JsonObject = runtime.offMain {
        if (snapshot.isEmpty() || snapshot.items("groups").isNotEmpty()) return@offMain snapshot
        val groups = snapshot.items("channels").groupBy { it.child("key").text("groupName", "频道") }.map { (name, channels) ->
            obj("name" to name, "channels" to channels.map { it.with("channelId" to it.channelId()) })
        }
        snapshot.with("groups" to groups)
    }

    private fun cacheRefresh(sourceId: String, snapshot: JsonObject, refreshedAt: Long) {
        mutable.update {
            val snapshots = if (snapshot.isEmpty()) it.snapshots else it.snapshots + (sourceId to snapshot)
            val errors = it.refreshErrors - sourceId
            it.copy(snapshots = snapshots, refreshErrors = errors, refreshError = errors[it.sourceId],
                lastRefreshedAt = it.lastRefreshedAt + (sourceId to refreshedAt))
        }
    }
    private fun channels(sourceId: String) = state.value.snapshots[sourceId]?.items("groups").orEmpty().flatMap { group -> group.items("channels").map { group.text("name") to it } }
    private fun JsonObject.sourceId() = text("sourceId", text("id"))
    private fun JsonObject.channelId() = text("channelId", text("id", child("key").text("channelId")))
}
