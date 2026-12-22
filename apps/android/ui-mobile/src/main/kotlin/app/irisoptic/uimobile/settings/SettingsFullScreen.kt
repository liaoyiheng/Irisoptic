package app.irisoptic.uimobile.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import app.irisoptic.designsystem.liquid.theme.LocalLiquidColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.EdgeSwipeBackContainer
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidBackdropSource
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidRenderTierOverride
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropState
import app.irisoptic.designsystem.liquid.optics.rememberLiquidBackdropState
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.featurestate.SourceSearchState
import app.irisoptic.player.engine.PlayerEngineKind

private data class SettingsScreenSnapshot(
    val settings: SettingsState,
    val sources: SourceSearchState,
    val playback: PlaybackState,
    val iptv: IptvState,
    val library: LibraryState,
)

@Composable
fun SettingsFullScreen(
    initialSection: String?,
    model: IrisAppViewModel,
    glassTransparency: Float,
    onGlassTransparencyChange: (Float) -> Unit,
    renderTierOverride: LiquidRenderTierOverride,
    onRenderTierOverrideChange: (LiquidRenderTierOverride) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by model.settings.state.collectAsStateWithLifecycle()
    val sources by model.sourceSearch.state.collectAsStateWithLifecycle()
    val playback by model.playback.state.collectAsStateWithLifecycle()
    val iptv by model.iptv.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val snapshot = SettingsScreenSnapshot(settings, sources, playback, iptv, library)

    val initialParsed = remember(initialSection) { SettingsSection.fromId(initialSection) }
    var activeSectionId by rememberSaveable(initialSection) { mutableStateOf(initialParsed?.id) }
    val activeSection = SettingsSection.fromId(activeSectionId)
    LaunchedEffect(model.settings) {
        model.settings.refreshTorrentCacheStatus()
        snapshotFlow { activeSectionId }.drop(1).collect { id ->
            if (id == SettingsSection.Data.id) model.settings.refreshTorrentCacheStatus()
        }
    }
    val summaries = rememberSectionSummaries(snapshot)

    val settingsBackdropState = rememberLiquidBackdropState()

    val base = IrisLiquidTheme.colors
    val palette = if (base.darkTheme) base else base.copy(
        bg = Color(SettingsLightBackground), grouped = Color(SettingsLightGroup), accent = Color(SettingsLightAccent),
    )
    val render: @Composable (SettingsSection) -> Unit = { section ->
        SettingsSectionContent(section, model, snapshot, glassTransparency, onGlassTransparencyChange,
            renderTierOverride, onRenderTierOverrideChange)
    }
    CompositionLocalProvider(LocalLiquidColors provides palette, LocalLiquidBackdropState provides settingsBackdropState) {
        BoxWithConstraints(modifier = modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
            val isWide = maxWidth >= 760.dp
            val showCompactDetail = !isWide && activeSection != null
            val navigation = rememberSettingsNavigation(isWide, activeSection)
            val backAction = resolveSettingsBackAction(
                isWide = isWide,
                initialSectionId = initialParsed?.id,
                activeSectionId = activeSection?.id,
            )
            val canReturnToSectionList = backAction == SettingsBackAction.ReturnToSectionList

            BackHandler(enabled = showCompactDetail && canReturnToSectionList) {
                activeSectionId = null
            }

            LiquidBackdropSource(state = settingsBackdropState, modifier = Modifier.fillMaxSize()) {
                SettingsBody(isWide, activeSection, navigation, summaries, canReturnToSectionList,
                    { activeSectionId = it?.id }, render)
            }

            SettingsTopBar(
                isWide = isWide,
                title = if (showCompactDetail) activeSection!!.title else "设置",
                onBack = {
                    if (canReturnToSectionList) activeSectionId = null else onBack()
                },
                scrolled = navigation.scrolled,
            )
        }
        SettingsPanDialog(model, settings)
    }
}

internal suspend fun clearAndCheckPan(model: IrisAppViewModel, id: String): Boolean {
    val job = model.settings.clearPan(id)
    job.join()
    val latest = model.settings.state.value
    return !job.isCancelled && !resolvePanAccountSummary(id, latest.panAccounts, latest.panCapabilities).bound
}

private data class SettingsNavigation(val list: LazyListState, val detail: LazyListState?, val scrolled: Boolean)

@Composable
private fun rememberSettingsNavigation(isWide: Boolean, activeSection: SettingsSection?): SettingsNavigation {
    val navListState = rememberLazyListState()
    val sectionListStates = SettingsSection.entries.associateWith { section ->
        key(section.id) { rememberLazyListState() }
    }
    val currentDetailSection = if (isWide) activeSection ?: SettingsSection.Appearance else activeSection
    val activeListState = currentDetailSection?.let { sectionListStates.getValue(it) } ?: navListState
    val scrolled by remember(activeListState) {
        derivedStateOf { activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 12 }
    }
    return SettingsNavigation(navListState, currentDetailSection?.let { sectionListStates.getValue(it) }, scrolled)
}

