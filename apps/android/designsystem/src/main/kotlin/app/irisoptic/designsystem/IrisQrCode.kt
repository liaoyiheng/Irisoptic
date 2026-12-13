package app.irisoptic.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor

/** QR Model 2, versions 1–20, error correction L, byte mode. */
object IrisQrEncoder {
    private data class Version(
        val dataWords: Int,
        val parityWords: Int,
        val blockCount: Int,
        val centers: List<Int> = emptyList(),
    )

    // The shorter blocks come first. The remaining data words add one byte to each longer block.
    private val versions = listOf(
        Version(19, 7, 1),
        Version(34, 10, 1, listOf(6, 18)),
        Version(55, 15, 1, listOf(6, 22)),
        Version(80, 20, 1, listOf(6, 26)),
        Version(108, 26, 1, listOf(6, 30)),
        Version(136, 18, 2, listOf(6, 34)),
        Version(156, 20, 2, listOf(6, 22, 38)),
        Version(194, 24, 2, listOf(6, 24, 42)),
        Version(232, 30, 2, listOf(6, 26, 46)),
        Version(274, 18, 4, listOf(6, 28, 50)),
        Version(324, 20, 4, listOf(6, 30, 54)),
        Version(370, 24, 4, listOf(6, 32, 58)),
        Version(428, 26, 4, listOf(6, 34, 62)),
        Version(461, 30, 4, listOf(6, 26, 46, 66)),
        Version(523, 22, 6, listOf(6, 26, 48, 70)),
        Version(589, 24, 6, listOf(6, 26, 50, 74)),
        Version(647, 28, 6, listOf(6, 30, 54, 78)),
        Version(721, 30, 6, listOf(6, 30, 56, 82)),
        Version(795, 28, 7, listOf(6, 30, 58, 86)),
        Version(861, 28, 8, listOf(6, 34, 62, 90)),
    )

    fun encode(text: String): Array<BooleanArray>? {
        val payload = text.encodeToByteArray()
        if (payload.isEmpty()) return null
        val index = versions.indices.firstOrNull {
            payload.size <= versions[it].dataWords - (8 + lengthBits(it + 1)) / 8
        } ?: return null
        val version = index + 1
        val spec = versions[index]
        val data = makeData(payload, spec.dataWords, lengthBits(version))
        return Matrix(version).apply {
            putFunctions(spec.centers)
            putData(interleave(data, spec))
        }.pixels
    }

    private fun lengthBits(version: Int) = if (version < 10) 8 else 16

    private fun interleave(data: IntArray, spec: Version): List<Int> {
        val shortSize = spec.dataWords / spec.blockCount
        val shortCount = spec.blockCount - spec.dataWords % spec.blockCount
        var offset = 0
        val blocks = List(spec.blockCount) { index ->
            val end = offset + shortSize + if (index < shortCount) 0 else 1
            data.copyOfRange(offset, end).also { offset = end }
        }
        val checks = blocks.map { correction(it, spec.parityWords) }
        return buildList {
            repeat(blocks.last().size) { index -> blocks.forEach { if (index < it.size) add(it[index]) } }
            repeat(spec.parityWords) { index -> checks.forEach { add(it[index]) } }
        }
    }

    private fun makeData(payload: ByteArray, capacity: Int, lengthBits: Int): IntArray {
        val result = IntArray(capacity)
        var position = 0
        fun append(value: Int, count: Int) {
            for (shift in count - 1 downTo 0) {
                val byte = position / 8
                result[byte] = result[byte] or ((value ushr shift and 1) shl (7 - position % 8))
                position++
            }
        }
        append(4, 4)
        append(payload.size, lengthBits)
        payload.forEach { append(it.toInt(), 8) }
        append(0, 4)
        val firstPad = position / 8
        for (index in firstPad until capacity) {
            result[index] = if ((index - firstPad) % 2 == 0) 0xEC else 0x11
        }
        return result
    }

    private fun correction(data: IntArray, parity: Int): IntArray {
        val generator = IntArray(parity).also { it[parity - 1] = 1 }
        var root = 1
        repeat(parity) {
            for (index in generator.indices) {
                generator[index] = multiply(generator[index], root) xor generator.getOrElse(index + 1) { 0 }
            }
            root = multiply(root, 2)
        }
        val remainder = IntArray(parity)
        for (byte in data) {
            val factor = byte xor remainder[0]
            for (index in remainder.indices) {
                remainder[index] = remainder.getOrElse(index + 1) { 0 } xor multiply(generator[index], factor)
            }
        }
        return remainder
    }

    private fun multiply(left: Int, right: Int): Int {
        var result = 0
        for (shift in 7 downTo 0) {
            result = (result shl 1) xor if (result and 0x80 != 0) 0x11D else 0
            if (right ushr shift and 1 != 0) result = result xor left
        }
        return result
    }

