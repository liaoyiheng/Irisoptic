package app.irisoptic.designsystem.liquid.components.media

import app.irisoptic.designsystem.liquid.motion.heroReadabilityBrush
import app.irisoptic.designsystem.liquid.theme.discoverTitleSize
import androidx.compose.ui.unit.em
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

private val HeroFavoriteActiveColor = Color(0xFF389BFF)
private val HeroTextShadow = Shadow(
    color = Color(0xCC000000),
    blurRadius = 14f,
)

private val HeroRatingSegmentRegex = Regex("""^[★⭐]\s*\d+(?:\.\d+)?$""")

internal fun deduplicateHeroMeta(
    badge: String?,
    meta: String,
    categoryBadge: String? = null,
): String {
    val trimmedMeta = meta.trim()
    val trimmedBadge = badge?.trim().orEmpty()
    val trimmedCategory = categoryBadge?.trim().orEmpty()
    if (trimmedMeta.isEmpty() || (trimmedBadge.isEmpty() && trimmedCategory.isEmpty())) return trimmedMeta
    val badgeIsRating = HeroRatingSegmentRegex.matches(trimmedBadge)
    return trimmedMeta
        .split('·', '•')
        .map { it.trim() }
        .filter { segment ->
            segment.isNotEmpty() &&
                !(trimmedBadge.isNotEmpty() && segment.equals(trimmedBadge, ignoreCase = true)) &&
                !(trimmedCategory.isNotEmpty() && segment.equals(trimmedCategory, ignoreCase = true)) &&
                !(badgeIsRating && HeroRatingSegmentRegex.matches(segment))
        }
        .joinToString(" · ")
}

@Immutable
private data class HeroCopySnapshot(
    val id: String,
    val title: String,
    val subtitle: String,
    val meta: String,
    val badge: String?,
    val categoryBadge: String?,
    val logoUrl: String?,
)

@Composable
internal fun HeroReadabilityScrims(
    darkTheme: Boolean,
    wideLayout: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg = IrisLiquidTheme.colors.bg
    val scrim = remember(darkTheme, bg) { heroReadabilityBrush(darkTheme, bg) }
    Box(modifier = modifier.background(scrim)) {
        if (wideLayout) {
            val sideBrush = remember {
                Brush.horizontalGradient(
                    0.0f to Color(0x9E000000),
                    0.44f to Color(0x38000000),
                    0.74f to Color.Transparent,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(sideBrush),
            )
        }
    }
}

@Composable
internal fun HeroForegroundOverlay(
    activeSlide: HeroSlideModel,
    primaryActionLabel: String,
    primaryActionIcon: ImageVector,
    wideLayout: Boolean,
    reducedMotion: Boolean,
    onPrimaryAction: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalAlignment = if (wideLayout) Alignment.Start else Alignment.CenterHorizontally
    val textAlign = if (wideLayout) TextAlign.Start else TextAlign.Center
    val actionArrangement = if (wideLayout) Arrangement.Start else Arrangement.Center

    val copySnapshot = remember(
        activeSlide.id,
        activeSlide.title,
        activeSlide.subtitle,
        activeSlide.meta,
        activeSlide.badge,
        activeSlide.categoryBadge,
        activeSlide.logoUrl,
    ) {
        HeroCopySnapshot(
            id = activeSlide.id,
            title = activeSlide.title,
            subtitle = activeSlide.subtitle,
            meta = activeSlide.meta,
            badge = activeSlide.badge,
            categoryBadge = activeSlide.categoryBadge,
            logoUrl = activeSlide.logoUrl,
        )
    }

    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment,
    ) {
        Crossfade(
            targetState = copySnapshot,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else HeroSlideTransitionMs),
            label = "heroCopyCrossfade",
        ) { copy ->
            HeroCopyBlock(
                copy = copy,
                horizontalAlignment = horizontalAlignment,
                textAlign = textAlign,
                wideLayout = wideLayout,
            )
        }

        Spacer(modifier = Modifier.height(if (shortHero()) 10.dp else 14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = actionArrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroPrimaryActionButton(
                label = primaryActionLabel,
                icon = primaryActionIcon,
                darkTheme = IrisLiquidTheme.colors.darkTheme,
                onClick = onPrimaryAction,
            )
            Spacer(modifier = Modifier.width(10.dp))
            HeroFavoriteButton(
                isFavorite = activeSlide.isFavorite,
                onClick = onToggleFavorite,
            )
        }
    }
}

