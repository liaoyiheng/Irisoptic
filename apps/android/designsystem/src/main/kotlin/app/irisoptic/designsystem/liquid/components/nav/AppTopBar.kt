package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LocalLightChromeGlass
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlin.math.max

private const val RootHeroMinThresholdDp: Float = 64f
private const val RootHeroWideOffsetDp: Float = 104f
private const val RootHeroCompactOffsetDp: Float = 124f
private const val DetailHeroMinThresholdDp: Float = 120f
private const val CollectionHeroMinThresholdDp: Float = 100f
private const val SubHeroOffsetDp: Float = 84f
private const val EmptyHeroThresholdDp: Float = 16f
private const val TopBarTransitionMs: Int = 220

/**
 * Pure threshold resolver for root Discover/Live Hero pages (`shell.mjs:372`):
 * `scrollOffsetDp >= max(64, heroHeightDp - (if (isWideScreen) 104 else 124))`.
 */
fun resolveTopBarScrolled(
    scrollOffsetDp: Float,
    heroHeightDp: Float,
    isWideScreen: Boolean,
): Boolean {
    val offset = if (isWideScreen) RootHeroWideOffsetDp else RootHeroCompactOffsetDp
    val threshold = max(RootHeroMinThresholdDp, heroHeightDp - offset)
    return scrollOffsetDp >= threshold
}

/**
 * Pure threshold resolver for Detail page Hero (`detail.mjs:482`):
 * `threshold = if (isEmpty) 16 else max(120, heroHeightDp - 84)`.
 */
fun resolveDetailTopBarScrolled(
    scrollOffsetDp: Float,
    heroHeightDp: Float,
    isEmpty: Boolean = false,
): Boolean {
    val threshold = if (isEmpty) EmptyHeroThresholdDp else max(DetailHeroMinThresholdDp, heroHeightDp - SubHeroOffsetDp)
    return scrollOffsetDp >= threshold
}

/**
 * Pure threshold resolver for Collection detail Hero (`related.mjs:142`):
 * `threshold = if (hasHero) max(100, heroHeightDp - 84) else 16`.
 */
fun resolveCollectionTopBarScrolled(
    scrollOffsetDp: Float,
    heroHeightDp: Float,
    hasHero: Boolean = true,
): Boolean {
    val threshold = if (hasHero) max(CollectionHeroMinThresholdDp, heroHeightDp - SubHeroOffsetDp) else EmptyHeroThresholdDp
    return scrollOffsetDp >= threshold
}

/**
 * Root-page top bar with Hero immersive transparency and scrolled micro-glass edge fade-in.
 */
@Composable
fun AppTopBar(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    scrolled: Boolean = false,
    overHero: Boolean = true,
    leadingActions: (@Composable RowScope.() -> Unit)? = null,
    centerContent: (@Composable BoxScope.() -> Unit)? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    val appearance = resolveTopBarAppearance(overHero, scrolled, colors.darkTheme)
    val isHeroImmersive = appearance.overHero
    val adaptiveDark = appearance.adaptiveDark
    val showBackdrop = !isHeroImmersive

    val foregroundColor by animateColorAsState(
        targetValue = if (isHeroImmersive) Color.White else colors.fg,
        animationSpec = tween(TopBarTransitionMs),
        label = "appTopBarFg",
    )
    val edgeAlpha by animateFloatAsState(
        targetValue = if (showBackdrop) 1f else 0f,
        animationSpec = tween(TopBarTransitionMs),
        label = "appTopBarEdgeAlpha",
    )

    Box(modifier = modifier.fillMaxWidth()) {
        TopBarScrollEdgeBackdrop(
            alpha = edgeAlpha,
            hairlineAlpha = 0f,
            modifier = Modifier.fillMaxWidth(),
        )
        CompositionLocalProvider(
            LocalContentColor provides foregroundColor,
            LocalTopBarAppearance provides appearance,
            LocalLightChromeGlass provides appearance.lightGlass,
        ) {
            AppTopBarRow(
                title = title,
                foregroundColor = foregroundColor,
                adaptiveDark = adaptiveDark,
                overHero = isHeroImmersive,
                onOpenSettings = onOpenSettings,
                leadingActions = leadingActions,
                centerContent = centerContent,
                trailingActions = trailingActions,
            )
        }
    }
}

