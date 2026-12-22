package app.irisoptic.uimobile.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

internal fun cinemaDrawerWidth(width: Dp): Dp? =
    if (width >= 760.dp) minOf(390.dp, width * 0.44f) else null

internal fun singleRowCinemaDock(width: Dp, height: Dp) =
    width >= 620.dp && width > height && height <= 520.dp

internal fun resolveCinemaEdgePaddingDp(viewportWidthDp: Float): Float =
    (viewportWidthDp * 0.03f).coerceIn(12f, 36f)

internal fun theaterPanelWidth(width: Dp, height: Dp): Dp? = when {
    width < 960.dp && width > height && height <= 540.dp -> minOf(300.dp, width * .4f)
    width >= 960.dp -> (width * .25f).coerceIn(260.dp, 320.dp)
    else -> null
}

internal class CinemaDrawer(val width: Dp?) {
    val docked = width != null
    val alignment = if (docked) Alignment.CenterEnd else Alignment.BottomCenter
    val shape = if (docked) RoundedCornerShape(26.dp)
        else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val frame = if (width != null) Modifier.padding(14.dp).width(width).fillMaxHeight()
        else Modifier.fillMaxWidth().heightIn(max = 540.dp)
}

@Composable
internal fun cinemaDrawer() = CinemaDrawer(cinemaDrawerWidth(IrisLiquidTheme.metrics.viewportWidthDp))

@Composable
internal fun Modifier.cinemaTopInset() = if (cinemaDrawer().docked) statusBarsPadding() else this

@Composable
internal fun CinemaDockContent(timeline: @Composable () -> Unit, actions: @Composable () -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    if (singleRowCinemaDock(metrics.viewportWidthDp, metrics.viewportHeightDp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 12.dp)) { timeline() }
            Box(Modifier.weight(1f)) { actions() }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            timeline()
            actions()
        }
    }
}
