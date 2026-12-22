package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.optics.LocalLiquidBackdropState
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

private val DialogDestructiveLight = Color(0xFFFF3B30)
private val DialogDestructiveDark = Color(0xFFFF453A)

internal fun resolveConfirmDialogMaxWidth(requestedMaxWidth: Dp): Dp =
    requestedMaxWidth.coerceIn(390.dp, 440.dp)

/**
 * Unified Liquid Glass confirmation dialog replacing Material 3 `AlertDialog`.
 * Supports scrollable body content, `390..440.dp` width, and optional top-right close button.
 */
@Composable
fun LiquidConfirmDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String = "取消",
    isDestructive: Boolean = false,
    confirmEnabled: Boolean = true,
    showCloseButton: Boolean = false,
    maxWidth: Dp = 400.dp,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    if (!visible) return

    val colors = IrisLiquidTheme.colors
    val confirmBg = when {
        isDestructive && colors.darkTheme -> DialogDestructiveDark
        isDestructive -> DialogDestructiveLight
        else -> colors.accent
    }

    ConfirmWindow(modifier, resolveConfirmDialogMaxWidth(maxWidth), onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            DialogHeaderRow(title = title, showCloseButton = showCloseButton, onDismiss = onDismiss)
            if (message.isNotEmpty() || extraContent != null) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (message.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = message,
                            color = colors.muted,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                    }
                    if (extraContent != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        extraContent()
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            DialogActionRow(
                dismissLabel = dismissLabel,
                confirmLabel = confirmLabel,
                confirmBg = confirmBg,
                confirmEnabled = confirmEnabled,
                onDismiss = onDismiss,
                onConfirm = onConfirm,
            )
        }
    }
}

@Composable
private fun DialogHeaderRow(title: String, showCloseButton: Boolean, onDismiss: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            color = colors.fg,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 23.sp,
            modifier = Modifier.weight(1f),
        )
        if (showCloseButton) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(colors.ctrlBg, CircleShape)
                    .border(1.dp, colors.ctrlBorder, CircleShape)
                    .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "关闭" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = LiquidIcons.Close,
                    contentDescription = null,
                    tint = colors.fg,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun ConfirmWindow(
    modifier: Modifier,
    maxWidth: Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp - 32.dp).coerceAtLeast(240.dp)
    CompositionLocalProvider(LocalLiquidBackdropState provides null) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            if (android.os.Build.VERSION.SDK_INT >= 31) DialogWindowBlur()
            LiquidGlassSurface(
                modifier = modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .widthIn(min = 280.dp, max = maxWidth)
                    .heightIn(max = maxHeight),
                shape = RoundedCornerShape(26.dp),
                isSheet = true,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun DialogActionRow(
    dismissLabel: String,
    confirmLabel: String,
    confirmBg: Color,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DialogPillButton(
            label = dismissLabel,
            containerColor = colors.ctrlBg,
            contentColor = colors.fg,
            borderColor = colors.ctrlBorder,
            enabled = true,
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        DialogPillButton(
            label = confirmLabel,
            containerColor = confirmBg,
            contentColor = Color.White,
            borderColor = Color.Transparent,
            enabled = confirmEnabled,
            onClick = onConfirm,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DialogPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .height(42.dp)
            .clip(CircleShape)
            .background(containerColor, CircleShape)
            .border(1.dp, borderColor, CircleShape)
            .tactilePress(
                scale = TactilePressScale.Pill,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@androidx.annotation.RequiresApi(31)
@Composable
private fun DialogWindowBlur() {
    val parent = androidx.compose.ui.platform.LocalView.current.parent
    val window = (parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { 32.dp.roundToPx() }
    androidx.compose.runtime.DisposableEffect(window, radius) {
        window.setBackgroundBlurRadius(radius)
        onDispose { window.setBackgroundBlurRadius(0) }
    }
}

