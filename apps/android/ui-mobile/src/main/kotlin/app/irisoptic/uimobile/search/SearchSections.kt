package app.irisoptic.uimobile.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

@Composable
internal fun SearchIdleContent(
    listState: LazyListState,
    recentTerms: List<String>,
    onSelectTerm: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onOpenExplore: (String, String) -> Unit,
    artwork: List<String>,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val contentWidth = (metrics.viewportWidthDp - LocalSidebarContentInsetDp.current - metrics.pageMargin * 2)
        .coerceAtLeast(0.dp)
    val columns = when {
        contentWidth >= 820.dp -> 4
        contentWidth >= 530.dp -> 3
        else -> 2
    }
    val recent = recentTerms.isNotEmpty()
    val terms = if (recent) recentTerms else DefaultPopularSearchTerms
    val tiles = DefaultSearchCategoryShortcuts
    val open: (SearchCategoryShortcut) -> () -> Unit = { { onOpenExplore(it.kind, it.mode) } }
    LazyColumn(
        state = listState, modifier = modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = metrics.pageMargin, end = metrics.pageMargin,
            bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SearchSectionHeader(
                title = if (recent) "最近搜索" else "热门搜索",
                actionLabel = if (recent) "清空" else null, onAction = onClearRecents,
            )
        }
        item { TermList(terms, recent, onSelectTerm, onRemoveRecent) }
        item { SearchSectionHeader(title = "浏览分类", modifier = Modifier.padding(top = 12.dp)) }
        items((tiles.size + columns - 1) / columns) { row ->
            val first = row * columns
            FixedCellRow(tiles.subList(first, minOf(first + columns, tiles.size)), columns) { shortcut ->
                val index = DefaultSearchCategoryShortcuts.indexOf(shortcut)
                val image = artwork.getOrNull(index % artwork.size.coerceAtLeast(1))
                CategoryShortcutTile(shortcut, image, open(shortcut))
            }
        }
    }
}

@Composable
private fun TermList(terms: List<String>, recent: Boolean, select: (String) -> Unit, remove: (String) -> Unit) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape),
    ) {
        terms.forEachIndexed { i, term ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            TermRow(term, recent, select, remove)
        }
    }
}

@Composable
private fun TermRow(term: String, recent: Boolean, select: (String) -> Unit, remove: (String) -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(Modifier.fillMaxWidth().height(46.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (recent) LiquidIcons.History else LiquidIcons.Search, null, Modifier.size(17.dp), colors.muted)
        Text(term, modifier = Modifier.weight(1f).tactilePress(role = Role.Button, onClick = { select(term) })
            .padding(10.dp), color = colors.fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (recent) Icon(LiquidIcons.Close, "删除 $term", Modifier.size(44.dp)
            .tactilePress(role = Role.Button, onClick = { remove(term) }).padding(14.dp), colors.muted)
    }
}

@Composable
private fun CategoryShortcutTile(shortcut: SearchCategoryShortcut, url: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val width = IrisLiquidTheme.metrics.viewportWidthDp
    val inset = (width * .02f).coerceIn(10.dp, 20.dp)
    val tileShape = RoundedCornerShape(16.dp)
    val brush = Brush.linearGradient(listOf(Color(shortcut.fromColorHex), Color(shortcut.toColorHex)))
    val bottomScrim = Brush.verticalGradient(
        0.0f to Color.Transparent,
        0.42f to Color(0x28101015),
        1.0f to Color(0xAD101015),
    )
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(tileShape)
            .background(brush)
            .border(1.dp, Color(0x33FFFFFF), tileShape)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
    ) {
        if (url != null) {
            val request = remember(url, context) { buildIrisImageRequest(context, url, IrisImageUsage.LandscapeCard) }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.48f)
        }
        Box(Modifier.fillMaxSize().background(bottomScrim))
        Icon(
            categoryIconFor(shortcut.kind, shortcut.mode),
            null,
            Modifier.align(Alignment.TopStart).padding(inset).size(26.dp),
            Color.White.copy(alpha = 0.8f),
        )
        Text(shortcut.label, Modifier.align(Alignment.BottomStart).padding(inset),
            color = Color.White, fontSize = (width.value * .024f).coerceIn(15.2f, 21.6f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
internal fun SearchSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, color = colors.muted, fontSize = 12.5.sp)
            }
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Text(
                text = actionLabel,
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

private fun categoryIconFor(kind: String, mode: String): ImageVector = when {
    mode == "calendar" -> LiquidIcons.Calendar
    kind == "movie" -> LiquidIcons.Movie
    kind == "tv" -> LiquidIcons.Tv
    kind == "anime" -> LiquidIcons.Anime
    else -> LiquidIcons.Filter
}
