package app.irisoptic.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun IrisCapsuleInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    forceDark: Boolean = false,
    onSubmit: (() -> Unit)? = null,
) {
    val dark = forceDark || IrisTheme.isDark
    val tokens = if (dark) darkIrisTokens else lightIrisTokens
    val accent = tokens.accentFor(IrisTheme.realm)
    var focused by remember { mutableStateOf(false) }
    val shape = if (singleLine) CircleShape else RoundedCornerShape(21.dp)
    val bg = if (dark) tokens.infoBg else Color.White.copy(alpha = 0.86f)
    val borderWidth = if (focused) 1.5.dp else 1.dp
    val borderColor = if (focused) accent.solid else Color(0xFF80808C).copy(alpha = 0.24f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 42.dp).onFocusChanged { focused = it.isFocused },
        enabled = enabled,
        singleLine = singleLine,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.textPrimary),
        cursorBrush = SolidColor(accent.solid),
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(
            onDone = { onSubmit?.invoke() },
            onSearch = { onSubmit?.invoke() },
            onSend = { onSubmit?.invoke() },
        ),
        decorationBox = { innerTextField ->
            Row(
                Modifier.clip(shape).background(bg, shape).border(borderWidth, borderColor, shape)
                    .defaultMinSize(minHeight = 42.dp)
                    .padding(horizontal = 14.dp, vertical = if (singleLine) 0.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                leadingIcon?.let { CompositionLocalProvider(LocalContentColor provides tokens.textMuted) { it() } }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            placeholder,
                            color = tokens.textMuted,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (singleLine) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                trailingAction?.let { CompositionLocalProvider(LocalContentColor provides tokens.textSecondary) { it() } }
            }
        },
    )
}

@Composable
fun IrisInsetGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    forceDark: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = if (forceDark || IrisTheme.isDark) darkIrisTokens else lightIrisTokens
    Column(modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                title,
                color = tokens.textMuted,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB, forceDark) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun IrisInsetRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconBg: Color? = null,
    iconContent: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
    enabled: Boolean = true,
    forceDark: Boolean = false,
) {
    val tokens = if (forceDark || IrisTheme.isDark) darkIrisTokens else lightIrisTokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val clickModifier = if (onClick != null) {
        Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    } else Modifier
    Column(
        modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.50f }
            .background(if (focused) tokens.focusBg else Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth().then(clickModifier).defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null || iconContent != null) {
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(iconBg ?: accent.solid),
                    contentAlignment = Alignment.Center,
                ) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        if (iconContent != null) iconContent()
                        else if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    color = if (focused) tokens.focusInk else tokens.textPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        color = if (focused) tokens.focusInk.copy(alpha = 0.72f) else tokens.textSecondary,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.let {
                CompositionLocalProvider(LocalContentColor provides if (focused) tokens.focusInk else tokens.textSecondary) {
                    it()
                }
            }
        }
        if (showDivider) {
            Box(
                Modifier.fillMaxWidth().padding(start = 55.dp, end = 15.dp).height(0.5.dp)
                    .background(Color(0xFF80808C).copy(alpha = 0.20f)),
            )
        }
    }
}

@Composable
fun <T> IrisSegmentedPills(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    pillShape: Shape = CircleShape,
    forceDark: Boolean = false,
) {
    val dark = forceDark || IrisTheme.isDark
    val tokens = if (dark) darkIrisTokens else lightIrisTokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val trackBg = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFF141416).copy(alpha = 0.06f)
    Row(
        modifier.clip(pillShape).background(trackBg, pillShape)
            .border(0.5.dp, tokens.borderSubtle, pillShape).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val isSelected = item == selected
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val itemBg = when {
                focused -> tokens.focusBg
                isSelected -> accent.tint
                else -> Color.Transparent
            }
            val itemBorder = if (!focused && isSelected) Modifier.border(1.dp, accent.rim, pillShape) else Modifier
            val textColor = when {
                focused -> tokens.focusInk
                isSelected -> accent.fg
                else -> tokens.textSecondary
            }
            Box(
                Modifier.weight(1f).clip(pillShape).background(itemBg, pillShape).then(itemBorder)
                    .semantics { this.selected = isSelected }
                    .clickable(interaction, indication = null, role = Role.Tab) { onSelect(item) }
                    .defaultMinSize(minHeight = 32.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(item),
                    color = textColor,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected || focused) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
