package app.irisoptic.uimobile.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

internal fun initialExploreFilter(mode: String): ExploreFilterState = when (mode) {
    "top" -> ExploreFilterState(sort = "score")
    "sci-fi" -> ExploreFilterState(genre = "878")
    "crime" -> ExploreFilterState(genre = "80")
    "action" -> ExploreFilterState(genre = "28")
    "comedy" -> ExploreFilterState(animeTag = "搞笑")
    "documentary" -> ExploreFilterState(genre = "99")
    else -> ExploreFilterState()
}

@Composable
internal fun ExploreQuickFilterBar(
    kind: String,
    filter: ExploreFilterState,
    onFilterChange: (ExploreFilterState) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val selected = if (kind == "anime") filter.animeForm else filter.genre
    val items = remember(kind, selected) {
        val options = if (kind == "anime") {
            ExploreCatalogOptions.AnimeForms
        } else {
            ExploreCatalogOptions.genresFor(kind).take(10)
        }
        buildList {
            add(FilterChipItem(id = "", label = "全部", selected = selected.isBlank()))
            options.forEach { opt ->
                add(FilterChipItem(id = opt.value, label = opt.label, selected = selected == opt.value))
            }
        }
    }
    FilterChipBar(
        items = items,
        onSelect = { chip ->
            val next = if (kind == "anime") filter.copy(animeForm = chip.id) else filter.copy(genre = chip.id)
            onFilterChange(next)
        },
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = metrics.pageMargin, vertical = 2.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExploreFacets(
    kind: String,
    filter: ExploreFilterState,
    reset: () -> Unit,
    change: (ExploreFilterState) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val colors = IrisLiquidTheme.colors
    val activeCount = filter.activeCount(kind)
    val hasChanges = filter.hasChanges(kind)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ExploreQuickFilterBar(kind = kind, filter = filter, onFilterChange = change)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (kind == "anime") AnimeFacets(filter, change) else TmdbFacets(kind, filter, change)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (kind == "anime") {
                    Facet("排序", filter.animeSort, ExploreCatalogOptions.AnimeSorts, alwaysPrefixTitle = true) {
                        change(filter.copy(animeSort = it))
                    }
                } else {
                    Facet("排序", filter.sort, ExploreCatalogOptions.TmdbSorts, default = "votes", alwaysPrefixTitle = true) {
                        change(filter.copy(sort = it))
                    }
                }
                if (hasChanges) {
                    val resetLabel = if (activeCount > 0) "重置 · $activeCount" else "重置"
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .tactilePress(role = Role.Button, onClick = reset)
                            .padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(resetLabel, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeFacets(f: ExploreFilterState, set: (ExploreFilterState) -> Unit) {
    val options = ExploreCatalogOptions
    Facet("题材", f.animeTag, options.AnimeTags) { set(f.copy(animeTag = it)) }
    val years = remember { options.animeYears().map { ExploreOption(it.toString(), "$it 年") } }
    Facet("年份", f.animeYear?.toString().orEmpty(), years) { set(f.copy(animeYear = it.toIntOrNull())) }
    Facet("季度", f.animeSeason, options.AnimeSeasons) { set(f.copy(animeSeason = it)) }
    Facet("评分", f.animeMinScore, options.AnimeScores) { set(f.copy(animeMinScore = it)) }
}

@Composable
private fun TmdbFacets(kind: String, f: ExploreFilterState, set: (ExploreFilterState) -> Unit) {
    val options = ExploreCatalogOptions
    Facet("年代", f.decade, options.Decades) { set(f.copy(decade = it)) }
    Facet("语言", f.language, options.Languages) { set(f.copy(language = it)) }
    Facet("地区", f.region, options.Regions) { set(f.copy(region = it)) }
    Facet("评分", f.minScore, options.Scores) { set(f.copy(minScore = it)) }
    Facet("人数", f.minVotes, options.Votes) { set(f.copy(minVotes = it)) }
    if (kind == "tv") {
        Facet("状态", f.tvStatus, options.TvStatuses) { set(f.copy(tvStatus = it)) }
        Facet("形式", f.tvType, options.TvTypes) { set(f.copy(tvType = it)) }
    }
}

@Composable
internal fun Facet(
    title: String,
    value: String,
    options: List<ExploreOption>,
    default: String = "",
    alwaysPrefixTitle: Boolean = false,
    select: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val colors = IrisLiquidTheme.colors
    val selectedOption = options.firstOrNull { it.value == value }
    val active = value != default && selectedOption != null
    val bg = if (active) colors.accentSoft else colors.ctrlBg
    val borderColor = if (active) colors.accent.copy(alpha = 0.42f) else colors.ctrlBorder
    val tint = if (active) colors.accent else colors.fg
    val labelText = when {
        selectedOption != null && (active || alwaysPrefixTitle) -> "$title · ${selectedOption.label}"
        else -> title
    }
    val items = remember(title, options, default) {
        val all = if (default.isBlank()) listOf(ExploreOption("", "全部$title")) else emptyList()
        (all + options).distinctBy { it.value }.map { LiquidDropdownItem(it.value, it.label) }
    }
    Box {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(bg, RoundedCornerShape(17.dp))
                .border(1.dp, borderColor, RoundedCornerShape(17.dp))
                .tactilePress(role = Role.Button, onClick = { open = true })
                .padding(start = 12.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = labelText,
                color = tint,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(LiquidIcons.ChevronDown, null, Modifier.size(13.dp), tint)
        }
        LiquidDropdownMenu(
            open, { open = false }, items, { open = false; select(it.id) }, selectedId = value,
            offset = IntOffset(0, with(LocalDensity.current) { 38.dp.roundToPx() }),
        )
    }
}
