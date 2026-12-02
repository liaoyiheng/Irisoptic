package app.irisoptic.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Stage status for the 4-step optical pipeline bar. */
enum class IrisPipelineStageStatus { Pending, Active, Success, Warning, Error }

/** Single diagnostic stage rendered inside [IrisPipelineFlowBar]. */
@Immutable
data class IrisPipelineStage(
    val label: String,
    val status: IrisPipelineStageStatus = IrisPipelineStageStatus.Success,
    val detail: String? = null,
)

/** Default 4-stage pipeline matching `AvantGardePlayer.tsx` (`目录 / 解析 / 分片 / 硬解`). */
val DefaultIrisPipelineStages: List<IrisPipelineStage> = listOf(
    IrisPipelineStage(label = "目录", status = IrisPipelineStageStatus.Success),
    IrisPipelineStage(label = "解析", status = IrisPipelineStageStatus.Success),
    IrisPipelineStage(label = "分片", status = IrisPipelineStageStatus.Success),
    IrisPipelineStage(label = "硬解", status = IrisPipelineStageStatus.Success),
)

/**
 * 1:1 Compose implementation of the 4-stage optical pipeline flow bar (`目录 / 解析 / 分片 / 硬解`),
 * featuring circular status badges, stage labels, and continuous sweep-light connectors.
 */
@Composable
fun IrisPipelineFlowBar(
    stages: List<IrisPipelineStage> = DefaultIrisPipelineStages,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    cinemaStyle: Boolean = true,
    pulsing: Boolean = true,
) {
    if (stages.isEmpty()) return

    val palette = IrisTheme.palette
    val hairlineColor = if (cinemaStyle) Color.White.copy(alpha = 0.10f) else palette.line
    val hasError = stages.any { it.status == IrisPipelineStageStatus.Error }
    val hasWarning = stages.any { it.status == IrisPipelineStageStatus.Warning }
    val hasPendingOrActive = stages.any {
        it.status == IrisPipelineStageStatus.Pending || it.status == IrisPipelineStageStatus.Active
    }
    val connectorColor = when {
        hasError -> palette.err
        hasWarning -> palette.warn
        hasPendingOrActive -> palette.accent
        else -> palette.ok
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = if (compact) 10.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            stages.forEachIndexed { index, stage ->
                PipelineStageItem(
                    stage = stage,
                    compact = compact,
                    cinemaStyle = cinemaStyle,
                    modifier = Modifier.weight(1f),
                )
                if (index < stages.lastIndex) {
                    val connectorActive = pulsing &&
                        stage.status != IrisPipelineStageStatus.Pending
                    IrisPipelinePulse(
                        color = connectorColor,
                        active = connectorActive,
                        modifier = Modifier
                            .width(if (compact) 14.dp else 32.dp)
                            .height(2.dp),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor))
    }
}

@Composable
private fun PipelineStageItem(
    stage: IrisPipelineStage,
    compact: Boolean,
    cinemaStyle: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val textColor = if (cinemaStyle) Color.White else palette.tx
    val detailColor = if (cinemaStyle) Color.White.copy(alpha = 0.58f) else palette.tx3

    val (badgeColor, glyph) = when (stage.status) {
        IrisPipelineStageStatus.Success -> palette.ok to "✓"
        IrisPipelineStageStatus.Warning -> palette.warn to "!"
        IrisPipelineStageStatus.Error -> palette.err to "×"
        IrisPipelineStageStatus.Active -> palette.accent to "•"
        IrisPipelineStageStatus.Pending -> (if (cinemaStyle) Color.White.copy(alpha = 0.45f) else palette.tx3) to "·"
    }

    val badgeBg = if (stage.status == IrisPipelineStageStatus.Pending) {
        if (cinemaStyle) Color.White.copy(alpha = 0.10f) else palette.fill
    } else {
        badgeColor.copy(alpha = 0.22f)
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 20.dp else 24.dp)
                .background(badgeBg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyph,
                style = IrisTypography.micro.copy(fontWeight = FontWeight.Bold),
                color = badgeColor,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stage.label,
                style = (if (compact) IrisTypography.micro else IrisTypography.caption)
                    .copy(fontWeight = FontWeight.SemiBold),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!stage.detail.isNullOrBlank()) {
                Text(
                    text = stage.detail,
                    style = IrisTypography.micro,
                    color = detailColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
