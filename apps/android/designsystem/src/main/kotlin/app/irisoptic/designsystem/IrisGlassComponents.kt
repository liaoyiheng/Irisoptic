package app.irisoptic.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(IrisRadius.md),
    tier: LiquidGlassTier = LiquidGlassTier.GLASS,
    forceDark: Boolean = false,
    accentTint: Color? = null,
    focused: Boolean = false,
    pressed: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = if (forceDark) darkIrisTokens else IrisTheme.tokens
    val contentColor = if (focused) tokens.focusInk else tokens.textPrimary
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(modifier.liquidGlass(shape, tier, forceDark, accentTint, focused, pressed), content = content)
    }
}

@Composable
fun LiquidGlassOrb(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    forceDark: Boolean = false,
    accentTint: Color? = null,
    focused: Boolean = false,
    pressed: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val motion = IrisTheme.motion
    val scale = animateFloatAsState(
        if (motion.reduced) 1f else if (pressed) 0.95f else if (focused) 1.04f else 1f,
        motion.springOrFast(), label = "glass orb scale",
    )
    val layer = modifier.size(size).graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
    LiquidGlassSurface(layer, CircleShape, LiquidGlassTier.ORB, forceDark, accentTint, focused, pressed) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center, content = content)
    }
}

enum class LiquidGlassButtonStyle { Primary, Secondary, Ghost, Danger, Accent }

