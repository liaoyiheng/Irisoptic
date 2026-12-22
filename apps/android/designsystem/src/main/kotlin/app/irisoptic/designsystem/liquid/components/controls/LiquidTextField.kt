package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val FieldErrorLight = Color(0xFFFF3B30)
private val FieldErrorDark = Color(0xFFFF453A)

/**
 * Liquid Glass text input backed by [BasicTextField] (zero Material 3 TextField dependency).
 */
@Composable
fun LiquidTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 6,
    isPassword: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    leadingIcon: ImageVector? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = IrisLiquidTheme.colors
    val errorColor = if (colors.darkTheme) FieldErrorDark else FieldErrorLight
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val fieldShape = RoundedCornerShape(14.dp)

    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> errorColor
            focused -> colors.accent
            else -> colors.ctrlBorder
        },
        animationSpec = tween(durationMillis = 160),
        label = "liquidTextFieldBorder",
    )
    val borderWidth = if (focused || isError) 1.5.dp else 1.dp

    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = if (isError) errorColor else colors.muted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            maxLines = maxLines,
            interactionSource = interactionSource,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(color = colors.fg, fontSize = 15.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(if (isError) errorColor else colors.accent),
            decorationBox = { innerTextField ->
                LiquidTextFieldDecoration(
                    value = value,
                    placeholder = placeholder,
                    singleLine = singleLine,
                    maxLines = maxLines,
                    focused = focused,
                    borderColor = borderColor,
                    borderWidth = borderWidth,
                    shape = fieldShape,
                    leadingIcon = leadingIcon,
                    trailingContent = trailingContent,
                    innerTextField = innerTextField,
                )
            },
        )

        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                color = if (isError) errorColor else colors.muted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun LiquidTextFieldDecoration(
    value: String,
    placeholder: String,
    singleLine: Boolean,
    maxLines: Int,
    focused: Boolean,
    borderColor: Color,
    borderWidth: androidx.compose.ui.unit.Dp,
    shape: RoundedCornerShape,
    leadingIcon: ImageVector?,
    trailingContent: (@Composable () -> Unit)?,
    innerTextField: @Composable () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(colors.ctrlBg, shape)
            .border(borderWidth, borderColor, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (focused) colors.accent else colors.muted,
                modifier = Modifier.size(18.dp),
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    color = colors.muted.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    maxLines = if (singleLine) 1 else maxLines,
                )
            }
            innerTextField()
        }
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

/**
 * Unified Liquid Glass capsule search field with leading search icon, clear button, and optional trailing action.
 */
@Composable
fun LiquidSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索…",
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val borderColor by animateColorAsState(
        targetValue = if (focused) colors.accent else colors.ctrlBorder,
        animationSpec = tween(durationMillis = 160),
        label = "liquidSearchFieldBorder",
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
        enabled = enabled,
        singleLine = true,
        interactionSource = interactionSource,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        textStyle = TextStyle(color = colors.fg, fontSize = 15.sp, lineHeight = 20.sp),
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { innerTextField ->
            LiquidSearchFieldDecoration(
                value = value,
                placeholder = placeholder,
                focused = focused,
                enabled = enabled,
                borderColor = borderColor,
                onClearClick = {
                    onValueChange("")
                    onClear?.invoke()
                },
                trailingAction = trailingAction,
                innerTextField = innerTextField,
            )
        },
    )
}

@Composable
private fun LiquidSearchFieldDecoration(
    value: String,
    placeholder: String,
    focused: Boolean,
    enabled: Boolean,
    borderColor: Color,
    onClearClick: () -> Unit,
    trailingAction: (@Composable () -> Unit)?,
    innerTextField: @Composable () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(colors.ctrlBg, CircleShape)
            .border(if (focused) 1.5.dp else 1.dp, borderColor, CircleShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = LiquidIcons.Search,
            contentDescription = null,
            tint = if (focused) colors.accent else colors.muted,
            modifier = Modifier.size(18.dp),
        )
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    color = colors.muted.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    maxLines = 1,
                )
            }
            innerTextField()
        }
        if (value.isNotEmpty() && enabled) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(colors.muted.copy(alpha = 0.24f), CircleShape)
                    .tactilePress(
                        scale = TactilePressScale.Icon,
                        role = Role.Button,
                        onClick = onClearClick,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = LiquidIcons.Close,
                    contentDescription = null,
                    tint = colors.fg,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        if (trailingAction != null) {
            trailingAction()
        }
    }
}
