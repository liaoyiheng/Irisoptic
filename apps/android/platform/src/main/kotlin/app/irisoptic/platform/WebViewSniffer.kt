package app.irisoptic.platform

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

data class SniffedMedia(
    val url: String,
    val headers: Map<String, String>,
)

private val MEDIA_EXTENSIONS = setOf(
    "m3u8",
    "mp4",
    "flv",
    "mpd",
    "mkv",
)

private val BLOCKED_STATIC_EXTENSIONS = setOf(
    "png",
    "jpg",
    "jpeg",
    "gif",
    "webp",
    "svg",
    "ico",
    "bmp",
    "avif",
    "css",
    "woff",
    "woff2",
    "ttf",
    "otf",
    "eot",
)

private val IGNORED_STATIC_EXTENSIONS = BLOCKED_STATIC_EXTENSIONS + setOf(
    "js",
    "mjs",
    "map",
    "html",
    "htm",
)

private val BLOCKED_TRACKER_DOMAINS = setOf(
    "google-analytics.com",
    "googletagmanager.com",
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "adservice.google.com",
    "ads.google.com",
    "cnzz.com",
    "hm.baidu.com",
    "pos.baidu.com",
    "cpro.baidu.com",
    "tongji.baidu.com",
    "umeng.com",
    "51.la",
)

private val MEDIA_CONTENT_TYPES = listOf(
    "application/vnd.apple.mpegurl",
    "application/x-mpegurl",
    "audio/mpegurl",
    "audio/x-mpegurl",
    "application/dash+xml",
    "video/mp4",
    "video/x-flv",
    "video/x-matroska",
    "video/webm",
    "video/mp2t",
)

/**
 * Pure URL + header matcher for media stream sniffing, separated for fast JVM unit testing.
 *
 * Matches `.m3u8`, `.mp4`, `.flv`, `.mpd`, `.mkv` URLs or media `Content-Type` clues while
 * filtering out static image/JS/CSS/font resources. Preserves `User-Agent`, `Referer`, and `Cookie`.
 */
fun extractSniffCandidate(
    url: String,
    requestHeaders: Map<String, String> = emptyMap(),
    responseContentType: String? = null,
): SniffedMedia? {
    val trimmedUrl = url.trim()
    if (trimmedUrl.isEmpty()) return null

    val lowerUrl = trimmedUrl.lowercase()
    if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
        return null
    }

    val contentTypeHint = (responseContentType ?: findHeaderIgnoreCase(requestHeaders, "Content-Type"))
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase()
        .orEmpty()

    val pathExtension = extractPathExtension(trimmedUrl)
    val matchedByContentType = contentTypeHint.isNotEmpty() && (
        contentTypeHint.startsWith("video/") ||
            MEDIA_CONTENT_TYPES.any { contentTypeHint == it }
        )

    if (!matchedByContentType && pathExtension in IGNORED_STATIC_EXTENSIONS) {
        return null
    }

    val matchedByUrl = pathExtension in MEDIA_EXTENSIONS || hasMediaQueryToken(lowerUrl)
    if (!matchedByUrl && !matchedByContentType) {
        return null
    }

    val capturedHeaders = LinkedHashMap<String, String>()
    findHeaderIgnoreCase(requestHeaders, "User-Agent")?.let { capturedHeaders["User-Agent"] = it }
    findHeaderIgnoreCase(requestHeaders, "Referer")?.let { capturedHeaders["Referer"] = it }
    findHeaderIgnoreCase(requestHeaders, "Cookie")?.let { capturedHeaders["Cookie"] = it }

    return SniffedMedia(
        url = trimmedUrl,
        headers = capturedHeaders,
    )
}

private fun extractPathExtension(rawUrl: String): String {
    val path = runCatching { URI(rawUrl).path }.getOrNull()
        ?: rawUrl.substringBefore('?').substringBefore('#')
    val lastSegment = path.substringAfterLast('/', "")
    if (!lastSegment.contains('.')) return ""
    return lastSegment.substringAfterLast('.').lowercase()
}

private fun extractHostLower(rawUrl: String): String {
    val parsedHost = runCatching { URI(rawUrl).host }.getOrNull()
    if (!parsedHost.isNullOrBlank()) {
        return parsedHost.lowercase()
    }
    val afterScheme = rawUrl.substringAfter("://", "")
    if (afterScheme.isEmpty()) return ""
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    return authority.substringAfterLast('@').substringBefore(':').lowercase()
}

