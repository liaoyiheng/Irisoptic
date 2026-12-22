package app.irisoptic.designsystem

import android.content.Context
import coil.Coil
import coil.ComponentRegistry
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.transition.CrossfadeTransition
import coil.transition.Transition
import coil.transition.TransitionTarget
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient

private const val DefaultImageUserAgent =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

internal const val DefaultImageAccept =
    "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

internal fun sortIpv4First(addresses: List<InetAddress>): List<InetAddress> =
    addresses.sortedBy { it !is Inet4Address }

internal fun resolveImageReferer(host: String): String? {
    val normalized = host.trim().lowercase(Locale.US)
    if (normalized.isEmpty()) return null
    return when {
        matchesDomain(normalized, "hdslb.com") ||
            matchesDomain(normalized, "bilibili.com") ||
            matchesDomain(normalized, "biliimg.com") ||
            normalized.contains("bilibili") -> "https://live.bilibili.com/"
        matchesDomain(normalized, "huya.com") ||
            matchesDomain(normalized, "msstatic.com") -> "https://www.huya.com/"
        matchesDomain(normalized, "douyu.com") ||
            matchesDomain(normalized, "douyucdn.cn") -> "https://www.douyu.com/"
        matchesDomain(normalized, "bgm.tv") ||
            matchesDomain(normalized, "chii.in") -> "https://bgm.tv/"
        else -> null
    }
}

private fun matchesDomain(host: String, domain: String): Boolean =
    host == domain || host.endsWith(".$domain")

internal fun imageHeaderInterceptor(): Interceptor = Interceptor { chain ->
    val original = chain.request()
    val builder = original.newBuilder()
    if (original.header("User-Agent").isNullOrBlank()) {
        builder.header("User-Agent", DefaultImageUserAgent)
    }
    if (original.header("Accept").isNullOrBlank()) {
        builder.header("Accept", DefaultImageAccept)
    }
    if (original.header("Referer").isNullOrBlank()) {
        resolveImageReferer(original.url.host)?.let { referer ->
            builder.header("Referer", referer)
        }
    }
    chain.proceed(builder.build())
}

internal fun buildIrisImageComponentRegistry(): ComponentRegistry =
    ComponentRegistry.Builder()
        .add(SvgDecoder.Factory())
        .build()

fun installIrisImageLoader(context: Context) {
    Coil.setImageLoader { buildIrisImageLoader(context.applicationContext) }
}

internal class ImageDns(
    private val resolver: Dns = Dns.SYSTEM,
    private val fallback: Dns = Dns.SYSTEM,
    private val nowMillis: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
) : Dns {
    private data class Entry(val addresses: List<InetAddress>, val expiresAt: Long)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val locks = Array(32) { Any() }

    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.lowercase(Locale.US)
        return synchronized(locks[host.hashCode() and locks.lastIndex]) {
            val cached = entries[host]
            if (cached != null && nowMillis() < cached.expiresAt) return cached.addresses
            entries.remove(host)
            resolve(host)
        }
    }

    private fun resolve(host: String): List<InetAddress> {
        val addresses = try {
            resolver.lookup(host)
        } catch (_: IOException) {
            return sortIpv4First(fallback.lookup(host))
        }
        if (addresses.isEmpty()) return sortIpv4First(fallback.lookup(host))
        val sorted = sortIpv4First(addresses)
        if (entries.size >= 256) entries.keys.firstOrNull()?.let { entries.remove(it) }
        entries[host] = Entry(sorted, nowMillis() + 120_000L)
        return sorted
    }
}

class NetworkOnlyCrossfadeTransitionFactory(val durationMillis: Int = 160) : Transition.Factory {
    private val fade = CrossfadeTransition.Factory(durationMillis)

    internal fun factoryFor(source: DataSource?): Transition.Factory =
        if (source == DataSource.NETWORK) fade else Transition.Factory.NONE

    override fun create(target: TransitionTarget, result: ImageResult): Transition =
        factoryFor((result as? SuccessResult)?.dataSource).create(target, result)
}

internal val imageTransition = NetworkOnlyCrossfadeTransitionFactory()

internal fun buildIrisImageClient(): OkHttpClient =
    OkHttpClient.Builder()
        .dns(ImageDns())
        .addInterceptor(imageHeaderInterceptor())
        .dispatcher(Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 16
        })
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

@OptIn(ExperimentalCoroutinesApi::class)
fun buildIrisImageLoader(context: Context): ImageLoader {
    val appContext = context.applicationContext ?: context
    return ImageLoader.Builder(appContext)
        .okHttpClient(buildIrisImageClient())
        .decoderDispatcher(Dispatchers.IO.limitedParallelism(3))
        .components(buildIrisImageComponentRegistry())
        .memoryCache { MemoryCache.Builder(appContext).maxSizePercent(0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(appContext.cacheDir.resolve("image_cache"))
                .maxSizeBytes(250L * 1024L * 1024L)
                .build()
        }
        .transitionFactory(imageTransition)
        .respectCacheHeaders(false)
        .build()
}
