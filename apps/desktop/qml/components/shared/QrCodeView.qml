pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: qrRoot

    property string payload: ""
    property int quietZone: 2

    readonly property var qrMatrix: buildQrMatrix(payload)
    readonly property int matrixSize: qrMatrix ? qrMatrix.length : 0
    readonly property bool valid: matrixSize > 0

    implicitWidth: 168
    implicitHeight: 168

    onPayloadChanged: qrCanvas.requestPaint()
    onQuietZoneChanged: qrCanvas.requestPaint()

    Rectangle {
        anchors.fill: parent
        radius: Theme.radiusLg
        color: "#FFFFFF"
        border.width: 1
        border.color: Theme.line2

        Canvas {
            id: qrCanvas
            anchors.fill: parent
            anchors.margins: 8
            renderStrategy: Canvas.Cooperative

            onAvailableChanged: if (available) requestPaint()
            onWidthChanged: requestPaint()
            onHeightChanged: requestPaint()
            onPaint: {
                var ctx = getContext("2d")
                ctx.fillStyle = "#FFFFFF"
                ctx.fillRect(0, 0, width, height)

                var mat = qrRoot.qrMatrix
                if (!mat || mat.length === 0) return

                var n = mat.length
                var qz = Math.max(0, qrRoot.quietZone)
                var total = n + qz * 2
                var minDim = Math.min(width, height)
                if (minDim <= 0 || total <= 0) return

                var cell = Math.floor(minDim / total)
                if (cell < 1) cell = minDim / total
                var drawSize = cell * total
                var ox = Math.floor((width - drawSize) / 2)
                var oy = Math.floor((height - drawSize) / 2)

                ctx.fillStyle = "#000000"
                for (var r = 0; r < n; ++r) {
                    var row = mat[r]
                    for (var c = 0; c < n; ++c) {
                        if (row[c] === 1) {
                            ctx.fillRect(ox + (c + qz) * cell, oy + (r + qz) * cell, cell, cell)
                        }
                    }
                }
            }
        }
    }

    function utf8Bytes(str) {
        var bytes = []
        for (var i = 0; i < str.length; ++i) {
            var code = str.charCodeAt(i)
            if (code < 0x80) {
                bytes.push(code)
            } else if (code < 0x800) {
                bytes.push(0xC0 | (code >> 6), 0x80 | (code & 0x3F))
            } else if (code >= 0xD800 && code <= 0xDBFF && i + 1 < str.length) {
                var low = str.charCodeAt(++i)
                var cp = 0x10000 + (((code - 0xD800) << 10) | (low - 0xDC00))
                bytes.push(
                    0xF0 | (cp >> 18),
                    0x80 | ((cp >> 12) & 0x3F),
                    0x80 | ((cp >> 6) & 0x3F),
                    0x80 | (cp & 0x3F)
                )
            } else {
                bytes.push(0xE0 | (code >> 12), 0x80 | ((code >> 6) & 0x3F), 0x80 | (code & 0x3F))
            }
        }
        return bytes
    }

    function buildQrMatrix(text) {
        var str = String(text || "")
        if (str.length === 0) return null

        var bytes = utf8Bytes(str)
        // ISO/IEC 18004 EC Level L, Versions 1..6 (Byte mode uses 8-bit count)
        var specs = [
            null,
            { size: 21, data: 19,  ec: 7,  blocks: 1, align: [] },
            { size: 25, data: 34,  ec: 10, blocks: 1, align: [6, 18] },
            { size: 29, data: 55,  ec: 15, blocks: 1, align: [6, 22] },
            { size: 33, data: 80,  ec: 20, blocks: 1, align: [6, 26] },
            { size: 37, data: 108, ec: 26, blocks: 1, align: [6, 30] },
            { size: 41, data: 136, ec: 18, blocks: 2, align: [6, 34] }
        ]

        var spec = null
        for (var v = 1; v < specs.length; ++v) {
            if (bytes.length <= specs[v].data - 2) {
                spec = specs[v]
                break
            }
        }
        if (!spec) return null

        // 1. Pack Byte-mode bit stream + terminator + pad codewords
        var bits = []
        function pushBits(val, len) {
            for (var b = len - 1; b >= 0; --b) bits.push((val >> b) & 1)
        }
        pushBits(0x4, 4) // Byte mode indicator
        pushBits(bytes.length, 8)
        for (var bi = 0; bi < bytes.length; ++bi) pushBits(bytes[bi], 8)

        var totalDataBits = spec.data * 8
        var termLen = Math.min(4, totalDataBits - bits.length)
        for (var t = 0; t < termLen; ++t) bits.push(0)
        while (bits.length % 8 !== 0) bits.push(0)

        var dataWords = []
        for (var wi = 0; wi < bits.length; wi += 8) {
            var byteVal = 0
            for (var bj = 0; bj < 8; ++bj) byteVal = (byteVal << 1) | bits[wi + bj]
            dataWords.push(byteVal)
        }
        var padWords = [0xEC, 0x11]
        var padIdx = 0
        while (dataWords.length < spec.data) {
            dataWords.push(padWords[padIdx])
            padIdx = 1 - padIdx
        }

        // 2. GF(256) tables (0x11d) and Reed-Solomon EC generation
        var exp = []
        var log = []
        for (var li = 0; li < 256; ++li) log.push(0)
        var x = 1
        for (var gi = 0; gi < 255; ++gi) {
            exp[gi] = x
            exp[gi + 255] = x
            log[x] = gi
            x <<= 1
            if (x & 0x100) x ^= 0x11d
        }
        function gfMul(a, b) {
            return (a === 0 || b === 0) ? 0 : exp[log[a] + log[b]]
        }
        function rsGenerator(deg) {
            var poly = [1]
            for (var i = 0; i < deg; ++i) {
                var next = []
                for (var z = 0; z < poly.length + 1; ++z) next.push(0)
                for (var p = 0; p < poly.length; ++p) {
                    next[p] ^= poly[p]
                    next[p + 1] ^= gfMul(poly[p], exp[i])
                }
                poly = next
            }
            return poly
        }
        function rsRemainder(blockData, ecLen) {
            var gen = rsGenerator(ecLen)
            var rem = []
            for (var i = 0; i < ecLen; ++i) rem.push(0)
            for (var j = 0; j < blockData.length; ++j) {
                var factor = blockData[j] ^ rem[0]
                rem.shift()
                rem.push(0)
                if (factor !== 0) {
                    for (var k = 0; k < ecLen; ++k) {
                        rem[k] ^= gfMul(gen[k + 1], factor)
                    }
                }
            }
            return rem
        }

        var blockLen = Math.floor(spec.data / spec.blocks)
        var dataBlocks = []
        var ecBlocks = []
        for (var blk = 0; blk < spec.blocks; ++blk) {
            var slice = dataWords.slice(blk * blockLen, (blk + 1) * blockLen)
            dataBlocks.push(slice)
            ecBlocks.push(rsRemainder(slice, spec.ec))
        }

        var interleaved = []
        for (var di = 0; di < blockLen; ++di) {
            for (var db = 0; db < spec.blocks; ++db) interleaved.push(dataBlocks[db][di])
        }
        for (var ei = 0; ei < spec.ec; ++ei) {
            for (var eb = 0; eb < spec.blocks; ++eb) interleaved.push(ecBlocks[eb][ei])
        }

        // 3. Build function patterns and reserve format info
        var n = spec.size
        var base = []
        var isFunc = []
        for (var r = 0; r < n; ++r) {
            var row = []
            var frow = []
            for (var c = 0; c < n; ++c) {
                row.push(0)
                frow.push(false)
            }
            base.push(row)
            isFunc.push(frow)
        }

        function setFunc(rr, cc, val) {
            if (rr >= 0 && rr < n && cc >= 0 && cc < n) {
                base[rr][cc] = val
                isFunc[rr][cc] = true
            }
        }

        function drawFinder(top, left) {
            for (var dr = -1; dr <= 7; ++dr) {
                for (var dc = -1; dc <= 7; ++dc) {
                    var rr = top + dr
                    var cc = left + dc
                    if (rr < 0 || rr >= n || cc < 0 || cc >= n) continue
                    var inBox = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6
                    var dist = Math.max(Math.abs(dr - 3), Math.abs(dc - 3))
                    setFunc(rr, cc, (inBox && (dist === 3 || dist <= 1)) ? 1 : 0)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        for (var ti = 8; ti < n - 8; ++ti) {
            setFunc(6, ti, ti % 2 === 0 ? 1 : 0)
            setFunc(ti, 6, ti % 2 === 0 ? 1 : 0)
        }

        for (var ar = 0; ar < spec.align.length; ++ar) {
            for (var ac = 0; ac < spec.align.length; ++ac) {
                var cr = spec.align[ar]
                var cc = spec.align[ac]
                if (isFunc[cr][cc]) continue
                for (var dr2 = -2; dr2 <= 2; ++dr2) {
                    for (var dc2 = -2; dc2 <= 2; ++dc2) {
                        setFunc(cr + dr2, cc + dc2, Math.max(Math.abs(dr2), Math.abs(dc2)) !== 1 ? 1 : 0)
                    }
                }
            }
        }

        // Reserve format info strips + dark module
        for (var fi = 0; fi <= 8; ++fi) {
            if (fi !== 6) {
                setFunc(8, fi, 0)
                setFunc(fi, 8, 0)
            }
        }
        for (var fj = 0; fj < 8; ++fj) setFunc(8, n - 1 - fj, 0)
        for (var fk = 0; fk < 7; ++fk) setFunc(n - 1 - fk, 8, 0)
        setFunc(n - 8, 8, 1)

        // 4. Place data + EC bits in zigzag order
        var bitStream = []
        for (var iw = 0; iw < interleaved.length; ++iw) {
            var w = interleaved[iw]
            for (var wb = 7; wb >= 0; --wb) bitStream.push((w >> wb) & 1)
        }
        var bitCursor = 0
        var upward = true
        for (var col = n - 1; col >= 1; col -= 2) {
            if (col === 6) col = 5
            for (var step = 0; step < n; ++step) {
                var rowIdx = upward ? (n - 1 - step) : step
                for (var sub = 0; sub < 2; ++sub) {
                    var cIdx = col - sub
                    if (!isFunc[rowIdx][cIdx]) {
                        base[rowIdx][cIdx] = bitCursor < bitStream.length ? bitStream[bitCursor++] : 0
                    }
                }
            }
            upward = !upward
        }

        // 5. Evaluate all 8 masks and pick the lowest penalty
        function maskAt(m, mr, mc) {
            switch (m) {
            case 0: return (mr + mc) % 2 === 0
            case 1: return mr % 2 === 0
            case 2: return mc % 3 === 0
            case 3: return (mr + mc) % 3 === 0
            case 4: return (Math.floor(mr / 2) + Math.floor(mc / 3)) % 2 === 0
            case 5: return ((mr * mc) % 2) + ((mr * mc) % 3) === 0
            case 6: return (((mr * mc) % 2) + ((mr * mc) % 3)) % 2 === 0
            default: return (((mr + mc) % 2) + ((mr * mc) % 3)) % 2 === 0
            }
        }

        function formatCode(m) {
            var data = (1 << 3) | (m & 7) // EC Level L = 01
            var d = data << 10
            for (var i = 4; i >= 0; --i) {
                if ((d >> (i + 10)) & 1) d ^= (0x537 << i)
            }
            return ((data << 10) | d) ^ 0x5412
        }

        function applyFormat(mat, m) {
            var fmt = formatCode(m)
            for (var i = 0; i <= 5; ++i) mat[8][i] = (fmt >> (14 - i)) & 1
            mat[8][7] = (fmt >> 8) & 1
            mat[8][8] = (fmt >> 7) & 1
            mat[7][8] = (fmt >> 6) & 1
            for (var j = 0; j <= 5; ++j) mat[5 - j][8] = (fmt >> (5 - j)) & 1
            for (var k = 0; k < 7; ++k) mat[n - 1 - k][8] = (fmt >> (14 - k)) & 1
            for (var l = 0; l < 8; ++l) mat[8][n - 8 + l] = (fmt >> (7 - l)) & 1
        }

        function penaltyScore(mat) {
            var score = 0
            var darkCount = 0

            // N1 + N3 (rows & cols)
            for (var a = 0; a < n; ++a) {
                var runR = 1, runC = 1
                var prevR = mat[a][0], prevC = mat[0][a]
                for (var b = 0; b < n; ++b) {
                    if (mat[a][b] === 1) darkCount++
                    if (b > 0) {
                        if (mat[a][b] === prevR) {
                            runR++
                        } else {
                            if (runR >= 5) score += 3 + (runR - 5)
                            prevR = mat[a][b]
                            runR = 1
                        }
                        if (mat[b][a] === prevC) {
                            runC++
                        } else {
                            if (runC >= 5) score += 3 + (runC - 5)
                            prevC = mat[b][a]
                            runC = 1
                        }
                    }
                    if (b <= n - 11) {
                        var rowPat1 = mat[a][b] === 1 && mat[a][b + 1] === 0 && mat[a][b + 2] === 1 && mat[a][b + 3] === 1
                            && mat[a][b + 4] === 1 && mat[a][b + 5] === 0 && mat[a][b + 6] === 1
                            && mat[a][b + 7] === 0 && mat[a][b + 8] === 0 && mat[a][b + 9] === 0 && mat[a][b + 10] === 0
                        var rowPat2 = mat[a][b] === 0 && mat[a][b + 1] === 0 && mat[a][b + 2] === 0 && mat[a][b + 3] === 0
                            && mat[a][b + 4] === 1 && mat[a][b + 5] === 0 && mat[a][b + 6] === 1
                            && mat[a][b + 7] === 1 && mat[a][b + 8] === 1 && mat[a][b + 9] === 0 && mat[a][b + 10] === 1
                        if (rowPat1 || rowPat2) score += 40

                        var colPat1 = mat[b][a] === 1 && mat[b + 1][a] === 0 && mat[b + 2][a] === 1 && mat[b + 3][a] === 1
                            && mat[b + 4][a] === 1 && mat[b + 5][a] === 0 && mat[b + 6][a] === 1
                            && mat[b + 7][a] === 0 && mat[b + 8][a] === 0 && mat[b + 9][a] === 0 && mat[b + 10][a] === 0
                        var colPat2 = mat[b][a] === 0 && mat[b + 1][a] === 0 && mat[b + 2][a] === 0 && mat[b + 3][a] === 0
                            && mat[b + 4][a] === 1 && mat[b + 5][a] === 0 && mat[b + 6][a] === 1
                            && mat[b + 7][a] === 1 && mat[b + 8][a] === 1 && mat[b + 9][a] === 0 && mat[b + 10][a] === 1
                        if (colPat1 || colPat2) score += 40
                    }
                }
                if (runR >= 5) score += 3 + (runR - 5)
                if (runC >= 5) score += 3 + (runC - 5)
            }

            // N2 (2x2 blocks)
            for (var r2 = 0; r2 < n - 1; ++r2) {
                for (var c2 = 0; c2 < n - 1; ++c2) {
                    var v2 = mat[r2][c2]
                    if (v2 === mat[r2][c2 + 1] && v2 === mat[r2 + 1][c2] && v2 === mat[r2 + 1][c2 + 1]) {
                        score += 3
                    }
                }
            }

            // N4 (dark ratio)
            var pct = (darkCount * 100) / (n * n)
            score += Math.floor(Math.abs(pct - 50) / 5) * 10
            return score
        }

        var bestMatrix = null
        var bestPenalty = 1e9
        for (var m = 0; m < 8; ++m) {
            var candidate = []
            for (var mr = 0; mr < n; ++mr) {
                var crow = []
                for (var mc = 0; mc < n; ++mc) {
                    var bit = base[mr][mc]
                    if (!isFunc[mr][mc] && maskAt(m, mr, mc)) bit ^= 1
                    crow.push(bit)
                }
                candidate.push(crow)
            }
            applyFormat(candidate, m)
            var p = penaltyScore(candidate)
            if (p < bestPenalty) {
                bestPenalty = p
                bestMatrix = candidate
            }
        }
        return bestMatrix
    }
}
