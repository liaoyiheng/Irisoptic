package app.irisoptic.uimobile.settings

import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidDropdownMenu
import app.irisoptic.designsystem.liquid.components.controls.LiquidSlider
import app.irisoptic.designsystem.liquid.components.controls.LiquidSwitch
import app.irisoptic.designsystem.liquid.components.controls.LiquidTextField
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

internal enum class SettingsNavGroup(val title: String) {
    Preferences("偏好"),
    Sources("资料与来源"),
    LiveAndLocal("直播与本机"),
}

internal enum class SettingsSection(
    val id: String,
    val title: String,
    val group: SettingsNavGroup,
    val badgeColor: Color,
) {
    Appearance("appearance", "外观", SettingsNavGroup.Preferences, Color(0xFF6262D4)),
    Preferences("preferences", "资料偏好", SettingsNavGroup.Preferences, Color(0xFFBD6816)),
    Playback("playback", "播放设置", SettingsNavGroup.Preferences, Color(0xFF0071DD)),
    Metadata("metadata", "资料服务", SettingsNavGroup.Sources, Color(0xFF2576C8)),
    Pack("pack", "点播源包", SettingsNavGroup.Sources, Color(0xFF8E4BC8)),
    Pans("pans", "网盘与外部服务", SettingsNavGroup.Sources, Color(0xFF198782)),
    Live("live", "直播设置", SettingsNavGroup.LiveAndLocal, Color(0xFFD33863)),
    Iptv("iptv", "电视（IPTV）", SettingsNavGroup.LiveAndLocal, Color(0xFF26814A)),
    Data("data", "数据与关于", SettingsNavGroup.LiveAndLocal, Color(0xFF637086));

    fun icon(): ImageVector = when (this) {
        Appearance -> LiquidIcons.Sun
        Preferences -> LiquidIcons.Filter
        Playback -> LiquidIcons.Play
        Metadata -> LiquidIcons.Sparkles
        Pack -> LiquidIcons.Collection
        Pans -> LiquidIcons.Folder
        Live -> LiquidIcons.Live
        Iptv -> LiquidIcons.Iptv
        Data -> LiquidIcons.Settings
    }

    companion object {
        fun fromId(id: String?): SettingsSection? = entries.firstOrNull { it.id == id }
    }
}

internal val SettingsDangerColor = Color(0xFFFF453A)
internal val SettingsSuccessColor = Color(0xFF30D158)
internal val SettingsWarningColor = Color(0xFFFF9F0A)

@Composable
internal fun SettingsGroupCard(
    title: String,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(18.dp)
    Column(modifier = modifier.fillMaxWidth()) {
        if (title.isNotBlank()) {
            Text(
                text = title, modifier = Modifier.padding(start = 12.dp, bottom = 7.dp),
                color = colors.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.grouped, shape)
                .border(1.dp, colors.hairline, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
        if (!footer.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            SettingsNote(text = footer, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
internal fun SettingsDivider(startIndent: Dp = 0.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(IrisLiquidTheme.colors.hairline),
    )
}

@Composable
internal fun SettingsNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = IrisLiquidTheme.colors.muted,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsStatusBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: Color = IrisLiquidTheme.colors.accent,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.copy(alpha = 0.14f), shape)
            .border(1.dp, tone.copy(alpha = 0.30f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = IrisLiquidTheme.colors.fg,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = colors.fg,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
            }
        }
        LiquidSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SettingsInfoRow(
    title: String,
    value: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 42.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
            }
        }
        if (value.isNotBlank()) {
            Text(
                text = value,
                color = colors.muted,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SettingsActionRow(
    title: String,
    subtitle: String,
    value: String = "",
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = if (enabled) colors.fg else colors.muted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
            }
        }
        if (value.isNotBlank()) {
            Text(text = value, color = colors.muted, fontSize = 13.sp)
        }
        Icon(
            imageVector = LiquidIcons.ChevronRight,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
) {
    LiquidSlider(label = title, valueLabel = valueLabel, value = value, onValueChange = onValueChange,
        valueRange = valueRange, steps = steps, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun SettingsPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    val bg = when {
        !enabled -> colors.ctrlBg.copy(alpha = 0.5f)
        danger -> SettingsDangerColor.copy(alpha = 0.16f)
        primary -> colors.accent
        else -> colors.ctrlBg
    }
    val border = when {
        !enabled -> colors.hairline
        danger -> SettingsDangerColor.copy(alpha = 0.40f)
        primary -> colors.accent
        else -> colors.ctrlBorder
    }
    val fg = when {
        !enabled -> colors.muted
        danger -> SettingsDangerColor
        primary -> Color.White
        else -> colors.fg
    }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = if (compact) 42.dp else 48.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .tactilePress(
                scale = TactilePressScale.Pill,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 7.dp else 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = if (compact) 13.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SettingsDropdownRow(
    title: String,
    subtitle: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val matched = options.firstOrNull { it.first.equals(selectedId, ignoreCase = true) }
    val selectedLabel = matched?.second ?: options.firstOrNull()?.second.orEmpty()
    val dropdownItems = remember(options) { options.map { (id, label) -> LiquidDropdownItem(id = id, label = label) } }
    val triggerShape = RoundedCornerShape(percent = 50)

    Row(
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, color = colors.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Text(text = subtitle, color = colors.muted, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }
        Box {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(triggerShape)
                    .background(colors.ctrlBg, triggerShape)
                    .border(1.dp, colors.ctrlBorder, triggerShape)
                    .tactilePress(scale = TactilePressScale.Pill, role = Role.DropdownList, onClick = { expanded = true })
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = selectedLabel,
                    color = colors.fg,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(imageVector = LiquidIcons.ChevronRight, contentDescription = null, tint = colors.muted, modifier = Modifier.size(14.dp))
            }
            LiquidDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                items = dropdownItems,
                selectedId = matched?.first,
                onSelect = { item -> expanded = false; onSelect(item.id) },
            )
        }
    }
}

@Composable
internal fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: (() -> Unit)? = null,
) {
    LiquidTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = placeholder,
        label = label.ifBlank { null },
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else maxLines,
        isPassword = isPassword,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }),
    )
}

@Composable
internal fun SettingsSegmentRow(title: String, items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val colors = IrisLiquidTheme.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val longest = items.maxOfOrNull { it.length } ?: 0
        val width = ((longest * 14 * androidx.compose.ui.platform.LocalDensity.current.fontScale + 22) *
            items.size + 6).dp.coerceAtLeast(158.dp)
        if (maxWidth < width + (title.length * 16 + 18).dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = colors.fg, fontSize = 15.sp)
                LiquidSegmentedControl(items, selectedIndex, onSelect, Modifier.fillMaxWidth(), compactLabels = true)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = colors.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
                LiquidSegmentedControl(items, selectedIndex, onSelect, Modifier.width(width))
            }
        }
    }
}
