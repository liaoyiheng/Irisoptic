package app.irisoptic.uitv

import java.nio.charset.StandardCharsets

/**
 * 纯 Kotlin 标准 QR Code 编码器（Byte 模式，Version 1–6，纠错等级 L，Mask 0）。
 *
 * 完整实现数据位流封装、GF(256) Reed-Solomon 纠错码、分块交织、定位符/校准符/定时线、
 * Z 字形数据填充、Mask 0 掩码与 BCH(15, 5) 格式信息写入，输出可直接供二维码扫描识别的矩阵。
 */
internal object TvQrEncoder {

    private data class VersionSpec(
        val version: Int,
        val dataCodewords: Int,
        val ecPerBlock: Int,
        val blocks: Int,
        val alignmentCenters: IntArray,
    ) {
        val size: Int get() = 17 + 4 * version
        val maxBytes: Int get() = dataCodewords - 2
    }

    private val VERSIONS = arrayOf(
        VersionSpec(1, dataCodewords = 19, ecPerBlock = 7, blocks = 1, alignmentCenters = intArrayOf()),
        VersionSpec(2, dataCodewords = 34, ecPerBlock = 10, blocks = 1, alignmentCenters = intArrayOf(6, 18)),
        VersionSpec(3, dataCodewords = 55, ecPerBlock = 15, blocks = 1, alignmentCenters = intArrayOf(6, 22)),
        VersionSpec(4, dataCodewords = 80, ecPerBlock = 20, blocks = 1, alignmentCenters = intArrayOf(6, 26)),
        VersionSpec(5, dataCodewords = 108, ecPerBlock = 26, blocks = 1, alignmentCenters = intArrayOf(6, 30)),
        VersionSpec(6, dataCodewords = 136, ecPerBlock = 18, blocks = 2, alignmentCenters = intArrayOf(6, 34)),
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_EXP[i + 255] = x
            GF_LOG[x] = i
            x = (x shl 1) xor if ((x and 0x80) != 0) 0x11D else 0
        }
    }

    fun encode(payload: String): Array<BooleanArray> {
        val rawBytes = payload.toByteArray(StandardCharsets.UTF_8)
        val spec = VERSIONS.firstOrNull { rawBytes.size <= it.maxBytes } ?: VERSIONS.last()
        val dataBytes = if (rawBytes.size > spec.maxBytes) rawBytes.copyOf(spec.maxBytes) else rawBytes

        val dataCodewords = buildDataCodewords(dataBytes, spec.dataCodewords)
        val allCodewords = appendErrorCorrection(dataCodewords, spec)

        val n = spec.size
        val modules = Array(n) { BooleanArray(n) }
        val isFunction = Array(n) { BooleanArray(n) }

        drawFunctionPatterns(modules, isFunction, spec)
        drawCodewordsAndMask(modules, isFunction, allCodewords)
        drawFormatBits(modules, isFunction, n)
        return modules
    }

    private fun buildDataCodewords(bytes: ByteArray, targetCodewords: Int): IntArray {
        val totalBits = targetCodewords * 8
        val bits = BooleanArray(totalBits)
        var pos = 0

        fun writeBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                if (pos < totalBits) {
                    bits[pos++] = ((value ushr i) and 1) != 0
                }
            }
        }

        // Byte mode indicator (0100) + 8-bit character count (Versions 1..9)
        writeBits(0b0100, 4)
        writeBits(bytes.size, 8)
        for (b in bytes) {
            writeBits(b.toInt() and 0xFF, 8)
        }
        // Terminator (up to 4 zero bits)
        val terminatorBits = minOf(4, totalBits - pos)
        pos += terminatorBits
        // Pad to byte boundary
        while (pos % 8 != 0 && pos < totalBits) {
            pos++
        }

        val out = IntArray(targetCodewords)
        val filledBytes = pos / 8
        for (i in 0 until filledBytes) {
            var v = 0
            for (b in 0 until 8) {
                if (bits[i * 8 + b]) v = v or (1 shl (7 - b))
            }
            out[i] = v
        }
        var padIndex = 0
        for (i in filledBytes until targetCodewords) {
            out[i] = if (padIndex++ % 2 == 0) 0xEC else 0x11
        }
        return out
    }

    private fun appendErrorCorrection(data: IntArray, spec: VersionSpec): IntArray {
        val blockCount = spec.blocks
        val blockDataLen = spec.dataCodewords / blockCount
        val ecLen = spec.ecPerBlock
        val gen = rsGeneratorPoly(ecLen)

        val dataBlocks = Array(blockCount) { idx ->
            data.copyOfRange(idx * blockDataLen, (idx + 1) * blockDataLen)
        }
        val ecBlocks = Array(blockCount) { idx ->
            rsComputeRemainder(dataBlocks[idx], gen, ecLen)
        }

        val result = IntArray(spec.dataCodewords + blockCount * ecLen)
        var outIdx = 0
        for (i in 0 until blockDataLen) {
            for (b in 0 until blockCount) {
                result[outIdx++] = dataBlocks[b][i]
            }
        }
        for (i in 0 until ecLen) {
            for (b in 0 until blockCount) {
                result[outIdx++] = ecBlocks[b][i]
            }
        }
        return result
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeRemainder(data: IntArray, gen: IntArray, ecLen: Int): IntArray {
        val rem = IntArray(ecLen)
        for (byteVal in data) {
            val factor = byteVal xor rem[0]
            for (j in 0 until ecLen - 1) {
                rem[j] = rem[j + 1]
            }
            rem[ecLen - 1] = 0
            for (j in 0 until ecLen) {
                rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return rem
    }

    private fun drawFunctionPatterns(
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        spec: VersionSpec,
    ) {
        val n = spec.size

        // Finder patterns + 1-module quiet separator
        drawFinderPattern(modules, isFunction, 0, 0, n)
        drawFinderPattern(modules, isFunction, 0, n - 7, n)
        drawFinderPattern(modules, isFunction, n - 7, 0, n)

        // Alignment patterns (5x5)
        val centers = spec.alignmentCenters
        for (rCenter in centers) {
            for (cCenter in centers) {
                val overlapsFinder = (rCenter <= 8 && cCenter <= 8) ||
                    (rCenter <= 8 && cCenter >= n - 9) ||
                    (rCenter >= n - 9 && cCenter <= 8)
                if (!overlapsFinder) {
                    drawAlignmentPattern(modules, isFunction, rCenter, cCenter)
                }
            }
        }

        // Timing patterns
        for (i in 8 until n - 8) {
            val dark = i % 2 == 0
            if (!isFunction[6][i]) {
                modules[6][i] = dark
                isFunction[6][i] = true
            }
            if (!isFunction[i][6]) {
                modules[i][6] = dark
                isFunction[i][6] = true
            }
        }

        // Dark module
        modules[n - 8][8] = true
        isFunction[n - 8][8] = true

        // Reserve format information cells before placing data
        for (i in 0..8) {
            if (i != 6) {
                isFunction[8][i] = true
                isFunction[i][8] = true
            }
        }
        for (i in n - 8 until n) {
            isFunction[8][i] = true
        }
        for (i in n - 7 until n) {
            isFunction[i][8] = true
        }
    }

    private fun drawFinderPattern(
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        top: Int,
        left: Int,
        n: Int,
    ) {
        for (dr in -1..7) {
            val r = top + dr
            if (r !in 0 until n) continue
            for (dc in -1..7) {
                val c = left + dc
                if (c !in 0 until n) continue
                val inOuter = dr in 0..6 && dc in 0..6 && (dr == 0 || dr == 6 || dc == 0 || dc == 6)
                val inInner = dr in 2..4 && dc in 2..4
                modules[r][c] = inOuter || inInner
                isFunction[r][c] = true
            }
        }
    }

    private fun drawAlignmentPattern(
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        centerRow: Int,
        centerCol: Int,
    ) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                modules[centerRow + dr][centerCol + dc] = dist != 1
                isFunction[centerRow + dr][centerCol + dc] = true
            }
        }
    }

    private fun drawCodewordsAndMask(
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        codewords: IntArray,
    ) {
        val n = modules.size
        val totalBits = codewords.size * 8
        var bitIdx = 0
        var upward = true
        var col = n - 1
        while (col >= 1) {
            if (col == 6) col--
            for (step in 0 until n) {
                val row = if (upward) n - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (c < 0 || isFunction[row][c]) continue
                    val rawBit = if (bitIdx < totalBits) {
                        val cw = codewords[bitIdx ushr 3]
                        ((cw ushr (7 - (bitIdx and 7))) and 1) != 0
                    } else {
                        false
                    }
                    bitIdx++
                    // Mask 0: (row + col) % 2 == 0
                    val maskFlip = ((row + c) and 1) == 0
                    modules[row][c] = rawBit xor maskFlip
                }
            }
            upward = !upward
            col -= 2
        }
    }

    private fun drawFormatBits(
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        n: Int,
    ) {
        // Error correction level L = 0b01, Mask = 0b000 -> 5-bit data = 0b01000
        val data = (0b01 shl 3) or 0b000
        var rem = data shl 10
        for (bit in 14 downTo 10) {
            if (((rem ushr bit) and 1) != 0) {
                rem = rem xor (0x537 shl (bit - 10))
            }
        }
        val formatBits = ((data shl 10) or rem) xor 0x5412

        fun bitAt(index: Int): Boolean = ((formatBits ushr index) and 1) != 0

        // Copy 1: around top-left finder
        //   row=0..5, col=8 <- bit 0..5
        //   row=7, col=8    <- bit 6
        //   row=8, col=8    <- bit 7
        //   row=8, col=7    <- bit 8
        //   row=8, col=5..0 <- bit 9..14
        for (i in 0..5) {
            modules[i][8] = bitAt(i)
            modules[8][5 - i] = bitAt(9 + i)
        }
        modules[7][8] = bitAt(6)
        modules[8][8] = bitAt(7)
        modules[8][7] = bitAt(8)

        // Copy 2: top-right & bottom-left
        //   row=8, col=n-1..n-8 <- bit 0..7
        //   row=n-7..n-1, col=8 <- bit 8..14
        for (i in 0..7) {
            modules[8][n - 1 - i] = bitAt(i)
        }
        for (i in 0..6) {
            modules[n - 7 + i][8] = bitAt(8 + i)
        }
    }
}
