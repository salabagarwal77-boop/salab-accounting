package com.salab.accounting.features.upi

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class QrEccLevel(val formatBits: Int) {
    M(0), // 00 — ~15% recovery (default, balanced size)
    L(1)  // 01 — ~7% recovery (auto fallback for very long URIs)
}

class QrMatrix(
    val version: Int,
    val eccLevel: QrEccLevel,
    val size: Int,
    private val modules: BooleanArray
) {
    fun isDark(row: Int, col: Int): Boolean {
        if (row < 0 || row >= size || col < 0 || col >= size) return false
        return modules[row * size + col]
    }
}

/**
 * Pure-JVM UPI deep-link URI builder + ISO/IEC 18004 QR Code encoder (Byte mode, V1..V10, ECC M/L).
 * Zero external libraries, zero Android dependencies — works completely offline & testable in JUnit.
 */
object UpiQrGenerator {

    private val UPI_ID_REGEX = Regex("^[A-Za-z0-9._-]{2,256}@[A-Za-z0-9._-]{2,64}$")

    fun isValidUpiId(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.count { it == '@' } != 1) return false
        if (clean.contains("..")) return false
        return UPI_ID_REGEX.matches(clean)
    }

    /**
     * RFC-3986 percent-encoding using %20 for spaces (compatible with GPay, PhonePe, Paytm, BHIM).
     */
    fun percentEncode(raw: String): String {
        val bytes = raw.toByteArray(Charsets.UTF_8)
        val hex = "0123456789ABCDEF"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val u = b.toInt() and 0xFF
            val isUnreserved = (u in 'A'.code..'Z'.code) ||
                (u in 'a'.code..'z'.code) ||
                (u in '0'.code..'9'.code) ||
                u == '-'.code || u == '_'.code || u == '.'.code || u == '~'.code
            if (isUnreserved) {
                sb.append(u.toChar())
            } else {
                sb.append('%')
                sb.append(hex[(u ushr 4) and 0x0F])
                sb.append(hex[u and 0x0F])
            }
        }
        return sb.toString()
    }

    fun buildUpiUri(
        upiId: String,
        payeeName: String,
        amount: Double? = null,
        note: String = "",
        currency: String = "INR"
    ): String {
        val pa = upiId.trim()
        if (!isValidUpiId(pa)) return ""
        val cleanPn = payeeName.trim()
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .take(40)
            .ifBlank { "Merchant" }
        val cleanCur = currency.trim().uppercase(Locale.US).ifBlank { "INR" }

        val sb = StringBuilder("upi://pay?pa=")
        sb.append(percentEncode(pa))
        sb.append("&pn=")
        sb.append(percentEncode(cleanPn))
        if (amount != null && amount.isFinite() && amount > 0.005) {
            val rounded = round(amount * 100.0) / 100.0
            sb.append("&am=")
            sb.append("%.2f".format(Locale.US, rounded))
        }
        sb.append("&cu=")
        sb.append(percentEncode(cleanCur))
        val cleanTn = note.trim()
            .replace(Regex("[^A-Za-z0-9 #/._-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(45)
        if (cleanTn.isNotEmpty()) {
            sb.append("&tn=")
            sb.append(percentEncode(cleanTn))
        }
        return sb.toString()
    }

    // (totalCodewords, ecPerBlock, g1Blocks, g1DataCw, g2Blocks, g2DataCw) — ISO/IEC 18004 Table 9
    private val RS_BLOCKS_L = arrayOf(
        intArrayOf(0, 0, 0, 0, 0, 0),
        intArrayOf(26, 7, 1, 19, 0, 0),
        intArrayOf(44, 10, 1, 34, 0, 0),
        intArrayOf(70, 15, 1, 55, 0, 0),
        intArrayOf(100, 20, 1, 80, 0, 0),
        intArrayOf(134, 26, 1, 108, 0, 0),
        intArrayOf(172, 18, 2, 68, 0, 0),
        intArrayOf(196, 20, 2, 78, 0, 0),
        intArrayOf(242, 24, 2, 97, 0, 0),
        intArrayOf(292, 30, 2, 116, 0, 0),
        intArrayOf(346, 18, 2, 68, 2, 69)
    )

    private val RS_BLOCKS_M = arrayOf(
        intArrayOf(0, 0, 0, 0, 0, 0),
        intArrayOf(26, 10, 1, 16, 0, 0),
        intArrayOf(44, 16, 1, 28, 0, 0),
        intArrayOf(70, 26, 1, 44, 0, 0),
        intArrayOf(100, 18, 2, 32, 0, 0),
        intArrayOf(134, 24, 2, 43, 0, 0),
        intArrayOf(172, 16, 4, 27, 0, 0),
        intArrayOf(196, 18, 4, 31, 0, 0),
        intArrayOf(242, 22, 2, 38, 2, 39),
        intArrayOf(292, 22, 3, 36, 2, 37),
        intArrayOf(346, 26, 4, 43, 1, 44)
    )

    // ISO/IEC 18004 Table E.1
    private val ALIGN_CENTERS = arrayOf(
        intArrayOf(),
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50)
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) {
                x = x xor 0x11D
            }
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val factor = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
            }
            poly = next
        }
        return poly
    }

    private fun rsEncode(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGeneratorPoly(ecLen)
        val res = IntArray(data.size + ecLen)
        System.arraycopy(data, 0, res, 0, data.size)
        for (i in data.indices) {
            val coef = res[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    res[i + j] = res[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return res.copyOfRange(data.size, res.size)
    }

    private fun computeFormatInfo(eccFormatBits: Int, mask: Int): Int {
        val data = (eccFormatBits shl 3) or mask
        var rem = data shl 10
        val gen = 0b10100110111
        for (i in 14 downTo 10) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (gen shl (i - 10))
            }
        }
        return ((data shl 10) or rem) xor 0b101010000010010
    }

    private fun computeVersionInfo(version: Int): Int {
        var rem = version shl 12
        val gen = 0b1111100100101
        for (i in 17 downTo 12) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (gen shl (i - 12))
            }
        }
        return (version shl 12) or rem
    }

    fun encodeQrMatrix(text: String, eccLevel: QrEccLevel = QrEccLevel.M): QrMatrix {
        val raw = text.toByteArray(Charsets.UTF_8)
        val table = if (eccLevel == QrEccLevel.M) RS_BLOCKS_M else RS_BLOCKS_L

        var chosenVersion = -1
        for (v in 1..10) {
            val spec = table[v]
            val dataCw = spec[2] * spec[3] + spec[4] * spec[5]
            val ccBits = if (v <= 9) 8 else 16
            if (4 + ccBits + raw.size * 8 <= dataCw * 8) {
                chosenVersion = v
                break
            }
        }
        if (chosenVersion == -1) {
            if (eccLevel == QrEccLevel.M) {
                return encodeQrMatrix(text, QrEccLevel.L)
            }
            throw IllegalArgumentException("QR payload too long (${raw.size} bytes, max 271 for V10-L)")
        }

        val v = chosenVersion
        val spec = table[v]
        val ecLen = spec[1]
        val g1Blocks = spec[2]
        val g1DataCw = spec[3]
        val g2Blocks = spec[4]
        val g2DataCw = spec[5]
        val totalDataCw = g1Blocks * g1DataCw + g2Blocks * g2DataCw
        val ccBits = if (v <= 9) 8 else 16

        // Build bit buffer
        val bits = ArrayList<Int>(totalDataCw * 8 + 16)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        pushBits(0b0100, 4) // Byte mode indicator
        pushBits(raw.size, ccBits)
        for (b in raw) {
            pushBits(b.toInt() and 0xFF, 8)
        }
        val terminator = minOf(4, totalDataCw * 8 - bits.size)
        pushBits(0, terminator)
        while (bits.size % 8 != 0) {
            bits.add(0)
        }

        val dataBytes = IntArray(totalDataCw)
        val byteCount = bits.size / 8
        for (i in 0 until byteCount) {
            var value = 0
            for (j in 0 until 8) {
                value = (value shl 1) or bits[i * 8 + j]
            }
            dataBytes[i] = value
        }
        var padToggle = true
        for (i in byteCount until totalDataCw) {
            dataBytes[i] = if (padToggle) 0xEC else 0x11
            padToggle = !padToggle
        }

        // Split into RS blocks & compute EC codewords
        val dataBlocks = ArrayList<IntArray>(g1Blocks + g2Blocks)
        val ecBlocks = ArrayList<IntArray>(g1Blocks + g2Blocks)
        var offset = 0
        for (b in 0 until g1Blocks) {
            val blk = dataBytes.copyOfRange(offset, offset + g1DataCw)
            offset += g1DataCw
            dataBlocks.add(blk)
            ecBlocks.add(rsEncode(blk, ecLen))
        }
        for (b in 0 until g2Blocks) {
            val blk = dataBytes.copyOfRange(offset, offset + g2DataCw)
            offset += g2DataCw
            dataBlocks.add(blk)
            ecBlocks.add(rsEncode(blk, ecLen))
        }

        // Interleave data codewords, then EC codewords
        val totalCw = spec[0]
        val interleaved = IntArray(totalCw)
        var pos = 0
        val maxDataBlockLen = dataBlocks.maxOf { it.size }
        for (i in 0 until maxDataBlockLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) {
                    interleaved[pos++] = blk[i]
                }
            }
        }
        for (i in 0 until ecLen) {
            for (eb in ecBlocks) {
                interleaved[pos++] = eb[i]
            }
        }

        val remBits = if (v in 2..6) 7 else 0
        val finalBits = BooleanArray(interleaved.size * 8 + remBits)
        var fb = 0
        for (cw in interleaved) {
            for (i in 7 downTo 0) {
                finalBits[fb++] = ((cw ushr i) and 1) == 1
            }
        }

        val size = 17 + 4 * v
        val modules = BooleanArray(size * size)
        val isFunc = BooleanArray(size * size)

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            val idx = r * size + c
            modules[idx] = dark
            isFunc[idx] = true
        }

        fun placeFinder(r0: Int, c0: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = r0 + dr
                    val c = c0 + dc
                    if (r in 0 until size && c in 0 until size) {
                        val inOuter = dr in 0..6 && dc in 0..6
                        if (!inOuter) {
                            setFunc(r, c, false)
                        } else {
                            val dark = dr == 0 || dr == 6 || dc == 0 || dc == 6 ||
                                (dr in 2..4 && dc in 2..4)
                            setFunc(r, c, dark)
                        }
                    }
                }
            }
        }

        placeFinder(0, 0)
        placeFinder(0, size - 7)
        placeFinder(size - 7, 0)

        // Alignment patterns
        val centers = ALIGN_CENTERS[v]
        for (r0 in centers) {
            for (c0 in centers) {
                if (isFunc[r0 * size + c0]) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val dark = abs(dr) == 2 || abs(dc) == 2 || (dr == 0 && dc == 0)
                        setFunc(r0 + dr, c0 + dc, dark)
                    }
                }
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2) == 0
            if (!isFunc[6 * size + i]) setFunc(6, i, dark)
            if (!isFunc[i * size + 6]) setFunc(i, 6, dark)
        }

        // Dark module
        setFunc(4 * v + 9, 8, true)

        // Reserve format info areas
        for (i in 0..8) {
            if (!isFunc[8 * size + i]) setFunc(8, i, false)
            if (!isFunc[i * size + 8]) setFunc(i, 8, false)
        }
        for (i in 0 until 8) {
            setFunc(8, size - 1 - i, false)
        }
        for (i in 0 until 7) {
            setFunc(size - 1 - i, 8, false)
        }

        // Version info (V7..V10)
        if (v >= 7) {
            val vi = computeVersionInfo(v)
            for (i in 0 until 18) {
                val dark = ((vi ushr i) and 1) == 1
                val a = i / 3
                val b = size - 11 + (i % 3)
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        // Place data bits in zig-zag order skipping column 6
        var bitIdx = 0
        var upward = true
        var c = size - 1
        while (c > 0) {
            if (c == 6) c -= 1
            if (upward) {
                for (r in size - 1 downTo 0) {
                    for (dc in 0..1) {
                        val col = c - dc
                        val idx = r * size + col
                        if (!isFunc[idx]) {
                            modules[idx] = if (bitIdx < finalBits.size) finalBits[bitIdx++] else false
                        }
                    }
                }
            } else {
                for (r in 0 until size) {
                    for (dc in 0..1) {
                        val col = c - dc
                        val idx = r * size + col
                        if (!isFunc[idx]) {
                            modules[idx] = if (bitIdx < finalBits.size) finalBits[bitIdx++] else false
                        }
                    }
                }
            }
            upward = !upward
            c -= 2
        }

        // Evaluate all 8 masks & pick lowest ISO/IEC 18004 penalty
        var bestScore = Int.MAX_VALUE
        var bestModules = modules
        for (mask in 0..7) {
            val cand = modules.copyOf()
            for (r in 0 until size) {
                for (col in 0 until size) {
                    val idx = r * size + col
                    if (!isFunc[idx] && maskCondition(mask, r, col)) {
                        cand[idx] = !cand[idx]
                    }
                }
            }
            drawFormatBits(cand, size, v, eccLevel.formatBits, mask)
            val score = penaltyScore(cand, size)
            if (score < bestScore) {
                bestScore = score
                bestModules = cand
            }
        }

        return QrMatrix(v, eccLevel, size, bestModules)
    }

    private fun maskCondition(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2 + (r * c) % 3) == 0
        6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0
        else -> (((r + c) % 2 + (r * c) % 3) % 2) == 0
    }

    private fun drawFormatBits(mat: BooleanArray, size: Int, version: Int, eccFmt: Int, mask: Int) {
        val fi = computeFormatInfo(eccFmt, mask)
        // Copy 1: top-left finder
        for (i in 0..5) {
            mat[8 * size + i] = ((fi ushr (14 - i)) and 1) == 1
        }
        mat[8 * size + 7] = ((fi ushr 8) and 1) == 1
        mat[8 * size + 8] = ((fi ushr 7) and 1) == 1
        mat[7 * size + 8] = ((fi ushr 6) and 1) == 1
        for (i in 0..5) {
            mat[(5 - i) * size + 8] = ((fi ushr (5 - i)) and 1) == 1
        }
        // Copy 2: bottom-left vertical + top-right horizontal
        for (i in 0 until 7) {
            mat[(size - 1 - i) * size + 8] = ((fi ushr (14 - i)) and 1) == 1
        }
        for (i in 0 until 8) {
            mat[8 * size + (size - 8 + i)] = ((fi ushr (7 - i)) and 1) == 1
        }
        // Dark module
        mat[(4 * version + 9) * size + 8] = true
    }

    private fun penaltyScore(mat: BooleanArray, size: Int): Int {
        var score = 0
        // N1: horizontal & vertical runs >= 5
        for (r in 0 until size) {
            var run = 1
            for (c in 1 until size) {
                if (mat[r * size + c] == mat[r * size + c - 1]) {
                    run++
                } else {
                    if (run >= 5) score += 3 + (run - 5)
                    run = 1
                }
            }
            if (run >= 5) score += 3 + (run - 5)
        }
        for (c in 0 until size) {
            var run = 1
            for (r in 1 until size) {
                if (mat[r * size + c] == mat[(r - 1) * size + c]) {
                    run++
                } else {
                    if (run >= 5) score += 3 + (run - 5)
                    run = 1
                }
            }
            if (run >= 5) score += 3 + (run - 5)
        }
        // N2: 2x2 same-color blocks
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val b = mat[r * size + c]
                if (b == mat[r * size + c + 1] &&
                    b == mat[(r + 1) * size + c] &&
                    b == mat[(r + 1) * size + c + 1]
                ) {
                    score += 3
                }
            }
        }
        // N3: finder-like pattern 1:1:3:1:1 with 4 light modules on either side
        for (r in 0 until size) {
            for (c in 0..size - 11) {
                if (matchesFinderLikeRow(mat, size, r, c)) score += 40
            }
        }
        for (c in 0 until size) {
            for (r in 0..size - 11) {
                if (matchesFinderLikeCol(mat, size, r, c)) score += 40
            }
        }
        // N4: dark ratio deviation from 50%
        var darkCount = 0
        for (b in mat) if (b) darkCount++
        val pct = darkCount * 100.0 / mat.size
        val k = (abs(pct - 50.0) / 5.0).toInt()
        score += k * 10
        return score
    }

    private fun matchesFinderLikeRow(mat: BooleanArray, size: Int, r: Int, c: Int): Boolean {
        val base = r * size + c
        val p1 = mat[base] && !mat[base + 1] && mat[base + 2] && mat[base + 3] && mat[base + 4] &&
            !mat[base + 5] && mat[base + 6] && !mat[base + 7] && !mat[base + 8] && !mat[base + 9] && !mat[base + 10]
        if (p1) return true
        return !mat[base] && !mat[base + 1] && !mat[base + 2] && !mat[base + 3] && mat[base + 4] &&
            !mat[base + 5] && mat[base + 6] && mat[base + 7] && mat[base + 8] && !mat[base + 9] && mat[base + 10]
    }

    private fun matchesFinderLikeCol(mat: BooleanArray, size: Int, r: Int, c: Int): Boolean {
        val p1 = mat[r * size + c] && !mat[(r + 1) * size + c] && mat[(r + 2) * size + c] &&
            mat[(r + 3) * size + c] && mat[(r + 4) * size + c] && !mat[(r + 5) * size + c] &&
            mat[(r + 6) * size + c] && !mat[(r + 7) * size + c] && !mat[(r + 8) * size + c] &&
            !mat[(r + 9) * size + c] && !mat[(r + 10) * size + c]
        if (p1) return true
        return !mat[r * size + c] && !mat[(r + 1) * size + c] && !mat[(r + 2) * size + c] &&
            !mat[(r + 3) * size + c] && mat[(r + 4) * size + c] && !mat[(r + 5) * size + c] &&
            mat[(r + 6) * size + c] && mat[(r + 7) * size + c] && mat[(r + 8) * size + c] &&
            !mat[(r + 9) * size + c] && mat[(r + 10) * size + c]
    }
}
