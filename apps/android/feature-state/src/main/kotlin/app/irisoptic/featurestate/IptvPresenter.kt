package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val epgProgrammes: List<JsonObject> = emptyList(),
    val favoriteChannels: List<JsonObject> = emptyList(),
    val importError: CoreError? = null,
    val channelMappings: Map<String, List<JsonObject>> = emptyMap(),
) {
    val epgOffsetHours: Int get() = sources.firstOrNull { it.text("sourceId", it.text("id")) == sourceId }
        ?.number("epgOffsetHours", snapshots[sourceId]?.number("epgOffsetHours") ?: 0L)?.toInt() ?: 0
    val groups: List<JsonObject> get() = snapshots[sourceId]?.items("groups").orEmpty()
}

class IptvPresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(IptvState())
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    private var restoring = false
    private var loadVersion = 0L
    private val snapshotsInFlight = mutableMapOf<String, Job>()
    private var pendingTarget: JsonObject? = null
    private val guideLock = Mutex()
    private val guideVersions = mutableMapOf<String, Long>()
    private var epgKey: EpgKey? = null
    private var selectionJob: Job? = null
    private var pendingSelectionSourceId: String? = null
    private var epgJob: Job? = null
    private var generation = 0L
    private val favorites = LibraryCollection(runtime, IrisCoreGateway::favoriteChannels) { channels ->
        mutable.update { it.copy(favoriteChannels = channels) }
    }

    fun isChannelFavorite(channelId: String): Boolean = state.value.favoriteChannels.any { it.text("channelId") == channelId }

    fun syncFavoriteChannels(force: Boolean = false) = favorites.refresh(reportFailure = false, force = force)

    fun refreshFavoriteChannels() {
        favorites.refresh()
    }

    fun favoriteChannel(channelId: String, name: String, group: String? = null, logo: String? = null, url: String? = null) {
        favorites.mutate { this.favoriteChannel(channelId, name, group, logo, url) }
    }

    fun unfavoriteChannel(channelId: String) {
        favorites.mutate { this.unfavoriteChannel(channelId) }
    }

    fun cancelPendingSelection() {
        generation++
        selectionJob?.cancel()
        selectionJob = null
        pendingTarget = null
        pendingSelectionSourceId = null
        epgJob?.cancel()
        epgJob = null
        epgKey = null
    }

    fun leave() {
        cancelPendingSelection()
        playback.stopScene(PlaybackScene.IPTV)
    }

    fun load(restore: Boolean = true) = loadSources(restore)

    fun load(restore: Boolean = true, forceRefresh: Boolean) = loadSources(restore, forceRefresh)

    fun loadSources(restore: Boolean = true, forceRefresh: Boolean = false) {
        if (!forceRefresh && restoring == restore && loadJob?.isActive == true) return
        val version = ++loadVersion
        restoring = restore
        loadJob?.cancel()
        val loadGeneration = generation
        val versions = guideVersions.toMap()
        mutable.update { it.copy(loading = true) }
        loadJob = runtime.launch {
            try {
                val (sourcesResponse, lastChannelResponse) = coroutineScope {
                    val sources = async { runtime.request("iptv.list_sources") }
                    val lastChannel = async { runtime.request("iptv.get_last_channel") }
                    sources.await() to lastChannel.await()
                }
                if (version != loadVersion) return@launch
                val sources = sourcesResponse?.items("sources")?.mapNotNull { source ->
                    val id = source.sourceId()
                    if (guideVersions[id] == versions[id]) source
                    else state.value.sources.find { it.sourceId() == id }
                } ?: return@launch
                val rawRecord = lastChannelResponse?.child("record")?.takeIf { it.isNotEmpty() }
                val record = rawRecord?.let { JsonObject(it.child("key") + it) }
                val sourceId = state.value.sourceId ?: record?.text("sourceId") ?: sources.firstOrNull()?.sourceId()
                mutable.update { it.copy(sources = sources, sourceId = sourceId, lastConfirmed = record, refreshError = it.refreshErrors[sourceId]) }
                if (sourceId != null) loadSnapshot(sourceId, forceRefresh)
                if (version != loadVersion) return@launch
                if (restore && loadGeneration == generation && record != null && state.value.selection == null && sourceId == record.text("sourceId")) {
                    restoreChannel(record)
                }
            } finally {
                if (version == loadVersion) mutable.update { it.copy(loading = false) }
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

    fun showSource(sourceId: String) = selectSource(sourceId)

    fun selectSource(sourceId: String, forceRefresh: Boolean = false) {
        if (selectionJob?.isActive == true && pendingSelectionSourceId != sourceId) cancelPendingSelection()
        if (epgKey?.sourceId != sourceId) {
            epgJob?.cancel()
            epgKey = null
        }
        mutable.update { it.copy(sourceId = sourceId, refreshError = it.refreshErrors[sourceId]) }
        snapshotJob(sourceId, forceRefresh)
    }

    private suspend fun loadSnapshot(sourceId: String, forceRefresh: Boolean = false) {
        snapshotJob(sourceId, forceRefresh)?.join()
    }

    private fun snapshotJob(sourceId: String, forceRefresh: Boolean): Job? {
        val running = snapshotsInFlight[sourceId]
        if (!forceRefresh && running?.isActive == true) return running
        if (!forceRefresh && sourceId in state.value.snapshots) return null
        running?.cancel()
        val previous = state.value.snapshots[sourceId]
        val job = runtime.launch {
            val response = runtime.request("iptv.get_snapshot", obj("sourceId" to sourceId)) ?: return@launch
            val snapshot = response.child("snapshot")
            if (snapshot.isEmpty()) return@launch
            val normalized = normalizeSnapshot(snapshot)
            currentCoroutineContext().ensureActive()
            mutable.update { current ->
                if (current.snapshots[sourceId] !== previous || current.sources.none { it.sourceId() == sourceId }) current
                else current.copy(snapshots = current.snapshots + (sourceId to normalized))
            }
        }
        snapshotsInFlight[sourceId] = job
        job.invokeOnCompletion { snapshotsInFlight.remove(sourceId, job) }
        return job
    }

    fun addSource(name: String, url: String, epgUrl: String = "") = runtime.launch {
        if (name.isBlank() || url.isBlank()) return@launch
        val response = runtime.request("iptv.add_source", obj("name" to name.trim(), "url" to url.trim(), "epgUrl" to epgUrl.trim().ifBlank { null })) ?: return@launch
        saveSource(response)
        runtime.toast("已添加电视订阅源", "success")
    }

    fun importLocalContent(name: String, content: String, epgUrl: String? = null) {
        importLocal { importIptvContent(name, content, epgUrl) }
    }

    fun importLocalFile(name: String, path: String, epgUrl: String? = null) {
        importLocal { importIptvFile(name, path, epgUrl) }
    }

    private fun importLocal(request: suspend IrisCoreGateway.() -> CoreCallResult) {
        runtime.launch {
            mutable.update { it.copy(importError = null) }
            when (val result = request(runtime.gateway)) {
                is CoreCallResult.Success -> {
                    saveSource(result.data.asObject(), imported = true)
                    runtime.toast("已导入本地电视清单", "success")
                }
                is CoreCallResult.Failure -> {
                    mutable.update { it.copy(importError = result.error) }
                    runtime.notify(result)
                }
            }
        }
    }

    private suspend fun saveSource(response: JsonObject, imported: Boolean = false) {
        val source = response.child("source")
        val id = source.sourceId()
        val snapshot = normalizeSnapshot(response.child("snapshot"))
        mutable.update {
            val snapshots = if (snapshot.isEmpty()) it.snapshots else it.snapshots + (id to snapshot)
            val sources = if (imported) it.sources.filterNot { item -> item.sourceId() == id } + source
                else (it.sources + source).distinctBy { item -> item.sourceId() }
            it.copy(sources = sources, sourceId = id, snapshots = snapshots, refreshError = it.refreshErrors[id],
                importError = if (imported) null else it.importError)
        }
    }

    fun removeSource(sourceId: String) = runtime.launch {
        runtime.request("iptv.remove_source", obj("sourceId" to sourceId)) ?: return@launch
        guideVersions[sourceId] = (guideVersions[sourceId] ?: 0) + 1
        snapshotsInFlight.remove(sourceId)?.cancel()
        if (epgKey?.sourceId == sourceId) {
            epgJob?.cancel()
            epgKey = null
        }
        val clearSelection = state.value.selection?.text("sourceId") == sourceId ||
            (selectionJob?.isActive == true && pendingSelectionSourceId == sourceId)
        if (clearSelection) leave()
        mutable.update {
            val remaining = it.sources.filterNot { source -> source.sourceId() == sourceId }
            val visibleSource = it.sourceId?.takeUnless { id -> id == sourceId } ?: remaining.firstOrNull()?.sourceId()
            val errors = it.refreshErrors - sourceId
            it.copy(sources = remaining, channelMappings = it.channelMappings - sourceId, snapshots = it.snapshots - sourceId, sourceId = visibleSource,
                refreshing = it.refreshing - sourceId, refreshErrors = errors, refreshError = errors[visibleSource],
                selection = if (clearSelection) null else it.selection, epg = if (clearSelection) obj() else it.epg,
                epgProgrammes = if (clearSelection) emptyList() else it.epgProgrammes, lastRefreshedAt = it.lastRefreshedAt - sourceId)
        }
        runtime.toast("已移除电视订阅源", "info")
        state.value.sourceId?.let { loadSnapshot(it) }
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
                val error = response.child("error")
                val rawSnapshot = response.child("snapshot")
                if (response.bool("refreshed") || (error.isEmpty() && rawSnapshot.isNotEmpty())) {
                    val snapshot = normalizeSnapshot(rawSnapshot)
                    if (sourceId !in state.value.refreshing) return@launch
                    cacheRefresh(sourceId, snapshot, System.currentTimeMillis())
                    if (response.bool("refreshed")) runtime.toast("频道列表已刷新", "success")
                } else {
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
        val target = obj("sourceId" to sourceId, "groupName" to groupName, "channelId" to channelId, "lineIndex" to lineIndex)
        if (pendingTarget == target && selectionJob?.isActive == true) return
        cancelPendingSelection()
        val id = generation
        pendingTarget = target
        pendingSelectionSourceId = sourceId
        selectionJob = runtime.launch {
            val response = runtime.request("iptv.select_channel", target)
            if (id != generation) return@launch
            val request = response?.child("playRequest")
            if (response == null || request.isNullOrEmpty()) {
                playback.stopScene(PlaybackScene.IPTV)
                mutable.update { it.copy(selection = null, epg = obj(), epgProgrammes = emptyList()) }
                return@launch
            }
            val channel = response.child("channel")
            val line = channel.items("lines").getOrNull(lineIndex)
            val selection = target.with("channelName" to channel.text("name"), "title" to channel.text("name"),
                "lineName" to line?.text("name", "线路 ${lineIndex + 1}"), "sourceName" to state.value.sources.find { it.sourceId() == sourceId }?.text("name"))
            mutable.update {
                it.copy(sourceId = sourceId, selection = selection, epg = obj(), epgProgrammes = emptyList(),
                    refreshError = it.refreshErrors[sourceId])
            }
            playback.playExternal(PlaybackScene.IPTV, selection, request) {
                val params = target.with("channelName" to channel.text("name"), "requestId" to request.number("requestId"))
                if (id == generation && runtime.request("iptv.confirm_first_frame", params)?.bool("committed") == true && id == generation) {
                    mutable.update { it.copy(lastConfirmed = selection) }
                }
            }
            if (id == generation) loadEpg(sourceId, groupName, channelId)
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

    fun setEpgOffset(sourceId: String, offsetHours: Int) {
        if (offsetHours !in -12..12) {
            runtime.onError(CoreError("INVALID_INPUT", "节目指南时差须在 -12 到 12 小时之间"))
            return
        }
        runtime.launch {
            guideLock.withLock {
                val version = guideVersions[sourceId]
                runtime.extensionPayload(runtime.gateway.setIptvEpgOffset(sourceId, offsetHours)) ?: return@withLock
                if (guideVersions[sourceId] != version) return@withLock
                guideVersions[sourceId] = (version ?: 0) + 1
                mutable.update { current ->
                    val sources = current.sources.map {
                        if (it.sourceId() == sourceId) it.with("epgOffsetHours" to offsetHours) else it
                    }
                    val snapshot = current.snapshots[sourceId]?.with("epgOffsetHours" to offsetHours)
                    current.copy(sources = sources, snapshots = if (snapshot == null) current.snapshots
                        else current.snapshots + (sourceId to snapshot))
                }
                refreshGuide(sourceId)
            }
        }
    }

    fun listChannelMappings(sourceId: String) {
        runtime.launch { guideLock.withLock { readMappings(sourceId) } }
    }

    fun setChannelMapping(sourceId: String, channelId: String, epgChannelId: String) {
        changeMapping(sourceId, channelId) { setIptvChannelMapping(sourceId, channelId, epgChannelId) }
    }

    fun deleteChannelMapping(sourceId: String, channelId: String) {
        changeMapping(sourceId, channelId) { deleteIptvChannelMapping(sourceId, channelId) }
    }

    private fun changeMapping(sourceId: String, channelId: String, write: suspend IrisCoreGateway.() -> CoreCallResult) {
        runtime.launch {
            guideLock.withLock {
                val version = guideVersions[sourceId]
                runtime.extensionPayload(runtime.gateway.write()) ?: return@withLock
                if (guideVersions[sourceId] != version) return@withLock
                refreshGuide(sourceId, channelId)
                readMappings(sourceId)
            }
        }
    }

    private suspend fun readMappings(sourceId: String) {
        val version = guideVersions[sourceId]
        val data = runtime.extensionPayload(runtime.gateway.listIptvChannelMappings(sourceId)) ?: return
        if (guideVersions[sourceId] != version) return
        val mappings = if (data is kotlinx.serialization.json.JsonArray) data.filterIsInstance<JsonObject>()
            else data.asObject().list("mappings", "items")
        mutable.update { it.copy(channelMappings = it.channelMappings + (sourceId to mappings)) }
    }

    private fun refreshGuide(sourceId: String, channelId: String? = null) {
        val key = epgKey ?: return
        if (key.sourceId == sourceId && (channelId == null || key.channelId == channelId)) {
            loadEpg(key, forceRefresh = true)
        }
    }

    fun loadEpgRange(
        sourceId: String,
        groupName: String,
        channelId: String,
        startAtMs: Long? = null,
        endAtMs: Long? = null,
        days: Int = 7,
        forceRefresh: Boolean = false,
    ) {
        loadEpg(EpgKey(sourceId, groupName, channelId, startAtMs, endAtMs, days), forceRefresh)
    }

    fun loadEpg(sourceId: String, groupName: String, channelId: String, forceRefresh: Boolean = false) {
        loadEpg(EpgKey(sourceId, groupName, channelId), forceRefresh)
    }

    private data class EpgKey(
        val sourceId: String,
        val groupName: String,
        val channelId: String,
        val start: Long? = null,
        val end: Long? = null,
        val days: Int? = null,
    )

    private fun loadEpg(key: EpgKey, forceRefresh: Boolean) {
        if (!forceRefresh && epgKey == key && epgJob?.isActive == true) return
        val id = generation
        epgKey = key
        epgJob?.cancel()
        epgJob = runtime.launch {
            val result = runtime.gateway.getIptvEpg(key.sourceId, key.groupName, key.channelId,
                startAtMs = key.start, endAtMs = key.end, days = key.days, forceRefresh = forceRefresh)
            currentCoroutineContext().ensureActive()
            when (result) {
                is CoreCallResult.Success -> {
                    val (epg, programmes) = runtime.offMain {
                        val epg = result.data.asObject()
                        epg to epg.items("programmes")
                    }
                    if (id == generation) mutable.update { it.copy(epg = epg, epgProgrammes = programmes) }
                }
                is CoreCallResult.Failure -> if (id == generation && key.days != null) runtime.notify(result)
            }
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