@Composable
private fun AppTopBarRow(
    title: String?,
    foregroundColor: Color,
    adaptiveDark: Boolean,
    overHero: Boolean,
    onOpenSettings: () -> Unit,
    leadingActions: (@Composable RowScope.() -> Unit)?,
    centerContent: (@Composable BoxScope.() -> Unit)?,
    trailingActions: (@Composable RowScope.() -> Unit)?,
) {
    val short = IrisLiquidTheme.metrics.isCompactHeightLandscape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures {} }
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = if (short) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (centerContent != null) {
            if (leadingActions != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = leadingActions,
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = if (leadingActions != null) Alignment.Center else Alignment.CenterStart,
            ) {
                centerContent()
            }
        } else {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (leadingActions != null) leadingActions()
                TopBarTitle(title, foregroundColor)
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (trailingActions != null) trailingActions()
            BrandSettingsButton(
                overHero = overHero,
                adaptiveDarkOnLight = adaptiveDark,
                tint = foregroundColor,
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun TopBarTitle(title: String?, foreground: Color) {
    if (title.isNullOrBlank()) return
    Text(
        text = title,
        color = foreground,
        fontSize = if (IrisLiquidTheme.metrics.isCompactHeightLandscape) 20.sp else 25.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Sub-page top bar with an adaptive circular back button, title, and optional trailing actions.
 */
@Composable
fun SubPageTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scrolled: Boolean = false,
    overHero: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val isHeroImmersive = overHero && !scrolled
    val adaptiveDark = isHeroImmersive && !colors.darkTheme
    val showBackdrop = !isHeroImmersive

    val foregroundColor by animateColorAsState(
        targetValue = if (isHeroImmersive) Color.White else colors.fg,
        animationSpec = tween(TopBarTransitionMs),
        label = "subTopBarFg",
    )
    val edgeAlpha by animateFloatAsState(
        targetValue = if (showBackdrop) 1f else 0f,
        animationSpec = tween(TopBarTransitionMs),
        label = "subTopBarEdgeAlpha",
    )
    val hairlineAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(TopBarTransitionMs),
        label = "subTopBarHairlineAlpha",
    )

    val sidebarInset = LocalSidebarContentInsetDp.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        TopBarScrollEdgeBackdrop(
            alpha = edgeAlpha,
            hairlineAlpha = hairlineAlpha,
            solidHeader = true,
            modifier = Modifier.matchParentSize(),
        )
        CompositionLocalProvider(LocalContentColor provides foregroundColor) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(
                        start = metrics.pageMargin + sidebarInset,
                        end = metrics.pageMargin,
                        top = if (metrics.isCompactHeightLandscape) 4.dp else 10.dp,
                        bottom = if (metrics.isCompactHeightLandscape) 4.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SubPageBackButton(isHeroImmersive, adaptiveDark, foregroundColor, onBack)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = title,
                    color = foregroundColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = actions,
                )
            }
        }
    }
}

@Composable
private fun SubPageBackButton(overHero: Boolean, adaptiveDark: Boolean, tint: Color, onBack: () -> Unit) {
    TopBarCircle(
        overHero = overHero,
        adaptiveDarkOnLight = adaptiveDark,
        modifier = Modifier
            .size(if (IrisLiquidTheme.metrics.isWideLayout) 40.dp else 44.dp)
            .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onBack)
            .semantics { contentDescription = "返回" },
    ) {
        Icon(LiquidIcons.Back, null, Modifier.align(Alignment.Center).size(20.dp), tint)
    }
}

@Composable
private fun BrandSettingsButton(
    overHero: Boolean,
    adaptiveDarkOnLight: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    TopBarCircle(
        overHero = overHero,
        adaptiveDarkOnLight = adaptiveDarkOnLight,
        modifier = Modifier
            .size(if (IrisLiquidTheme.metrics.isWideLayout) 40.dp else 44.dp)
            .tactilePress(
                scale = TactilePressScale.Icon,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = "设置" },
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = LiquidIcons.BrandMark,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun TopBarScrollEdgeBackdrop(
    alpha: Float,
    hairlineAlpha: Float,
    modifier: Modifier = Modifier,
    solidHeader: Boolean = false,
) {
    if (alpha <= 0.01f) return
    val colors = IrisLiquidTheme.colors
    val brush = if (solidHeader) {
        Brush.verticalGradient(
            0.0f to colors.bg.copy(alpha = 0.96f * alpha),
            0.84f to colors.bg.copy(alpha = 0.95f * alpha),
            1.0f to colors.bg.copy(alpha = 0.92f * alpha),
        )
    } else {
        Brush.verticalGradient(
            *topEdgeStops.map { (position, opacity) ->
                position to colors.bg.copy(alpha = opacity * alpha)
            }.toTypedArray(),
        )
    }

    // Draw behind the status inset too, otherwise the first opaque stop cuts across artwork.
    Box(modifier = modifier.background(brush)) {
        if (!solidHeader) Spacer(Modifier.statusBarsPadding().height(96.dp))
        if (hairlineAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline.copy(alpha = colors.hairline.alpha * hairlineAlpha)),
            )
        }
    }
}

@Composable
internal fun TopBarCircle(
    overHero: Boolean,
    adaptiveDarkOnLight: Boolean,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassCircle(modifier, overHero && adaptiveDarkOnLight, content = content)
}
