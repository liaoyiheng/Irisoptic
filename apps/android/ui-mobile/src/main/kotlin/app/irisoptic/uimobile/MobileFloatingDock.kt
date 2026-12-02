package app.irisoptic.uimobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.NavTab
import kotlin.math.roundToInt

internal data class MobileDestination(
    val tab: NavTab,
    val label: String,
    val icon: ImageVector,
    val catalog: Boolean = false,
) {
    fun isSelected(activeTab: NavTab, showCatalog: Boolean): Boolean =
        activeTab == tab && (tab != NavTab.Vod || showCatalog == catalog)
}

@Composable
internal fun MobileFloatingDock(
    destinations: List<MobileDestination>,
    selectedIndex: Int,
    onSelect: (MobileDestination) -> Unit,
    reducedMotion: Boolean,
    background: @Composable BoxScope.() -> Unit,
) {
    val horizontalInset = 14.dp
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomInsetPx = with(LocalDensity.current) { (navBottom + 14.dp).roundToPx() }
    val dockAlignment = Alignment { panel, space, direction ->
        val anchor = Alignment.BottomCenter.align(panel, space, direction)
        anchor.copy(y = anchor.y - bottomInsetPx)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        IrisGlassBackdrop(
            modifier = Modifier.fillMaxSize(),
            variant = IrisGlassVariant.PhoneLiquidDock,
            shape = CircleShape,
            alignment = dockAlignment,
            glassModifier = Modifier.width((maxWidth - horizontalInset * 2).coerceAtLeast(0.dp)).height(60.dp),
            background = background,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                if (selectedIndex in destinations.indices) {
                    val position by animateFloatAsState(
                        targetValue = selectedIndex.toFloat(),
                        animationSpec = IrisMotion.springPill(reducedMotion),
                        label = "mobileDockSelection",
                    )
                    val layoutDirection = LocalLayoutDirection.current
                    Box(
                        modifier = Modifier
                            .offset {
                                val cellPx = constraints.maxWidth.toFloat() / destinations.size
                                val x = if (layoutDirection == LayoutDirection.Ltr) position * cellPx
                                else (destinations.lastIndex - position) * cellPx
                                IntOffset(x.roundToInt(), 0)
                            }
                            .width(maxWidth / destinations.size)
                            .fillMaxHeight()
                            .irisPhoneDockActivePill(CircleShape),
                    )
                }
                Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    destinations.forEachIndexed { index, destination ->
                        MobileDockItem(
                            destination = destination,
                            selected = index == selectedIndex,
                            reducedMotion = reducedMotion,
                            onClick = { onSelect(destination) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileDockItem(
    destination: MobileDestination,
    selected: Boolean,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        targetValue = if (selected) palette.tx else palette.tx3,
        animationSpec = IrisMotion.fast(reducedMotion),
        label = "mobileDockForeground",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressScale(interactions, pressedScale = 0.96f)
            .clip(CircleShape)
            .selectable(selected, interactions, indication = null, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(destination.icon, null, Modifier.size(18.dp), tint = contentColor)
        Text(
            text = destination.label,
            color = contentColor,
            maxLines = 1,
            style = IrisTypography.micro.copy(
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
        )
    }
}
