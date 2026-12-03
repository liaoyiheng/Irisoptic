package app.irisoptic.designsystem

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.size.Precision
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

private const val CHROME_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
private const val ACCEPT_HEADER =
    "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
private const val DISK_CACHE_DIR = "iris_poster_cache"
private const val DISK_CACHE_MAX_BYTES = 300L * 1024L * 1024L
private const val DISK_CACHE_MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L

private val HEADER_MARKERS = listOf(
    "@referer=",
    "@user-agent=",
    "@cookie=",
    "@origin=",
)

private data class ParsedPosterUrl(
    val cleanUrl: String,
    val isLocalFile: Boolean = false,
    val explicitReferer: String? = null,
    val explicitUserAgent: String? = null,
    val explicitCookie: String? = null,
    val explicitOrigin: String? = null,
)

private fun parsePosterUrl(rawUrl: String?): ParsedPosterUrl? {
    var normalized = rawUrl?.trim().orEmpty()
    if (normalized.isEmpty()) return null

    if (normalized.startsWith("//")) {
        normalized = "https:$normalized"
    }

    val lower = normalized.lowercase(Locale.ROOT)
    var firstMarker = -1
    for (marker in HEADER_MARKERS) {
        val idx = lower.indexOf(marker)
        if (idx >= 0 && (firstMarker < 0 || idx < firstMarker)) {
            firstMarker = idx
        }
    }

    val cleanUrl: String
    var explicitReferer: String? = null
    var explicitUserAgent: String? = null
    var explicitCookie: String? = null
    var explicitOrigin: String? = null

    if (firstMarker < 0) {
        cleanUrl = normalized
    } else {
        cleanUrl = normalized.substring(0, firstMarker).trim()
        val suffix = normalized.substring(firstMarker + 1)
        for (segment in suffix.split('@')) {
            if (segment.isBlank()) continue
            val eqPos = segment.indexOf('=')
            if (eqPos <= 0) continue
            val key = segment.substring(0, eqPos).trim().lowercase(Locale.ROOT)
            val value = segment.substring(eqPos + 1).trim()
            if (value.isEmpty()) continue
            when (key) {
                "referer" -> explicitReferer = value
                "user-agent" -> explicitUserAgent = value
                "cookie" -> explicitCookie = value
                "origin" -> explicitOrigin = value
            }
        }
    }

    val lowerClean = cleanUrl.lowercase(Locale.ROOT)
    if (lowerClean.startsWith("file://")) {
        return ParsedPosterUrl(
            cleanUrl = cleanUrl,
            isLocalFile = true,
        )
    }
    if (!lowerClean.startsWith("http://") && !lowerClean.startsWith("https://")) {
        return null
    }

    return ParsedPosterUrl(
        cleanUrl = cleanUrl,
        isLocalFile = false,
        explicitReferer = explicitReferer,
        explicitUserAgent = explicitUserAgent,
        explicitCookie = explicitCookie,
        explicitOrigin = explicitOrigin,
    )
}

private object IrisPosterAntiHotlinkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val explicitReferer = original.header("Referer")?.trim()?.takeIf { it.isNotEmpty() }
        val explicitUserAgent = original.header("User-Agent")?.trim()?.takeIf { it.isNotEmpty() }
        val scheme = original.url.scheme
        val host = original.url.host
        val imageOriginReferer = if (scheme.isNotBlank() && host.isNotBlank()) {
            "$scheme://$host/"
        } else {
            null
        }
        val initialReferer = explicitReferer ?: imageOriginReferer

        val firstRequestBuilder = original.newBuilder()
            .header("User-Agent", explicitUserAgent ?: CHROME_USER_AGENT)
        if (original.header("Accept").isNullOrBlank()) {
            firstRequestBuilder.header("Accept", ACCEPT_HEADER)
        }
        if (initialReferer != null) {
            firstRequestBuilder.header("Referer", initialReferer)
        }

        val firstRequest = firstRequestBuilder.build()
        val canSwitchToImageOrigin = explicitReferer != null &&
            imageOriginReferer != null &&
            !explicitReferer.equals(imageOriginReferer, ignoreCase = true)

        var firstIoError: IOException? = null
        val firstResponse = try {
            chain.proceed(firstRequest)
        } catch (err: IOException) {
            firstIoError = err
            null
        }

        if (firstResponse != null && firstResponse.isSuccessful) {
            return firstResponse
        }

        if (!canSwitchToImageOrigin) {
            if (firstResponse != null) return firstResponse
            throw firstIoError ?: IOException("Poster request failed")
        }

        firstResponse?.close()
        val retryRequest = firstRequest.newBuilder()
            .header("Referer", imageOriginReferer!!)
            .build()
        return chain.proceed(retryRequest)
    }
}

