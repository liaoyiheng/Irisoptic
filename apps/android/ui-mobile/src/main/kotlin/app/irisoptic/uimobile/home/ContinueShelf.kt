package app.irisoptic.uimobile.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.uimobile.library.LibraryHistoryCard
import app.irisoptic.uimobile.library.LibraryHistoryItem
import app.irisoptic.uimobile.library.LibraryMapper
import app.irisoptic.uimobile.library.LibrarySectionHeader

internal fun continueItems(kind: String, state: LibraryState, sites: Map<String, String>): List<LibraryHistoryItem> {
    val records = if (kind == "anime") state.animeContinue else state.dramaContinue
    return records.map { LibraryMapper.toHistoryItem(it, sites) }.distinctBy { it.mediaKey }
}

@Composable
internal fun ContinueShelf(items: List<LibraryHistoryItem>, resume: (LibraryHistoryItem) -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    val width = if (metrics.isWideLayout) 240 else 184
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LibrarySectionHeader(LiquidIcons.History, "继续观看", items.size)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
            contentPadding = PaddingValues(horizontal = metrics.pageMargin),
        ) {
            items(items, key = { it.id }) { item ->
                LibraryHistoryCard(item, { resume(item) }, onRemove = null,
                    modifier = Modifier.width(width.dp), imageWidthDp = width)
            }
        }
    }
}
