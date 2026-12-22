package app.irisoptic.uimobile.player

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.PlaybackPresenter
import app.irisoptic.featurestate.PlaybackSniffRequest
import app.irisoptic.featurestate.PlaybackSniffResult
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val PROBE_LIMIT = 6

private class SniffSession(private val request: PlaybackSniffRequest) : WebViewClient() {
    val result = CompletableDeferred<PlaybackSniffResult>()
    private val candidates = Channel<SniffCandidate>(PROBE_LIMIT)
    private val seen = mutableSetOf<URI>()
    private var view: WebView? = null
    private var pageReady = false

    @SuppressLint("SetJavaScriptEnabled")
    fun start(container: FrameLayout) {
        if (result.isCompleted) return
        if (sniffHttpUri(request.pageUrl.substringBefore('#')) == null) {
            result.complete(PlaybackSniffResult.Failure.PAGE_LOAD)
            return
        }
        try {
            val web = WebView(container.context)
            view = web
            container.addView(web, 1, 1)
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowFileAccess = false
                allowContentAccess = false
            }
            web.webViewClient = this
            web.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = true
            }
            val headers = request.navigationHeaders
            web.loadUrl(request.pageUrl, headers.keys.associateWith { headers.text(it) })
        } catch (_: RuntimeException) {
            result.complete(PlaybackSniffResult.Failure.PAGE_LOAD)
        }
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (result.isCompleted) return null
        val candidate = sniffCandidate(
            request.url.toString(), request.method, request.isForMainFrame, request.requestHeaders,
            page = sniffHttpUri(this.request.pageUrl.substringBefore('#')),
        ) { url -> runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() }
        if (candidate != null) synchronized(seen) {
            if (seen.size < PROBE_LIMIT && seen.add(candidate.uri)) candidates.trySend(candidate)
        }
        return null
    }

    suspend fun probe() = withContext(Dispatchers.IO) {
        for (candidate in candidates) {
            val match = confirmSniffCandidate(candidate) { isActive && !result.isCompleted } ?: continue
            result.complete(PlaybackSniffResult.Confirmed(match.uri.toString(), match.format, match.headers))
            break
        }
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) result.complete(PlaybackSniffResult.Failure.PAGE_LOAD)
    }

    override fun onPageCommitVisible(view: WebView, url: String) { pageReady = true }

    override fun onPageFinished(view: WebView, url: String) { pageReady = true }

    fun timeoutResult(): PlaybackSniffResult.Failure =
        if (pageReady) PlaybackSniffResult.Failure.NO_MEDIA else PlaybackSniffResult.Failure.PAGE_LOAD

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame) result.complete(PlaybackSniffResult.Failure.PAGE_LOAD)
    }

    @RequiresApi(26)
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        destroyView()
        result.complete(PlaybackSniffResult.Failure.PAGE_LOAD)
        return true
    }

    fun close() {
        result.cancel()
        candidates.cancel()
        view?.stopLoading()
        destroyView()
    }

    private fun destroyView() {
        val web = view ?: return
        view = null
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
    }
}

@Composable
internal fun MobileWebViewSniffer(request: PlaybackSniffRequest, playback: PlaybackPresenter) {
    key(playback, request) {
        val session = remember { SniffSession(request) }
        val cancel = {
            session.close()
            playback.completeSniff(request, PlaybackSniffResult.Cancelled)
        }
        DisposableEffect(session) { onDispose(cancel) }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { cancel() }
        LaunchedEffect(session, playback) {
            playback.state.first { it.sniffRequest !== request }
            session.close()
        }
        LaunchedEffect(session) { session.probe() }
        LaunchedEffect(session) {
            val result = try {
                withTimeoutOrNull(12_000L) { session.result.await() } ?: session.timeoutResult()
            } finally {
                session.close()
            }
            playback.completeSniff(request, result)
        }
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).also { container ->
                    if (playback.state.value.sniffRequest === request) session.start(container)
                }
            },
            modifier = Modifier.size(1.dp).alpha(0f),
        )
        SniffNotice(cancel)
    }
}



@Composable
private fun SniffNotice(onCancel: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(24.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.background(colors.ctrlBg, RoundedCornerShape(20.dp)).padding(start = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("正在嗅探可播地址…", color = colors.fg)
            Text("取消", color = colors.accent, modifier = Modifier
                .tactilePress(scale = TactilePressScale.Pill, onClick = onCancel).padding(14.dp))
        }
    }
}
