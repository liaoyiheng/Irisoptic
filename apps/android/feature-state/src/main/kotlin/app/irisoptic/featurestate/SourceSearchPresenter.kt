package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

data class SourceSearchState(
    val pack: JsonObject = obj(),
    val rawQuery: String = "",
    val pendingQuery: String? = null,
    val requestId: Long? = null,
    val searching: Boolean = false,
    val siteResults: List<JsonObject> = emptyList(),
    val detail: JsonObject? = null,
    val detailKey: MediaKey? = null,
    val loadingDetail: Boolean = false,
    val detailError: CoreError? = null,
    val installingPack: Boolean = false,
    val selection: JsonObject? = null,
    val auth: JsonObject? = null,
    val files: List<JsonObject> = emptyList(),
    val parserUrl: String? = null,
    val detailSeed: JsonObject? = null,
)

class SourceSearchPresenter internal constructor(
    private val runtime: FeatureRuntime,
    private val playback: PlaybackPresenter,
    private val onPanAuthorized: () -> Unit = {},
) {
    private val mutable = MutableStateFlow(SourceSearchState())
    val state = mutable.asStateFlow()
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var detailGen = 0L
    private var authJob: Job? = null
    private var panPollJob: Job? = null
    private var installJob: Job? = null
    private var startupUpdateChecked = false
    private val siteMerge = Mutex()
    private val qrWaitingStates = setOf("awaitingUser", "awaitingConfirmation", "verifying")
    private val pollingChallengeTypes = setOf("qr", "device")
    private var generation = 0L
    private var lockedSelection: JsonObject? = null

    init { playback.onSourceResolution = ::handleResolution }

    fun loadPack(autoCheckUpdate: Boolean = false) = runtime.launch {
        val pack = runtime.request("source_pack.status") ?: return@launch
        mutable.update { it.copy(pack = pack) }
        if (autoCheckUpdate && !startupUpdateChecked && pack.bool("installed") && pack.bool("canCheckUpdate")) {
            startupUpdateChecked = true
            checkPackUpdate(silent = true)
        }
    }

    fun checkPackUpdate(silent: Boolean = false) {
        if (installJob?.isActive == true) return
        if (!silent) mutable.update { it.copy(installingPack = true) }
        installJob = runtime.launch {
            try {
                val response = runtime.request("source_pack.check_update", onFailure = if (silent) ({}) else runtime.onError)
                    ?: return@launch
                val pack = response.child("status")
                val unchanged = response.bool("unchanged304")
                mutable.update { it.copy(pack = pack) }
                when {
                    silent && !unchanged && pack.bool("installed") ->
                        runtime.toast("点播源包已自动更新（${pack.text("version", "最新版")}）", "success")
                    !silent && unchanged -> runtime.toast("当前已是最新版本", "info")
                    !silent && pack.bool("installed") ->
                        runtime.toast("点播源包已更新（${pack.text("name", "源包")} ${pack.text("version")}）", "success")
                }
            } finally {
                if (!silent) mutable.update { it.copy(installingPack = false) }
            }
        }
    }

    fun installPack(url: String, fixture: Boolean = false) {
        if (installJob?.isActive == true) return
        mutable.update { it.copy(installingPack = true) }
        installJob = runtime.launch {
            try {
                val method = if (fixture) "source_pack.install_fixture" else "source_pack.install_or_update"
                val response = runtime.request(method, if (fixture) obj() else obj("subscriptionUrl" to url.trim())) ?: return@launch
                val pack = response.child("status")
                val pending = state.value.pendingQuery
                mutable.update { it.copy(pack = pack, pendingQuery = if (pack.bool("installed")) null else pending) }
                val unchanged = !fixture && response.bool("unchanged304")
                if (unchanged) runtime.toast("当前已是最新版本", "info")
                if (pack.bool("installed")) {
                    if (!unchanged) runtime.toast("点播源包已就绪（${pack.text("name", "源包")}）", "success")
                    if (pending != null) search(pending)
                }
            } finally {
                mutable.update { it.copy(installingPack = false) }
            }
        }
    }

    fun rollbackPack(onFailure: (CoreError) -> Unit = runtime.onError, onSuccess: () -> Unit = {}) {
        if (installJob?.isActive == true) return
        mutable.update { it.copy(installingPack = true) }
        installJob = runtime.launch {
            try {
                val response = runtime.request("source_pack.rollback", onFailure = onFailure) ?: return@launch
                cancelSearch()
                detailGen++
                detailJob?.cancel()
                mutable.update {
                    it.copy(pack = response.child("status"), rawQuery = "", requestId = null, siteResults = emptyList(),
                        detail = null, detailSeed = null, detailError = null, loadingDetail = false)
                }
                onSuccess()
            } finally {
                mutable.update { it.copy(installingPack = false) }
            }
        }
    }

    fun uninstallPack() = runtime.launch {
        runtime.request("source_pack.uninstall") ?: return@launch
        cancelSearch()
        detailGen++
        detailJob?.cancel()
        mutable.update {
            it.copy(pack = obj(), siteResults = emptyList(), detail = null, detailSeed = null, detailError = null, loadingDetail = false)
        }
        runtime.toast("点播源包已卸载", "info")
    }

    fun setSiteEnabled(siteKey: String, enabled: Boolean) = runtime.launch {
        runtime.request("source_pack.set_site_enabled", obj("configId" to state.value.pack.text("configId"), "siteKey" to siteKey, "enabled" to enabled)) ?: return@launch
        loadPack()
        runtime.toast(if (enabled) "站点已启用" else "站点已停用", "info")
    }

    fun search(query: String) {
        if (query.isBlank()) return
        cancelSearch()
        val activeGeneration = generation
        mutable.update { it.copy(rawQuery = query, pendingQuery = null, requestId = null, searching = true, siteResults = emptyList()) }
        searchJob = runtime.launch {
            val pack = runtime.request("source_pack.status")
            if (activeGeneration != generation) return@launch
            if (pack == null || !pack.bool("installed")) {
                mutable.update { it.copy(pack = pack ?: it.pack, searching = false, pendingQuery = query.takeIf { pack != null }) }
                return@launch
            }
            mutable.update { it.copy(pack = pack) }
            runtime.request("library.add_search_history", obj("keyword" to query))
            val queue = Channel<String>(Channel.UNLIMITED)
            var startedId: Long? = null
            val start = {
                runtime.gateway.startSourceSearch(obj("query" to query).toString()) { queue.trySend(it) }
                    .also { startedId = it }
            }
            val id = try {
                val context = currentCoroutineContext()
                context.ensureActive()
                if (context[ContinuationInterceptor] is MainCoroutineDispatcher) {
                    withContext(Dispatchers.IO) { start() }
                } else {
                    start()
                }
            } catch (e: CancellationException) {
                queue.close()
                // The IO call may have finished before cancellation discarded its result.
                try {
                    startedId?.let { cancelUnpublishedSearch(it) }
                } catch (failure: Exception) {
                    e.addSuppressed(failure)
                }
                throw e
            } catch (_: Exception) {
                queue.close()
                if (activeGeneration == generation) {
                    mutable.update { it.copy(searching = false) }
                    runtime.onError(CoreError("SEARCH_START_FAILED", "无法启动片源搜索", true))
                }
                return@launch
            }
            if (activeGeneration != generation) {
                queue.close()
                cancelUnpublishedSearch(id)
                return@launch
            }
            mutable.update { it.copy(requestId = id) }
            try {
                for (raw in queue) {
                    val event = runtime.offMain { Json.parseToJsonElement(raw).asObject() }
                    if (activeGeneration != generation || event.number("requestId") != id) continue
                    when (event.text("kind")) {
                        "search_site_finished" -> mergeSite(event.child("event"), activeGeneration)
                        "search_finished" -> break
                    }
                }
            } finally {
                queue.cancel()
                if (activeGeneration == generation) mutable.update { it.copy(searching = false) }
            }
        }
    }

    private suspend fun cancelUnpublishedSearch(id: Long) {
        withContext(NonCancellable + Dispatchers.IO) { runtime.gateway.cancelRequest(id) }
    }

    fun cancelSearch() {
        generation++
        searchJob?.cancel()
        state.value.requestId?.takeIf { state.value.searching }?.let(runtime.gateway::cancelRequest)
        mutable.update { it.copy(searching = false, pendingQuery = null) }
    }

    fun retrySite(siteKey: String) = runtime.launch {
        val id = state.value.requestId ?: return@launch
        val activeGeneration = generation
        val response = runtime.request("source_pack.retry_site_search", obj("requestId" to id, "siteKey" to siteKey)) ?: return@launch
        mergeSite(response.child("event"), activeGeneration)
    }

    private suspend fun mergeSite(site: JsonObject, activeGeneration: Long) = siteMerge.withLock {
        if (activeGeneration != generation) return@withLock
        val previous = state.value.siteResults
        val results = runtime.offMain {
            val updated = previous.toMutableList()
            val siteKey = site.text("siteKey")
            val index = updated.indexOfFirst { it.text("siteKey") == siteKey }
            if (index == -1) updated.add(site) else updated[index] = site
            updated.sortedByDescending { it.list("hits", "items").isNotEmpty() }
        }
        if (activeGeneration == generation) mutable.update { it.copy(siteResults = results) }
    }

    fun openDetail(key: MediaKey, seed: JsonObject? = null) {
        val gen = ++detailGen
        detailJob?.cancel()
        mutable.update { it.copy(detail = null, detailKey = key, detailSeed = seed, loadingDetail = true, detailError = null) }
        detailJob = runtime.launch {
            try {
                val response = runtime.request("source_pack.site_detail", obj("mediaKey" to key.toJson())) { error ->
                    if (gen == detailGen) {
                        mutable.update { it.copy(detailError = error) }
                        runtime.onError(error)
                    }
                } ?: return@launch
                if (gen != detailGen) return@launch
                val value = response.child("detail")
                val detail = JsonObject(value.child("card") + value).with(
                    "mediaKey" to key.toJson(), "lines" to value.items("lines").map { it.asPlaybackLine() },
                )
                mutable.update { it.copy(detail = detail, detailError = null) }
            } finally {
                if (gen == detailGen) mutable.update { it.copy(loadingDetail = false) }
            }
        }
    }

    fun retryDetail() {
        val current = state.value
        current.detailKey?.let { openDetail(it, current.detailSeed) }
    }

    fun selectEpisode(line: JsonObject, episode: JsonObject, scope: String = "drama", startPositionMs: Long = 0) {
        val detail = state.value.detail ?: return
        cancelAuth()
        val target = target(detail, line, episode, scope, startPositionMs)
        mutable.update { it.copy(selection = target, files = emptyList(), parserUrl = null) }
        playback.select(target)
    }

    fun switchLine(line: JsonObject) {
        val detail = state.value.detail ?: return
        val scope = state.value.selection?.text("historyScope", "drama") ?: "drama"
        playback.switchLine(line) { episode, position ->
            val target = target(detail, line, episode, scope, position)
            mutable.update { it.copy(selection = target) }
            target
        }
    }

    private fun target(detail: JsonObject, line: JsonObject, episode: JsonObject, scope: String, position: Long) =
        obj("mediaKey" to detail.child("mediaKey"), "title" to detail.text("title"), "posterUrl" to detail.field("posterUrl"),
            "siteName" to detail.field("siteName"), "lineKey" to line.text("lineKey"), "lineName" to line.text("lineName", line.text("name")),
            "episodeKey" to episode.text("episodeKey"), "episodeName" to episode.text("episodeName", episode.text("name")),
            "episodeToken" to episode["episodeToken"], "historyScope" to scope, "startPositionMs" to position,
            "nextEpisode" to line.items("episodes").dropWhile { it.text("episodeKey") != episode.text("episodeKey") }.drop(1).firstOrNull())

    fun chooseFile(file: JsonObject) {
        val request = file.child("playRequest")
        if (request.isNotEmpty()) {
            mutable.update { it.copy(files = emptyList()) }
            playback.resumeAuthorized(request, file.field("loadToken") ?: request.field("loadToken"))
            return
        }
        val selection = state.value.selection ?: return
        val fileId = file.text("fileId", file.text("id"))
        if (fileId.isBlank()) return
        val target = selection.with("fileId" to fileId)
        mutable.update { it.copy(selection = target, files = emptyList()) }
        playback.select(target)
    }

    private suspend fun handleResolution(target: JsonObject, result: JsonObject) {
        when (result.text("outcome")) {
            "needsAuth" -> {
                val requirement = result.child("authRequirement")
                cancelAuth()
                lockedSelection = target
                val auth = runtime.request("pan.open_auth", obj("entry" to "playback", "panId" to (requirement.field("panId") ?: requirement["pan"]), "requirementId" to requirement.field("requirementId")))
                if (lockedSelection === target) mutable.update { it.copy(auth = auth) }
            }
            "fileChoices" -> mutable.update { it.copy(selection = target, files = result.items("files")) }
            "needsParser" -> mutable.update { it.copy(parserUrl = result.text("parserUrl")) }
        }
    }

    fun openSettingsAuth(panId: String) {
        cancelAuth()
        authJob = runtime.launch {
            val auth = runtime.request("pan.open_auth", obj("entry" to "settings", "panId" to panId)) ?: return@launch
            mutable.update { it.copy(auth = auth) }
        }
    }

    fun startAuth(methodId: String) {
        val auth = state.value.auth ?: return
        if (authJob?.isActive == true) return
        panPollJob?.cancel()
        authJob = runtime.launch {
            val response = runtime.request("pan.start_auth", obj("requestId" to auth.field("requestId"), "methodId" to methodId)) ?: return@launch
            val snapshot = JsonObject(auth + response).with("methodId" to methodId)
            if (applyAuthSnapshot(snapshot) && snapshot.child("challenge").text("type") in pollingChallengeTypes &&
                snapshot.text("state") in qrWaitingStates && snapshot.text("authAttemptId").isNotBlank()
            ) {
                panPollJob = runtime.launch { pollAuth(snapshot) }
            }
        }
    }

    private suspend fun pollAuth(initial: JsonObject) {
        var snapshot = initial
        while (snapshot.text("state") in qrWaitingStates && snapshot.child("challenge").text("type") in pollingChallengeTypes) {
            delay(snapshot.number("retryAfterMs", 2_000L).coerceIn(1_000L, 10_000L))
            val params = obj("authAttemptId" to snapshot.field("authAttemptId"), "input" to obj("type" to "poll"))
            var failure: CoreError? = null
            val response = runtime.request("pan.advance_auth", params, onFailure = { failure = it })
            currentCoroutineContext().ensureActive()
            if (response == null) {
                failure?.let(runtime.onError)
                return
            }
            snapshot = JsonObject(snapshot + response)
            if (!applyAuthSnapshot(snapshot)) return
        }
    }

    fun confirmAuth(input: JsonObject = obj()) {
        val auth = state.value.auth ?: return
        if (authJob?.isActive == true || auth.text("authAttemptId").isBlank()) return
        // The QR attempt already polls. Manual retry remains available after a poll failure.
        if (panPollJob?.isActive == true && input.text("type") == "poll") return
        panPollJob?.cancel()
        authJob = runtime.launch {
            val response = advanceAuth(auth, input) ?: return@launch
            applyAuthSnapshot(JsonObject(auth + response))
        }
    }

    private suspend fun advanceAuth(auth: JsonObject, input: JsonObject) =
        runtime.request("pan.advance_auth", obj("authAttemptId" to auth.field("authAttemptId"), "input" to input))

    private suspend fun applyAuthSnapshot(snapshot: JsonObject): Boolean {
        val continuation = snapshot.text("continuationResult")
        if (snapshot.text("state") !in setOf("authorized", "success", "succeeded") && continuation !in setOf("resolved", "select_episode")) {
            mutable.update { it.copy(auth = snapshot) }
            return true
        }
        val selection = lockedSelection
        lockedSelection = null
        mutable.update { it.copy(auth = null) }
        onPanAuthorized()
        runtime.toast("网盘授权成功", "success")
        if (continuation == "resolved" && snapshot.child("playRequest").isNotEmpty()) {
            playback.resumeAuthorized(snapshot.child("playRequest"), snapshot.field("loadToken"))
        } else if (selection != null && selection == playback.state.value.target) {
            if (continuation == "select_episode" && snapshot.items("files").isNotEmpty()) {
                handleResolution(selection, snapshot.with("outcome" to "fileChoices"))
            } else if (continuation == "none") {
                playback.select(selection, allowAuth = false)
            }
        }
        return false
    }

    fun cancelAuth() {
        panPollJob?.cancel()
        val auth = state.value.auth
        authJob?.cancel()
        lockedSelection = null
        mutable.update { it.copy(auth = null) }
        val attempt = auth?.field("authAttemptId")
        if (attempt != null) runtime.launch { runtime.request("pan.cancel_auth", obj("authAttemptId" to attempt)) }
    }
}
