package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

internal fun resolveSidebarThemeToggleIcon(darkTheme: Boolean): ImageVector =
    if (darkTheme) LiquidIcons.Sun else LiquidIcons.Moon

@Composable
internal fun SidebarHeader(
    onDismiss: () -> Unit,
    topPaddingDp: Float = 10f,
    bottomPaddingDp: Float = 8f,
    buttonSizeDp: Float = 36f,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 19.dp, end = 12.dp, top = topPaddingDp.dp, bottom = bottomPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = LiquidIcons.BrandMark,
            contentDescription = null,
            tint = colors.fg,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Irisoptic",
            color = colors.fg,
            fontSize = 18.8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.025).em,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(buttonSizeDp.dp)
                .clip(CircleShape)
                .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = "收起侧边栏" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = LiquidIcons.SidebarClose,
                contentDescription = null,
                tint = colors.fg,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
internal fun SidebarLibraryHeaderButton(selected: Boolean, minHeight: Dp, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val tint = if (selected) colors.accent else colors.muted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(RoundedCornerShape(9.dp))
            .tactilePress(TactilePressScale.Row, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(LiquidIcons.Library, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Text(
            text = "资料库",
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.055.em,
        )
        Spacer(modifier = Modifier.weight(1f))
        Icon(LiquidIcons.ChevronRight, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
    }
}

@Composable
internal fun SidebarNavRow(
    icon: ImageVector,
    iconSize: Dp,
    label: String,
    selected: Boolean,
    count: Int?,
    rowHeight: Dp,
    iconColor: Color? = null,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val selectedTint = if (colors.darkTheme) Color(0xFF76BCFF) else Color(0xFF005EBC)
    val tint = if (selected) selectedTint else colors.fg
    val rowBg = if (selected) colors.accentSoft else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .clip(RoundedCornerShape(13.dp))
            .background(rowBg)
            .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor ?: tint,
            modifier = Modifier.size(iconSize),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null && count > 0) {
            Box(
                modifier = Modifier
                    .widthIn(min = 24.dp)
                    .clip(CircleShape)
                    .background(colors.fg.copy(alpha = 0.08f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    style = TextStyle(
                        color = colors.muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun SidebarFooter(
    darkTheme: Boolean,
    tintedMode: Boolean,
    onOpenSettings: () -> Unit,
    onToggleDarkTheme: (() -> Unit)?,
    onToggleGlassMode: (() -> Unit)?,
    minHeightDp: Float = 46f,
    verticalPaddingDp: Float = 8f,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = verticalPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = minHeightDp.dp)
                .clip(RoundedCornerShape(13.dp))
                .tactilePress(TactilePressScale.Pill, role = Role.Button, onClick = onOpenSettings)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(29.dp)
                    .clip(CircleShape)
                    .background(colors.fg.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = LiquidIcons.BrandMark,
                    contentDescription = null,
                    tint = colors.fg,
                    modifier = Modifier.size(17.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("设置", color = colors.fg, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                val theme = if (darkTheme) "深色" else "浅色"
                val glass = if (tintedMode) "磨砂玻璃" else "通透玻璃"
                Text("$theme · $glass", color = colors.muted, fontSize = 10.sp, maxLines = 1)
            }
            Icon(
                imageVector = LiquidIcons.ChevronRight,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(12.dp),
            )
        }

        if (onToggleDarkTheme != null) {
            SidebarQuickToggleButton(
                icon = resolveSidebarThemeToggleIcon(darkTheme),
                contentDesc = if (darkTheme) "切换为浅色主题" else "切换为深色主题",
                active = false,
                onClick = onToggleDarkTheme,
            )
        }
        if (onToggleGlassMode != null) {
            SidebarQuickToggleButton(
                icon = LiquidIcons.Sparkles,
                contentDesc = "切换玻璃通透模式",
                active = tintedMode,
                onClick = onToggleGlassMode,
            )
        }
    }
}

@Composable
private fun SidebarQuickToggleButton(
    icon: ImageVector,
    contentDesc: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val activeTint = if (colors.darkTheme) Color(0xFF76BCFF) else Color(0xFF005EBC)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) colors.accentSoft else colors.fg.copy(alpha = 0.07f))
            .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) activeTint else colors.fg,
            modifier = Modifier.size(17.dp),
        )
    }
}

internal fun sidebarIconColor(tab: LiquidRootTab, dark: Boolean): Color = when (tab) {
    LiquidRootTab.Movie -> if (dark) Color(0xFF0A84FF) else Color(0xFF0068D9)
    LiquidRootTab.Tv -> if (dark) Color(0xFFBF5AF2) else Color(0xFF8C36BF)
    LiquidRootTab.Anime -> if (dark) Color(0xFFFF5275) else Color(0xFFD92661)
    LiquidRootTab.Live -> if (dark) Color(0xFFFF5B51) else Color(0xFFD63028)
    LiquidRootTab.Iptv -> if (dark) Color(0xFF64D2FF) else Color(0xFF00809F)
    LiquidRootTab.Library -> if (dark) Color(0xFFFFB340) else Color(0xFFAD5800)
    LiquidRootTab.Search -> if (dark) Color(0xFF9B91FF) else Color(0xFF5149CF)
}
