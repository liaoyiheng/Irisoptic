package app.irisoptic.uimobile.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

/**
 * Vector cloud-drive brand icon ported 1:1 from prototype `public/mobile/pan-icons.mjs`.
 */
@Composable
internal fun PanBrandIcon(
    panId: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    cornerRadius: Dp = 11.dp,
) {
    val canonicalId = remember(panId) { resolveCanonicalPanBrandId(panId) }
    val paths = remember(canonicalId) { buildPanBrandPaths(canonicalId) }
    val shape = RoundedCornerShape(cornerRadius)
    val needsLightBorder = (canonicalId == "baidu" || canonicalId == "p189") && !IrisLiquidTheme.colors.darkTheme
    val borderModifier = if (needsLightBorder) {
        Modifier.border(1.dp, Color(0x14000000), shape)
    } else {
        Modifier
    }

    Canvas(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(borderModifier),
    ) {
        val sx = this.size.width / 40f
        val sy = this.size.height / 40f
        withTransform({ scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) }) {
            drawPanBrand(canonicalId, paths)
        }
    }
}

private fun DrawScope.drawPanBrand(canonicalId: String, paths: List<Path>) {
    when (canonicalId) {
        "quark" -> drawQuark()
        "uc" -> drawUc(paths)
        "aliyun" -> drawAliyun(paths)
        "baidu" -> drawBaidu(paths)
        "p115" -> drawP115(paths)
        "p189" -> drawP189(paths)
        "p123" -> drawP123(paths)
        "p139" -> drawP139(paths)
        "xunlei" -> drawXunlei(paths)
        "guangya" -> drawGuangya(paths)
        else -> drawFallback(paths)
    }
}

private fun DrawScope.fillBg(startHex: Long, endHex: Long, horizontal: Boolean = true) {
    val end = if (horizontal) Offset(40f, 40f) else Offset(0f, 40f)
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(Color(startHex), Color(endHex)),
            start = Offset.Zero,
            end = end,
        ),
        size = Size(40f, 40f),
    )
}

private fun DrawScope.drawQuark() {
    fillBg(0xFF2E5BFF, 0xFF6B46FF)
    rotate(-28f, pivot = Offset(20f, 20f)) {
        val ovalTopLeft = Offset(20f - 13.5f, 20f - 6.2f)
        val ovalSize = Size(27f, 12.4f)
        drawOval(Color.White.copy(alpha = 0.28f), ovalTopLeft, ovalSize, style = Stroke(width = 3.6f))
        drawOval(Color.White, ovalTopLeft, ovalSize, style = Stroke(width = 1.9f))
    }
    drawCircle(Color.White.copy(alpha = 0.24f), radius = 6f, center = Offset(20f, 20f))
    drawCircle(Color.White, radius = 4.1f, center = Offset(20f, 20f))
    drawCircle(Color.White, radius = 2.2f, center = Offset(29.8f, 12.8f))
}

private fun DrawScope.drawUc(paths: List<Path>) {
    fillBg(0xFFFF8E00, 0xFFFF4D00)
    drawPath(paths[0], color = Color.White)
    drawCircle(Color(0xFFFF5A00), radius = 1.05f, center = Offset(26.5f, 15.8f))
}

private fun DrawScope.drawAliyun(paths: List<Path>) {
    fillBg(0xFF4D6BFF, 0xFF7254FF)
    drawPath(paths[0], color = Color.White.copy(alpha = 0.68f))
    drawPath(paths[1], color = Color.White)
}

private fun DrawScope.drawBaidu(paths: List<Path>) {
    fillBg(0xFFFFFFFF, 0xFFF1F5FA, horizontal = false)
    drawPath(paths[0], color = Color(0xFF06A7FF))
    drawCircle(Color.White, radius = 3.1f, center = Offset(15.2f, 22.8f), style = Stroke(width = 2f))
    drawCircle(Color(0xFFE63935), radius = 3.3f, center = Offset(24.2f, 22.8f))
    drawCircle(Color.White, radius = 3.3f, center = Offset(24.2f, 22.8f), style = Stroke(width = 1.6f))
    drawCircle(Color(0xFFE63935), radius = 1.7f, center = Offset(19.8f, 17.2f))
}

