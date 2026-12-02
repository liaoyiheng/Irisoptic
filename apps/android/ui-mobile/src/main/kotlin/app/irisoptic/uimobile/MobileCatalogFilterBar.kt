package app.irisoptic.uimobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisSlidingPill
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.popoverEnter
import app.irisoptic.designsystem.popoverExit
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.featurestate.IrisUiState
import kotlin.math.roundToInt
import uniffi.iris_ffi.FfiFilterGroup
import uniffi.iris_ffi.FfiFilterOption

private const val LOCAL_SORT_FILTER_KEY = "__iris_local_sort__"

private val LocalSortFilterGroup = FfiFilterGroup(
    key = LOCAL_SORT_FILTER_KEY,
    name = "排序",
    options = MobileLocalCatalogSort.entries.map { FfiFilterOption(label = it.label, value = it.key) },
)

@Composable
internal fun MobileCatalogFilterLayer(
    state: IrisUiState,
    onUpdateFilter: (String, String) -> Unit,
    modifier: Modifier,
    localSort: MobileLocalCatalogSort = MobileLocalCatalogSort.Default,
    onSelectLocalSort: (MobileLocalCatalogSort) -> Unit = {},
    content: @Composable ((String, Rect) -> Unit, String?) -> Unit,
) {
    var anchor by remember(IrisUiState.CATALOG_SITE_KEY, state.selectedCategoryId) {
        mutableStateOf<Pair<String, Rect>?>(null)
    }
    var open by remember(IrisUiState.CATALOG_SITE_KEY, state.selectedCategoryId) { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val activeKey = anchor?.first
    val group = remember(activeKey, state.currentCategoryFilters) {
        when (activeKey) {
            null -> null
            LOCAL_SORT_FILTER_KEY -> LocalSortFilterGroup
            else -> state.currentCategoryFilters.firstOrNull { it.key == activeKey }
        }
    }
    var lastGroup by remember { mutableStateOf<FfiFilterGroup?>(null) }
    if (group != null) lastGroup = group

    val visible = open && group != null
    val transition = updateTransition(visible, label = "catalog filter panel")
    val anchorBounds = anchor?.second ?: Rect.Zero
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    BackHandler(visible) { open = false }

    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        content(
            { key, bounds ->
                if (open && anchor?.first == key) {
                    open = false
                } else {
                    anchor = key to bounds
                    open = true
                }
            },
            group?.key?.takeIf { visible },
        )
        if (visible) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { open = false } },
            )
        }
        Box(Modifier.align(catalogPopoverAlignment(anchorBounds.translate(-origin), gap))) {
            transition.AnimatedVisibility(
                visible = { it },
                enter = popoverEnter(.96f),
                exit = popoverExit(.97f),
            ) {
                val targetGroup = group ?: lastGroup
                if (targetGroup != null) {
                    val isLocalSort = targetGroup.key == LOCAL_SORT_FILTER_KEY
                    val selectedValue = if (isLocalSort) {
                        localSort.key
                    } else {
                        state.selectedFilters[targetGroup.key].orEmpty()
                    }
                    Box(Modifier.irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(16.dp))) {
                        CatalogFilterOptions(targetGroup, selectedValue) { value ->
                            open = false
                            if (isLocalSort) {
                                onSelectLocalSort(MobileLocalCatalogSort.fromKey(value))
                            } else if (value != selectedValue) {
                                onUpdateFilter(targetGroup.key, value)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MobileCatalogFilterBar(
    state: IrisUiState,
    onSelectCategory: (String) -> Unit,
    onClearFilters: () -> Unit,
    onOpenFilter: (String, Rect) -> Unit,
    openFilter: String?,
    localSort: MobileLocalCatalogSort = MobileLocalCatalogSort.Default,
    onResetLocalSort: () -> Unit = {},
) {
    val palette = IrisTheme.palette
    val remoteGroups = remember(state.currentCategoryFilters) {
        state.currentCategoryFilters.filter { it.options.isNotEmpty() }
    }
    val useLocalSortFallback = remoteGroups.isEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MobileCatalogPillBar(
            items = state.siteHome?.categories.orEmpty().map { it.id to it.name },
            selectedId = state.selectedCategoryId,
            onSelect = onSelectCategory,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (useLocalSortFallback) {
                    CatalogFilterTrigger(
                        group = LocalSortFilterGroup,
                        expanded = openFilter == LOCAL_SORT_FILTER_KEY,
                        displayLabel = if (localSort == MobileLocalCatalogSort.Default) "排序" else localSort.label,
                        isFiltered = localSort != MobileLocalCatalogSort.Default,
                    ) { bounds ->
                        onOpenFilter(LOCAL_SORT_FILTER_KEY, bounds)
                    }
                } else {
                    key(IrisUiState.CATALOG_SITE_KEY, state.selectedCategoryId) {
                        remoteGroups.forEach { group ->
                            key(group.key) {
                                val selectedValue = state.selectedFilters[group.key].orEmpty()
                                val activeLabel = group.options
                                    .firstOrNull { it.value == selectedValue && selectedValue.isNotBlank() }
                                    ?.label
                                CatalogFilterTrigger(
                                    group = group,
                                    expanded = openFilter == group.key,
                                    displayLabel = if (activeLabel != null) "${group.name} · $activeLabel" else group.name,
                                    isFiltered = selectedValue.isNotBlank(),
                                ) { bounds ->
                                    onOpenFilter(group.key, bounds)
                                }
                            }
                        }
                    }
                }
            }
            val canReset = state.selectedFilters.isNotEmpty() ||
                (useLocalSortFallback && localSort != MobileLocalCatalogSort.Default)
            if (canReset) {
                val interactions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .size(32.dp)
                        .pressScale(interactions)
                        .background(palette.bgElev, CircleShape)
                        .border(1.dp, palette.line2, CircleShape)
                        .clickable(interactions, indication = null, role = Role.Button) {
                            onClearFilters()
                            onResetLocalSort()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Refresh, "重置筛选", Modifier.size(14.dp), tint = palette.tx2)
                }
            }
            val hasFinished = !state.isLoadingSiteHome && !state.isLoadingCatalog &&
                state.siteHomeError == null && state.catalogError == null
            if (state.catalogItems.isNotEmpty() || hasFinished) {
                Text(
                    text = "${state.catalogItems.size} 部",
                    color = palette.tx3,
                    fontSize = 11.5.sp,
                    style = LocalTextStyle.current.merge(TabularNums),
                )
            }
        }
    }
}

@Composable
internal fun MobileCatalogPillBar(
    items: List<Pair<String, String>>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    if (items.isEmpty()) return
    val palette = IrisTheme.palette
    Box(Modifier.horizontalScroll(rememberScrollState())) {
        IrisSlidingPill(
            items = items,
            selectedIndex = items.indexOfFirst { it.first == selectedId },
            onSelect = { index ->
                val id = items[index].first
                if (id != selectedId) onSelect(id)
            },
            modifier = Modifier
                .irisGlass(IrisGlassVariant.Surface, CircleShape)
                .padding(4.dp),
            pillColor = palette.priBg,
            selectedColor = palette.priTx,
            unselectedColor = palette.tx2,
        ) { (_, label), _ ->
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun CatalogFilterTrigger(
    group: FfiFilterGroup,
    expanded: Boolean,
    displayLabel: String,
    isFiltered: Boolean,
    onOpen: (Rect) -> Unit,
) {
    val palette = IrisTheme.palette
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        IrisMotion.fast(rememberReducedMotion()),
        label = "catalog filter arrow",
    )
    val interactions = remember { MutableInteractionSource() }
    val highlighted = isFiltered || expanded
    val tint = if (highlighted) palette.priTx else palette.tx
    val containerModifier = if (highlighted) {
        Modifier.background(palette.priBg, CircleShape)
    } else {
        Modifier
            .background(palette.bgElev, CircleShape)
            .border(1.dp, palette.line2, CircleShape)
    }
    Row(
        Modifier
            .height(32.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .pressScale(interactions)
            .then(containerModifier)
            .clickable(interactions, indication = null, role = Role.Button) { onOpen(bounds) }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = displayLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            style = LocalTextStyle.current.merge(TabularNums),
        )
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = "选择${group.name}",
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer { rotationZ = rotation },
            tint = tint.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun CatalogFilterOptions(group: FfiFilterGroup, selectedValue: String, onSelect: (String) -> Unit) {
    val palette = IrisTheme.palette
    Column(
        Modifier
            .width(176.dp)
            .heightIn(max = 280.dp)
            .padding(6.dp)
            .verticalScroll(rememberScrollState())
            .selectableGroup(),
    ) {
        group.options.forEach { option ->
            val selected = option.value == selectedValue
            val tint = if (selected) palette.accent else palette.tx
            val interactions = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        if (selected) palette.accentSoft else Color.Transparent,
                        RoundedCornerShape(12.dp),
                    )
                    .selectable(selected, interactions, indication = null, role = Role.RadioButton) { onSelect(option.value) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    option.label,
                    Modifier.weight(1f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = tint,
                    style = LocalTextStyle.current.merge(TabularNums),
                )
                if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = tint)
            }
        }
    }
}

private fun catalogPopoverAlignment(anchor: Rect, gap: Int) = Alignment { panel, space, direction ->
    val start = if (direction == LayoutDirection.Ltr) anchor.left else anchor.right - panel.width
    val below = anchor.bottom.roundToInt() + gap
    val above = anchor.top.roundToInt() - gap - panel.height
    val top = if (below + panel.height <= space.height || above < 0) below else above
    IntOffset(
        start.roundToInt().coerceIn(0, (space.width - panel.width).coerceAtLeast(0)),
        top.coerceIn(0, (space.height - panel.height).coerceAtLeast(0)),
    )
}
