package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.engine.PlayerEngineKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

data class SettingsState(
    val coreReady: Boolean? = null,
    val coreError: String? = null,
    val preview: Boolean = false,
    val darkTheme: Boolean = true,
    val tmdb: JsonObject = obj(),
    val bangumi: JsonObject = obj(),
    val panCapabilities: List<JsonObject> = emptyList(),
    val panAccounts: List<JsonObject> = emptyList(),
    val panAuth: JsonObject? = null,
    val backup: String? = null,
    val message: String? = null,
    val defaultEngine: PlayerEngineKind = PlayerEngineKind.EXO,
    val reducedMotion: Boolean = false,
    val soundFxEnabled: Boolean = true,
    val savingTmdb: Boolean = false,
    val testingTmdb: Boolean = false,
    val savingBangumi: Boolean = false,
    val openingPanAuth: Boolean = false,
    val submittingPanAuth: Boolean = false,
    val busyPanId: String? = null,
)

class SettingsPresenter internal constructor(private val runtime: FeatureRuntime, private val playback: PlaybackPresenter) {
    private val mutable = MutableStateFlow(SettingsState())
    val state = mutable.asStateFlow()
    private var authJob: Job? = null
    private var panPollJob: Job? = null
    private val panQrWaitingStates = setOf("awaitingUser", "awaitingConfirmation")

    internal suspend fun refreshCore(): Boolean {
        val status = runtime.request("core.status") ?: return false
        val ready = status.bool("coreReady")
        val statusDark = status.field("darkTheme")?.let { status.bool("darkTheme", true) } ?: true
        val darkTheme = if (ready) setting("dark_theme")?.let { it.text("value") != "false" } ?: statusDark else statusDark
        val reducedMotion = ready && setting("reduced_motion")?.text("value") == "true"
        val soundFxEnabled = !ready || setting("tv_sound_fx_enabled")?.text("value") != "false"
        mutable.update {
            it.copy(coreReady = ready, coreError = status.child("error").text("message").ifBlank { null },
                preview = status.bool("preview"), darkTheme = darkTheme, reducedMotion = reducedMotion, soundFxEnabled = soundFxEnabled)
        }
        return ready
    }

    private suspend fun setting(key: String) = runtime.request("settings.get", obj("key" to key))

    fun refresh() = runtime.launch {
        val tmdb = runtime.request("catalog.get_tmdb_config")
        val bangumi = runtime.request("catalog.get_bangumi_config")
        val capabilities = runtime.request("pan.capabilities")
        val engine = runtime.request("settings.get", obj("key" to "default_player_engine"))?.text("value")
        mutable.update { it.copy(tmdb = tmdb ?: it.tmdb, bangumi = bangumi ?: it.bangumi, panCapabilities = capabilities?.items("capabilities") ?: it.panCapabilities,
            defaultEngine = PlayerEngineKind.entries.firstOrNull { kind -> kind.name == engine } ?: PlayerEngineKind.EXO) }
        refreshPanAccounts()
    }

    fun setDarkTheme(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set", obj("key" to "dark_theme", "value" to enabled.toString())) ?: return@launch
        mutable.update { it.copy(darkTheme = enabled) }
    }

    fun setReducedMotion(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set", obj("key" to "reduced_motion", "value" to enabled.toString())) ?: return@launch
        mutable.update { it.copy(reducedMotion = enabled) }
    }

    fun setSoundFxEnabled(enabled: Boolean) = runtime.launch {
        runtime.request("settings.set", obj("key" to "tv_sound_fx_enabled", "value" to enabled.toString())) ?: return@launch
        mutable.update { it.copy(soundFxEnabled = enabled) }
    }

    fun setTmdb(apiBase: String, imageBase: String, apiKey: String = "", onSaved: () -> Unit = {}) = runtime.launch {
        if (state.value.savingTmdb) return@launch
        mutable.update { it.copy(savingTmdb = true) }
        try {
            val fields = mutableListOf<Pair<String, Any?>>()
            if (apiBase.isNotBlank()) fields += "apiBase" to apiBase.trim()
            if (imageBase.isNotBlank()) fields += "imageBase" to imageBase.trim()
            if (apiKey.isNotBlank()) fields += "apiKey" to apiKey.trim()
            val response = runtime.request("catalog.set_tmdb_config", obj(*fields.toTypedArray())) ?: return@launch
            val configuration = runtime.request("catalog.get_tmdb_config") ?: state.value.tmdb.with("configured" to response.bool("configured"))
            mutable.update { it.copy(tmdb = configuration) }
            runtime.toast("TMDB 配置已保存", "success")
            onSaved()
        } finally {
            mutable.update { it.copy(savingTmdb = false) }
        }
    }
    fun clearTmdb(onCleared: () -> Unit = {}) = runtime.launch {
        if (state.value.savingTmdb) return@launch
        mutable.update { it.copy(savingTmdb = true) }
        try {
            runtime.request("catalog.clear_tmdb_credentials") ?: return@launch
            mutable.update { it.copy(tmdb = it.tmdb.with("configured" to false)) }
            runtime.toast("已清除 TMDB 凭据", "info")
            onCleared()
        } finally {
            mutable.update { it.copy(savingTmdb = false) }
        }
    }
    fun testTmdb() = runtime.launch {
        if (state.value.testingTmdb) return@launch
        mutable.update { it.copy(testingTmdb = true) }
        try {
            val response = runtime.request("catalog.test_tmdb") ?: return@launch
            val ok = response.bool("ok")
            val text = if (ok) "TMDB 连接成功" else "TMDB 连接失败"
            message(text)
            runtime.toast(text, if (ok) "success" else "error")
        } finally {
            mutable.update { it.copy(testingTmdb = false) }
        }
    }