    private class Matrix(private val version: Int) {
        private val size = 17 + 4 * version
        val pixels = Array(size) { BooleanArray(size) }
        private val reserved = Array(size) { BooleanArray(size) }

        private fun mark(x: Int, y: Int, dark: Boolean) {
            if (x !in 0 until size || y !in 0 until size) return
            pixels[y][x] = dark
            reserved[y][x] = true
        }

        fun putFunctions(centers: List<Int>) {
            repeat(size) { index ->
                mark(6, index, index % 2 == 0)
                mark(index, 6, index % 2 == 0)
            }
            finder(3, 3)
            finder(size - 4, 3)
            finder(3, size - 4)
            val farCenter = size - 7
            for (x in centers) for (y in centers) {
                val overlapsFinder = (x == 6 && (y == 6 || y == farCenter)) || (x == farCenter && y == 6)
                if (!overlapsFinder) alignment(x, y)
            }
            format()
            if (version >= 7) putVersionBits()
        }

        private fun putVersionBits() {
            var remainder = version
            repeat(12) {
                remainder = (remainder shl 1) xor ((remainder ushr 11) * 0x1F25)
            }
            val bits = (version shl 12) or remainder
            repeat(18) { index ->
                val a = size - 11 + index % 3
                val b = index / 3
                mark(a, b, bits.bit(index))
                mark(b, a, bits.bit(index))
            }
        }

        private fun finder(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val distance = maxOf(abs(dx), abs(dy))
                mark(x + dx, y + dy, distance != 2 && distance != 4)
            }
        }

        private fun alignment(x: Int, y: Int) {
            for (dy in -2..2) for (dx in -2..2) {
                val distance = maxOf(abs(dx), abs(dy))
                mark(x + dx, y + dy, distance != 1)
            }
        }

        private fun format() {
            val format = 0x77C4 // Error correction L, mask 0.
            repeat(6) { mark(8, it, format.bit(it)) }
            mark(8, 7, format.bit(6))
            mark(8, 8, format.bit(7))
            mark(7, 8, format.bit(8))
            for (bit in 9..14) mark(14 - bit, 8, format.bit(bit))
            repeat(8) { mark(size - 1 - it, 8, format.bit(it)) }
            for (bit in 8..14) mark(8, size - 15 + bit, format.bit(bit))
            mark(8, size - 8, true)
        }

        fun putData(data: List<Int>) {
            var cursor = 0
            var right = size - 1
            var up = true
            while (right > 0) {
                if (right == 6) right--
                repeat(size) { vertical ->
                    val y = if (up) size - 1 - vertical else vertical
                    for (x in right downTo right - 1) {
                        if (reserved[y][x]) continue
                        val bit = cursor < data.size * 8 && data[cursor / 8].bit(7 - cursor % 8)
                        pixels[y][x] = bit xor ((x + y) % 2 == 0)
                        cursor++
                    }
                }
                up = !up
                right -= 2
            }
        }
    }

    private fun Int.bit(index: Int) = (this ushr index and 1) != 0
}

@Composable
fun IrisQrCode(
    text: String,
    modifier: Modifier = Modifier,
    expired: Boolean = false,
    loading: Boolean = false,
    previewLabel: String? = null,
    onRefresh: (() -> Unit)? = null,
) {
    val matrix = remember(text) { IrisQrEncoder.encode(text) }
    val blank = text.isBlank()
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.defaultMinSize(168.dp, 168.dp)
            .background(Color.White, shape)
            .border(1.dp, Color.Black.copy(alpha = 0.12f), shape)
            .semantics { contentDescription = "授权二维码" },
        contentAlignment = Alignment.Center,
    ) {
        if (!blank && matrix != null) {
            QrMatrix(matrix, Modifier.matchParentSize().alpha(if (expired) 0.15f else 1f))
        }
        if (expired) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                QrLabel("二维码已过期")
                if (onRefresh != null) TextButton(onClick = onRefresh) {
                    Text("刷新二维码", color = Color.Black)
                }
            }
        } else if (blank || matrix == null) {
            Column(
                modifier = Modifier.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (blank && loading) CircularProgressIndicator(Modifier.size(24.dp), color = Color.Black)
                QrLabel(when {
                    blank && loading -> "正在生成二维码…"
                    blank && previewLabel != null -> previewLabel
                    else -> "二维码暂不可用"
                })
            }
        }
    }
}

@Composable
private fun QrLabel(text: String) {
    Text(text, color = Color.Black, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
}

@Composable
private fun QrMatrix(matrix: Array<BooleanArray>, modifier: Modifier) {
    Canvas(modifier) {
        val unit = floor(size.minDimension / (matrix.size + 8))
        val modules = unit * matrix.size
        val left = floor((size.width - modules) / 2)
        val top = floor((size.height - modules) / 2)
        val moduleSize = Size(unit, unit)
        matrix.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                if (dark) drawRect(Color.Black, Offset(left + x * unit, top + y * unit), moduleSize)
            }
        }
    }
}