private fun DrawScope.drawP115(paths: List<Path>) {
    fillBg(0xFF1E96FF, 0xFF0064E5)
    drawPath(paths[0], color = Color.White.copy(alpha = 0.95f))
    val stroke = Stroke(width = 2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(paths[1], color = Color(0xFF0068E8), style = stroke)
    drawPath(paths[2], color = Color(0xFF0068E8), style = stroke)
    drawPath(paths[3], color = Color(0xFF0068E8), style = stroke)
}

private fun DrawScope.drawP189(paths: List<Path>) {
    fillBg(0xFFFFFFFF, 0xFFF4F6FA, horizontal = false)
    val wingBrush = Brush.linearGradient(
        colors = listOf(Color(0xFFE60027), Color(0xFFFF6B1A)),
        start = Offset(8f, 11f),
        end = Offset(32f, 29f),
    )
    drawPath(paths[0], brush = wingBrush)
    drawPath(paths[1], brush = wingBrush, alpha = 0.86f)
}

private fun DrawScope.drawP123(paths: List<Path>) {
    fillBg(0xFF3391FF, 0xFF1A5EE8)
    drawPath(paths[0], color = Color.White.copy(alpha = 0.92f))
    val stroke = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(paths[1], color = Color.White, style = stroke)
    drawPath(paths[2], color = Color.White, style = stroke)
    drawPath(paths[3], color = Color.White, style = stroke)
}

private fun DrawScope.drawP139(paths: List<Path>) {
    fillBg(0xFF0085D0, 0xFF00B87C)
    val stroke = Stroke(width = 3.2f, cap = StrokeCap.Round)
    drawPath(paths[0], color = Color.White.copy(alpha = 0.75f), style = stroke)
    drawPath(paths[1], color = Color.White, style = stroke)
}

private fun DrawScope.drawXunlei(paths: List<Path>) {
    fillBg(0xFF2188FF, 0xFF0047CC)
    drawPath(paths[0], color = Color.White)
    drawPath(paths[1], color = Color(0xFF0A5CE0).copy(alpha = 0.35f))
}

private fun DrawScope.drawGuangya(paths: List<Path>) {
    fillBg(0xFFFFCA28, 0xFFFF8C00)
    drawCircle(Color.White.copy(alpha = 0.34f), radius = 13.5f, center = Offset(20f, 20f), style = Stroke(width = 2f))
    drawPath(paths[0], color = Color.White)
    drawCircle(Color(0xFFFF9800), radius = 0.9f, center = Offset(22.1f, 15.1f))
}

private fun DrawScope.drawFallback(paths: List<Path>) {
    fillBg(0xFF64748B, 0xFF475569)
    drawPath(paths[0], color = Color.White)
}

private fun buildPanBrandPaths(canonicalId: String): List<Path> = when (canonicalId) {
    "uc" -> listOf(
        parsePanSvgPath("M16.4 29.8c-5.4 0-9-3.9-8.7-9.1.3-4.7 3.7-8.8 8-9.3 2.8-.3 4.9 1.1 5.2 3.1.2 1.6-.7 2.8-2 2.9-1.1.1-1.9-.6-1.8-1.6.1-1-.6-1.6-1.7-1.4-2 .4-3.3 2.5-3.2 5 .1 3.1 2.1 5.2 4.8 5.2.9-2.8 2.4-5.2 4.3-6.6l-.5-4.1c-.1-.8.7-1.3 1.4-.8l2.5 2c1.1-.2 2.2 0 3.2.5l3.2 1.9c.7.4.7 1.4 0 1.9l-2.3 1.4c.1 1-.3 2.1-1.1 2.8l1.6 1.5c.6.6.2 1.6-.6 1.6h-2.1l-.4 5.1c-.1 1-.9 1.8-1.9 1.8H16.4Z"),
    )
    "aliyun" -> listOf(
        parsePanSvgPath("M9.6 25a2.5 2.5 0 0 0 2.2 3.8h16.4a2.5 2.5 0 0 0 2.2-3.8l-2.4-4.2H12L9.6 25Z"),
        parsePanSvgPath("M18 10.7a2.3 2.3 0 0 1 4 0l8.4 14.3a2.5 2.5 0 0 1-2.2 3.8H21l-4.6-7.9 4.5-7.6-6.2 10.6H9.6l8.4-13.2Z"),
    )
    "baidu" -> listOf(
        parsePanSvgPath("M12.5 28.5h15.2a5.2 5.2 0 0 0 .9-10.3 6.8 6.8 0 0 0-13.2-1.4 4.8 4.8 0 0 0-2.9 11.7Z"),
    )
    "p115" -> listOf(
        parsePanSvgPath("M10.8 29.5h18.4a5.5 5.5 0 0 0 1-10.9 7.5 7.5 0 0 0-14.4-1.8 5.2 5.2 0 0 0-5 12.7Z"),
        parsePanSvgPath("M12.4 20.1l2.1-1.4v8.2"),
        parsePanSvgPath("M17.2 20.1l2.1-1.4v8.2"),
        parsePanSvgPath("M26.8 18.7h-4.1v3.6h2.3a2.3 2.3 0 0 1 0 4.6h-2.5"),
    )
    "p189" -> listOf(
        parsePanSvgPath("M8.5 23.2c2.5-6.6 8.3-10.5 14.5-9.8 4.4.5 7.7 3.2 8.8 7-3.4-2.5-7.4-3-11.2-1.4-4.1 1.7-7.7 4-12.1 4.2Z"),
        parsePanSvgPath("M31.5 22.8c-2 4.6-6.9 6.8-12.5 6.4-5.1-.4-9.1-3-10.6-6.2 3.8 2 7.9 2.3 12.2.8 4-1.4 7.5-1.6 10.9-1Z"),
    )
    "p123" -> listOf(
        parsePanSvgPath("M8.6 16.5c3.1-4.8 9.2-6.8 14.9-5.1 3.3 1 6 3.1 7.9 6-3-1.8-6.4-2.4-9.9-1.7-4.4.9-8.4 1.6-12.9.8Z"),
        parsePanSvgPath("M11.6 21.1l2-1.4v8.1"),
        parsePanSvgPath("M16.9 21.2a2.2 2.2 0 0 1 4.1.9c0 1.8-4.1 3.3-4.1 5.7h4.3"),
        parsePanSvgPath("M24.2 20.5a2.1 2.1 0 0 1 3.8 1.2c0 1.1-.8 1.8-1.9 2 1.2.2 2.1 1 2.1 2.2a2.2 2.2 0 0 1-4.2 1"),
    )
    "p139" -> listOf(
        parsePanSvgPath("M14.5 27.5a6.5 6.5 0 0 1-1.2-12.9 7.2 7.2 0 0 1 12.9-1.1"),
        parsePanSvgPath("M25.5 27.5a6.5 6.5 0 0 0 1.4-12.8 6.8 6.8 0 0 0-12.1 1.4c-1.8 3.6-1.1 8.4 2.5 10.6 3.4 2.1 7.4 1.4 9.7-1.1"),
    )
    "xunlei" -> listOf(
        parsePanSvgPath("M9.5 12.2 23 17.8l7.8-4.3-4.4 7.7 4.2 6.8-8.8-2.9-9.8 4.4 5.4-7.1-7.9-10.2Z"),
        parsePanSvgPath("M18.6 19.6 25.5 16l-2.8 4.9 3 4.3-5.8-1.9-4.7 2.2 2.6-3.7-3.4-4.1 4.2 1.9Z"),
    )
    "guangya" -> listOf(
        parsePanSvgPath("M12.2 21.8c0 4 3.4 6.7 8.1 6.7 4.4 0 7.6-2.4 7.6-6.2 0-1.9-.9-3.4-2.3-4.3-.7-.4-1.1-1-.9-1.8.4-1.8-.9-3.6-2.9-3.6-1.7 0-3 1.2-3 2.9 0 .6.2 1.2.4 1.7-1.9.3-3.7 1.1-5.1 2.4-.7-.5-1.4-1.2-1.9-2.1-.4 1.4-.4 3 0 4.3Zm13.2-6.6 2.8-.6c.5-.1.8.4.5.8l-1.9 2.1-1.4-2.3Z"),
    )
    "quark" -> emptyList()
    else -> listOf(
        parsePanSvgPath("M13 27h14.4a4.6 4.6 0 0 0 .8-9.1 6.2 6.2 0 0 0-12-1.3A4.5 4.5 0 0 0 13 27Z"),
    )
}

private fun parsePanSvgPath(d: String): Path = PathParser().parsePathString(d).toPath()