    fun setBangumi(apiBase: String, imageBase: String = "", accessToken: String = "", onSaved: () -> Unit = {}) = runtime.launch {
        if (state.value.savingBangumi) return@launch
        mutable.update { it.copy(savingBangumi = true) }
        try {
            val fields = mutableListOf<Pair<String, Any?>>()
            if (apiBase.isNotBlank()) fields += "apiBase" to apiBase.trim()
            if (imageBase.isNotBlank()) fields += "imageBase" to imageBase.trim()
            if (accessToken.isNotBlank()) fields += "accessToken" to accessToken.trim()
            runtime.request("catalog.set_bangumi_config", obj(*fields.toTypedArray())) ?: return@launch
            runtime.request("catalog.get_bangumi_config")?.let { config -> mutable.update { it.copy(bangumi = config) } }
            runtime.toast("Bangumi 配置已保存", "success")
            onSaved()
        } finally {
            mutable.update { it.copy(savingBangumi = false) }
        }
    }

    fun setDefaultEngine(engine: PlayerEngineKind) = runtime.launch {
        runtime.request("settings.set", obj("key" to "default_player_engine", "value" to engine.name)) ?: return@launch
        mutable.update { it.copy(defaultEngine = engine) }
        playback.switchEngine(engine)
        runtime.toast("默认播放内核已切换为 ${if (engine == PlayerEngineKind.EXO) "ExoPlayer" else "libmpv"}", "success")
    }

    fun openPanAuth(panId: String) {
        if (authJob?.isActive == true) return
        panPollJob?.cancel()
        mutable.update { it.copy(openingPanAuth = true, busyPanId = panId) }
        authJob = runtime.launch {
            try {
                runtime.request("pan.open_auth", obj("entry" to "settings", "panId" to panId))?.let { auth ->
                    mutable.update { it.copy(panAuth = auth) }
                }
            } finally {
                mutable.update { it.copy(openingPanAuth = false, busyPanId = null) }
            }
        }
    }
    fun startPanAuth(methodId: String) {
        val auth = state.value.panAuth ?: return
        if (authJob?.isActive == true) return
        panPollJob?.cancel()
        mutable.update { it.copy(submittingPanAuth = true) }
        authJob = runtime.launch {
            try {
                val response = runtime.request("pan.start_auth", obj("requestId" to auth.field("requestId"), "methodId" to methodId)) ?: return@launch
                val snapshot = JsonObject(auth + response).with("methodId" to methodId)
                applyPanAuthSnapshot(snapshot)
                if (snapshot.child("challenge").text("type") in setOf("qr", "device") && snapshot.text("state") in panQrWaitingStates &&
                    snapshot.text("authAttemptId").isNotBlank()
                ) {
                    panPollJob = runtime.launch { pollPanAuth(snapshot, waitFirst = true) }
                }
            } finally {
                mutable.update { it.copy(submittingPanAuth = false) }
            }
        }
    }

    fun advancePanAuth(input: JsonObject = obj()) {
        val auth = state.value.panAuth ?: return
        if (authJob?.isActive == true) return
        val isPoll = input.text("type") == "poll"
        val previousPoll = panPollJob
        if (isPoll && previousPoll?.isActive == true) return
        previousPoll?.cancel()
        if (isPoll && auth.child("challenge").text("type") in setOf("qr", "device")) {
            if (auth.text("authAttemptId").isBlank() || auth.text("state") in setOf("expired", "cancelled")) return
            panPollJob = runtime.launch {
                previousPoll?.join()
                pollPanAuth(auth, waitFirst = false)
            }
            return
        }
        mutable.update { it.copy(submittingPanAuth = true) }
        authJob = runtime.launch {
            try {
                val response = runtime.request("pan.advance_auth", obj("authAttemptId" to auth.field("authAttemptId"), "input" to input)) ?: return@launch
                applyPanAuthSnapshot(JsonObject(auth + response))
            } finally {
                mutable.update { it.copy(submittingPanAuth = false) }
            }
        }
    }

