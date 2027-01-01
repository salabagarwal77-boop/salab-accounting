package com.salab.accounting.features.barcode

import java.util.Locale
import kotlin.math.abs

enum class LabelSheetPreset(
    val id: String,
    val label: String,
    val pageW: Int,
    val pageH: Int,
    val cols: Int,
    val rows: Int,
    val marginX: Float,
    val marginY: Float,
    val gapX: Float,
    val gapY: Float
) {
    A4_24("a4_24", "A4 • 24 Labels (3×8)", 595, 842, 3, 8, 18f, 36f, 8f, 6f),
    A4_40("a4_40", "A4 • 40 Labels (4×10)", 595, 842, 4, 10, 14f, 30f, 6f, 4f),
    A4_65("a4_65", "A4 • 65 Labels (5×13)", 595, 842, 5, 13, 12f, 28f, 5f, 3f),
    THERMAL_50X25("t_50x25", "Thermal 50×25 mm", 142, 71, 1, 1, 4f, 3f, 0f, 0f);

    val perPage: Int get() = cols * rows
}

data class EncodedBarcode(
    val text: String,
    val format: String, // "CODE128B" | "EAN13"
    val modules: BooleanArray
)

data class BarcodeVariantCandidate(
    val name: String,
    val barcode: String = ""
)

data class BarcodeItemCandidate(
    val itemId: Long,
    val itemCode: String = "",
    val variants: List<BarcodeVariantCandidate> = emptyList()
)

data class BarcodeScanMatch(
    val itemId: Long,
    val variantName: String = ""
)

/**
 * Pure-JVM ISO/IEC 15417 Code-128B & ISO/IEC 15420 EAN-13 encoder + lightweight 1D scanline decoder.
 * Zero external libraries & zero Android dependencies — works completely offline & testable in JUnit.
 */
object BarcodeLogic {

    // Exact ISO/IEC 15417 bar/space width patterns for values 0..106
    val CODE128_PATTERNS: Array<String> = arrayOf(
        "212222","222122","222221","121223","121322","131222","122213","122312","132212","221213",
        "221312","231212","112232","122132","122231","113222","123122","123221","223211","221132",
        "221231","213212","223112","312131","311222","321122","321221","312212","322112","322211",
        "212123","212321","232121","111323","131123","131321","112313","132113","132311","211313",
        "231113","231311","112133","112331","132131","113123","113321","133121","313121","211331",
        "231131","213113","213311","213131","311123","311321","331121","312113","312311","332111",
        "314111","221411","431111","111224","111422","121124","121421","141122","141221","112214",
        "112412","122114","122411","142112","142211","241211","221114","413111","241112","134111",
        "111242","121142","121241","114212","124112","124211","411212","421112","421211","212141",
        "214121","412121","111143","111341","131141","114113","114311","411113","411311","113141",
        "114131","311141","411131","211412","211214","211232","2331112"
    )

    private val EAN_L = arrayOf("3211","2221","2122","1411","1132","1231","1114","1312","1213","3112")
    private val EAN_G = Array(10) { EAN_L[it].reversed() }
    private val EAN_R = EAN_L
    private val EAN_FIRST_PARITY = arrayOf(
        "LLLLLL","LLGLGG","LLGGLG","LLGGGL","LGLLGG",
        "LGGLLG","LGGGLL","LGLGLG","LGLGGL","LGGLGL"
    )

    fun sanitizeCode128Text(raw: String): String =
        raw.trim().filter { it.code in 32..126 }.take(32)

    fun computeEan13CheckDigit(first12: String): Int {
        require(first12.length == 12 && first12.all { it.isDigit() }) { "Need 12 digits" }
        var sum = 0
        for (i in 0 until 12) {
            val d = first12[i] - '0'
            sum += if (i % 2 == 0) d else d * 3
        }
        return (10 - (sum % 10)) % 10
    }

