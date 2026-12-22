package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidBackdropSource
import app.irisoptic.designsystem.liquid.optics.LiquidRenderCapability
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropState
import app.irisoptic.designsystem.liquid.optics.LocalLiquidTransparencyRestricted
import app.irisoptic.designsystem.liquid.optics.rememberIsSystemTransparencyRestricted
import app.irisoptic.designsystem.liquid.optics.rememberLiquidRenderCapability
import app.irisoptic.designsystem.liquid.optics.rememberLiquidBackdropState
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass

/**
 * Horizontal content inset (`sidebarWidth + 12.dp` = `276.dp` when expanded floating sidebar is open,
 * `0.dp` otherwise) supplied to downstream Hero foregrounds, shelves, and page content while keeping
 * Hero art and top chrome full-bleed `0..100%`.
 */
val LocalSidebarContentInsetDp = compositionLocalOf { 0.dp }

internal fun resolveSidebarContentInsetDp(
    sizeClass: LiquidWindowSizeClass,
    sidebarOpen: Boolean,
    sidebarWidth: Dp = 264.dp,
): Dp = if (sizeClass == LiquidWindowSizeClass.Expanded && sidebarOpen) sidebarWidth + 12.dp else 0.dp

internal fun shouldShowWideTopNavChrome(
    sizeClass: LiquidWindowSizeClass,
    sidebarOpen: Boolean,
): Boolean = sizeClass != LiquidWindowSizeClass.Compact && !sidebarOpen

/**
 * Pure content-padding resolver keeping floating top and bottom chrome clearances consistent
 * across primary Hero pages and secondary root pages on all window size classes (`--top`: 64 / 76 / 52dp).
 */
internal fun resolveAdaptiveNavContentPadding(
    sizeClass: LiquidWindowSizeClass,
    showChrome: Boolean,
    showTopBar: Boolean,
    hasHeroHeader: Boolean,
    shortLandscape: Boolean = false,
): PaddingValues {
    if (!showChrome) return PaddingValues(0.dp)
    val top = if (!showTopBar || hasHeroHeader) {
        0.dp
    } else if (shortLandscape) {
        52.dp
    } else if (sizeClass != LiquidWindowSizeClass.Compact) {
        76.dp
    } else {
        64.dp
    }
    val bottom = if (sizeClass != LiquidWindowSizeClass.Compact) 0.dp else if (shortLandscape) 60.dp else 84.dp
    return PaddingValues(top = top, bottom = bottom)
}

/**
 * Three-tier responsive navigation shell (`Compact`, `Medium`, `Expanded`) aligned with `shell.mjs`.
 */
@Composable
fun AdaptiveNavShell(
    activeTab: LiquidRootTab,
    onSelectTab: (LiquidRootTab) -> Unit,
    onOpenSettings: () -> Unit,
    showChrome: Boolean = true,
    tabScrollState: LiquidTabBarScrollState = remember { LiquidTabBarScrollState() },
    heroTopBarScrolled: Boolean = false,
    topBarTitle: String? = null,
    sidebarShortcuts: List<SidebarLibraryShortcut> = emptyList(),
    onSelectSidebarShortcut: (String) -> Unit = {},
    onToggleDarkTheme: (() -> Unit)? = null,
    onToggleGlassMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
    hasHeroHeader: Boolean = false,
    activeSidebarShortcutId: String? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val sizeClass = IrisLiquidTheme.windowSizeClass
    val supportsSidebar = sizeClass != LiquidWindowSizeClass.Compact
    val isExpandedPush = sizeClass == LiquidWindowSizeClass.Expanded
    val short = IrisLiquidTheme.metrics.isCompactHeightLandscape
    var sidebarVisible by remember(sizeClass) { mutableStateOf(isExpandedPush) }
    val sidebarOpen = showChrome && sidebarVisible
    LaunchedEffect(showChrome, isExpandedPush) {
        if (!showChrome && !isExpandedPush) sidebarVisible = false
    }
    val contentPadding = remember(sizeClass, showChrome, showTopBar, hasHeroHeader, short) {
        resolveAdaptiveNavContentPadding(sizeClass, showChrome, showTopBar, hasHeroHeader, short)
    }
    val sidebarContentInset by animateDpAsState(
        targetValue = resolveSidebarContentInsetDp(sizeClass, sidebarOpen, IrisLiquidTheme.metrics.sidebarWidth),
        animationSpec = if (IrisLiquidTheme.config.reducedMotion) {
            snap()
        } else {
            tween(LiquidMotionTokens.PanelEnterMs, easing = LiquidMotionTokens.StandardEasing)
        },
        label = "sidebarContentInset",
    )

    NavBackdropLayout(
        modifier = modifier,
        activeTab = activeTab,
        showChrome = showChrome,
        sidebarContentInset = sidebarContentInset,
        page = { content(contentPadding) },
    ) {
        NavChromeBars(
            sizeClass, activeTab, showChrome, showTopBar, heroTopBarScrolled,
            hasHeroHeader, topBarTitle, sidebarOpen, tabScrollState, onSelectTab, onOpenSettings,
            onToggleSidebar = { sidebarVisible = !sidebarOpen },
        )
        if (supportsSidebar) {
            NavSidebar(
                sidebarOpen, activeTab, sidebarShortcuts, activeSidebarShortcutId, isExpandedPush,
                onSelectTab, onSelectSidebarShortcut, onOpenSettings, onToggleDarkTheme, onToggleGlassMode,
                onDismiss = { sidebarVisible = false },
            )
        }
    }
}

