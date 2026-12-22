package app.irisoptic.uimobile.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.featurestate.normalizePanId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

internal fun SettingsState.panActionBusy() =
    verifyingPanId != null || cleaningPanId != null || loggingInPanPassword || sendingPanSms || verifyingPanSms

@Composable
internal fun rememberPanActions(model: IrisAppViewModel): PanSettingsActions {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(model, context, scope) { PanSettingsActions(model, context, scope) }
}

@Composable
internal fun SettingsPanDialog(model: IrisAppViewModel, settings: SettingsState) {
    val auth = settings.panAuth ?: return
    key(auth.normalizedPanId(), auth.text("requestId")) {
        PanAuthDialog(
            auth = auth,
            settings = settings,
            actions = rememberPanActions(model),
            onStartMethod = model.settings::startPanAuth,
            onAdvance = model.settings::advancePanAuth,
            onClear = { id -> clearAndCheckPan(model, id) },
            onCancel = model.settings::cancelPanAuth,
        )
    }
}

internal class PanSettingsActions(
    private val model: IrisAppViewModel,
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val state get() = model.settings.state

    fun login(id: String, account: String, password: String) {
        if (state.value.panActionBusy()) return
        val request = state.value.panAuth?.text("requestId") ?: return
        model.settings.loginPanPassword(normalizePanId(id), account.trim(), password)
        scope.launch {
            val result = state.first { !it.loggingInPanPassword }
            if (result.panAuth?.text("requestId") != request) return@launch
            if (result.message == "网盘登录成功") {
                notifyUser("网盘登录成功")
                model.settings.cancelPanAuth()
            } else {
                notifyUser("登录未完成，请检查账号或改用手动凭据。")
            }
        }
    }

    fun verify(id: String) {
        if (state.value.panActionBusy()) return
        model.settings.verifyPanAccount(normalizePanId(id))
        scope.launch {
            val result = state.first { it.verifyingPanId == null }
            val notice = when (result.message) {
                "网盘凭据验证有效" -> "网盘凭据验证有效"
                "该网盘尚未配置凭据" -> "该网盘尚未配置凭据"
                "网盘凭据已过期，请重新授权" -> "网盘凭据已过期，请重新授权"
                "验证完成" -> "验证完成"
                else -> "未能确认凭据有效，请重试。"
            }
            notifyUser(notice)
        }
    }

    fun cleanup(id: String?) {
        if (state.value.panActionBusy()) return
        model.settings.cleanupPanTempCopies(id?.let(::normalizePanId))
        scope.launch {
            val result = state.first { it.cleaningPanId == null }
            val counts = Regex("已清理 ([0-9]+) 项，失败 ([0-9]+) 项").matchEntire(result.message.orEmpty())
            val notice = if (counts == null) "未能确认清理结果，请重试。"
                else "已清理 ${counts.groupValues[1]} 项，失败 ${counts.groupValues[2]} 项"
            notifyUser(notice)
        }
    }

    private fun notifyUser(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun PanLoginOptions(
    spec: PanProviderSpec?,
    fields: List<PanFieldSpec>,
    input: MutableMap<String, String>,
    actions: PanSettingsActions?,
    busy: Boolean,
    loggingIn: Boolean,
    advance: (JsonObject) -> Unit,
    report: (String) -> Unit,
) {
    if (spec == null) return
    val id = normalizePanId(spec.id)
    if (actions != null && id in setOf("123", "xunlei")) {
        PasswordLogin(id, actions, busy, loggingIn)
        SettingsNote(if (id == "xunlei") "或手动粘贴 thunderCfg JSON" else "或使用网页登录、手动填写凭据")
    }
    if (!spec.supportsWebLogin() || fields.none { it.key == "cookie" }) return
    var visible by remember(id, fields) { mutableStateOf(false) }
    SettingsPillButton("网页登录", { visible = true }, enabled = !busy)
    if (visible) {
        PanWebLoginDialog(spec, close = { visible = false }) { cookie ->
            visible = false
            input["cookie"] = cookie
            val error = validatePanSubmit("manual", fields, input, "", spec)
            report(error.orEmpty())
            if (!busy && error == null) advance(buildPanAuthPayload("manual", JsonObject(emptyMap()), input, ""))
        }
    }
}

@Composable
private fun PasswordLogin(id: String, actions: PanSettingsActions, busy: Boolean, loggingIn: Boolean) {
    var account by remember(id) { mutableStateOf("") }
    var password by remember(id) { mutableStateOf("") }
    SettingsTextField(account, { account = it }, "账号", "手机号或登录账号")
    SettingsTextField(password, { password = it }, "密码", "请输入登录密码", isPassword = true)
    SettingsPillButton(
        label = if (loggingIn) "登录中…" else "账号密码登录",
        onClick = {
            actions.login(id, account, password)
            password = ""
        },
        enabled = !busy && account.isNotBlank() && password.isNotBlank(),
        primary = true,
    )
}
