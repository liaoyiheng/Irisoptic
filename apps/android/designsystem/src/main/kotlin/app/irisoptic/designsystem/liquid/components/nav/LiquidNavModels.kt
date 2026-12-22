package app.irisoptic.designsystem.liquid.components.nav

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons

/**
 * 7 root navigation tabs aligned 1:1 with `public/mobile/shell.mjs`.
 */
enum class LiquidRootTab(
    val key: String,
    val label: String,
) {
    Movie("movie", "电影"),
    Tv("tv", "剧集"),
    Anime("anime", "动画"),
    Live("live", "直播"),
    Iptv("iptv", "电视"),
    Library("library", "资料库"),
    Search("search", "搜索");

    fun icon(selected: Boolean): ImageVector = when (this) {
        Movie -> if (selected) LiquidIcons.MovieFilled else LiquidIcons.Movie
        Tv -> if (selected) LiquidIcons.TvFilled else LiquidIcons.Tv
        Anime -> if (selected) LiquidIcons.AnimeFilled else LiquidIcons.Anime
        Live -> if (selected) LiquidIcons.LiveFilled else LiquidIcons.Live
        Iptv -> if (selected) LiquidIcons.IptvFilled else LiquidIcons.Iptv
        Library -> if (selected) LiquidIcons.LibraryFilled else LiquidIcons.Library
        Search -> if (selected) LiquidIcons.SearchFilled else LiquidIcons.Search
    }

    companion object {
        val PrimaryTabs: List<LiquidRootTab> = listOf(Movie, Tv, Anime, Live, Iptv, Library)
    }
}

/**
 * Compact bottom bar slot: either a single root tab or a merged group slot
 * (`Channel` = Live + IPTV, `Film` = Movie + TV on ultra-narrow screens).
 */
@Immutable
sealed interface CompactTabSlot {
    val id: String
    val label: String

    fun contains(tab: LiquidRootTab): Boolean

    fun icon(activeTab: LiquidRootTab): ImageVector

    @Immutable
    data class Single(val tab: LiquidRootTab) : CompactTabSlot {
        override val id: String get() = tab.key
        override val label: String get() = tab.label

        override fun contains(tab: LiquidRootTab): Boolean = this.tab == tab

        override fun icon(activeTab: LiquidRootTab): ImageVector =
            tab.icon(selected = activeTab == tab)
    }

    @Immutable
    data class Group(
        override val id: String,
        override val label: String,
        val tabs: List<LiquidRootTab>,
    ) : CompactTabSlot {
        override fun contains(tab: LiquidRootTab): Boolean = tab in tabs

        override fun icon(activeTab: LiquidRootTab): ImageVector = when {
            activeTab in tabs -> activeTab.icon(selected = true)
            id == "film" -> LiquidIcons.Film
            else -> LiquidIcons.Channel
        }
    }
}

private const val NarrowPhoneWidthDp: Float = 360f

/**
 * Resolves compact bottom bar main pill slots (excluding the separate right-side Search orb):
 * - `widthDp >= 360.dp`: 5 slots `[Movie, Tv, Anime, Channel(Live/Iptv), Library]`
 * - `widthDp < 360.dp`: 4 slots `[Film(Movie/Tv), Anime, Channel(Live/Iptv), Library]`
 */
fun resolveCompactTabSlots(
    widthDp: Dp,
    activeTab: LiquidRootTab,
): List<CompactTabSlot> {
    val channelGroup = CompactTabSlot.Group(
        id = "channel",
        label = "频道",
        tabs = listOf(LiquidRootTab.Live, LiquidRootTab.Iptv),
    )
    if (widthDp.value < NarrowPhoneWidthDp) {
        val filmGroup = CompactTabSlot.Group(
            id = "film",
            label = "影视",
            tabs = listOf(LiquidRootTab.Movie, LiquidRootTab.Tv),
        )
        return listOf(
            filmGroup,
            CompactTabSlot.Single(LiquidRootTab.Anime),
            channelGroup,
            CompactTabSlot.Single(LiquidRootTab.Library),
        )
    }
    return listOf(
        CompactTabSlot.Single(LiquidRootTab.Movie),
        CompactTabSlot.Single(LiquidRootTab.Tv),
        CompactTabSlot.Single(LiquidRootTab.Anime),
        channelGroup,
        CompactTabSlot.Single(LiquidRootTab.Library),
    )
}

/**
 * Scroll-driven auto-minimize state machine for [FloatingLiquidTabBar]:
 * - Minimizes when `scrollOffsetDp > 64f` and cumulative downward scroll exceeds `24f`.
 * - Restores when `scrollOffsetDp <= 16f` or cumulative upward scroll exceeds `20f`.
 */
@Stable
class LiquidTabBarScrollState(initialMinimized: Boolean = false) {
    var isMinimized: Boolean by mutableStateOf(initialMinimized)
        private set

    private var downAccumDp: Float = 0f
    private var upAccumDp: Float = 0f

    fun onScroll(scrollOffsetDp: Float, deltaYDp: Float) {
        if (scrollOffsetDp <= RestoreTopThresholdDp) {
            expand()
            return
        }
        if (deltaYDp > 0f) {
            upAccumDp = 0f
            if (scrollOffsetDp <= MinimizeOffsetThresholdDp) {
                downAccumDp = 0f
                return
            }
            downAccumDp += deltaYDp
            if (downAccumDp > MinimizeDeltaThresholdDp) {
                isMinimized = true
                downAccumDp = 0f
            }
            return
        }
        if (deltaYDp < 0f) {
            downAccumDp = 0f
            upAccumDp += -deltaYDp
            if (upAccumDp > RestoreDeltaThresholdDp) {
                isMinimized = false
                upAccumDp = 0f
            }
        }
    }

    fun expand() {
        isMinimized = false
        downAccumDp = 0f
        upAccumDp = 0f
    }

    companion object {
        const val MinimizeOffsetThresholdDp: Float = 64f
        const val MinimizeDeltaThresholdDp: Float = 24f
        const val RestoreTopThresholdDp: Float = 16f
        const val RestoreDeltaThresholdDp: Float = 20f
    }
}

@Composable
fun rememberLiquidTabBarScrollState(initialMinimized: Boolean = false): LiquidTabBarScrollState =
    remember(initialMinimized) { LiquidTabBarScrollState(initialMinimized) }

/**
 * Tablet sidebar shortcut entry for library sub-sections with live item counts.
 */
@Immutable
data class SidebarLibraryShortcut(
    val id: String,
    val label: String,
    val count: Int,
    val icon: ImageVector,
)

internal fun performSegmentTickHaptic(view: View) {
    val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.SEGMENT_TICK
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    view.performHapticFeedback(constant)
}

internal fun performConfirmHaptic(view: View) {
    val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.VIRTUAL_KEY
    }
    view.performHapticFeedback(constant)
}
