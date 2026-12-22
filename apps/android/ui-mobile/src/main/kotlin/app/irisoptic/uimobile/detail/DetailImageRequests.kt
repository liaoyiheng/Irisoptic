package app.irisoptic.uimobile.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import app.irisoptic.designsystem.IrisImagePrefetcher
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.irisImageMemoryCacheKey
import app.irisoptic.designsystem.sizeTmdbUrl
import coil.memory.MemoryCache
import coil.request.ImageRequest
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation

internal fun detailHeroTargetWidth(containerWidthPx: Int, screenWidthDp: Int, density: Float): Int =
    containerWidthPx.takeIf { it > 0 } ?: (screenWidthDp * density).roundToInt().coerceAtLeast(1)

internal fun detailPlaceholderKey(
    url: String?,
    usage: IrisImageUsage,
    width: Int,
    height: Int = 0,
): String? = sizeTmdbUrl(url, usage, width)?.let { resolved ->
    irisImageMemoryCacheKey(resolved, usage, width, height)
}

internal data class DetailPrefetchPlan(val avatars: List<String>, val stills: List<String>)

internal fun detailPrefetchPlan(
    people: List<DetailPersonItem>,
    gallery: List<DetailStillItem>,
    episodes: List<DetailEpisodeItem>,
): DetailPrefetchPlan {
    val avatars = people.asSequence().take(8)
        .mapNotNull { sizeTmdbUrl(it.avatarUrl, IrisImageUsage.Avatar) }
        .distinct().toList()
    val stills = gallery.asSequence().take(6).map { it.imageUrl } +
        episodes.asSequence().take(6).map { it.stillUrl }
    return DetailPrefetchPlan(
        avatars,
        stills.mapNotNull { sizeTmdbUrl(it, IrisImageUsage.StillCard) }.distinct().toList(),
    )
}

@Composable
internal fun DetailPrefetchEffect(ui: DetailUiModel, groupIndex: Int) {
    val episodes = ui.episodeGroups.getOrNull(groupIndex)?.entries.orEmpty()
    val plan = remember(ui.people, ui.stills, episodes) {
        detailPrefetchPlan(ui.people, ui.stills, episodes)
    }
    if (ui.errorMessage != null || ui.loadingCore) return
    PrefetchAfterFrame(plan.avatars, IrisImageUsage.Avatar, 185)
    PrefetchAfterFrame(plan.stills, IrisImageUsage.StillCard, 780)
}

@Composable
private fun PrefetchAfterFrame(urls: List<String>, usage: IrisImageUsage, width: Int) {
    if (urls.isEmpty()) return
    val context = LocalContext.current
    LaunchedEffect(context, urls, usage, width) {
        withFrameNanos { }
        val requests = IrisImagePrefetcher.prefetchImages(context, urls, usage, width)
        try {
            awaitCancellation()
        } finally {
            requests.forEach { it.dispose() }
        }
    }
}

private const val LightboxWidthPx = 2048

@Composable
internal fun LightboxPrefetchEffect(urls: List<String>, page: Int, radius: Int) {
    val context = LocalContext.current
    val neighbors = remember(urls, page, radius) {
        val current = sizeTmdbUrl(urls.getOrNull(page), IrisImageUsage.Lightbox)
        (-radius..radius).mapNotNull { offset ->
            sizeTmdbUrl(urls.getOrNull(page + offset), IrisImageUsage.Lightbox)
        }.distinct().filterNot { it == current }
    }
    // Preserve overlapping leases as the pager moves by one page.
    for (url in neighbors) key(url) {
        DisposableEffect(context, url) {
            val requests = IrisImagePrefetcher.prefetchImages(
                context, listOf(url), IrisImageUsage.Lightbox, LightboxWidthPx,
            )
            onDispose { requests.forEach { it.dispose() } }
        }
    }
}

@Composable
internal fun rememberLightboxRequest(url: String, thumbnailUsage: IrisImageUsage, thumbnailWidth: Int): ImageRequest {
    val context = LocalContext.current
    return remember(context, url, thumbnailUsage, thumbnailWidth) {
        val thumbnail = detailPlaceholderKey(url, thumbnailUsage, thumbnailWidth)?.let { MemoryCache.Key(it) }
        buildIrisImageRequest(
            context, url, IrisImageUsage.Lightbox, LightboxWidthPx,
            placeholderMemoryCacheKey = thumbnail,
            crossfade = thumbnail == null,
        )
    }
}