@Composable
private fun NavBackdropLayout(
    modifier: Modifier,
    activeTab: LiquidRootTab,
    showChrome: Boolean,
    sidebarContentInset: Dp,
    page: @Composable () -> Unit,
    chrome: @Composable BoxScope.() -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val backdropState = rememberLiquidBackdropState()
    val systemRestricted = rememberIsSystemTransparencyRestricted()
    CompositionLocalProvider(
        LocalLiquidTransparencyRestricted provides systemRestricted,
        LocalLiquidBackdropState provides backdropState,
        LocalSidebarContentInsetDp provides sidebarContentInset,
    ) {
        val capability = rememberLiquidRenderCapability()
        Box(modifier = modifier.fillMaxSize().background(colors.bg)) {
            LiquidBackdropSource(
                state = backdropState,
                enabled = showChrome && capability != LiquidRenderCapability.SolidFallback,
                contentKey = Triple(activeTab, showChrome, colors.darkTheme),
                modifier = Modifier.fillMaxSize().zIndex(0f),
            ) {
                Box(modifier = Modifier.fillMaxSize().background(colors.bg)) { page() }
            }
            chrome()
        }
    }
}

@Composable
private fun BoxScope.NavChromeBars(
    sizeClass: LiquidWindowSizeClass,
    activeTab: LiquidRootTab,
    showChrome: Boolean,
    showTopBar: Boolean,
    heroTopBarScrolled: Boolean,
    hasHeroHeader: Boolean,
    topBarTitle: String?,
    sidebarOpen: Boolean,
    tabScrollState: LiquidTabBarScrollState,
    onSelectTab: (LiquidRootTab) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleSidebar: () -> Unit,
) {
    AnimatedVisibility(
        visible = showChrome && showTopBar,
        enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { -it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 },
        modifier = Modifier
            .align(Alignment.TopCenter)
            .zIndex(10f),
    ) {
        AdaptiveTopChrome(
            sizeClass = sizeClass,
            activeTab = activeTab,
            scrolled = heroTopBarScrolled,
            hasHeroHeader = hasHeroHeader,
            title = topBarTitle,
            sidebarOpen = sidebarOpen,
            onSelectTab = onSelectTab,
            onOpenSettings = onOpenSettings,
            onToggleSidebar = onToggleSidebar,
        )
    }

    AnimatedVisibility(
        visible = showChrome && sizeClass == LiquidWindowSizeClass.Compact,
        enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .zIndex(10f),
    ) {
        FloatingLiquidTabBar(
            activeTab = activeTab,
            onSelectTab = onSelectTab,
            scrollState = tabScrollState,
        )
    }
}