private fun pruneExpiredPosterDiskCacheAsync(cacheDir: File) {
    val thread = Thread(
        {
            val cutoffMs = System.currentTimeMillis() - DISK_CACHE_MAX_AGE_MS
            val files = cacheDir.listFiles() ?: return@Thread
            for (file in files) {
                if (!file.isFile || file.name == "journal") continue
                if (file.lastModified() in 1L until cutoffMs) {
                    file.delete()
                }
            }
        },
        "iris-poster-cache-prune",
    )
    thread.isDaemon = true
    thread.start()
}

private object IrisPosterImageLoader {
    @Volatile
    private var cached: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: build(context.applicationContext).also { cached = it }
        }
    }

    private fun build(appContext: Context): ImageLoader {
        val cacheDir = File(appContext.cacheDir, DISK_CACHE_DIR)
        pruneExpiredPosterDiskCacheAsync(cacheDir)

        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(IrisPosterAntiHotlinkInterceptor)
            .build()

        return ImageLoader.Builder(appContext)
            .okHttpClient(okHttpClient)
            .allowRgb565(true)
            .bitmapFactoryMaxParallelism(4)
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir)
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(true)
            .build()
    }
}

@Composable
fun IrisPosterImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackTone: Color = IrisTheme.palette.bgElev2,
    fallbackTitle: String = "",
    contentScale: ContentScale = ContentScale.Crop,
    onImageReady: (() -> Unit)? = null,
) {
    val parsed = remember(url) { parsePosterUrl(url) }
    var imageLoaded by remember(parsed) { mutableStateOf(false) }

    Box(
        modifier = modifier.background(fallbackTone),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded) {
            PosterFallbackSurface(
                fallbackTone = fallbackTone,
                fallbackTitle = fallbackTitle,
            )
        }

        if (parsed != null) {
            val context = LocalContext.current
            val imageLoader = remember(context) { IrisPosterImageLoader.get(context) }
            val crossfade = onImageReady == null
            val request = remember(context, parsed, crossfade) {
                val requestData: Any = if (parsed.isLocalFile) {
                    Uri.parse(parsed.cleanUrl).path?.let(::File) ?: parsed.cleanUrl
                } else {
                    parsed.cleanUrl
                }
                ImageRequest.Builder(context)
                    .data(requestData)
                    .precision(Precision.INEXACT)
                    .crossfade(crossfade)
                    .apply {
                        if (!parsed.isLocalFile) {
                            parsed.explicitReferer?.let { setHeader("Referer", it) }
                            parsed.explicitUserAgent?.let { setHeader("User-Agent", it) }
                            parsed.explicitCookie?.let { setHeader("Cookie", it) }
                            parsed.explicitOrigin?.let { setHeader("Origin", it) }
                        }
                    }
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                imageLoader = imageLoader,
                contentScale = contentScale,
                filterQuality = FilterQuality.Medium,
                onState = { state ->
                    val success = state is AsyncImagePainter.State.Success
                    if (success && !imageLoaded) {
                        imageLoaded = true
                        onImageReady?.invoke()
                    } else if (!success && imageLoaded) {
                        imageLoaded = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PosterFallbackSurface(
    fallbackTone: Color,
    fallbackTitle: String,
) {
    val isLightTone = fallbackTone.luminance() > 0.5f
    val scrimBottom = if (isLightTone) Color(0x14000000) else Color(0x66000000)
    val titleColor = if (isLightTone) {
        Color(0xFF0B0B0E).copy(alpha = 0.34f)
    } else {
        Color(0xFFF5F5F7).copy(alpha = 0.28f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, scrimBottom),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (fallbackTitle.isNotBlank()) {
            Text(
                text = fallbackTitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
