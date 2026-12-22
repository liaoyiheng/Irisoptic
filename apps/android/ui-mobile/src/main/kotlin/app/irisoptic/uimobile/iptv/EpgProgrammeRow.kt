package app.irisoptic.uimobile.iptv

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.uimobile.live.BroadcastDot

internal fun resolveEpgTimelineSegment(isFirst: Boolean, isLast: Boolean): Pair<Boolean, Boolean> =
    !isFirst to !isLast

@Composable
internal fun EpgProgrammeRow(
    programme: IptvProgrammeUi,
    isPlayingCatchup: Boolean,
    onPlayCatchup: () -> Unit,
    isFirst: Boolean = false,
    isLast: Boolean = false,
) {
    val colors = IrisLiquidTheme.colors
    val isLive = programme.status == EpgStatus.Live
    val isPast = programme.status == EpgStatus.Past
    val canCatchup = isPast && !programme.catchupUrl.isNullOrBlank()
    val shape = RoundedCornerShape(14.dp)
    val red = Color(0xFFFF3B30)
    val titleColor = if (isPast && !isPlayingCatchup) colors.muted else colors.fg
    var expanded by rememberSaveable(programme.startAtMs) { mutableStateOf(false) }
    val surface = when {
        isLive -> Modifier.background(red.copy(alpha = .1f), shape).border(1.dp, red.copy(alpha = .38f), shape)
            .tactilePress(TactilePressScale.Row, role = Role.Button, onClick = { expanded = !expanded })
        canCatchup -> Modifier.tactilePress(TactilePressScale.Row, role = Role.Button, onClick = onPlayCatchup)
        else -> Modifier
    }
    EpgTimelineSlot(isLive, isFirst, isLast) {
        Column(
            Modifier.fillMaxWidth().clip(shape).then(surface).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (programme.timeRangeLabel.isNotBlank()) {
                    Text(
                        text = programme.timeRangeLabel,
                        color = if (isLive) red else colors.muted,
                        fontSize = 12.sp,
                        fontWeight = if (isLive || isPlayingCatchup) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                when {
                    isPlayingCatchup -> CatchupSlotBadge(label = "回看中", highlighted = true, onClick = onPlayCatchup)
                    isLive -> LivePillBadge()
                    canCatchup -> CatchupSlotBadge(label = "回看", highlighted = false, onClick = onPlayCatchup)
                    isPast -> Text("已播出", color = colors.muted.copy(alpha = 0.75f), fontSize = 11.sp)
                    else -> Text("即将播出", color = colors.muted, fontSize = 11.sp)
                }
            }
            Text(
                text = programme.title,
                color = titleColor,
                fontSize = 14.5.sp,
                fontWeight = if (isLive || isPlayingCatchup) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (isLive && programme.progress != null) {
                LiquidProgressBar(progress = programme.progress, activeColor = red, height = 4.dp)
            }
            if (isLive && expanded) {
                Text(programme.description?.takeIf { it.isNotBlank() } ?: "暂无节目简介",
                    color = colors.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

@Composable
private fun CatchupSlotBadge(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Text(
        text = label,
        color = if (highlighted) Color.White else colors.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (highlighted) colors.accent else colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(percent = 50))
            .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun EpgTimelineSlot(live: Boolean, isFirst: Boolean, isLast: Boolean, content: @Composable () -> Unit) {
    val line = IrisLiquidTheme.colors.hairline
    val muted = IrisLiquidTheme.colors.muted
    val (drawTop, drawBottom) = resolveEpgTimelineSegment(isFirst, isLast)
    val haloAlpha = if (live && !IrisLiquidTheme.config.reducedMotion) {
        rememberInfiniteTransition(label = "epgLiveDot").animateFloat(
            initialValue = 0.28f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
            label = "epgLiveHalo",
        ).value
    } else if (live) 0.4f else 0f

    Row(Modifier.fillMaxWidth().drawBehind {
        val x = 5.dp.toPx()
        val dotCenterY = 23.5.dp.toPx().coerceAtMost(size.height)
        val stroke = 1.dp.toPx()
        if (drawTop) drawLine(line, Offset(x, 0f), Offset(x, dotCenterY), strokeWidth = stroke)
        if (drawBottom) drawLine(line, Offset(x, dotCenterY), Offset(x, size.height), strokeWidth = stroke)
    }) {
        Box(Modifier.width(10.dp).padding(top = 18.dp), contentAlignment = Alignment.Center) {
            if (live) {
                Box(
                    Modifier
                        .size(11.dp)
                        .background(Color(0xFFFF3B30).copy(alpha = haloAlpha * 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    BroadcastDot(5.dp)
                }
            } else {
                Box(Modifier.padding(top = 3.dp).size(5.dp).background(muted, CircleShape))
            }
        }
        Box(Modifier.weight(1f).padding(start = 8.dp, bottom = 6.dp)) { content() }
    }
}