@Composable
private fun NavSidebar(
    sidebarOpen: Boolean,
    activeTab: LiquidRootTab,
    sidebarShortcuts: List<SidebarLibraryShortcut>,
    activeSidebarShortcutId: String?,
    isExpandedPush: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    onSelectSidebarShortcut: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDarkTheme: (() -> Unit)?,
    onToggleGlassMode: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f),
    ) {
        ExpandedSidebarOverlay(
            open = sidebarOpen,
            activeTab = activeTab,
            shortcuts = sidebarShortcuts,
            activeSidebarShortcutId = activeSidebarShortcutId,
            showScrim = !isExpandedPush,
            onDismiss = onDismiss,
            onSelectTab = { tab ->
                if (!isExpandedPush) onDismiss()
                onSelectTab(tab)
            },
            onSelectShortcut = { id ->
                if (!isExpandedPush) onDismiss()
                onSelectSidebarShortcut(id)
            },
            onOpenSettings = {
                if (!isExpandedPush) onDismiss()
                onOpenSettings()
            },
            onToggleDarkTheme = onToggleDarkTheme,
            onToggleGlassMode = onToggleGlassMode,
        )
    }
}

@Composable
private fun AdaptiveTopChrome(
    sizeClass: LiquidWindowSizeClass,
    activeTab: LiquidRootTab,
    scrolled: Boolean,
    hasHeroHeader: Boolean,
    title: String?,
    sidebarOpen: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleSidebar: () -> Unit,
) {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val isWide = sizeClass != LiquidWindowSizeClass.Compact
    val showTopNavChrome = shouldShowWideTopNavChrome(sizeClass, sidebarOpen)

    AppTopBar(
        title = if (isWide) null else title,
        scrolled = scrolled,
        overHero = hasHeroHeader,
        onOpenSettings = onOpenSettings,
        leadingActions = if (isWide) {
            {
                WideTopNavSlot(visible = showTopNavChrome, reducedMotion = reducedMotion) {
                    TopChromeCircleButton(
                        icon = LiquidIcons.Sidebar,
                        contentDesc = "展开侧边栏",
                        adaptiveDarkOnLight = LocalTopBarAppearance.current.adaptiveDark,
                        overHero = LocalTopBarAppearance.current.overHero,
                        selected = false,
                        enabled = showTopNavChrome,
                        onClick = onToggleSidebar,
                    )
                }
            }
        } else {
            null
        },
        centerContent = if (isWide) {
            {
                WideTopNavSlot(visible = showTopNavChrome, reducedMotion = reducedMotion) {
                    TabletFloatingTopPill(
                        activeTab = activeTab,
                        adaptiveDarkOnLight = LocalTopBarAppearance.current.adaptiveDark,
                        compactMode = sizeClass == LiquidWindowSizeClass.Medium,
                        interactive = showTopNavChrome,
                        onSelectTab = onSelectTab,
                        modifier = Modifier.focusProperties { canFocus = showTopNavChrome },
                    )
                }
            }
        } else {
            null
        },
        trailingActions = if (isWide) {
            {
                TopChromeCircleButton(
                    icon = LiquidRootTab.Search.icon(activeTab == LiquidRootTab.Search),
                    contentDesc = LiquidRootTab.Search.label,
                    adaptiveDarkOnLight = LocalTopBarAppearance.current.adaptiveDark,
                    overHero = LocalTopBarAppearance.current.overHero,
                    selected = activeTab == LiquidRootTab.Search,
                    onClick = { onSelectTab(LiquidRootTab.Search) },
                )
            }
        } else {
            null
        },
    )
}

@Composable
private fun WideTopNavSlot(
    visible: Boolean,
    reducedMotion: Boolean,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (reducedMotion) 0 else 180)) +
            scaleIn(tween(if (reducedMotion) 0 else 260), initialScale = 0.94f),
        exit = fadeOut(tween(if (reducedMotion) 0 else 160)) +
            scaleOut(tween(if (reducedMotion) 0 else 220), targetScale = 0.94f),
    ) {
        content()
    }
}

@Composable
private fun TopChromeCircleButton(
    icon: ImageVector,
    contentDesc: String,
    adaptiveDarkOnLight: Boolean,
    overHero: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = IrisLiquidTheme.colors
    TopBarCircle(
        overHero = overHero,
        adaptiveDarkOnLight = adaptiveDarkOnLight,
        modifier = Modifier
            .size(40.dp)
            .focusProperties { canFocus = enabled }
            .tactilePress(
                scale = TactilePressScale.Icon,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = contentDesc
                this.selected = selected
            },
    ) {
        val fg = LocalContentColor.current
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.accent else fg,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
