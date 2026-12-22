package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

class SourceSearchPresenter internal constructor(
    private val runtime: FeatureRuntime,
    private val playback: PlaybackPresenter,
    private val onPanAuthorized: () -> Unit = {},
) {
    private val mutable = MutableStateFlow(SourceSearchState())
    val state = mutable.asStateFlow()
    @Volatile private var currentBatch: SourceSearchBatcher? = null
    private var packJob: Job? = null
    private var packCheckRequested = false
    private var searchJob: Job? = null
    private val details = SourceDetails(runtime, mutable)
    private var authJob: Job? = null
    private var panPollJob: Job? = null
    private var installJob: Job? = null
    private var startupUpdateChecked = false
    private val qrWaitingStates = setOf("awaitingUser", "awaitingConfirmation", "verifying")
    private val pollingChallengeTypes = setOf("qr", "device")
    @Volatile private var generation = 0L
    private var lockedSelection: JsonObject? = null
    private var authSelectionGeneration: Long? = null
    private var fileSelectionGeneration: Long? = null
    private var lastChosenFile: JsonObject? = null

    init { playback.onSourceResolution = ::handleResolution }

    internal var onPacksChanged: () -> Unit = {}

    fun invalidatePackAndResults() {
        invalidatePackAndResults(null)
    }

    private fun invalidatePackAndResults(pack: JsonObject?) {
        packJob?.cancel()
        stopSearch(discard = true)
        cancelAuth()
        details.cancel()
        mutable.update {
            SourceSearchState(pack = pack ?: obj(), packRevision = it.packRevision + 1, installingPack = it.installingPack)
        }
        if (pack == null) loadPack()
    }

    private fun publishPackChange(pack: JsonObject? = null) {
        invalidatePackAndResults(pack)
        onPacksChanged()
    }

    private fun publishUnchangedPack(pack: JsonObject?) {
        if (pack == null) return
        packJob?.cancel()
        mutable.update { it.copy(pack = pack) }
    }

    fun onPanCredentialsChanged() {
        cancelAuth()
        mutable.update { it.copy(files = emptyList(), selection = null, parserUrl = null) }
        clearDetailCache()
    }

    fun clearDetailCache() {
        details.cancel()
        mutable.update {
            it.copy(detail = null, detailKey = null, detailSeed = null, detailError = null,
                loadingDetail = false, sharePasswordRequirement = null, detailCache = emptyMap())
        }
    }

    fun loadPack(autoCheckUpdate: Boolean = false): Job {
        packJob?.takeIf { it.isActive }?.let {
            if (autoCheckUpdate) packCheckRequested = true
            return it
        }
        packCheckRequested = autoCheckUpdate
        return runtime.launch {
            val pack = runtime.request("source_pack.status") ?: return@launch
            mutable.update { it.copy(pack = pack) }
            if (packCheckRequested && !startupUpdateChecked && pack.bool("installed") && pack.bool("canCheckUpdate")) {
                startupUpdateChecked = true
                checkPackUpdate(silent = true)
            }
        }.also { packJob = it }
    }

    fun checkPackUpdate(silent: Boolean = false) {
        if (installJob?.isActive == true) return
        if (!silent) mutable.update { it.copy(installingPack = true) }
        installJob = runtime.launch {
            try {
                val response = runtime.request("source_pack.check_update", onFailure = if (silent) ({}) else runtime.onError)
                    ?: return@launch
                val status = response.field("status") as? JsonObject
                val pack = status ?: obj()
                val unchanged = response.bool("unchanged304") || !response.bool("updated", true)
                if (unchanged) publishUnchangedPack(status) else publishPackChange(status)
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
                val unchanged = !fixture && response.bool("unchanged304")
                if (unchanged) publishUnchangedPack(pack) else publishPackChange()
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
                runtime.request("source_pack.rollback", onFailure = onFailure) ?: return@launch
                publishPackChange()
                onSuccess()
            } finally {
                mutable.update { it.copy(installingPack = false) }
            }
        }
    }

    fun uninstallPack() = runtime.launch {
        runtime.request("source_pack.uninstall") ?: return@launch
        publishPackChange(obj("installed" to false))
        runtime.toast("点播源包已卸载", "info")
    }

    fun setSiteEnabled(siteKey: String, enabled: Boolean) = runtime.launch {
        runtime.request("source_pack.set_site_enabled", obj("configId" to state.value.pack.text("configId"), "siteKey" to siteKey, "enabled" to enabled)) ?: return@launch
        publishPackChange()
        runtime.toast(if (enabled) "站点已启用" else "站点已停用", "info")
    }

    fun search(query: String) {
        if (query.isBlank()) return
        stopSearch(discard = true)
        val activeGeneration = generation
        mutable.update { it.copy(rawQuery = query, pendingQuery = null, requestId = null, searching = true, siteResults = emptyList()) }
        searchJob = runtime.launch {
            val pack = runtime.request("source_pack.status")
            if (activeGeneration != generation) return@launch
            if (pack == null || !pack.bool("installed")) {
                mutable.update { it.copy(pack = pack ?: it.pack, searching = false, pendingQuery = query.takeIf { pack != null }) }
                return@launch
            }
            val batch = SourceSearchBatcher()
            var startedId: Long? = null
            val start = {
                runtime.gateway.startSourceSearch(obj("query" to query).toString(), batch::offer)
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
                batch.close()
                // The IO call may have finished before cancellation discarded its result.
                try {
                    startedId?.let { cancelUnpublishedSearch(it) }
                } catch (failure: Exception) {
                    e.addSuppressed(failure)
                }
                throw e
            } catch (_: Exception) {
                batch.close()
                if (activeGeneration == generation) {
                    mutable.update { it.copy(pack = pack, searching = false) }
                    runtime.onError(CoreError("SEARCH_START_FAILED", "无法启动片源搜索", true))
                }
                return@launch
            }
            if (activeGeneration != generation) {
                batch.close()
                cancelUnpublishedSearch(id)
                return@launch
            }
            currentBatch = batch
            mutable.update { it.copy(pack = pack, requestId = id) }
            recordSearchHistory(query)
            try {
                batch.consume(id) { sites, terminal ->
                    mutable.update {
                        if (currentBatch === batch && it.requestId == id) it.mergeSites(sites, terminal) else it
                    }
                }
            } finally {
                batch.discard()
                if (currentBatch === batch) {
                    currentBatch = null
                    mutable.update { it.copy(searching = false) }
                }
            }
        }
    }

    private fun recordSearchHistory(query: String) = runtime.launch {
        try {
            if (runtime.gateway.addSearchHistory(query) is CoreCallResult.Failure) {
                runtime.toast("无法保存搜索历史", "warning")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            runtime.toast("无法保存搜索历史", "warning")
        }
    }

    private suspend fun cancelUnpublishedSearch(id: Long) {
        withContext(NonCancellable + Dispatchers.IO) { runtime.gateway.cancelRequest(id) }
    }

    fun cancelSearch() = stopSearch(discard = false)

    private fun stopSearch(discard: Boolean) {
        generation++
        val batch = currentBatch
        val cancelId = state.value.requestId?.takeIf { state.value.searching }
        if (discard) currentBatch = null
        val closed = batch?.close() == true
        if (discard || batch == null) {
            searchJob?.cancel()
            batch?.discard()
        }
        if (closed) cancelId?.let(runtime.gateway::cancelRequest)
        // A published stream drains its accepted events before setting searching to false.
        if (discard || batch == null) mutable.update { it.copy(searching = false, pendingQuery = null) }
    }

    fun retrySite(siteKey: String): Job {
        val id = state.value.requestId
        val activeGeneration = generation
        return runtime.launch {
            if (id == null || activeGeneration != generation) return@launch
            var failure: CoreError? = null
            val response = runtime.request("source_pack.retry_site_search", obj("requestId" to id, "siteKey" to siteKey)) {
                failure = it
            }
            if (activeGeneration != generation) return@launch
            val site = (response?.get("event") as? JsonObject)?.takeIf { it.text("siteKey") == siteKey }
            val batch = currentBatch
            val applied = batch?.retry(site) == true
            if (batch != null && !applied) searchJob?.join()
            if (activeGeneration != generation) return@launch
            if (site == null || applied) {
                failure?.let(runtime.onError)
                return@launch
            }
            runtime.offMain {
                mutable.update {
                    if (generation == activeGeneration && it.requestId == id) it.mergeSites(listOf(site)) else it
                }
            }
        }
    }

    fun sourceDetailFor(detailKey: String): JsonObject? = state.value.sourceDetailFor(detailKey)

    fun cacheDetail(detailKey: String, detail: JsonObject) {
        details.cancel()
        mutable.update { it.cacheDetail(detailKey, detail) }
    }

    fun openDetail(key: MediaKey, seed: JsonObject? = null, sharePassword: String? = null) =
        details.load(key, seed, force = !sharePassword.isNullOrBlank(), sharePassword = sharePassword)

    fun submitSharePassword(password: String) {
        val current = state.value
        if (current.sharePasswordRequirement == null || password.isBlank()) return
        current.detailKey?.let { openDetail(it, current.detailSeed, password) }
    }

    fun dismissSharePassword() {
        mutable.update { it.copy(sharePasswordRequirement = null) }
    }

    fun retryDetail() {
        val current = state.value
        current.detailKey?.let { details.load(it, current.detailSeed, force = true) }
    }

    fun selectEpisode(
        line: JsonObject, episode: JsonObject, scope: String = "drama", startPositionMs: Long = 0, sharePassword: String? = null,
    ) {
        val detail = state.value.detail ?: return
        cancelAuth()
        val target = target(detail, line, episode, scope, startPositionMs)
        mutable.update { it.copy(selection = target, files = emptyList(), parserUrl = null) }
        playback.select(target, sharePassword = sharePassword)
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
        val current = state.value
        if (fileSelectionGeneration != playback.selectionGeneration) {
            mutable.update { it.copy(files = emptyList()) }
            return
        }
        if (file !in current.files && (file != lastChosenFile || playback.state.value.error == null)) return
        val request = file.child("playRequest")
        if (request.isNotEmpty()) {
            mutable.update { it.copy(files = emptyList()) }
            playback.resumeAuthorized(request, file.field("loadToken") ?: request.field("loadToken"))
            lastChosenFile = file
            return
        }
        val selection = current.selection ?: return
        val fileId = file.text("fileId", file.text("id"))
        if (fileId.isBlank()) return
        val target = selection.with("fileId" to fileId, "fileName" to (file.field("fileName") ?: file.field("name")))
        mutable.update { it.copy(selection = target, files = emptyList()) }
        playback.continueSelection(target)
        fileSelectionGeneration = playback.selectionGeneration
        lastChosenFile = file
    }

    private suspend fun handleResolution(target: JsonObject, result: JsonObject) {
        val owner = playback.selectionGeneration
        when (result.text("outcome")) {
            "needsAuth" -> {
                val requirement = result.child("authRequirement").ifEmpty { result.child("needsAuth") }
                cancelAuth()
                lockedSelection = target
                authSelectionGeneration = owner
                val auth = runtime.request("pan.open_auth", obj("entry" to "playback", "panId" to (requirement.field("panId") ?: requirement["pan"]), "requirementId" to requirement.field("requirementId")))
                if (lockedSelection === target && owner == playback.selectionGeneration) {
                    mutable.update { it.copy(auth = auth) }
                }
            }
            "fileChoices" -> {
                fileSelectionGeneration = owner
                lastChosenFile = null
                val files = result.items("files").ifEmpty { result.items("fileChoices") }
                mutable.update { it.copy(selection = target, files = files) }
            }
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
            val response = try {
                runtime.request("pan.advance_auth", params, onFailure = { failure = it })
            } catch (_: java.io.IOException) {
                failure = CoreError("NETWORK_ERROR", "网盘授权查询失败", true)
                null
            }
            currentCoroutineContext().ensureActive()
            if (response == null) {
                val message = failure?.message ?: "网盘授权查询失败"
                mutable.update { it.copy(auth = snapshot.with("state" to "failed", "message" to message)) }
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
        val owner = authSelectionGeneration
        lockedSelection = null
        authSelectionGeneration = null
        mutable.update { it.copy(auth = null) }
        onPanAuthorized()
        runtime.toast("网盘授权成功", "success")
        if (owner != playback.selectionGeneration) return false
        if (continuation == "resolved" && snapshot.child("playRequest").isNotEmpty()) {
            playback.resumeAuthorized(snapshot.child("playRequest"), snapshot.field("loadToken"))
        } else if (selection != null && selection == playback.state.value.target) {
            if (continuation == "select_episode" && snapshot.items("files").isNotEmpty()) {
                handleResolution(selection, snapshot.with("outcome" to "fileChoices"))
            } else {
                playback.continueSelection(selection, allowAuth = false)
            }
        }
        return false
    }

    fun cancelAuth() {
        panPollJob?.cancel()
        val auth = state.value.auth
        authJob?.cancel()
        lockedSelection = null
        authSelectionGeneration = null
        mutable.update { it.copy(auth = null) }
        val attempt = auth?.field("authAttemptId")
        if (attempt != null) runtime.launch { runtime.request("pan.cancel_auth", obj("authAttemptId" to attempt)) }
    }
}
