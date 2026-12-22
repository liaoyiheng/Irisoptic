package app.irisoptic.uimobile.version

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

@Composable
internal fun VersionStatusBanners(
    pendingLaunch: PendingVersionLaunch?,
    launchErrorMessage: String?,
    canSwitchLine: Boolean,
    onRetry: (() -> Unit)?,
    onOpenSources: () -> Unit,
    onDismissError: () -> Unit,
) {
    if (pendingLaunch != null) {
        Spacer(modifier = Modifier.height(10.dp))
        VersionResolvingBanner(
            title = pendingLaunch.title,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    } else if (!launchErrorMessage.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(10.dp))
        VersionLaunchErrorBanner(
            message = launchErrorMessage,
            canSwitchLine = canSwitchLine,
            onRetry = onRetry,
            onOpenSources = onOpenSources,
            onDismiss = onDismissError,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}

@Composable
internal fun VersionResolvingBanner(
    title: String,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "正在解析：$title",
                color = colors.fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            VersionResolvingProgressLine()
        }
    }
}

@Composable
internal fun VersionResolvingProgressLine() {
    val colors = IrisLiquidTheme.colors
    val progress = if (IrisLiquidTheme.config.reducedMotion) {
        0.6f
    } else {
        val transition = rememberInfiniteTransition(label = "versionResolveProgress")
        transition.animateFloat(
            initialValue = 0.18f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "versionResolveFraction",
        ).value
    }
    LiquidProgressBar(
        progress = progress,
        bufferedProgress = 1f,
        trackColor = colors.hairline,
        height = 3.dp,
    )
}

@Composable
internal fun VersionLaunchErrorBanner(
    message: String,
    canSwitchLine: Boolean,
    onRetry: (() -> Unit)?,
    onOpenSources: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "播放解析失败",
                color = colors.fg,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (canSwitchLine && onRetry != null) "$message（可重试、切换下方线路或重新搜源）" else message,
                color = colors.muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRetry != null) {
                    VersionBannerPill(label = "重试", accent = true, onClick = onRetry)
                }
                VersionBannerPill(label = "重新搜源", accent = false, onClick = onOpenSources)
                VersionBannerPill(label = "知道了", accent = false, muted = true, onClick = onDismiss)
            }
        }
    }
}

@Composable
internal fun VersionPanAuthBanner(
    auth: VersionPanAuthUi,
    onOpenPanSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "需要授权「${auth.panName}」",
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = auth.message,
                color = colors.muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            VersionBannerPill(label = "前往网盘授权", accent = true, onClick = onOpenPanSettings)
        }
    }
}

@Composable
internal fun VersionUnavailableCard(
    reason: VersionUnavailableReason,
    onOpenSources: () -> Unit,
    onOpenPackSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = reason.title,
            color = colors.fg,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = reason.description,
            color = colors.muted,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (reason.canRetry && onRetry != null) {
                VersionBannerPill(label = "重试", accent = true, onClick = onRetry)
            }
            VersionBannerPill(label = "重新搜源", accent = !reason.canRetry || onRetry == null, onClick = onOpenSources)
            VersionBannerPill(label = "片源设置", accent = false, onClick = onOpenPackSettings)
        }
    }
}

@Composable
private fun VersionBannerPill(
    label: String,
    accent: Boolean,
    onClick: () -> Unit,
    muted: Boolean = false,
) {
    val colors = IrisLiquidTheme.colors
    LiquidGlassPill(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .tactilePress(role = Role.Button, onClick = onClick),
    ) {
        Text(
            text = label,
            color = when {
                accent -> colors.accent
                muted -> colors.muted
                else -> colors.fg
            },
            fontSize = 13.sp,
            fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}
