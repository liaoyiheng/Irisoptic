package app.irisoptic.uimobile.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.nav.SubPageTopBar
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

/**
 * Uses [SubPageTopBar] on wide layouts and centers the section title on compact screens
 * (`B-ST-01` prototype `.ui-sub-header h1` parity).
 */
@Composable
internal fun SettingsTopBar(
    isWide: Boolean,
    title: String,
    onBack: () -> Unit,
    scrolled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (isWide) {
        SubPageTopBar(title = title, onBack = onBack, scrolled = scrolled, modifier = modifier)
        return
    }
    SettingsCompactCenteredTopBar(title = title, onBack = onBack, scrolled = scrolled, modifier = modifier)
}

@Composable
private fun SettingsCompactCenteredTopBar(
    title: String,
    onBack: () -> Unit,
    scrolled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val hairlineAlpha by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(220),
        label = "settingsCompactHairlineAlpha",
    )
    Box(modifier = modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures {} }) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to colors.bg.copy(alpha = 0.88f),
                        0.55f to colors.bg.copy(alpha = 0.50f),
                        1.0f to Color.Transparent,
                    ),
                ),
        ) {
            if (hairlineAlpha > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(colors.hairline.copy(alpha = hairlineAlpha)),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(
                    horizontal = metrics.pageMargin,
                    vertical = if (metrics.isCompactHeightLandscape) 4.dp else 10.dp,
                ),
        ) {
            LiquidGlassCircle(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(44.dp)
                    .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "返回" },
            ) {
                Icon(
                    imageVector = LiquidIcons.Back,
                    contentDescription = null,
                    tint = colors.fg,
                    modifier = Modifier.align(Alignment.Center).size(20.dp),
                )
            }
            Text(
                text = title,
                color = colors.fg,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 56.dp),
            )
        }
    }
}

@Composable
internal fun WideSettingsNavSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(28.dp)
    val shadowTint = if (colors.darkTheme) {
        Color.Black.copy(alpha = 0.42f)
    } else {
        Color.Black.copy(alpha = 0.14f)
    }
    val surfaceFill = colors.grouped.copy(alpha = if (colors.darkTheme) 0.72f else 0.89f)
    LiquidGlassSurface(
        isSheet = true,
        shape = shape,
        modifier = modifier.shadow(elevation = 16.dp, shape = shape, ambientColor = shadowTint, spotColor = shadowTint),
    ) {
        Box(
            modifier = Modifier
                .background(surfaceFill, shape)
                .border(1.dp, colors.hairline, shape),
        ) {
            content()
        }
    }
}
