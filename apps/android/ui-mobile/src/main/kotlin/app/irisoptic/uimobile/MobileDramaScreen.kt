package app.irisoptic.uimobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisIcons
import app.irisoptic.designsystem.IrisSkeletonPosterRow
import app.irisoptic.designsystem.IrisSectionHeader
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.LiquidGlassButton
import app.irisoptic.designsystem.LiquidGlassButtonStyle
import app.irisoptic.featurestate.IrisAppViewModel
import kotlinx.serialization.json.JsonObject

@Composable
internal fun MobileDramaScreen(
    model: IrisAppViewModel,
    openDetail: (JsonObject) -> Unit,
    openSettings: () -> Unit,
    resume: (JsonObject) -> Unit,
    findSource: (String) -> Unit,
    openLibrary: () -> Unit,
    openDiscover: (String) -> Unit,
    openLocalFile: () -> Unit,
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val removal = LocalMobileHistoryRemoval.current
    val history by remember(library.dramaContinue, removal.pending) {
        derivedStateOf { library.dramaContinue.filterNot { it.mobileKey() in removal.pending } }
    }
    val drama = catalog.drama
    val movies = remember(drama) {
        drama.filter { it.child("key").text("kind") == "movie" || it.text("mediaType") == "movie" }
    }
    val sortedMovies = remember(movies) { movies.sortedByDescending { it.ratingDouble() } }
    val docsAndVariety = remember(drama) { drama.filter(::isDocOrVariety) }
    MobileList(
        refreshing = catalog.loadingDrama && catalog.drama.isNotEmpty(),
        onRefresh = {
            model.catalog.loadDrama()
            model.library.refreshHistory()
        },
    ) {
        if (catalog.tmdbKeyMissing) {
            item("tmdb-guide", "slab") {
                MobileSlab("配置 TMDB 资料源") {
                    Text(
                        "追剧首页需要你自备的 TMDB API Key（支持分别配置 API 与图片加速地址）。未配置时仍可切换至追番、直播、电视或全站片源搜索。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IrisTheme.tokens.textSecondary,
                    )
                    LiquidGlassButton("前往设置", openSettings, style = LiquidGlassButtonStyle.Primary)
                }
            }
        } else {
            if (drama.isNotEmpty()) item("hero", "hero") {
                MobileHero(
                    items = drama,
                    continueHistory = history,
                    open = openDetail,
                    resume = resume,
                    find = findSource,
                    openFilter = { openDiscover("") },
                )
            } else if (catalog.loadingDrama) item("skel-drama-hero", "skeleton") { MobileDramaHeroSkeleton() }
            item("quick-pills", "chips") { DramaQuickPills(openDiscover, openLocalFile) }
        }
        if (history.isNotEmpty()) {
            item("continue-title", "heading") {
                IrisSectionHeader("继续观看", actionLabel = "全部历史", onAction = openLibrary)
            }
            item("continue", "rail") { MobileContinueRail(history, resume, removal.remove) }
        }
        if (drama.isNotEmpty()) {
            dramaCatalogRails(drama, sortedMovies, docsAndVariety, openDetail, openDiscover)
        } else if (!catalog.tmdbKeyMissing && catalog.loadingDrama) {
            item("hot-title", "heading") { IrisSectionHeader("本周热播 TOP 榜") }
            item("skel-drama-hot", "skeleton") { IrisSkeletonPosterRow() }
        }
    }
}

@Composable
private fun DramaQuickPills(openDiscover: (String) -> Unit, openLocalFile: () -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item("q-tv") { LiquidGlassButton("剧集片库", { openDiscover("tv") }, compact = true) }
        item("q-movie") { LiquidGlassButton("电影片库", { openDiscover("movie") }, compact = true) }
        item("q-doc") { LiquidGlassButton("纪录片", { openDiscover("doc") }, compact = true) }
        item("q-variety") { LiquidGlassButton("综艺", { openDiscover("variety") }, compact = true) }
        item("q-local") {
            LiquidGlassButton(
                "本地视频",
                openLocalFile,
                leadingIcon = { Icon(IrisIcons.Folder, null, Modifier.size(13.dp)) },
                compact = true,
            )
        }
    }
}

private fun LazyListScope.dramaCatalogRails(
    drama: List<JsonObject>,
    sortedMovies: List<JsonObject>,
    docsAndVariety: List<JsonObject>,
    openDetail: (JsonObject) -> Unit,
    openDiscover: (String) -> Unit,
) {
    item("hot-title", "heading") {
        IrisSectionHeader("本周热播 TOP 榜", actionLabel = "全部筛选", onAction = { openDiscover("") })
    }
    item("hot", "rail") { MobileCatalogRail(drama.take(8), ranked = true, open = openDetail) }
    if (sortedMovies.isNotEmpty()) {
        item("movies-title", "heading") {
            IrisSectionHeader("院线高分电影榜", actionLabel = "筛选电影", onAction = { openDiscover("movie") })
        }
        item("movies", "rail") { MobileCatalogRail(items = sortedMovies, ranked = true, open = openDetail) }
    }
    if (docsAndVariety.isNotEmpty()) {
        item("docs-title", "heading") {
            IrisSectionHeader("口碑纪录片与综艺", actionLabel = "更多", onAction = { openDiscover("doc") })
        }
        item("docs", "rail") { MobileCatalogRail(docsAndVariety, ranked = false, open = openDetail) }
    }
}

private fun isDocOrVariety(item: JsonObject): Boolean {
    if (item.text("category") in setOf("纪录片", "综艺")) return true
    val labels = item.stringArray("genreLabels") + item.stringArray("genres") + item.stringArray("tags") + item.stringArray("genreIds")
    return labels.any { g ->
        g.contains("纪录") || g.contains("综艺") || g.contains("真人秀") ||
            g.equals("documentary", ignoreCase = true) ||
            g.equals("variety", ignoreCase = true) ||
            g == "99" || g == "10764" || g == "10767"
    }
}