private fun hostMatchesDomain(host: String, domain: String): Boolean {
    return host == domain || host.endsWith(".$domain")
}

private fun hasMediaQueryToken(lowerUrl: String): Boolean {
    val query = lowerUrl.substringAfter('?', "")
    if (query.isEmpty()) return false
    return MEDIA_EXTENSIONS.any { ext ->
        query.contains(".$ext") || query.contains("format=$ext") || query.contains("type=$ext")
    }
}

private fun findHeaderIgnoreCase(headers: Map<String, String>, targetName: String): String? {
    for ((key, value) in headers) {
        if (key.equals(targetName, ignoreCase = true) && value.isNotBlank()) {
            return value
        }
    }
    return null
}

private fun emptyBlockedResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

/**
 * Headless Android [WebView] sniffer that reuses a single lazily initialized resident [WebView],
 * blocks image/font/CSS/ad-tracker requests in [WebViewClient.shouldInterceptRequest], captures
 * the first playable media stream with headers, and resets the [WebView] to `about:blank` on
 * hit, timeout, or cancellation. Call [release] when the owner is destroyed.
 */
class WebViewSniffer(
    context: Context,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    private val appContext = context.applicationContext
    private val stateLock = Any()

    private var reusableWebView: WebView? = null
    private var baseUserAgent: String? = null
    private var activeSession: SniffSession? = null
    private var released: Boolean = false

    private class SniffSession(
        val onResult: (Result<SniffedMedia>) -> Unit,
    ) {
        val finished = AtomicBoolean(false)
        @Volatile
        var timeoutRunnable: Runnable? = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun sniff(
        pageUrl: String,
        requestHeaders: Map<String, String> = emptyMap(),
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onResult: (Result<SniffedMedia>) -> Unit,
    ): () -> Unit {
        val session = SniffSession(onResult)
        var superseded: SniffSession? = null

        synchronized(stateLock) {
            if (released) {
                mainHandler.post {
                    onResult(Result.failure(IllegalStateException("WebViewSniffer has been released")))
                }
                return {}
            }
            superseded = activeSession
            activeSession = session
        }

        superseded?.let { previous ->
            if (previous.finished.compareAndSet(false, true)) {
                mainHandler.post {
                    previous.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    previous.timeoutRunnable = null
                    previous.onResult(
                        Result.failure(IllegalStateException("WebView sniff superseded by a new request")),
                    )
                }
            }
        }

        mainHandler.post {
            if (session.finished.get() || !isCurrentSession(session)) return@post
            try {
                val webView = obtainReusableWebViewOnMain()
                webView.stopLoading()

                val customUa = findHeaderIgnoreCase(requestHeaders, "User-Agent")
                webView.settings.userAgentString = customUa ?: baseUserAgent
                val effectiveUa = webView.settings.userAgentString.orEmpty()

                webView.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        if (session.finished.get() || !isCurrentSession(session)) {
                            return null
                        }
                        val targetUrl = request?.url?.toString() ?: return null
                        val mergedHeaders = LinkedHashMap<String, String>()
                        request.requestHeaders?.let { mergedHeaders.putAll(it) }
                        if (findHeaderIgnoreCase(mergedHeaders, "User-Agent") == null && effectiveUa.isNotBlank()) {
                            mergedHeaders["User-Agent"] = effectiveUa
                        }
                        if (findHeaderIgnoreCase(mergedHeaders, "Referer") == null) {
                            mergedHeaders["Referer"] = pageUrl
                        }
                        if (findHeaderIgnoreCase(mergedHeaders, "Cookie") == null) {
                            val cookie = runCatching {
                                CookieManager.getInstance().getCookie(targetUrl)
                            }.getOrNull()
                            if (!cookie.isNullOrBlank()) {
                                mergedHeaders["Cookie"] = cookie
                            }
                        }

                        val candidate = extractSniffCandidate(targetUrl, mergedHeaders)
                        if (candidate != null) {
                            completeSession(session, Result.success(candidate))
                            return emptyBlockedResponse()
                        }
                        if (shouldBlockAssetUrl(targetUrl)) {
                            return emptyBlockedResponse()
                        }
                        return super.shouldInterceptRequest(view, request)
                    }
                }

                val timeout = Runnable {
                    completeSession(
                        session,
                        Result.failure(IllegalStateException("WebView sniff timed out after ${timeoutMs}ms")),
                    )
                }
                session.timeoutRunnable = timeout
                mainHandler.postDelayed(timeout, timeoutMs.coerceAtLeast(1L))

                if (requestHeaders.isEmpty()) {
                    webView.loadUrl(pageUrl)
                } else {
                    webView.loadUrl(pageUrl, requestHeaders)
                }
            } catch (t: Throwable) {
                completeSession(session, Result.failure(t))
            }
        }

        return {
            if (session.finished.compareAndSet(false, true)) {
                val clearedCurrent = clearIfCurrentSession(session)
                mainHandler.post {
                    session.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    session.timeoutRunnable = null
                    if (clearedCurrent && hasNoActiveSession()) {
                        resetWebViewOnMain()
                    }
                }
            }
        }
    }

    /**
     * Releases the resident reusable [WebView] and cancels any in-flight sniff request.
     */
    fun release() {
        val pending: SniffSession?
        synchronized(stateLock) {
            released = true
            pending = activeSession
            activeSession = null
        }
        pending?.finished?.set(true)

        val destroyTask = Runnable {
            pending?.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            pending?.timeoutRunnable = null
            val view = reusableWebView
            reusableWebView = null
            baseUserAgent = null
            if (view != null) {
                runCatching {
                    view.stopLoading()
                    view.webViewClient = WebViewClient()
                    view.loadUrl("about:blank")
                    view.clearHistory()
                    view.removeAllViews()
                    view.destroy()
                }
            }
        }

        if (Looper.myLooper() == mainHandler.looper) {
            destroyTask.run()
        } else {
            mainHandler.post(destroyTask)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtainReusableWebViewOnMain(): WebView {
        reusableWebView?.let { return it }
        val webView = WebView(appContext)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        baseUserAgent = webView.settings.userAgentString
        reusableWebView = webView
        return webView
    }

    private fun resetWebViewOnMain() {
        val view = reusableWebView ?: return
        runCatching {
            view.stopLoading()
            view.webViewClient = WebViewClient()
            view.loadUrl("about:blank")
        }
    }

    private fun isCurrentSession(session: SniffSession): Boolean =
        synchronized(stateLock) { !released && activeSession === session }

    private fun clearIfCurrentSession(session: SniffSession): Boolean =
        synchronized(stateLock) {
            if (activeSession === session) {
                activeSession = null
                true
            } else {
                false
            }
        }

    private fun hasNoActiveSession(): Boolean =
        synchronized(stateLock) { activeSession == null }

    private fun completeSession(session: SniffSession, result: Result<SniffedMedia>) {
        if (!session.finished.compareAndSet(false, true)) return
        val clearedCurrent = clearIfCurrentSession(session)
        mainHandler.post {
            session.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            session.timeoutRunnable = null
            if (clearedCurrent && hasNoActiveSession()) {
                resetWebViewOnMain()
            }
            session.onResult(result)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 15_000L

        fun isMediaUrl(url: String): Boolean {
            val trimmedUrl = url.trim()
            if (trimmedUrl.isEmpty()) return false
            val lowerUrl = trimmedUrl.lowercase()
            if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
                return false
            }
            val pathExtension = extractPathExtension(trimmedUrl)
            if (pathExtension in IGNORED_STATIC_EXTENSIONS) {
                return false
            }
            return pathExtension in MEDIA_EXTENSIONS || hasMediaQueryToken(lowerUrl)
        }

        fun shouldBlockAssetUrl(url: String): Boolean {
            val trimmedUrl = url.trim()
            if (trimmedUrl.isEmpty()) return false
            val lowerUrl = trimmedUrl.lowercase()
            if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
                return false
            }
            if (isMediaUrl(trimmedUrl)) {
                return false
            }
            val pathExtension = extractPathExtension(trimmedUrl)
            if (pathExtension in BLOCKED_STATIC_EXTENSIONS) {
                return true
            }
            val host = extractHostLower(trimmedUrl)
            if (host.isNotEmpty() && BLOCKED_TRACKER_DOMAINS.any { hostMatchesDomain(host, it) }) {
                return true
            }
            return lowerUrl.contains("google-analytics") || lowerUrl.contains("doubleclick")
        }
    }
}
