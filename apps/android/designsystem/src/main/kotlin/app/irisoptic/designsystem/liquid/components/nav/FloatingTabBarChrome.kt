package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun GroupChoiceMenuHost(
    group: CompactTabSlot.Group?,
    activeTab: LiquidRootTab,
    onSelectTab: (LiquidRootTab) -> Unit,
) {
    val origin = TransformOrigin(0.5f, 1f)
    AnimatedVisibility(
        visible = group != null,
        enter = fadeIn(tween(160)) + scaleIn(
            animationSpec = LiquidMotionTokens.lensLiftSpring(),
            initialScale = 0.92f,
            transformOrigin = origin,
        ),
        exit = fadeOut(tween(120)) + scaleOut(
            animationSpec = tween(120),
            targetScale = 0.94f,
            transformOrigin = origin,
        ),
    ) {
        if (group != null) {
            GroupChoiceMenu(group, activeTab, onSelectTab, Modifier.padding(bottom = 14.dp))
        }
    }
}

@Composable
internal fun MinimizedActivePill(
    displayTab: LiquidRootTab,
    activeTab: LiquidRootTab,
    height: Dp,
    enabled: Boolean,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val tint = colors.accent
    LiquidGlassPill(
        modifier = modifier
            .width(110.dp)
            .height(height)
            .focusProperties { canFocus = enabled }
            .tactilePress(
                scale = TactilePressScale.Pill,
                enabled = enabled,
                role = Role.Button,
                onClick = onExpand,
            )
            .semantics { contentDescription = "展开导航栏，当前${activeTab.label}" },
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = displayTab.icon(selected = activeTab == displayTab),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = displayTab.label,
                color = tint,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SearchOrbButton(
    size: Dp,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassCircle(
        modifier = Modifier
            .size(size)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Tab, onClick = onClick)
            .semantics {
                contentDescription = LiquidRootTab.Search.label
                this.selected = selected
            },
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = LiquidRootTab.Search.icon(selected),
                contentDescription = null,
                tint = if (selected) colors.accent else colors.fg,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

@Composable
private fun GroupChoiceMenu(
    group: CompactTabSlot.Group,
    activeTab: LiquidRootTab,
    onSelectTab: (LiquidRootTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(percent = 50),
        bezelDp = 12.dp,
        isSheet = true,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            group.tabs.forEach { tab ->
                GroupChoiceTab(tab, isSelected = tab == activeTab, onClick = { onSelectTab(tab) })
            }
        }
    }
}

@Composable
private fun GroupChoiceTab(tab: LiquidRootTab, isSelected: Boolean, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val tint = if (isSelected) colors.accent else colors.fg
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (isSelected) colors.accentSoft else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = tab.icon(isSelected),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = tab.label,
            color = tint,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
