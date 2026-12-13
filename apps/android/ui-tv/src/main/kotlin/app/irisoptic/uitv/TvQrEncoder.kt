package app.irisoptic.uitv

/** QR Model 2, version 10-L, byte mode. The four-module quiet zone belongs to the renderer. */
internal object TvQrEncoder {
    private const val size = 57
    private const val capacity = 274
    private const val parity = 18

    fun encode(text: String): Array<BooleanArray>? {
        val payload = text.encodeToByteArray()
        if (payload.size > 271) return null
        val data = makeData(payload)
        val blocks = listOf(data.copyOfRange(0, 68), data.copyOfRange(68, 136),
            data.copyOfRange(136, 205), data.copyOfRange(205, capacity))
        val checks = blocks.map(::correction)
        val codewords = buildList {
            repeat(69) { index -> blocks.forEach { if (index < it.size) add(it[index]) } }
            repeat(parity) { index -> checks.forEach { add(it[index]) } }
        }
        return Matrix().apply { putFunctions(); putData(codewords) }.pixels
    }

    private fun makeData(payload: ByteArray): IntArray {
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
        append(payload.size, 16)
        payload.forEach { append(it.toInt(), 8) }
        append(0, 4)
        for (index in position / 8 until capacity) result[index] = if ((index - position / 8) % 2 == 0) 0xEC else 0x11
        return result
    }

    private fun correction(data: IntArray): IntArray {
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

    private class Matrix {
        val pixels = Array(size) { BooleanArray(size) }
        private val reserved = Array(size) { BooleanArray(size) }

        private fun mark(x: Int, y: Int, dark: Boolean) {
            if (x !in 0 until size || y !in 0 until size) return
            pixels[y][x] = dark
            reserved[y][x] = true
        }

        fun putFunctions() {
            repeat(size) { index -> mark(6, index, index % 2 == 0); mark(index, 6, index % 2 == 0) }
            finder(3, 3)
            finder(size - 4, 3)
            finder(3, size - 4)
            val centers = listOf(6, 28, 50)
            for (x in centers) for (y in centers) {
                if (x to y !in listOf(6 to 6, 6 to 50, 50 to 6)) alignment(x, y)
            }
            format()
            val version = 0xA4D3
            repeat(18) { index ->
                val a = size - 11 + index % 3
                val b = index / 3
                mark(a, b, version.bit(index))
                mark(b, a, version.bit(index))
            }
        }

        private fun finder(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val distance = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                mark(x + dx, y + dy, distance != 2 && distance != 4)
            }
        }

        private fun alignment(x: Int, y: Int) {
            for (dy in -2..2) for (dx in -2..2) {
                val distance = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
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
