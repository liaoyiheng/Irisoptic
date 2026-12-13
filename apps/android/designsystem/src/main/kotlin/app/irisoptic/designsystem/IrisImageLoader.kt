package app.irisoptic.designsystem

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient

internal fun sortIpv4First(addresses: List<InetAddress>): List<InetAddress> =
    addresses.sortedBy { it !is Inet4Address }

fun installIrisImageLoader(context: Context) {
    Coil.setImageLoader { createIrisImageLoader(context.applicationContext) }
}

private fun createIrisImageLoader(appContext: Context): ImageLoader {
    val client = OkHttpClient.Builder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = sortIpv4First(Dns.SYSTEM.lookup(hostname))
        })
        .dispatcher(Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        })
        .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    return ImageLoader.Builder(appContext)
        .okHttpClient(client)
        .memoryCache { MemoryCache.Builder(appContext).maxSizePercent(0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(appContext.cacheDir.resolve("image_cache"))
                .maxSizeBytes(150L * 1024L * 1024L)
                .build()
        }
        .respectCacheHeaders(false)
        .build()
}