@Composable
private fun HeroCopyBlock(
    copy: HeroCopySnapshot,
    horizontalAlignment: Alignment.Horizontal,
    textAlign: TextAlign,
    wideLayout: Boolean,
) {
    Column(
        modifier = Modifier.widthIn(max = if (wideLayout) 500.dp else Dp.Unspecified),
        horizontalAlignment = horizontalAlignment,
    ) {
        HeroTitleOrLogo(
            title = copy.title,
            logoUrl = copy.logoUrl,
            textAlign = textAlign,
            wideLayout = wideLayout,
        )

        val displayMeta = remember(copy.badge, copy.categoryBadge, copy.meta) {
            deduplicateHeroMeta(copy.badge, copy.meta, copy.categoryBadge)
        }
        if (!copy.badge.isNullOrBlank() || !copy.categoryBadge.isNullOrBlank() || displayMeta.isNotBlank()) {
            Spacer(modifier = Modifier.height(7.dp))
            HeroMetaRow(badge = copy.badge, categoryBadge = copy.categoryBadge, meta = displayMeta)
        }

        if (copy.subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = copy.subtitle,
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    shadow = HeroTextShadow,
                ),
                textAlign = textAlign,
                maxLines = if (shortHero()) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroTitleOrLogo(
    title: String,
    logoUrl: String?,
    textAlign: TextAlign,
    wideLayout: Boolean,
) {
    val short = shortHero()
    val cleanLogoUrl = logoUrl?.trim()?.takeIf { it.isNotEmpty() }
    var logoFailed by remember(cleanLogoUrl) { mutableStateOf(false) }

    if (cleanLogoUrl != null && !logoFailed) {
        val context = LocalContext.current
        val request = remember(cleanLogoUrl, context) {
            buildIrisImageRequest(context, cleanLogoUrl, IrisImageUsage.Logo, HeroLogoWidthPx)
        }
        AsyncImage(
            model = request,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = if (wideLayout) Alignment.CenterStart else Alignment.Center,
            onError = { logoFailed = true },
            modifier = Modifier
                .widthIn(max = if (wideLayout) 306.dp else 260.dp)
                .heightIn(max = if (short) 74.dp else 96.dp),
        )
    } else {
        Text(
            text = title,
            style = TextStyle(
                color = Color.White,
            fontSize = discoverTitleSize(IrisLiquidTheme.metrics.viewportWidthDp),
                fontWeight = FontWeight.Bold,
            lineHeight = 1.06.em,
            letterSpacing = (-0.035).em,
                shadow = HeroTextShadow,
            ),
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroMetaRow(
    badge: String?,
    categoryBadge: String?,
    meta: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (!badge.isNullOrBlank()) {
            HeroBadgeChip(text = badge)
        }
        val cleanCategory = categoryBadge?.trim()?.takeIf { it.isNotEmpty() && !it.equals(badge?.trim(), ignoreCase = true) }
        if (cleanCategory != null) {
            HeroBadgeChip(text = cleanCategory)
        }
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    shadow = HeroTextShadow,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroBadgeChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x33000000))
            .border(1.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeroPrimaryActionButton(
    label: String,
    icon: ImageVector,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(percent = 50)
    val borderColor = if (darkTheme) Color.Transparent else Color(0x1A000000)

    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 140.dp, minHeight = 44.dp)
            .shadow(
                elevation = 10.dp,
                shape = pillShape,
                ambientColor = Color(0x55000000),
                spotColor = Color(0x55000000),
            )
            .clip(pillShape)
            .background(Color.White)
            .border(width = 1.dp, color = borderColor, shape = pillShape)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color(0xFF111111),
            modifier = Modifier.size(17.dp),
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = label,
            color = Color(0xFF111111),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeroFavoriteButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
) {
    val description = if (isFavorite) "取消收藏" else "收藏"
    LiquidGlassCircle(
        adaptiveDarkOnLight = true,
        modifier = Modifier
            .size(44.dp)
            .background(Color(0xDC242426), CircleShape)
            .semantics { contentDescription = description }
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick),
    ) {
        Icon(
            imageVector = if (isFavorite) LiquidIcons.Check else LiquidIcons.Plus,
            contentDescription = null,
            tint = if (isFavorite) HeroFavoriteActiveColor else Color.White,
            modifier = Modifier
                .align(Alignment.Center)
                .size(20.dp),
        )
    }
}

@Composable
internal fun HeroPaginationDots(
    count: Int,
    activeIndex: Int,
    darkTheme: Boolean,
    reducedMotion: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColor = if (darkTheme) Color.White else Color(0xFF1D1D1F)
    val inactiveColor = if (darkTheme) {
        Color.White.copy(alpha = 0.42f)
    } else {
        Color(0xFF1D1D1F).copy(alpha = 0.28f)
    }
    val glowColor = if (darkTheme) Color.White.copy(alpha = 0.72f) else Color(0x44000000)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(count) { i ->
            val selected = i == activeIndex
            val dotColor by animateColorAsState(
                targetValue = if (selected) activeColor else inactiveColor,
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 200),
                label = "heroDotColor",
            )
            HeroPaginationDot(selected, dotColor, glowColor) { onSelect(i) }
        }
    }
}

@Composable
private fun HeroPaginationDot(selected: Boolean, dotColor: Color, glowColor: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 25.dp, minHeight = 36.dp)
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(5.5.dp)
                .shadow(
                    elevation = if (selected) 4.dp else 0.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = glowColor,
                    spotColor = glowColor,
                )
                .clip(CircleShape)
                .background(dotColor),
        )
    }
}

@Composable
internal fun shortHero(): Boolean {
    val metrics = IrisLiquidTheme.metrics
    return metrics.isLandscape && metrics.viewportHeightDp <= 540.dp
}