    fun isValidEan13(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.length != 13 || !clean.all { it.isDigit() }) return false
        return computeEan13CheckDigit(clean.substring(0, 12)) == (clean[12] - '0')
    }

    /**
     * Generates a valid internal 13-digit EAN-13 barcode (prefix 200 = GS1 in-store restricted circulation).
     */
    fun generateInternalEan13(itemId: Long): String {
        val body9 = (abs(itemId) % 1_000_000_000L).toString().padStart(9, '0')
        val first12 = "200$body9"
        return "$first12${computeEan13CheckDigit(first12)}"
    }

    fun generateVariantEan13(itemId: Long, variantName: String, avoidCodes: Set<String> = emptySet()): String {
        val seedText = "${abs(itemId)}::${variantName.trim().lowercase(Locale.US)}"
        var h = 2166136261L
        for (ch in seedText) { h = h xor ch.code.toLong(); h = (h * 16777619L) and 0xFFFFFFFFL }
        var num = h % 1_000_000_000L
        repeat(500) {
            val body9 = num.toString().padStart(9, '0')
            val first12 = "201$body9"
            val cand = "$first12${computeEan13CheckDigit(first12)}"
            if (cand !in avoidCodes) return cand
            num = (num + 1L) % 1_000_000_000L
        }
        val b9 = (num % 1_000_000_000L).toString().padStart(9, '0')
        return "201$b9${computeEan13CheckDigit("201$b9")}"
    }

    fun effectiveItemBarcode(itemId: Long, savedCode: String): String = savedCode.trim().ifBlank { generateInternalEan13(itemId) }

    fun resolveItemOrVariantBarcodeMatch(scannedRaw: String, candidates: List<BarcodeItemCandidate>): BarcodeScanMatch? {
        val q = scannedRaw.trim()
        if (q.isEmpty()) return null
        for (item in candidates) for (v in item.variants) {
            val vb = v.barcode.trim()
            if (vb.isNotEmpty() && vb.equals(q, ignoreCase = true)) return BarcodeScanMatch(item.itemId, v.name)
        }
        for (item in candidates) {
            val ic = item.itemCode.trim()
            if (ic.isNotEmpty() && ic.equals(q, ignoreCase = true)) return BarcodeScanMatch(item.itemId, "")
        }
        for (item in candidates) {
            val used = HashSet<String>()
            item.itemCode.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) }
            for (v in item.variants) {
                val vb = v.barcode.trim()
                if (vb.isNotEmpty()) used.add(vb)
                else {
                    val gen = generateVariantEan13(item.itemId, v.name, used); used.add(gen)
                    if (gen.equals(q, ignoreCase = true)) return BarcodeScanMatch(item.itemId, v.name)
                }
            }
        }
        for (item in candidates) if (item.itemCode.trim().isEmpty()) {
            val gen = generateInternalEan13(item.itemId)
            if (gen.equals(q, ignoreCase = true)) return BarcodeScanMatch(item.itemId, "")
        }
        return null
    }

    fun encodeAuto(raw: String): EncodedBarcode? {
        val clean = sanitizeCode128Text(raw)
        if (clean.isEmpty()) return null
        return if (isValidEan13(clean)) {
            encodeEan13(clean)
        } else {
            encodeCode128B(clean)
        }
    }

    fun encodeCode128B(raw: String): EncodedBarcode? {
        val text = sanitizeCode128Text(raw)
        if (text.isEmpty()) return null
        val values = ArrayList<Int>(text.length + 3)
        values.add(104) // Start Code B
        var checksum = 104
        for (i in text.indices) {
            val v = text[i].code - 32
            values.add(v)
            checksum += v * (i + 1)
        }
        values.add(checksum % 103)
        values.add(106) // Stop

        val totalModules = (values.size - 1) * 11 + 13
        val mods = BooleanArray(totalModules)
        var pos = 0
        for (v in values) {
            val pat = CODE128_PATTERNS[v]
            var isBar = true
            for (c in pat) {
                val w = c - '0'
                repeat(w) {
                    mods[pos++] = isBar
                }
                isBar = !isBar
            }
        }
        return EncodedBarcode(text = text, format = "CODE128B", modules = mods)
    }

    fun encodeEan13(raw: String): EncodedBarcode? {
        val clean = raw.trim()
        if (!isValidEan13(clean)) return null
        val digits = IntArray(13) { clean[it] - '0' }
        val parity = EAN_FIRST_PARITY[digits[0]]
        val mods = BooleanArray(95)
        var pos = 0

        // Start guard 101
        mods[pos++] = true; mods[pos++] = false; mods[pos++] = true
        // Left 6 digits (start with space)
        for (i in 1..6) {
            val pat = if (parity[i - 1] == 'L') EAN_L[digits[i]] else EAN_G[digits[i]]
            var isBar = false
            for (c in pat) {
                repeat(c - '0') { mods[pos++] = isBar }
                isBar = !isBar
            }
        }
        // Center guard 01010
        mods[pos++] = false; mods[pos++] = true; mods[pos++] = false; mods[pos++] = true; mods[pos++] = false
        // Right 6 digits (start with bar)
        for (i in 7..12) {
            val pat = EAN_R[digits[i]]
            var isBar = true
            for (c in pat) {
                repeat(c - '0') { mods[pos++] = isBar }
                isBar = !isBar
            }
        }
        // End guard 101
        mods[pos++] = true; mods[pos++] = false; mods[pos++] = true
        return EncodedBarcode(text = clean, format = "EAN13", modules = mods)
    }

    // ---------- LIGHTWEIGHT 1D SCANLINE DECODER (CODE-128 & EAN-13) ----------

    fun decodeCode128Runs(runs: IntArray): String? {
        if (runs.size < 19) return null
        fun match6(start: Int): Int {
            var tot = 0
            for (k in 0 until 6) tot += runs[start + k]
            if (tot <= 0) return -1
            var bestV = -1
            var bestD = Double.MAX_VALUE
            val inv = 11.0 / tot.toDouble()
            for (v in 0 until 106) {
                val pat = CODE128_PATTERNS[v]
                var d = 0.0
                for (k in 0 until 6) {
                    d += abs(runs[start + k] * inv - (pat[k] - '0'))
                }
                if (d < bestD) {
                    bestD = d
                    bestV = v
                }
            }
            return if (bestD <= 2.35) bestV else -1
        }

        fun isStop7(start: Int): Boolean {
            if (start + 7 > runs.size) return false
            var tot = 0
            for (k in 0 until 7) tot += runs[start + k]
            if (tot <= 0) return false
            val pat = CODE128_PATTERNS[106]
            val inv = 13.0 / tot.toDouble()
            var d = 0.0
            for (k in 0 until 7) {
                d += abs(runs[start + k] * inv - (pat[k] - '0'))
            }
            if (d > 2.6) return false
            // Prevent false STOP matches on symbols like 'O', '@', '2', '6', '[', 'o' followed by a 1..4X bar.
            // A real Code-128 STOP bar is either the last run or followed by a wide quiet-zone space (>= 4.5X).
            if (start + 7 == runs.size) return true
            val moduleWidth = tot.toDouble() / 13.0
            return runs[start + 7] >= moduleWidth * 4.5
        }

        var start = 0
        while (start <= runs.size - 19) {
            val sVal = match6(start)
            if (sVal == 103 || sVal == 104 || sVal == 105) {
                val seq = ArrayList<Int>(24)
                seq.add(sVal)
                var pos = start + 6
                var foundStop = false
                while (pos + 6 <= runs.size) {
                    if (isStop7(pos)) {
                        foundStop = true
                        break
                    }
                    val v = match6(pos)
                    if (v == -1) break
                    seq.add(v)
                    pos += 6
                    if (seq.size > 48) break
                }
                if (foundStop && seq.size >= 3) {
                    var chk = seq[0]
                    val dataEnd = seq.size - 1
                    for (i in 1 until dataEnd) {
                        chk += seq[i] * i
                    }
                    if (chk % 103 == seq[dataEnd]) {
                        var mode = when (seq[0]) {
                            103 -> 'A'
                            105 -> 'C'
                            else -> 'B'
                        }
                        val sb = StringBuilder()
                        for (i in 1 until dataEnd) {
                            val dv = seq[i]
                            when (dv) {
                                100 -> mode = 'B'
                                99 -> mode = 'C'
                                101 -> mode = 'A'
                                103, 104, 105 -> Unit
                                else -> {
                                    if (mode == 'C' && dv in 0..99) {
                                        sb.append("%02d".format(Locale.US, dv))
                                    } else if (mode == 'B' && dv in 0..94) {
                                        sb.append((dv + 32).toChar())
                                    } else if (mode == 'A' && dv in 0..63) {
                                        sb.append((dv + 32).toChar())
                                    }
                                }
                            }
                        }
                        val decoded = sb.toString()
                        if (decoded.isNotEmpty()) return decoded
                    }
                }
            }
            start += 2
        }
        return null
    }

    fun decodeEan13Runs(runs: IntArray): String? {
        if (runs.size < 59) return null
        fun matchDigit(start: Int, table: Array<String>): Pair<Int, Double> {
            var tot = 0
            for (k in 0 until 4) tot += runs[start + k]
            if (tot <= 0) return -1 to 99.0
            val inv = 7.0 / tot.toDouble()
            var bestD = -1
            var bestErr = Double.MAX_VALUE
            for (digit in 0..9) {
                val pat = table[digit]
                var err = 0.0
                for (k in 0 until 4) {
                    err += abs(runs[start + k] * inv - (pat[k] - '0'))
                }
                if (err < bestErr) {
                    bestErr = err
                    bestD = digit
                }
            }
            return if (bestErr <= 1.7) bestD to bestErr else -1 to bestErr
        }

        fun checkUniformGuard(start: Int, len: Int): Boolean {
            var tot = 0
            for (k in 0 until len) tot += runs[start + k]
            if (tot <= 0) return false
            val scale = len.toDouble() / tot.toDouble()
            for (k in 0 until len) {
                if (abs(runs[start + k] * scale - 1.0) > 0.65) return false
            }
            return true
        }

        var start = 0
        while (start <= runs.size - 59) {
            if (checkUniformGuard(start, 3) &&
                checkUniformGuard(start + 27, 5) &&
                checkUniformGuard(start + 56, 3)
            ) {
                val left = IntArray(6)
                val parity = CharArray(6)
                var ok = true
                for (i in 0 until 6) {
                    val segStart = start + 3 + i * 4
                    val (ld, le) = matchDigit(segStart, EAN_L)
                    val (gd, ge) = matchDigit(segStart, EAN_G)
                    if (ld == -1 && gd == -1) {
                        ok = false
                        break
                    }
                    if (le <= ge) {
                        left[i] = ld
                        parity[i] = 'L'
                    } else {
                        left[i] = gd
                        parity[i] = 'G'
                    }
                }
                if (ok) {
                    val pStr = String(parity)
                    val firstDigit = EAN_FIRST_PARITY.indexOf(pStr)
                    if (firstDigit >= 0) {
                        val right = IntArray(6)
                        for (i in 0 until 6) {
                            val (rd, _) = matchDigit(start + 32 + i * 4, EAN_R)
                            if (rd == -1) {
                                ok = false
                                break
                            }
                            right[i] = rd
                        }
                        if (ok) {
                            val sb = StringBuilder(13)
                            sb.append(firstDigit)
                            left.forEach { sb.append(it) }
                            right.forEach { sb.append(it) }
                            val candidate = sb.toString()
                            if (isValidEan13(candidate)) return candidate
                        }
                    }
                }
            }
            start += 2
        }
        return null
    }

    /**
     * Extracts dark/light run-length array from a single grayscale row (0..255) using a local-average threshold
     * and attempts both upright and upside-down Code-128 & EAN-13 decoding.
     */
    fun decodeLuminanceRow(grayRow: IntArray): String? {
        val w = grayRow.size
        if (w < 120) return null

        // Global contrast gate — skip flat frames quickly
        var minV = 255
        var maxV = 0
        for (x in 0 until w) {
            val v = grayRow[x]
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        if (maxV - minV < 38) return null

        // Prefix sum for fast local adaptive threshold (handles uneven shop lighting)
        val prefix = IntArray(w + 1)
        for (x in 0 until w) prefix[x + 1] = prefix[x] + grayRow[x]
        val halfWin = (w / 10).coerceIn(24, 96)
        val isDark = BooleanArray(w)
        val globalMid = (minV + maxV) / 2
        for (x in 0 until w) {
            val l = (x - halfWin).coerceAtLeast(0)
            val r = (x + halfWin + 1).coerceAtMost(w)
            val localMean = (prefix[r] - prefix[l]) / (r - l)
            val thr = (localMean * 3 + globalMid) / 4 - 4
            isDark[x] = grayRow[x] < thr
        }

        // Convert to runs starting at the first dark bar
        var i = 0
        while (i < w && !isDark[i]) i++
        if (i >= w) return null
        val runsList = ArrayList<Int>(128)
        while (i < w) {
            val cur = isDark[i]
            val s = i
            while (i < w && isDark[i] == cur) i++
            runsList.add(i - s)
        }
        if (runsList.size % 2 == 0) runsList.removeAt(runsList.lastIndex)
        if (runsList.size < 19) return null

        val fwd = runsList.toIntArray()
        decodeEan13Runs(fwd)?.let { return it }
        decodeCode128Runs(fwd)?.let { return it }

        val rev = IntArray(fwd.size) { idx -> fwd[fwd.lastIndex - idx] }
        decodeEan13Runs(rev)?.let { return it }
        decodeCode128Runs(rev)?.let { return it }
        return null
    }
}
