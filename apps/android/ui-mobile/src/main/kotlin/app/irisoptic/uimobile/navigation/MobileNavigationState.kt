package app.irisoptic.uimobile.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.irisoptic.designsystem.liquid.components.nav.LiquidRootTab

/**
 * Unique stack frame wrapping a [MobileRoute] with a monotonically generated [id]
 * used as the key for `SaveableStateHolder` state and scroll preservation.
 */
@Immutable
data class BackStackEntry(
    val id: String,
    val route: MobileRoute,
)

/**
 * Direction of the most recent active-stack transition, used to drive accurate
 * push, pop, replace, and tab-switch transitions in the root shell.
 */
enum class NavigationDirection {
    TabSwitch,
    Push,
    Pop,
    Replace,
}

/**
 * Per-tab single linear navigation state managing 7 independent root tab back stacks
 * plus a single non-destructive [settingsOverlay] that never tears down underlying routes.
 */
@Stable
class MobileNavigationState(
    initialTab: LiquidRootTab = LiquidRootTab.Movie,
) {
    private var nextEntryNumber: Long = 0L

    var activeTab: LiquidRootTab by mutableStateOf(initialTab)
        private set

    var stacks: Map<LiquidRootTab, List<BackStackEntry>> by mutableStateOf(initialStacks())
        private set

    var settingsOverlay: MobileRoute.Settings? by mutableStateOf(null)
        private set

    var pendingRemovedEntries: List<BackStackEntry> by mutableStateOf(emptyList())
        private set

    var lastDirection: NavigationDirection by mutableStateOf(NavigationDirection.TabSwitch)
        private set

    val pendingRemovedEntryIds: List<String>
        get() = pendingRemovedEntries.map { it.id }

    val activeStack: List<BackStackEntry>
        get() = stacks[activeTab].orEmpty().ifEmpty {
            listOf(BackStackEntry(id = "fallback-${activeTab.name}", route = MobileRoute.defaultRootFor(activeTab)))
        }

    val currentEntry: BackStackEntry
        get() = activeStack.last()

    val previousEntry: BackStackEntry?
        get() = if (activeStack.size > 1) activeStack[activeStack.lastIndex - 1] else null

    val currentRoute: MobileRoute
        get() = currentEntry.route

    val previousRoute: MobileRoute?
        get() = previousEntry?.route

    val canPopActiveStack: Boolean
        get() = activeStack.size > 1

    val canPop: Boolean
        get() = settingsOverlay != null || activeStack.size > 1

    val showsRootChrome: Boolean
        get() = activeStack.size == 1 && currentRoute.showsRootChrome

    /**
     * Switches to [tab] while preserving each tab's independent back stack.
     * Closes [settingsOverlay] if open. Re-selecting the active tab pops it to root when deep.
     */
    fun selectTab(tab: LiquidRootTab) {
        if (settingsOverlay != null) {
            settingsOverlay = null
        }
        if (tab == activeTab) {
            popToRoot(tab)
            return
        }
        lastDirection = NavigationDirection.TabSwitch
        activeTab = tab
    }

    /**
     * Pushes [route] onto the active tab's single linear stack.
     * - [MobileRoute.Settings]: opens the non-destructive [settingsOverlay].
     * - [RoutePresentation.RootTab]: switches to that root tab and updates its root entry.
     * - All other routes (`Push`, `Version`, `Local`, `Player`): linearly pushed on top of [activeStack].
     */
    fun push(route: MobileRoute) {
        if (route is MobileRoute.Settings) {
            openSettings(route.section)
            return
        }
        if (route.presentation == RoutePresentation.RootTab) {
            val targetTab = route.rootTab ?: return
            settingsOverlay = null
            lastDirection = if (targetTab == activeTab) NavigationDirection.Pop else NavigationDirection.TabSwitch
            activeTab = targetTab
            val current = stacks[targetTab].orEmpty()
            val currentRoot = current.firstOrNull()
            if (current.size == 1 && currentRoot?.route == route) return
            if (current.size > 1) {
                recordRemoved(current.drop(1))
            }
            val nextRoot = currentRoot?.copy(route = route) ?: newEntry(route)
            updateTabStack(targetTab, listOf(nextRoot))
            return
        }
        val current = activeStack
        if (current.lastOrNull()?.route == route) return
        lastDirection = NavigationDirection.Push
        updateTabStack(activeTab, current + newEntry(route))
    }

    /**
     * Replaces the top-most route in place without growing the back stack.
     * Used for sibling switches such as live room switching and IPTV channel zapping.
     */
    fun replaceTop(route: MobileRoute) {
        if (route is MobileRoute.Settings) {
            openSettings(route.section)
            return
        }
        if (route.presentation == RoutePresentation.RootTab) {
            push(route)
            return
        }
        val current = activeStack
        if (current.lastOrNull()?.route == route) return
        val nextEntry = newEntry(route)
        val next = if (current.size > 1) {
            recordRemoved(listOf(current.last()))
            current.dropLast(1) + nextEntry
        } else {
            current + nextEntry
        }
        lastDirection = NavigationDirection.Replace
        updateTabStack(activeTab, next)
    }

    /**
     * Closes [settingsOverlay] first if open; otherwise pops the top frame of [activeStack].
     * Returns true if a layer or route was dismissed, false if already at the root of the active tab.
     */
    fun pop(): Boolean {
        if (settingsOverlay != null) {
            settingsOverlay = null
            return true
        }
        val current = activeStack
        if (current.size <= 1) return false
        lastDirection = NavigationDirection.Pop
        recordRemoved(listOf(current.last()))
        updateTabStack(activeTab, current.dropLast(1))
        return true
    }

    /**
     * Resets [tab]'s stack back to its single root entry, recording popped frames for cleanup.
     */
    fun popToRoot(tab: LiquidRootTab = activeTab) {
        val current = stacks[tab].orEmpty()
        if (current.size <= 1) return
        lastDirection = NavigationDirection.Pop
        recordRemoved(current.drop(1))
        updateTabStack(tab, listOf(current.first()))
    }

    /**
     * Switches to [LiquidRootTab.Library], updates its root route to the requested [section],
     * and pops any deeper Library frames without touching other tabs.
     */
    fun openLibraryShortcut(section: String) {
        settingsOverlay = null
        lastDirection = if (activeTab == LiquidRootTab.Library) {
            NavigationDirection.Replace
        } else {
            NavigationDirection.TabSwitch
        }
        activeTab = LiquidRootTab.Library
        val current = stacks[LiquidRootTab.Library].orEmpty()
        if (current.size > 1) {
            recordRemoved(current.drop(1))
        }
        val targetRoute = MobileRoute.Library(section = section)
        val updatedRoot = current.firstOrNull()?.copy(route = targetRoute) ?: newEntry(targetRoute)
        updateTabStack(LiquidRootTab.Library, listOf(updatedRoot))
    }

    /**
     * Switches directly to the Search tab with optional pre-filled [query] and source focus.
     */
    fun openSearch(query: String = "", focusSources: Boolean = false) {
        settingsOverlay = null
        lastDirection = NavigationDirection.TabSwitch
        activeTab = LiquidRootTab.Search
        val current = stacks[LiquidRootTab.Search].orEmpty()
        if (current.size > 1) {
            recordRemoved(current.drop(1))
        }
        val targetRoute = MobileRoute.Search(query = query, focusSources = focusSources)
        val updatedRoot = current.firstOrNull()?.copy(route = targetRoute) ?: newEntry(targetRoute)
        updateTabStack(LiquidRootTab.Search, listOf(updatedRoot))
    }

    /**
     * Opens the non-destructive Settings overlay over the current tab without altering [stacks].
     */
    fun openSettings(section: String? = null) {
        settingsOverlay = MobileRoute.Settings(section = section)
    }

    /**
     * Closes the non-destructive Settings overlay if open.
     */
    fun closeSettings(): Boolean {
        if (settingsOverlay == null) return false
        settingsOverlay = null
        return true
    }

    /**
     * Drains and returns all [BackStackEntry] items removed since the last consumption.
     */
    fun consumeRemovedEntries(): List<BackStackEntry> {
        val removed = pendingRemovedEntries
        if (removed.isNotEmpty()) {
            pendingRemovedEntries = emptyList()
        }
        return removed
    }

    private fun newEntry(route: MobileRoute): BackStackEntry =
        BackStackEntry(id = "entry-${++nextEntryNumber}", route = route)

    private fun recordRemoved(entries: List<BackStackEntry>) {
        if (entries.isEmpty()) return
        pendingRemovedEntries = pendingRemovedEntries + entries
    }

    private fun updateTabStack(tab: LiquidRootTab, nextStack: List<BackStackEntry>) {
        val updated = stacks.toMutableMap()
        updated[tab] = nextStack
        stacks = updated
    }

    private fun initialStacks(): Map<LiquidRootTab, List<BackStackEntry>> =
        LiquidRootTab.entries.associateWith { tab -> listOf(newEntry(MobileRoute.defaultRootFor(tab))) }
}

@Composable
fun rememberMobileNavigationState(
    initialTab: LiquidRootTab = LiquidRootTab.Movie,
): MobileNavigationState = remember(initialTab) {
    MobileNavigationState(initialTab = initialTab)
}
