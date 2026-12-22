package app.irisoptic.designsystem.liquid.components.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

enum class StatusKind {
    Loading,
    Empty,
    Error,
    Content,
}

internal data class StatusCardStyle(
    val useCardContainer: Boolean,
    val cornerRadiusDp: Float,
    val horizontalPaddingDp: Float,
    val verticalPaddingDp: Float,
    val hasBorder: Boolean,
)

internal fun resolveStatusCardStyle(useCardContainer: Boolean): StatusCardStyle =
    if (useCardContainer) {
        StatusCardStyle(
            useCardContainer = true,
            cornerRadiusDp = 24f,
            horizontalPaddingDp = 20f,
            verticalPaddingDp = 28f,
            hasBorder = true,
        )
    } else {
        StatusCardStyle(
            useCardContainer = false,
            cornerRadiusDp = 0f,
            horizontalPaddingDp = 0f,
            verticalPaddingDp = 36f,
            hasBorder = false,
        )
    }

/**
 * Centered empty-state panel with an accent icon medallion, optional rounded card container, and optional pill CTA.
 */
@Composable
fun LiquidEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: ImageVector = LiquidIcons.Sparkles,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    useCardContainer: Boolean = true,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    StatusStatePanel(
        title = title,
        description = description,
        icon = icon,
        iconTint = colors.accent,
        actionLabel = actionLabel,
        actionIcon = null,
        onAction = onAction,
        useCardContainer = useCardContainer,
        pageMargin = metrics.pageMargin,
        modifier = modifier,
    )
}

/**
 * Centered error-state panel with a retry action pill and optional rounded card container.
 */
@Composable
fun LiquidErrorState(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    retryLabel: String = "重试",
    onRetry: (() -> Unit)? = null,
    useCardContainer: Boolean = true,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    StatusStatePanel(
        title = title,
        description = description,
        icon = LiquidIcons.Refresh,
        iconTint = colors.accent,
        actionLabel = retryLabel,
        actionIcon = LiquidIcons.Refresh,
        onAction = onRetry,
        useCardContainer = useCardContainer,
        pageMargin = metrics.pageMargin,
        modifier = modifier,
    )
}

@Composable
private fun StatusStatePanel(
    title: String,
    description: String?,
    icon: ImageVector,
    iconTint: Color,
    actionLabel: String?,
    actionIcon: ImageVector?,
    onAction: (() -> Unit)?,
    useCardContainer: Boolean,
    pageMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val style = resolveStatusCardStyle(useCardContainer)
    val cardModifier = if (style.useCardContainer) {
        val cardShape = RoundedCornerShape(style.cornerRadiusDp.dp)
        modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.grouped, cardShape)
            .border(1.dp, colors.hairline, cardShape)
            .padding(horizontal = style.horizontalPaddingDp.dp, vertical = style.verticalPaddingDp.dp)
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = pageMargin, vertical = style.verticalPaddingDp.dp)
    }

    Column(
        modifier = cardModifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LiquidGlassCircle(modifier = Modifier.size(56.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.align(Alignment.Center).size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            color = colors.fg,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (!description.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                color = colors.muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(modifier = Modifier.height(18.dp))
            StatusActionPill(
                label = actionLabel,
                actionIcon = actionIcon,
                minTouchTarget = metrics.minTouchTarget,
                onClick = onAction,
            )
        }
    }
}

@Composable
private fun StatusActionPill(
    label: String,
    actionIcon: ImageVector?,
    minTouchTarget: Dp,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassPill(
        modifier = Modifier
            .defaultMinSize(minWidth = 112.dp, minHeight = minTouchTarget)
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (actionIcon != null) {
                Icon(
                    imageVector = actionIcon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                color = colors.fg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

internal data class StatusRenderPlan(
    val activeKind: StatusKind,
    val showLoading: Boolean,
    val showEmpty: Boolean,
    val showError: Boolean,
    val showContent: Boolean,
    val requiresOpaqueBackground: Boolean,
)

internal fun resolveStatusRenderPlan(kind: StatusKind): StatusRenderPlan = StatusRenderPlan(
    activeKind = kind,
    showLoading = kind == StatusKind.Loading,
    showEmpty = kind == StatusKind.Empty,
    showError = kind == StatusKind.Error,
    showContent = kind == StatusKind.Content,
    requiresOpaqueBackground = kind != StatusKind.Content,
)

/**
 * Unified four-state shell rendering Loading / Empty / Error / Content mutually exclusively
 * with an opaque background on non-content states to prevent translucent skeleton ghosting.
 */
@Composable
fun StatusView(
    kind: StatusKind,
    modifier: Modifier = Modifier,
    loadingContent: @Composable () -> Unit = { LiquidShelfSkeleton(aspect = PosterAspect.Portrait) },
    emptyContent: @Composable () -> Unit = { LiquidEmptyState(title = "暂无内容") },
    errorContent: @Composable () -> Unit = { LiquidErrorState(title = "加载失败") },
    content: @Composable () -> Unit,
) {
    val plan = resolveStatusRenderPlan(kind)
    val bgColor = IrisLiquidTheme.colors.bg
    val containerModifier = if (plan.requiresOpaqueBackground) {
        modifier.background(bgColor)
    } else {
        modifier
    }

    Box(modifier = containerModifier) {
        when (plan.activeKind) {
            StatusKind.Loading -> ProvideLiquidSkeletonPhase(loadingContent)
            StatusKind.Empty -> emptyContent()
            StatusKind.Error -> errorContent()
            StatusKind.Content -> content()
        }
    }
}
