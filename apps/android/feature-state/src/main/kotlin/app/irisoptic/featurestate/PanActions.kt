package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

fun normalizePanId(raw: String): String = when (val id = raw.trim().lowercase()) {
    "p123", "pan123" -> "123"
    "p115", "pan115" -> "115"
    "p139", "pan139", "mobile" -> "139"
    "p189", "pan189", "tianyi" -> "189"
    "thunder" -> "xunlei"
    else -> id
}

fun toSourcePanId(raw: String): String = when (val id = normalizePanId(raw)) {
    "123", "115", "139", "189" -> "p$id"
    "xunlei" -> "thunder"
    else -> id
}

internal class PanActions(
    private val runtime: FeatureRuntime,
    private val state: MutableStateFlow<SettingsState>,
    private val changed: () -> Unit,
    private val refresh: suspend () -> Unit,
) {
    private var smsJob: Job? = null
    private var smsRevision = 0L

    private suspend fun response(result: CoreCallResult, fallback: String): JsonObject? {
        currentCoroutineContext().ensureActive()
        return when (result) {
            is CoreCallResult.Success -> result.data.asObject()
            is CoreCallResult.Failure -> {
                val error = result.error.copy(message = result.error.message.ifBlank { fallback })
                state.update { it.copy(message = error.message) }
                runtime.onError(error)
                null
            }
        }
    }

    private suspend fun authorized(result: JsonObject) {
        state.update { it.copy(message = result.text("message", "网盘登录成功"), panSmsSession = null) }
        changed()
        refresh()
    }

    private fun busy() = with(state.value) { loggingInPanPassword || sendingPanSms || verifyingPanSms }

    fun login(id: String, account: String, password: String) {
        if (busy()) return
        state.update { it.copy(loggingInPanPassword = true, message = null) }
        runtime.launch {
            try {
                val result = runtime.gateway.loginPanPassword(id, account, password)
                response(result, "网盘登录失败")?.let { authorized(it) }
            } finally {
                state.update { it.copy(loggingInPanPassword = false) }
            }
        }
    }

    fun send(id: String, phone: String, token: String?, captcha: String?) {
        if (busy()) return
        val revision = ++smsRevision
        state.update { it.copy(sendingPanSms = true, panSmsSession = null, message = null) }
        smsJob = runtime.launch {
            try {
                val result = runtime.gateway.sendPanSmsCode(id, phone, token, captcha)
                val session = response(result, "短信验证码发送失败") ?: return@launch
                val fallback = if (session.bool("captchaRequired")) "请先完成图形验证" else "短信验证码已发送"
                state.update { it.copy(panSmsSession = session, message = session.text("message", fallback)) }
            } finally {
                if (revision == smsRevision) state.update { it.copy(sendingPanSms = false) }
            }
        }
    }

    fun verifySms(id: String, phone: String, code: String, session: String?, device: String?) {
        if (busy()) return
        val revision = ++smsRevision
        state.update { it.copy(verifyingPanSms = true, message = null) }
        smsJob = runtime.launch {
            try {
                val result = runtime.gateway.verifyPanSmsCode(id, phone, code, session, device)
                response(result, "短信验证失败")?.let { authorized(it) }
            } finally {
                if (revision == smsRevision) state.update { it.copy(verifyingPanSms = false) }
            }
        }
    }

    fun clearSms() {
        smsRevision++
        smsJob?.cancel()
        state.update { it.copy(panSmsSession = null, verifyingPanSms = false, sendingPanSms = false) }
    }

    fun verify(id: String) {
        if (state.value.verifyingPanId != null) return
        state.update { it.copy(verifyingPanId = id, message = null) }
        runtime.launch {
            try {
                val result = response(runtime.gateway.verifyPanAccount(id), "网盘验活失败") ?: return@launch
                val fallback = when (result.child("account").text("state", result.text("state"))) {
                    "ready", "valid", "authorized" -> "网盘凭据验证有效"
                    "missing" -> "该网盘尚未配置凭据"
                    "expired" -> "网盘凭据已过期，请重新授权"
                    else -> "验证完成"
                }
                state.update { it.copy(message = result.text("message", fallback)) }
                refresh()
            } finally {
                state.update { it.copy(verifyingPanId = null) }
            }
        }
    }

    fun cleanup(id: String?) {
        if (state.value.cleaningPanId != null) return
        state.update { it.copy(cleaningPanId = id ?: "all", message = null) }
        runtime.launch {
            try {
                val result = response(runtime.gateway.cleanupPanTempCopies(id), "临时文件清理失败") ?: return@launch
                val summary = "已清理 ${result.number("deletedCount")} 项，失败 ${result.number("failedCount")} 项"
                state.update { it.copy(message = result.text("message", summary)) }
                refresh()
            } finally {
                state.update { it.copy(cleaningPanId = null) }
            }
        }
    }
}
