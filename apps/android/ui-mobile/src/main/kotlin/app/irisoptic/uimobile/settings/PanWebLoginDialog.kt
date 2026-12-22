package app.irisoptic.uimobile.settings

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.normalizePanId
import kotlinx.coroutines.delay

@Composable
internal fun PanWebLoginDialog(spec: PanProviderSpec, close: () -> Unit, save: (String) -> Unit) {
    val context = LocalContext.current
    val url = spec.webUrl
    val id = normalizePanId(spec.id)
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        val browser = remember(context, url) {
            try {
                createPanBrowser(context, id, url)
            } catch (_: RuntimeException) {
                null
            }
        }
        if (browser == null) {
            Column(Modifier.background(IrisLiquidTheme.colors.elevated).padding(16.dp)) {
                SettingsNote("系统网页组件不可用，请更新 Android System WebView 或返回手动填写。")
                SettingsPillButton("返回", close)
            }
            return@Dialog
        }
        DisposableEffect(browser) {
            onDispose {
                browser.stopLoading()
                browser.loadUrl("about:blank")
                browser.removeAllViews()
                browser.destroy()
            }
        }
        var detected by remember(browser) { mutableStateOf(false) }
        var incomplete by remember(browser) { mutableStateOf(false) }
        LaunchedEffect(browser) {
            while (true) {
                delay(1200)
                detected = loginCookie(id, url) != null
            }
        }
        Column(
            Modifier.fillMaxSize().background(IrisLiquidTheme.colors.elevated).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsNote("${spec.name} · ${Uri.parse(url).host} · 网页可能保留登录状态，请核对账号再保存到本机。")
            AndroidView(factory = { browser }, modifier = Modifier.fillMaxWidth().weight(1f))
            SettingsNote(when {
                detected -> "检测到登录凭据，请确认是要绑定的账号。"
                incomplete -> "未检测到完整登录凭据，请完成登录或返回手动填写。"
                else -> "请在官网完成登录。"
            })
            SettingsPillButton(
                "完成并读取 Cookie",
                onClick = {
                    val value = loginCookie(id, url)
                    if (value == null) incomplete = true else save(value)
                },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsPillButton("取消", close, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun loginCookie(id: String, url: String): String? {
    val value = CookieManager.getInstance().getCookie(url) ?: return null
    val names = value.split(';').filter { it.substringAfter('=', "").isNotBlank() }
        .map { it.substringBefore('=').trim() }.toSet()
    val ready = when (id) {
        "baidu" -> "BDUSS" in names
        "115" -> names.containsAll(listOf("UID", "CID", "SEID", "KID"))
        "123" -> "token" in names
        "quark", "uc" -> "__puus" in names || "__pus" in names
        else -> false
    }
    return value.takeIf { ready }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createPanBrowser(context: Context, id: String, url: String): WebView {
    val domain = when (id) {
        "quark" -> "quark.cn"
        "uc" -> "uc.cn"
        "baidu" -> "baidu.com"
        "115" -> "115.com"
        "123" -> "123pan.com"
        else -> error("不支持该网页登录方式")
    }
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        isSaveEnabled = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            @Deprecated("Also handles Android 6 navigation")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                val uri = Uri.parse(url)
                val host = uri.host?.lowercase() ?: return true
                return uri.scheme != "https" || (host != domain && !host.endsWith(".$domain"))
            }
        }
        loadUrl(url)
    }
}
