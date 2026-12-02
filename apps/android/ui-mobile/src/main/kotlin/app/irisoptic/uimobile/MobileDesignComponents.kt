package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import uniffi.iris_ffi.FfiFavoriteRecord
import uniffi.iris_ffi.FfiMediaCard

/** Optical Prism rounded-square crystal icon matching prototype `icon_dark`/`icon_light`. */
@Composable
internal fun IrisCrystalIcon(
    size: Dp = 28.dp,
    cornerRadius: Dp = 7.dp,
    cinemaDark: Boolean = IrisTheme.palette == IrisDarkPalette,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val prismBrush = IrisTheme.prismBrush
    val shape = RoundedCornerShape(cornerRadius)
    val bg = if (cinemaDark) Color(0xFF0E1018) else Color.White
    val border = if (cinemaDark) Color.White.copy(alpha = 0.22f) else palette.line2

    Box(
        modifier = modifier.size(size).clip(shape).background(bg).border(1.dp, border, shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(size * 0.2f)) {
            val r = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val stroke = r * 0.34f
            drawCircle(
                brush = Brush.sweepGradient(
                    0f to palette.prismStart,
                    0.35f to palette.prismMid,
                    0.70f to palette.prismEnd,
                    1f to palette.prismStart,
                    center = center,
                ),
                radius = r - stroke / 2f,
                center = center,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawCircle(brush = prismBrush, radius = r * 0.24f, center = center)
        }
    }
}

@Composable
internal fun MobileCinemaStage(
    candidates: List<FfiMediaCard>,
    categories: List<Pair<String, String>>,
    selectedCategoryId: String?,
    onSelectCategory: (String) -> Unit,
    siteName: String,
    siteHealthy: Boolean,
    onOpenSourceSheet: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenItem: (FfiMediaCard) -> Unit,
    onSearchItem: (FfiMediaCard) -> Unit,
    kenBurnsPaused: Boolean,
    darkTheme: Boolean = true,
    onToggleTheme: () -> Unit = {},
    categoryHint: String? = null,
    favorites: List<FfiFavoriteRecord> = emptyList(),
    onToggleFavoriteHero: ((FfiMediaCard) -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val hero = candidates.firstOrNull { cinemaMediaKey(it) == focusedKey } ?: candidates.firstOrNull()
    val heroFavorite = remember(hero, favorites) {
        hero != null && favorites.any {
            it.mediaKey == hero.mediaKey ||
                (it.mediaKey.siteKey == hero.mediaKey.siteKey && it.mediaKey.itemId == hero.mediaKey.itemId)
        }
    }

    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val heroHeight = if (hero != null) 366.dp else statusInset + 116.dp

    Box(Modifier.fillMaxWidth().height(heroHeight).background(palette.bg)) {
        IrisCrossfadeBackdrop(
            src = hero?.backdropUrl?.takeIf(String::isNotBlank) ?: hero?.posterUrl,
            ambientHue = hero?.let { archivalToneColor(it.title.hashCode()) } ?: Color.Transparent,
            kenBurns = hero != null,
            kenBurnsPaused = kenBurnsPaused,
            modifier = Modifier.matchParentSize(),
        )
        IrisStageVeil(variant = IrisStageVeilVariant.CinemaPhone, modifier = Modifier.matchParentSize())

        Column(
            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = statusInset + 8.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MobileHeroTopBar(siteName, siteHealthy, darkTheme, onToggleTheme, onOpenSearch, onOpenSourceSheet)
                if (categories.isNotEmpty()) {
                    MobileHeroCategoryStrip(categories, selectedCategoryId, onSelectCategory)
                }
            }
            if (hero != null) {
                MobileHeroLowerBlock(
                    candidates = candidates,
                    hero = hero,
                    categoryHint = categoryHint,
                    heroFavorite = heroFavorite,
                    onSelectHero = { focusedKey = cinemaMediaKey(it) },
                    onInspect = { onOpenItem(hero) },
                    onSearch = { onSearchItem(hero) },
                    onToggleFavorite = { onToggleFavoriteHero?.invoke(hero) ?: onOpenItem(hero) },
                )
            }
        }
    }
}

private fun cinemaMediaKey(card: FfiMediaCard): String = with(card.mediaKey) { "$configId:$siteKey:$itemId" }

@Composable
private fun MobileHeroTopBar(
    siteName: String,
    siteHealthy: Boolean,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSourceSheet: () -> Unit,
) {
    val palette = IrisTheme.palette
    val reducedMotion = rememberReducedMotion()
    val themeInteractions = remember { MutableInteractionSource() }
    val searchInteractions = remember { MutableInteractionSource() }
    val siteInteractions = remember { MutableInteractionSource() }
    val iconRotation = remember { Animatable(0f) }

    LaunchedEffect(darkTheme) {
        if (reducedMotion) {
            iconRotation.snapTo(0f)
        } else {
            iconRotation.snapTo(-24f)
            iconRotation.animateTo(0f, IrisMotion.tween(200))
        }
    }

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IrisCrystalIcon(size = 28.dp, cornerRadius = 7.dp, cinemaDark = true)
            Text("Irisoptic", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.heading)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .pressScale(themeInteractions, pressedScale = 0.94f)
                    .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clip(CircleShape)
                    .clickable(themeInteractions, indication = null, role = Role.Button, onClick = onToggleTheme)
                    .semantics { contentDescription = if (darkTheme) "切换为浅色主题" else "切换为深色主题" },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = darkTheme,
                    transitionSpec = {
                        if (reducedMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(IrisMotion.tween(200)) + scaleIn(initialScale = 0.8f, animationSpec = IrisMotion.tween(200))) togetherWith
                                fadeOut(IrisMotion.tween(120))
                        }
                    },
                    label = "heroThemeIcon",
                ) { isDarkMode ->
                    Icon(
                        imageVector = if (isDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(17.dp)
                            .graphicsLayer { rotationZ = iconRotation.value },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .pressScale(searchInteractions, pressedScale = 0.94f)
                    .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clip(CircleShape)
                    .clickable(searchInteractions, indication = null, role = Role.Button, onClick = onOpenSearch)
                    .semantics { contentDescription = "搜索片源" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            }
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .widthIn(max = 116.dp)
                    .pressScale(siteInteractions, pressedScale = 0.96f)
                    .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clip(CircleShape)
                    .clickable(siteInteractions, indication = null, role = Role.Button, onClick = onOpenSourceSheet)
                    .padding(horizontal = 12.dp)
                    .semantics { contentDescription = "切换多仓与站源" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).background(if (siteHealthy) palette.ok else palette.warn, CircleShape))
                Text(siteName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MobileHeroCategoryStrip(
    categories: List<Pair<String, String>>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    val reduced = rememberReducedMotion()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .irisGlass(IrisGlassVariant.Cinema, CircleShape)
            .clip(CircleShape)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        categories.forEach { (id, label) ->
            val active = id == selectedId
            val interactions = remember { MutableInteractionSource() }
            val indicatorScale by animateFloatAsState(
                targetValue = if (active) 1f else 0f,
                animationSpec = IrisMotion.springPill(reduced),
                label = "heroCatIndicatorScale",
            )
            Box(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .fillMaxHeight()
                    .clickable(interactions, indication = null, role = Role.Tab) { onSelect(id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.70f),
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
                if (indicatorScale > 0.01f) {
                    IrisPrismUnderline(
                        height = 2.5.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .graphicsLayer { scaleX = indicatorScale; alpha = indicatorScale },
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileHeroLowerBlock(
    candidates: List<FfiMediaCard>,
    hero: FfiMediaCard,
    categoryHint: String?,
    heroFavorite: Boolean,
    onSelectHero: (FfiMediaCard) -> Unit,
    onInspect: () -> Unit,
    onSearch: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val rise = with(LocalDensity.current) { 6.dp.roundToPx() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            AnimatedContent(
                targetState = hero,
                modifier = Modifier.weight(1f),
                contentKey = { it.mediaKey },
                transitionSpec = {
                    (fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { rise }) togetherWith
                        fadeOut(IrisMotion.fast(reduced))
                },
                label = "heroInfo",
            ) { target ->
                val meta = listOfNotNull(
                    target.remarks?.trim()?.takeIf(String::isNotEmpty),
                    target.year?.trim()?.takeIf(String::isNotEmpty),
                    categoryHint?.trim()?.takeIf(String::isNotEmpty),
                ).distinct().joinToString(" · ")

                Column {
                    Text(
                        text = target.title,
                        color = Color.White,
                        fontSize = 26.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.025).em,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = LocalTextStyle.current.copy(
                            shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 3f), 14f),
                        ),
                    )
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            modifier = Modifier.padding(top = 2.dp),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.5.sp,
                            style = LocalTextStyle.current.merge(TabularNums),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            IrisCinemaButton(
                onClick = onInspect,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                tvFocusRing = false,
                modifier = Modifier.height(42.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("查看详情", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        MobileHeroUtilityRow(candidates, hero, heroFavorite, onSelectHero, onSearch, onToggleFavorite)
    }
}

@Composable
private fun MobileHeroUtilityRow(
    candidates: List<FfiMediaCard>,
    hero: FfiMediaCard,
    heroFavorite: Boolean,
    onSelectHero: (FfiMediaCard) -> Unit,
    onSearch: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            candidates.forEach { card ->
                val active = card.mediaKey == hero.mediaKey
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 20.dp else 6.dp,
                    animationSpec = IrisMotion.medium(reduced),
                    label = "heroDotWidth",
                )
                val dotInteractions = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(width = dotWidth, height = 6.dp)
                        .clip(CircleShape)
                        .then(if (active) Modifier.background(IrisTheme.prismBrush) else Modifier.background(Color.White.copy(alpha = 0.42f)))
                        .clickable(dotInteractions, indication = null, role = Role.Tab) { onSelectHero(card) }
                        .semantics { contentDescription = "切换到 ${card.title}" },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val searchInteractions = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .pressScale(searchInteractions, pressedScale = 0.95f)
                    .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clip(CircleShape)
                    .clickable(searchInteractions, indication = null, role = Role.Button, onClick = onSearch)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(14.dp), tint = palette.cinemaAccent)
                Text("全站检索", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            val favInteractions = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .pressScale(favInteractions, pressedScale = 0.94f)
                    .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clip(CircleShape)
                    .clickable(favInteractions, indication = null, role = Role.Button, onClick = onToggleFavorite)
                    .semantics { contentDescription = if (heroFavorite) "移出片单" else "加入片单" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (heroFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    tint = if (heroFavorite) palette.cinemaAccent else Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
fun MobileSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceWell)
            .border(1.dp, palette.line, RoundedCornerShape(10.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) palette.bgElev else Color.Transparent)
                    .clickable { onSelect(idx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) palette.tx else palette.tx2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun MobileGroupCaption(text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.tx3)
        if (!trailing.isNullOrBlank()) Text(trailing, fontSize = 12.sp, color = palette.tx3)
    }
}

@Composable
fun MobileGroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Surface, shape)
            .clip(shape),
        content = content,
    )
}

@Composable
fun MobileGroupRow(
    title: String,
    subtitle: String? = null,
    valueText: String? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, fontSize = 12.sp, color = palette.tx3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!valueText.isNullOrBlank()) Text(valueText, fontSize = 13.sp, color = palette.tx2)
            trailing?.invoke()
        }
        if (showDivider) HorizontalDivider(thickness = 1.dp, color = palette.line)
    }
}

@Composable
fun MobileChipButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = CircleShape,
        color = if (selected) palette.accentSoft else palette.bgElev,
        border = BorderStroke(1.dp, if (selected) palette.accentLine else palette.line),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.accent else palette.tx2,
            maxLines = 1,
        )
    }
}

/** Adaptive primary pill button matching prototype `.btn-primary-ui` (`--thumb-bg` / `--thumb-ink`). */
@Composable
internal fun MobilePrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressScale(interactions, hoverScale = 1.02f, pressedScale = 0.97f)
            .clip(CircleShape)
            .background(palette.priBg, CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides palette.priTx,
            LocalTextStyle provides IrisTypography.label.copy(color = palette.priTx, fontWeight = FontWeight.SemiBold),
        ) {
            content()
        }
    }
}

/** Adaptive secondary pill button matching prototype `.btn-ui-subtle` (`--surface-elevated` + `--hairline-strong`). */
@Composable
internal fun MobileSubtleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressScale(interactions, hoverScale = 1.02f, pressedScale = 0.97f)
            .clip(CircleShape)
            .background(palette.bgElev, CircleShape)
            .border(1.dp, palette.line2, CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else 0.45f)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides palette.tx,
            LocalTextStyle provides IrisTypography.label.copy(color = palette.tx, fontWeight = FontWeight.Medium),
        ) {
            content()
        }
    }
}

fun archivalToneColor(toneIndex: Int): Color = when (Math.floorMod(toneIndex, 6)) {
    0 -> Color(0xFF14161D)
    1 -> Color(0xFF121822)
    2 -> Color(0xFF181820)
    3 -> Color(0xFF131B20)
    4 -> Color(0xFF1A1722)
    else -> Color(0xFF141A19)
}
