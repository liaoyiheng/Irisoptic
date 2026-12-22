package app.irisoptic.designsystem

import android.content.Context
import android.graphics.drawable.ColorDrawable
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.Disposable
import coil.request.ImageRequest
import coil.request.ImageResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class HeroSlidePrefetchSpec(
    val primaryUrl: String?,
    val fallbackUrl: String? = null,
    val logoUrl: String? = null,
)

internal data class PrefetchImage(
    val url: String,
    val usage: IrisImageUsage,
    val width: Int,
    val height: Int,
    val policy: CachePolicy,
) {
    val key = irisImageMemoryCacheKey(url, usage, width, height)
}

internal fun planHeroSlidePrefetch(
    slides: List<HeroSlidePrefetchSpec>,
    activeIndex: Int,
    heroUsage: IrisImageUsage,
    targetWidthPx: Int,
    targetHeightPx: Int = 0,
    logoWidthPx: Int = 640,
): List<PrefetchImage> {
    if (slides.isEmpty()) return emptyList()
    val active = activeIndex.mod(slides.size)
    val near = setOf(active, (active - 1).mod(slides.size), (active + 1) % slides.size)
    val plan = linkedMapOf<String, PrefetchImage>()
    for (index in near + slides.indices) {
        val policy = if (index in near) CachePolicy.ENABLED else CachePolicy.DISABLED
        val slide = slides[index]
        fun add(url: String?, usage: IrisImageUsage, width: Int, height: Int) {
            // Live covers deliberately have no disk cache.
            if (usage == IrisImageUsage.LiveCover && policy == CachePolicy.DISABLED) return
            val resolved = sizeTmdbUrl(url, usage, width) ?: return
            val image = PrefetchImage(resolved, usage, width, height, policy)
            plan.getOrPut(image.key) { image }
        }
        add(slide.primaryUrl, heroUsage, targetWidthPx, targetHeightPx)
        add(slide.fallbackUrl, heroUsage, targetWidthPx, targetHeightPx)
        add(slide.logoUrl, IrisImageUsage.Logo, logoWidthPx, 0)
    }
    return plan.values.toList()
}

internal fun planImages(
    urls: List<String>,
    usage: IrisImageUsage,
    width: Int,
    height: Int,
    policy: CachePolicy,
    maxCount: Int,
): List<PrefetchImage> = urls.asSequence()
    .mapNotNull { sizeTmdbUrl(it, usage, width) }
    .distinct()
    .take(maxCount.coerceAtLeast(0))
    .map { PrefetchImage(it, usage, width, height, policy) }
    .toList()

object IrisImagePrefetcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(4)
    private val pending = mutableMapOf<String, Flight>()

    // Coil's HTTP fetcher finishes the disk write before decoding. Avoid allocating
    // a full bitmap for slides that only need the encoded response.
    private val diskOnly = Decoder.Factory { _, _, _ ->
        Decoder { DecodeResult(ColorDrawable(), isSampled = false) }
    }

    fun prefetchHeroSlides(
        context: Context,
        slides: List<HeroSlidePrefetchSpec>,
        activeIndex: Int,
        heroUsage: IrisImageUsage,
        targetWidthPx: Int,
        targetHeightPx: Int = 0,
        logoWidthPx: Int = 640,
    ): List<Disposable> = planHeroSlidePrefetch(
        slides, activeIndex, heroUsage, targetWidthPx, targetHeightPx, logoWidthPx,
    ).map { submit(context, it) }

    fun prefetchImages(
        context: Context,
        urls: List<String>,
        usage: IrisImageUsage,
        targetWidthPx: Int,
        targetHeightPx: Int = 0,
        memoryCachePolicy: CachePolicy = CachePolicy.ENABLED,
        maxCount: Int = 12,
    ): List<Disposable> = planImages(
        urls, usage, targetWidthPx, targetHeightPx, memoryCachePolicy, maxCount,
    ).map { submit(context, it) }

    private fun submit(context: Context, image: PrefetchImage): Disposable {
        val app = context.applicationContext ?: context
        val request = buildIrisImageRequest(
            app, image.url, image.usage, image.width, targetHeightPx = image.height,
        ).newBuilder().memoryCachePolicy(image.policy).apply {
            if (image.policy == CachePolicy.DISABLED) decoderFactory(diskOnly)
        }.build()
        val key = checkNotNull(request.memoryCacheKey).key
        val flight = synchronized(pending) {
            val current = pending[key]
            val selected = when {
                current == null -> start(key, request, null)
                current.policy == image.policy || image.policy == CachePolicy.DISABLED -> current
                else -> start(key, request, current.job)
            }
            selected.users++
            selected
        }
        // Each owner gets an independently cancellable handle to the shared work.
        val lease = scope.async { flight.job.await() }
        lease.invokeOnCompletion { release(key, flight) }
        return Handle(lease)
    }

    private fun start(key: String, request: ImageRequest, previous: Deferred<ImageResult>?): Flight {
        val work = scope.async(start = CoroutineStart.LAZY) {
            // A disk-only slide can become a neighbour while its download is in progress.
            previous?.join()
            permits.withPermit { request.context.imageLoader.execute(request) }
        }
        val flight = Flight(request.memoryCachePolicy, work)
        pending[key] = flight
        work.invokeOnCompletion {
            synchronized(pending) { if (pending[key] === flight) pending.remove(key) }
        }
        work.start()
        return flight
    }

    private fun release(key: String, flight: Flight) {
        synchronized(pending) {
            if (--flight.users != 0) return
            if (pending[key] === flight) pending.remove(key)
            flight.job.cancel()
        }
    }

    private class Flight(val policy: CachePolicy, val job: Deferred<ImageResult>, var users: Int = 0)

    private class Handle(override val job: Deferred<ImageResult>) : Disposable {
        override val isDisposed: Boolean get() = job.isCompleted
        override fun dispose() = job.cancel()
    }
}