@Composable
fun LiquidGlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: LiquidGlassButtonStyle = LiquidGlassButtonStyle.Secondary,
    leadingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    forceDark: Boolean = false,
    compact: Boolean = false,
) {
    val tokens = if (forceDark) darkIrisTokens else IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val motion = IrisTheme.motion
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = if (motion.reduced) 1f else if (pressed) 0.94f else if (focused) 1.04f else 1f
    val layerAlpha = if (enabled) 1f else 0.48f
    val isPrimaryOrFocused = focused || style == LiquidGlassButtonStyle.Primary
    val bgColor = when {
        isPrimaryOrFocused -> tokens.focusBg
        style == LiquidGlassButtonStyle.Accent -> accent.solid
        style == LiquidGlassButtonStyle.Danger -> tokens.errorBg
        style == LiquidGlassButtonStyle.Secondary -> when {
            selected -> accent.tint
            tokens.isDark -> tokens.infoBg
            else -> Color.White.copy(alpha = 0.76f)
        }
        selected -> accent.tint
        pressed -> if (tokens.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    val borderColor: Color? = when {
        isPrimaryOrFocused || style == LiquidGlassButtonStyle.Accent || style == LiquidGlassButtonStyle.Ghost -> null
        style == LiquidGlassButtonStyle.Danger -> tokens.error.copy(alpha = 0.32f)
        selected -> accent.rim
        else -> tokens.borderSubtle
    }
    val contentColor = when {
        isPrimaryOrFocused -> tokens.focusInk
        style == LiquidGlassButtonStyle.Accent -> tokens.accentInverseInk
        style == LiquidGlassButtonStyle.Danger -> tokens.error
        selected -> accent.fg
        else -> tokens.textPrimary
    }
    val minHeight = if (compact) 34.dp else 40.dp
    val hPad = if (compact) 12.dp else 16.dp
    val borderModifier = if (borderColor != null) Modifier.border(1.dp, borderColor, CircleShape) else Modifier
    val feedbackModifier = if (scale != 1f || layerAlpha != 1f) {
        modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = layerAlpha }
    } else {
        modifier
    }
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            feedbackModifier
                .clip(CircleShape)
                .background(bgColor, CircleShape)
                .then(borderModifier)
                .semantics { if (selected) this.selected = true }
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .defaultMinSize(minHeight = minHeight)
                .padding(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingIcon?.invoke()
            Text(
                text = label,
                style = if (compact) MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                else MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun LiquidGlassPillSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    forceDark: Boolean = false,
) {
    val tokens = if (forceDark) darkIrisTokens else IrisTheme.tokens
    val accent = tokens.accentFor(IrisTheme.realm)
    val motion = IrisTheme.motion
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val thumbOffset by animateDpAsState(if (checked) 18.dp else 0.dp, motion.springOrFast(), label = "switch position")
    val trackColor by animateColorAsState(
        targetValue = if (checked) accent.solid else Color(0xFF80808C).copy(alpha = 0.34f),
        animationSpec = motion.cinemaTween(motion.fastMs),
        label = "switch track",
    )
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val thumbScale by animateFloatAsState(if (pressed && !motion.reduced) 0.90f else 1f, motion.springOrFast(), label = "switch scale")
    Box(
        modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .toggleable(checked, interaction, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(44.dp, 26.dp)
                .graphicsLayer { alpha = if (enabled) 1f else 0.48f }
                .drawBehind {
                    if (focused) {
                        val ringStroke = 2.dp.toPx()
                        val pad = 3.dp.toPx()
                        val radius = (size.height + pad * 2f) / 2f
                        drawRoundRect(
                            color = tokens.focusBg,
                            topLeft = androidx.compose.ui.geometry.Offset(-pad, -pad),
                            size = androidx.compose.ui.geometry.Size(size.width + pad * 2f, size.height + pad * 2f),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(ringStroke),
                        )
                    }
                }
                .clip(CircleShape)
                .background(trackColor, CircleShape)
                .padding(3.dp),
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        translationX = thumbOffset.toPx() * direction
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
fun IrisRankBadge(rank: Int, modifier: Modifier = Modifier, padZero: Boolean = false) {
    val colors = when (rank) {
        1 -> Color(0xFFF5C469) to Color(0xFFD98B1B)
        2 -> Color(0xFFE2E8F0) to Color(0xFF94A3B8)
        3 -> Color(0xFFFDBA74) to Color(0xFFC26527)
        else -> null
    }
    val rimColor = Color.White.copy(alpha = if (colors != null) 0.45f else 0.22f)
    val label = if (padZero) "#${rank.toString().padStart(2, '0')}" else "#$rank"
    Box(
        modifier
            .defaultMinSize(minWidth = 24.dp, minHeight = 22.dp)
            .clip(CircleShape)
            .drawWithCache {
                val fill = colors?.let { size.gradient(135, 0f to it.first, 1f to it.second) }
                onDrawBehind {
                    if (fill != null) drawRect(fill) else drawRect(Color(0xB8080A0E))
                }
            }
            .border(0.5.dp, rimColor, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (colors == null) Color.White else Color(0xFF0B0B0E),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
fun IrisSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    realm: IrisRealm? = null,
    modifier: Modifier = Modifier,
) {
    val tokens = IrisTheme.tokens
    val accent = tokens.accentFor(realm ?: IrisTheme.realm)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(4.dp, 16.dp).background(accent.solid, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, color = tokens.textPrimary, style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(it, color = tokens.textSecondary, style = MaterialTheme.typography.bodyMedium) }
        }
        if (actionLabel != null && onAction != null) {
            LiquidGlassButton(actionLabel, onAction, style = LiquidGlassButtonStyle.Ghost, compact = true)
        }
    }
}

@Composable
fun IrisAmbientBackdrop(
    imageUrl: String?,
    realm: IrisRealm,
    isDeepScroll: Boolean = false,
    modifier: Modifier = Modifier,
    isStudioView: Boolean = false,
    highRes: Boolean = false,
) {
    val tokens = IrisTheme.tokens
    val baseOpacity = if (tokens.isDark) 0.34f else 0.24f
    Box(modifier.fillMaxSize().background(tokens.canvas)) {
        if (!imageUrl.isNullOrBlank() && !isDeepScroll && !isStudioView) {
            Box(Modifier.fillMaxWidth().height(420.dp).clipToBounds()) {
                AsyncImage(
                    model = rememberAmbientImageRequest(imageUrl, highRes),
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    alpha = baseOpacity,
                    contentScale = ContentScale.Crop,
                )
                Box(Modifier.matchParentSize().ambientVeil(tokens))
            }
        }
    }
}

@Composable
private fun rememberAmbientImageRequest(url: String, highRes: Boolean): ImageRequest {
    val context = LocalContext.current
    return remember(context, url, highRes) {
        buildIrisImageRequest(
            context = context,
            url = url,
            usage = if (highRes) IrisImageUsage.HeroLandscape else IrisImageUsage.LandscapeCard,
            targetWidthPx = if (highRes) context.resources.displayMetrics.widthPixels else 720,
            targetHeightPx = if (highRes) 0 else 720,
        )
    }
}

private fun Modifier.ambientVeil(tokens: IrisThemeTokens): Modifier = drawWithCache {
    val veil = if (tokens.isDark) {
        Brush.verticalGradient(
            0f to tokens.canvas.copy(alpha = 0.35f),
            0.52f to tokens.canvas.copy(alpha = 0.86f),
            1f to tokens.canvas,
        )
    } else {
        Brush.verticalGradient(
            0f to tokens.canvas.copy(alpha = 0.42f),
            0.52f to tokens.canvas.copy(alpha = 0.88f),
            1f to tokens.canvas,
        )
    }
    onDrawBehind { drawRect(veil) }
}

@Composable
fun IrisToastBanner(
    message: String,
    tone: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = IrisStatusTone.entries.firstOrNull { it.name.equals(tone, ignoreCase = true) } ?: IrisStatusTone.Info
    IrisToastBanner(message, status, actionLabel, onAction, onDismiss, modifier)
}

@Composable
fun IrisToastBanner(
    message: String,
    tone: IrisStatusTone = IrisStatusTone.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = IrisTheme.tokens
    val (ink, tint) = tokens.statusColors(tone)
    val closeInteraction = remember { MutableInteractionSource() }
    val closeFocused by closeInteraction.collectIsFocusedAsState()
    LiquidGlassSurface(modifier, CircleShape, LiquidGlassTier.FROSTED_NAV, accentTint = tint) {
        Row(
            Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
                color = ink,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (actionLabel != null && onAction != null) {
                LiquidGlassButton(actionLabel, onAction, style = LiquidGlassButtonStyle.Ghost, compact = true)
            }
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (closeFocused) tokens.focusBg else Color.Transparent, CircleShape)
                    .focusable(interactionSource = closeInteraction)
                    .clickable(closeInteraction, indication = null, role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    IrisIcons.Close,
                    contentDescription = "关闭提示",
                    modifier = Modifier.size(16.dp),
                    tint = if (closeFocused) tokens.focusInk else ink,
                )
            }
        }
    }
}
