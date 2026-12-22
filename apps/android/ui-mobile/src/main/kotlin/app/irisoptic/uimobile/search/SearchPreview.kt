package app.irisoptic.uimobile.search

import app.irisoptic.uimobile.home.CatalogImages
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.items
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.CatalogState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SearchMode
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

@Composable
internal fun PreviewRequests(model: IrisAppViewModel, input: String, enabled: Boolean) {
    LaunchedEffect(input, enabled) {
        val query = input.trim()
        if (!enabled || query.isBlank()) return@LaunchedEffect
        delay(180)
        model.catalog.suggestTitles(SearchMode.SOURCES, query)
        if (query.length >= 2 && !model.catalog.state.value.tmdbKeyMissing) {
            model.catalog.search(SearchMode.TMDB, query)
        }
    }
}

@Composable
internal fun rememberLocalCatalog(catalog: CatalogState): List<JsonObject> =
    remember(catalog.movieShelves, catalog.tvShelves, catalog.anime, catalog.drama, catalog.discover) {
        val movies = catalog.movieShelves.flatMap { it.items("items") }
        val tv = catalog.tvShelves.flatMap { it.items("items") }
        movies + tv + catalog.anime + catalog.drama + catalog.discover
    }

@Composable
internal fun SearchPreview(
    images: CatalogImages,
    query: String, catalog: CatalogState, local: List<JsonObject>,
    onSelect: (String) -> Unit, open: (SearchMediaHitUi) -> Unit, padding: PaddingValues,
) {
    val clean = query.trim()
    val suggestions = remember(catalog.suggestions, clean) {
        parseSearchSuggestions(catalog.suggestions).filter { it.title.contains(clean, ignoreCase = true) }
    }
    val matches = remember(images, local, clean) {
        val hits = local.filter { extractSearchTitle(it).contains(clean, ignoreCase = true) }
        parseCatalogSearchGroups(hits, emptyList(), images).media()
    }
    val remote = remember(images, catalog.rawQuery, catalog.results, clean) {
        if (catalog.rawQuery == clean) parseCatalogSearchGroups(emptyList(), catalog.results, images).media() else emptyList()
    }
    val margin = IrisLiquidTheme.metrics.pageMargin
    LazyColumn(
        Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        if (suggestions.isNotEmpty()) item {
            SearchSuggestionsDropdown(suggestions, { onSelect(it.title) }, Modifier.fillMaxWidth().padding(horizontal = margin))
        }
        if (matches.isNotEmpty()) item { SearchMediaShelf("本地匹配", matches, open) }
        if (remote.isNotEmpty()) item { SearchMediaShelf("TMDB 预览", remote, open) }
        item {
            Text("搜索「$clean」", color = IrisLiquidTheme.colors.accent,
                modifier = Modifier.fillMaxWidth().tactilePress(role = Role.Button, onClick = { onSelect(clean) })
                    .padding(horizontal = margin, vertical = 12.dp))
        }
    }
}

private fun CatalogSearchGroups.media() = movieHits + tvHits + animeHits

@Composable
internal fun ComposingSearchInput(
    query: String, change: (TextFieldValue) -> Unit, submit: () -> Unit, clear: () -> Unit, modifier: Modifier,
) {
    var value by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    val displayed = if (value.text == query) value else TextFieldValue(query, TextRange(query.length))
    LaunchedEffect(query) { if (value.text != query) value = displayed }
    val colors = IrisLiquidTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val pillShape = RoundedCornerShape(22.dp)
    val borderColor = if (focused) colors.accent else colors.ctrlBorder
    val borderWidth = if (focused) 1.5.dp else 1.dp
    Row(
        modifier
            .height(44.dp)
            .clip(pillShape)
            .background(colors.ctrlBg, pillShape)
            .border(borderWidth, borderColor, pillShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .tactilePress(
                    scale = TactilePressScale.Icon,
                    role = Role.Button,
                    onClick = { if (displayed.composition == null) submit() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LiquidIcons.Search, "提交搜索", Modifier.size(20.dp), colors.muted)
        }
        BasicTextField(
            value = displayed, onValueChange = { value = it; change(it) },
            modifier = Modifier.weight(1f).padding(end = if (query.isEmpty()) 14.dp else 0.dp),
            singleLine = true, textStyle = TextStyle(color = colors.fg, fontSize = 15.sp),
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (displayed.composition == null) submit() }),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text("作品、人物、角色", color = colors.muted, maxLines = 1)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = clear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LiquidIcons.Close, "清空", Modifier.size(18.dp), colors.muted)
            }
        }
    }
}