@Composable
private fun SettingsBody(
    wide: Boolean, section: SettingsSection?, nav: SettingsNavigation, summaries: Map<SettingsSection, String>,
    canReturn: Boolean, select: (SettingsSection?) -> Unit, render: @Composable (SettingsSection) -> Unit,
) {
    if (wide) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            WideSettingsLayout(section ?: SettingsSection.Appearance, summaries, nav.list,
                requireNotNull(nav.detail), select, render)
        }
    } else {
        CompactSettingsLayout(section, summaries, nav.list, nav.detail, canReturn, select, { select(null) }, render)
    }
}

@Composable
private fun WideSettingsLayout(
    selected: SettingsSection,
    summaries: Map<SettingsSection, String>,
    navListState: LazyListState,
    detailListState: LazyListState,
    onSelect: (SettingsSection) -> Unit,
    sectionContent: @Composable (SettingsSection) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    Row(
        modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize()
            .navigationBarsPadding()
            .padding(top = 88.dp, start = metrics.pageMargin, end = metrics.pageMargin, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy((metrics.viewportWidthDp * .04f).coerceIn(26.dp, 52.dp)),
    ) {
        WideSettingsNavSurface(modifier = Modifier.width(296.dp).fillMaxHeight()) {
            SettingsNavList(
                selected = selected,
                summaries = summaries,
                highlightSelected = true,
                onSelect = onSelect,
                listState = navListState,
                contentPadding = PaddingValues(14.dp),
            )
        }
        LazyColumn(
            state = detailListState,
            modifier = Modifier.weight(1f, fill = false)
                .widthIn(max = if (selected == SettingsSection.Pans) 760.dp else 680.dp).fillMaxWidth().fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "section-header-${selected.id}", contentType = "section-header") {
                Text(
                    text = selected.title,
                    color = colors.fg,
                    fontSize = (metrics.viewportWidthDp.value * 0.033f).coerceIn(26f, 35f).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            item(key = "section-body-${selected.id}", contentType = "section-body") {
                sectionContent(selected)
            }
        }
    }
}

@Composable
private fun CompactSettingsLayout(
    activeSection: SettingsSection?,
    summaries: Map<SettingsSection, String>,
    navListState: LazyListState,
    detailListState: LazyListState?,
    canSwipeBackToRoot: Boolean,
    onSelect: (SettingsSection) -> Unit,
    onBackToRoot: () -> Unit,
    sectionContent: @Composable (SettingsSection) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val contentPadding = PaddingValues(
        start = metrics.pageMargin,
        end = metrics.pageMargin,
        top = 92.dp,
        bottom = 36.dp,
    )
    if (activeSection != null && detailListState != null) {
        EdgeSwipeBackContainer(
            enabled = canSwipeBackToRoot,
            onBack = onBackToRoot,
            modifier = Modifier.fillMaxSize(),
            backgroundContent = if (canSwipeBackToRoot) {
                {
                    Box(modifier = Modifier.fillMaxSize().background(IrisLiquidTheme.colors.bg)) {
                        SettingsNavList(
                            selected = null,
                            summaries = summaries,
                            highlightSelected = false,
                            onSelect = {},
                            listState = navListState,
                            contentPadding = contentPadding,
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        )
                    }
                }
            } else {
                null
            },
        ) {
            LazyColumn(
                state = detailListState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(IrisLiquidTheme.colors.bg)
                    .navigationBarsPadding(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "compact-detail-${activeSection.id}", contentType = "compact-detail") {
                    sectionContent(activeSection)
                }
            }
        }
    } else {
        SettingsNavList(
            selected = null,
            summaries = summaries,
            highlightSelected = false,
            onSelect = onSelect,
            listState = navListState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        )
    }
}

@Composable
private fun SettingsNavList(
    selected: SettingsSection?,
    summaries: Map<SettingsSection, String>,
    highlightSelected: Boolean,
    onSelect: (SettingsSection) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val groups = remember { SettingsNavGroup.entries }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        groups.forEach { navGroup ->
            val items = SettingsSection.entries.filter { it.group == navGroup }
            item(key = "nav-group-${navGroup.name}", contentType = "nav-group") {
                SettingsNavGroupBlock(navGroup.title, highlightSelected) {
                    items.forEachIndexed { idx, section ->
                        if (!highlightSelected && idx > 0) SettingsDivider(startIndent = 50.dp)
                        SettingsNavItemRow(
                            section = section,
                            summary = summaries[section].orEmpty(),
                            active = highlightSelected && selected == section,
                            onClick = { onSelect(section) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavItemRow(
    section: SettingsSection,
    summary: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (active) colors.accentSoft else Color.Transparent, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(section.badgeColor)
                    .drawBehind {
                        drawRect(Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.32f), Color.Transparent),
                            start = Offset(size.width * 0.32f, 0f), end = Offset(size.width * 0.68f, size.height),
                        ))
                    },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = section.icon(),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = section.title,
            color = if (active) colors.accent else colors.fg,
            fontSize = 15.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                color = colors.muted,
                fontSize = 12.5.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        Icon(
            imageVector = LiquidIcons.ChevronRight,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun SettingsSectionContent(
    section: SettingsSection,
    model: IrisAppViewModel,
    snapshot: SettingsScreenSnapshot,
    glassTransparency: Float,
    onGlassTransparencyChange: (Float) -> Unit,
    renderTierOverride: LiquidRenderTierOverride,
    onRenderTierOverrideChange: (LiquidRenderTierOverride) -> Unit,
) {
    when (section) {
        SettingsSection.Appearance -> AppearanceSettingsSection(
            model = model,
            settings = snapshot.settings,
            glassTransparency = glassTransparency,
            onGlassTransparencyChange = onGlassTransparencyChange,
            renderTierOverride = renderTierOverride,
            onRenderTierOverrideChange = onRenderTierOverrideChange,
        )
        SettingsSection.Preferences -> PreferencesSettingsSection(model = model, settings = snapshot.settings)
        SettingsSection.Metadata -> MetadataSettingsSection(model = model, settings = snapshot.settings)
        SettingsSection.Pack -> PackSettingsSection(
            model = model,
            settings = snapshot.settings,
            sources = snapshot.sources,
        )
        SettingsSection.Pans -> PansSettingsSection(model = model, settings = snapshot.settings)
        SettingsSection.Playback -> PlaybackSettingsSection(model = model, settings = snapshot.settings, playback = snapshot.playback)
        SettingsSection.Live -> LiveSettingsSection(model = model, settings = snapshot.settings, playback = snapshot.playback)
        SettingsSection.Iptv -> IptvSettingsSection(model = model, iptv = snapshot.iptv)
        SettingsSection.Data -> DataAndAboutSection(model = model, settings = snapshot.settings, library = snapshot.library)
    }
}

@Composable
private fun rememberSectionSummaries(snapshot: SettingsScreenSnapshot): Map<SettingsSection, String> =
    remember(
        snapshot.settings.panAccounts, snapshot.settings.sourcePacks, snapshot.sources.pack,
        snapshot.settings.catalogPreferences.text("language"), snapshot.settings.darkTheme,
        snapshot.settings.defaultEngine, snapshot.settings.tmdb.bool("configured"), snapshot.playback.danmaku,
        snapshot.iptv.sources.size, snapshot.library.history.size,
    ) {
        val boundPans = countBoundPans(snapshot.settings.panAccounts)
        val activePack = snapshot.settings.sourcePacks.firstOrNull { it.bool("isActive") }
        val packSummary = when {
            activePack != null -> activePack.text("name", activePack.text("packId", "已启用"))
            snapshot.settings.sourcePacks.isNotEmpty() -> "${snapshot.settings.sourcePacks.size} 个源包"
            snapshot.sources.pack.bool("installed") -> snapshot.sources.pack.text("name", "已安装")
            else -> "未安装"
        }
        val prefLang = when (snapshot.settings.catalogPreferences.text("language", "zh-CN")) {
            "zh-TW" -> "繁體中文"
            "en-US" -> "English"
            "ja-JP" -> "日本語"
            else -> "简体中文"
        }
        mapOf(
            SettingsSection.Appearance to if (snapshot.settings.darkTheme) "深色" else "浅色",
            SettingsSection.Preferences to prefLang,
            SettingsSection.Playback to if (snapshot.settings.defaultEngine == PlayerEngineKind.EXO) "Media3" else "mpv",
            SettingsSection.Metadata to if (snapshot.settings.tmdb.bool("configured")) "已配置" else "未配置",
            SettingsSection.Pack to packSummary,
            SettingsSection.Pans to "$boundPans / ${PanProviders.size}",
            SettingsSection.Live to if (snapshot.playback.danmaku) "弹幕开启" else "弹幕关闭",
            SettingsSection.Iptv to "${snapshot.iptv.sources.size} 个订阅",
            SettingsSection.Data to "${snapshot.library.history.size} 条历史",
        )
    }

@Composable
private fun SettingsNavGroupBlock(title: String, wide: Boolean, content: @Composable () -> Unit) {
    if (wide) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = IrisLiquidTheme.colors.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
            content()
        }
    } else SettingsGroupCard(title) { content() }
}