    private suspend fun pollPanAuth(initial: JsonObject, waitFirst: Boolean) {
        var snapshot = initial
        var wait = waitFirst
        do {
            if (wait) delay(snapshot.number("retryAfterMs", 2_000L).coerceIn(1_000L, 10_000L))
            wait = true
            val params = obj("authAttemptId" to snapshot.field("authAttemptId"), "input" to obj("type" to "poll"))
            var failure: CoreError? = null
            val response = runtime.request("pan.advance_auth", params) { error -> failure = error }
            currentCoroutineContext().ensureActive()
            if (response == null) {
                mutable.update { it.copy(panAuth = snapshot.with("state" to "failed")) }
                failure?.let(runtime.onError)
                return
            }
            snapshot = JsonObject(snapshot + response)
            applyPanAuthSnapshot(snapshot)
        } while (snapshot.text("state").let { it in panQrWaitingStates || it == "verifying" })
    }

    private fun applyPanAuthSnapshot(snapshot: JsonObject) {
        val success = snapshot.text("state") in setOf("authorized", "success", "succeeded")
        mutable.update { it.copy(panAuth = if (success) null else snapshot) }
        if (success) {
            runtime.toast("网盘授权成功", "success")
            runtime.launch { refreshPanAccounts() }
        }
    }

    fun cancelPanAuth() {
        authJob?.cancel()
        panPollJob?.cancel()
        val auth = state.value.panAuth
        mutable.update { it.copy(panAuth = null, openingPanAuth = false, submittingPanAuth = false, busyPanId = null) }
        val attempt = auth?.field("authAttemptId") ?: return
        runtime.launch { runtime.request("pan.cancel_auth", obj("authAttemptId" to attempt)) }
    }
    fun verifyPan(panId: String) = runtime.launch {
        mutable.update { it.copy(busyPanId = panId) }
        try {
            runtime.request("pan.verify", obj("panId" to panId))?.let { resp ->
                val stateText = resp.child("account").text("state", resp.text("state"))
                val text = when (stateText) {
                    "ready", "valid", "authorized" -> "网盘凭据验证有效"
                    "missing" -> "该网盘尚未配置凭据"
                    "expired" -> "网盘凭据已过期，请重新授权"
                    else -> resp.text("message", "验证完成")
                }
                message(text)
                runtime.toast(text, if (stateText in setOf("ready", "valid", "authorized")) "success" else "warning")
            }
            refreshPanAccounts()
        } finally {
            mutable.update { it.copy(busyPanId = null) }
        }
    }
    fun clearPan(panId: String) = runtime.launch {
        mutable.update { it.copy(busyPanId = panId) }
        try {
            runtime.request("pan.delete_creds", obj("panId" to panId)) ?: return@launch
            refreshPanAccounts()
            runtime.toast("已清除本机网盘凭据", "info")
        } finally {
            mutable.update { it.copy(busyPanId = null) }
        }
    }
    fun cleanupPan(panId: String? = null) = runtime.launch {
        mutable.update { it.copy(busyPanId = panId ?: "all") }
        try {
            runtime.request("pan.cleanup_temp_copies", obj("panId" to panId))?.let {
                val text = "已清理 ${it.number("deletedCount")} 项，失败 ${it.number("failedCount")} 项"
                message(text)
                runtime.toast(text, "success")
            }
        } finally {
            mutable.update { it.copy(busyPanId = null) }
        }
    }
    private suspend fun refreshPanAccounts() {
        runtime.request("pan.accounts")?.let { response -> mutable.update { it.copy(panAccounts = response.items("accounts")) } }
    }

    fun exportBackup(onExported: (String) -> Unit = {}) = runtime.launch {
        val backup = runtime.request("backup.export")?.toString() ?: return@launch
        mutable.update { it.copy(backup = backup) }
        onExported(backup)
    }
    fun restoreBackup(text: String, overwrite: Boolean = false, onRestored: () -> Unit = {}) = runtime.launch {
        val payload = try { Json.parseToJsonElement(text) as? JsonObject } catch (_: IllegalArgumentException) { null }
        if (payload == null) { message("请选择有效的 JSON 备份"); return@launch }
        runtime.request("backup.restore", obj("payload" to payload, "overwriteExisting" to overwrite)) ?: return@launch
        message("备份已恢复")
        refreshCore()
        playback.loadPreferences()
        onRestored()
    }
    fun clearMessage() { mutable.update { it.copy(message = null) } }
    private fun message(text: String) { mutable.update { it.copy(message = text) } }
}
