package app.irisoptic.uitv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme

@Composable
fun TvFocusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val palette = IrisTheme.palette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvBtnScale",
    )
    val bgColor = when {
        !enabled -> palette.fill
        primary -> palette.priBg
        else -> palette.bgElev2
    }
    val fgColor = when {
        !enabled -> palette.tx3
        primary -> palette.priTx
        else -> palette.tx
    }
    val border = when {
        focused -> BorderStroke(2.dp, palette.accent)
        primary -> null
        else -> BorderStroke(1.dp, palette.line2)
    }

    Surface(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(48.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TvFocusChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingDotColor: Color? = null,
    trailingText: String? = null,
) {
    val palette = IrisTheme.palette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(IrisMotionTokens.durFastMs),
        label = "tvChipScale",
    )
    val bgColor = when {
        focused -> palette.bgElev2
        selected -> palette.accentSoft
        else -> palette.bgElev
    }
    val fgColor = when {
        focused -> palette.tx
        selected -> palette.accent
        else -> palette.tx2
    }
    val border = when {
        focused -> BorderStroke(2.dp, palette.accent)
        selected -> BorderStroke(1.dp, palette.accentLine)
        else -> BorderStroke(1.dp, palette.line)
    }

    Surface(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(42.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(leadingDotColor),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected || focused) FontWeight.Medium else FontWeight.Normal,
                color = fgColor,
                maxLines = 1,
            )
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (focused) palette.accent else palette.tx3,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun TvFocusRow(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val palette = IrisTheme.palette
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        focused -> palette.bgElev2
        selected -> palette.accentSoft
        else -> palette.bgElev
    }
    val border = when {
        focused -> BorderStroke(2.dp, palette.accent)
        selected -> BorderStroke(1.dp, palette.accentLine)
        else -> BorderStroke(1.dp, palette.line)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = border,
    ) {
        Box(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            content(focused)
        }
    }
}

@Composable
fun TvQrVisualBox(
    seed: Int,
    size: Dp = 112.dp,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(12.dp),
        color = palette.priBg,
        border = BorderStroke(1.dp, palette.line2),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
        ) {
            val grid = 9
            val cell = this.size.minDimension / grid
            for (r in 0 until grid) {
                for (c in 0 until grid) {
                    val isCorner = (r < 3 && c < 3) || (r < 3 && c >= grid - 3) || (r >= grid - 3 && c < 3)
                    val cornerFill = isCorner && (
                        r == 0 || r == 2 || c == 0 || c == 2 ||
                            r == grid - 1 || r == grid - 3 || c == grid - 1 || c == grid - 3 ||
                            (r == 1 && c == 1) || (r == 1 && c == grid - 2) || (r == grid - 2 && c == 1)
                        )
                    val dataFill = !isCorner && ((r * 13 + c * 7 + seed) % 3 != 0)
                    if (cornerFill || dataFill) {
                        drawRect(
                            color = palette.priTx,
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell * 0.9f, cell * 0.9f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvSectionTitleRow(
    title: String,
    trailingHint: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
            color = palette.tx,
        )
        if (!trailingHint.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = trailingHint,
                style = MaterialTheme.typography.bodySmall,
                color = palette.tx3,
            )
        }
    }
}
