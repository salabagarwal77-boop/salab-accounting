package com.salab.accounting.features.thermalprint

import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class ThermalPaperWidth(val id: String, val label: String, val cols: Int) {
    MM_58("58mm", "58mm (32 col)", 32),
    MM_80("80mm", "80mm (48 col)", 48);

    companion object {
        fun fromId(raw: String?): ThermalPaperWidth =
            if (raw?.trim().equals("58mm", ignoreCase = true)) MM_58 else MM_80
    }
}

data class ThermalReceiptLine(
    val name: String,
    val qty: Double,
    val unit: String,
    val rate: Double,
    val total: Double,
    val freeQty: Double = 0.0,
    val variantName: String = ""
)

data class ThermalReceiptData(
    val firmName: String,
    val address: String = "",
    val phone: String = "",
    val gstin: String = "",
    val title: String = "TAX INVOICE",
    val billNo: String = "",
    val dateDisplay: String = "",
    val partyName: String = "",
    val partyPhone: String = "",
    val lines: List<ThermalReceiptLine> = emptyList(),
    val subtotal: Double = 0.0,
    val taxAmount: Double = 0.0,
    val isInterState: Boolean = false,
    val discountAmount: Double = 0.0,
    val extraCharge: Double = 0.0,
    val extraChargeLabel: String = "Charges",
    val roundOff: Double = 0.0,
    val grandTotal: Double = 0.0,
    val paidAmount: Double = 0.0,
    val balanceDue: Double = 0.0,
    val payMode: String = "Cash",
    val bankLine: String = "",
    val upiId: String = "",
    val upiQrPayload: String = "",
    val termsText: String = "",
    val footerText: String = "Thank You! Visit Again",
    val hideAmounts: Boolean = false
)

/**
 * Pure-JVM ESC/POS byte stream generator for 58mm (32-col) and 80mm (48-col) Bluetooth/USB thermal printers.
 * Includes ASCII sanitization (e.g. INR symbol -> Rs.), word-wrapping, column alignment, and native GS ( k QR codes.
 */
object EscPosCommandBuilder {

    // Core ESC/POS commands
    private val CMD_INIT = byteArrayOf(0x1B, 0x40)
    private val CMD_ALIGN_LEFT = byteArrayOf(0x1B, 0x61, 0x00)
    private val CMD_ALIGN_CENTER = byteArrayOf(0x1B, 0x61, 0x01)
    private val CMD_ALIGN_RIGHT = byteArrayOf(0x1B, 0x61, 0x02)
    private val CMD_BOLD_ON = byteArrayOf(0x1B, 0x45, 0x01)
    private val CMD_BOLD_OFF = byteArrayOf(0x1B, 0x45, 0x00)
    private val CMD_DOUBLE_H_ON = byteArrayOf(0x1D, 0x21, 0x01)
    private val CMD_SIZE_NORMAL = byteArrayOf(0x1D, 0x21, 0x00)
    private val CMD_FEED_4 = byteArrayOf(0x1B, 0x64, 0x04)
    private val CMD_PARTIAL_CUT = byteArrayOf(0x1D, 0x56, 0x42, 0x03)

    private fun fmtMoney(v: Double): String {
        val safe = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0
        return "%.2f".format(Locale.US, safe)
    }

    private fun fmtQty(v: Double): String {
        if (!v.isFinite()) return "0"
        val r = round(v * 100.0) / 100.0
        return if (r % 1.0 == 0.0) "%.0f".format(Locale.US, r) else "%.2f".format(Locale.US, r).trimEnd('0').trimEnd('.')
    }

    /**
     * Converts Unicode punctuation and rupee symbols to printable ASCII so budget ESC/POS printers never output garbled glyphs.
     */
    fun sanitizeAscii(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '\u20B9' -> sb.append("Rs.")
                '\u2013', '\u2014', '\u2212' -> sb.append('-')
                '\u2022', '\u00B7' -> sb.append('|')
                '\u2018', '\u2019' -> sb.append('\'')
                '\u201C', '\u201D' -> sb.append('"')
                '\u2192' -> sb.append("->")
                '\u00A0' -> sb.append(' ')
                '\n', '\r', '\t' -> sb.append(' ')
                else -> {
                    if (ch.code in 32..126) {
                        sb.append(ch)
                    } else if (ch.code > 126) {
                        // Skip non-ASCII script chars unsupported by default CP437 thermal firmware
                    }
                }
            }
        }
        return sb.toString().replace(Regex("\\s{2,}"), " ").trim()
    }

    fun wrapText(raw: String, maxCols: Int): List<String> {
        val width = maxCols.coerceAtLeast(16)
        val clean = sanitizeAscii(raw)
        if (clean.isEmpty()) return emptyList()
        val words = clean.split(' ')
        val out = mutableListOf<String>()
        var line = StringBuilder()
        for (w in words) {
            if (w.isEmpty()) continue
            if (w.length > width) {
                if (line.isNotEmpty()) {
                    out.add(line.toString())
                    line = StringBuilder()
                }
                var idx = 0
                while (idx < w.length) {
                    val end = (idx + width).coerceAtMost(w.length)
                    out.add(w.substring(idx, end))
                    idx = end
                }
                continue
            }
            if (line.isEmpty()) {
                line.append(w)
            } else if (line.length + 1 + w.length <= width) {
                line.append(' ').append(w)
            } else {
                out.add(line.toString())
                line = StringBuilder(w)
            }
        }
        if (line.isNotEmpty()) out.add(line.toString())
        return out
    }

    fun formatLeftRight(left: String, right: String, cols: Int): String {
        val width = cols.coerceAtLeast(16)
        val r = sanitizeAscii(right)
        val maxLeft = (width - r.length - 1).coerceAtLeast(1)
        val l = sanitizeAscii(left).let { if (it.length > maxLeft) it.take(maxLeft) else it }
        val spaces = (width - l.length - r.length).coerceAtLeast(1)
        return l + " ".repeat(spaces) + r
    }

    fun centerLine(raw: String, cols: Int): String {
        val s = sanitizeAscii(raw).take(cols.coerceAtLeast(1))
        val pad = ((cols - s.length) / 2).coerceAtLeast(0)
        return " ".repeat(pad) + s
    }

    fun divider(cols: Int, ch: Char = '-'): String = ch.toString().repeat(cols.coerceAtLeast(16))

    /**
     * Native ESC/POS QR Code (GS ( k, Model 2, ECC M). Works on standard 58mm/80mm thermal printers.
     */
    fun buildNativeQrCommands(payload: String, moduleSize: Int = 5): ByteArray {
        val data = payload.trim().toByteArray(Charsets.UTF_8)
        if (data.isEmpty() || data.size > 400) return ByteArray(0)
        val sz = moduleSize.coerceIn(3, 8).toByte()
        val storeLen = data.size + 3
        val pL = (storeLen and 0xFF).toByte()
        val pH = ((storeLen ushr 8) and 0xFF).toByte()

        val out = ByteArrayOutputStream()
        // Select Model 2
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00))
        // Module size
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, sz))
        // Error correction level M (49 = 0x31)
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x31))
        // Store symbol data
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, pL, pH, 0x31, 0x50, 0x30))
        out.write(data)
        // Print stored QR symbol
        out.write(byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30))
        out.write('\n'.code)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeLine(text: String) {
        write(text.toByteArray(Charsets.US_ASCII))
        write('\n'.code)
    }

    fun buildReceiptBytes(
        data: ThermalReceiptData,
        width: ThermalPaperWidth = ThermalPaperWidth.MM_80,
        autoCut: Boolean = true,
        includeUpiQr: Boolean = true
    ): ByteArray {
        val cols = width.cols
        val out = ByteArrayOutputStream()
        out.write(CMD_INIT)

        // Header
        out.write(CMD_ALIGN_CENTER)
        out.write(CMD_BOLD_ON)
        out.write(CMD_DOUBLE_H_ON)
        wrapText(data.firmName.ifBlank { "SALAB ACCOUNTING" }.uppercase(Locale.US), cols).forEach {
            out.writeLine(it)
        }
        out.write(CMD_SIZE_NORMAL)
        out.write(CMD_BOLD_OFF)

        if (data.address.isNotBlank()) {
            wrapText(data.address, cols).forEach { out.writeLine(it) }
        }
        if (data.phone.isNotBlank()) {
            out.writeLine("Ph: ${sanitizeAscii(data.phone)}")
        }
        if (data.gstin.isNotBlank()) {
            out.writeLine("GSTIN: ${sanitizeAscii(data.gstin)}")
        }

        out.write(CMD_BOLD_ON)
        out.writeLine(sanitizeAscii(data.title.ifBlank { "INVOICE" }))
        out.write(CMD_BOLD_OFF)

        // Meta
        out.write(CMD_ALIGN_LEFT)
        out.writeLine(divider(cols))
        val billLbl = if (data.billNo.isNotBlank()) "#${sanitizeAscii(data.billNo)}" else "-"
        out.writeLine(formatLeftRight("Bill: $billLbl", data.dateDisplay, cols))
        if (data.partyName.isNotBlank()) {
            wrapText("Party: ${data.partyName}", cols).forEach { out.writeLine(it) }
        }
        if (data.partyPhone.isNotBlank()) {
            out.writeLine("Mob: ${sanitizeAscii(data.partyPhone)}")
        }
        out.writeLine(divider(cols))

        // Column header
        out.write(CMD_BOLD_ON)
        if (data.hideAmounts) {
            out.writeLine(formatLeftRight("Item", "Qty", cols))
        } else {
            out.writeLine(formatLeftRight("Item  Qty x Rate", "Amt", cols))
        }
        out.write(CMD_BOLD_OFF)
        out.writeLine(divider(cols))

        // Lines
        data.lines.forEach { ln ->
            val title = buildString {
                append(sanitizeAscii(ln.name))
                if (ln.variantName.isNotBlank()) {
                    append(" (")
                    append(sanitizeAscii(ln.variantName))
                    append(')')
                }
            }
            wrapText(title, cols).forEach { out.writeLine(it) }
            val freeSuffix = if (ln.freeQty > 0.005) " +${fmtQty(ln.freeQty)} Free" else ""
            val qtyPart = "${fmtQty(ln.qty)} ${sanitizeAscii(ln.unit)}$freeSuffix"
            if (data.hideAmounts) {
                out.writeLine(formatLeftRight("  ", qtyPart, cols))
            } else {
                out.writeLine(formatLeftRight("  $qtyPart x ${fmtMoney(ln.rate)}", fmtMoney(ln.total), cols))
            }
        }

        out.writeLine(divider(cols))

        // Totals
        if (!data.hideAmounts) {
            if (abs(data.subtotal) > 0.005 && abs(data.subtotal - data.grandTotal) > 0.009) {
                out.writeLine(formatLeftRight("Subtotal", fmtMoney(data.subtotal), cols))
            }
            if (data.discountAmount > 0.005) {
                out.writeLine(formatLeftRight("Discount", "-${fmtMoney(data.discountAmount)}", cols))
            }
            if (data.taxAmount > 0.005) {
                if (data.isInterState) {
                    out.writeLine(formatLeftRight("IGST", fmtMoney(data.taxAmount), cols))
                } else {
                    val half = round((data.taxAmount / 2.0) * 100.0) / 100.0
                    val sgst = round((data.taxAmount - half) * 100.0) / 100.0
                    out.writeLine(formatLeftRight("CGST", fmtMoney(half), cols))
                    out.writeLine(formatLeftRight("SGST", fmtMoney(sgst), cols))
                }
            }
            if (abs(data.extraCharge) > 0.005) {
                out.writeLine(formatLeftRight(data.extraChargeLabel.take(20), fmtMoney(data.extraCharge), cols))
            }
            if (abs(data.roundOff) > 0.005) {
                out.writeLine(formatLeftRight("Round Off", fmtMoney(data.roundOff), cols))
            }

            out.write(CMD_BOLD_ON)
            out.write(CMD_DOUBLE_H_ON)
            out.writeLine(formatLeftRight("TOTAL", "Rs.${fmtMoney(data.grandTotal)}", cols))
            out.write(CMD_SIZE_NORMAL)
            out.write(CMD_BOLD_OFF)

            out.writeLine(formatLeftRight("Paid: ${fmtMoney(data.paidAmount)}", "Due: ${fmtMoney(data.balanceDue)}", cols))
            if (data.payMode.isNotBlank()) {
                out.writeLine("Mode: ${sanitizeAscii(data.payMode)}")
            }
            out.writeLine(divider(cols))
        }

        // Bank & Native UPI QR
        out.write(CMD_ALIGN_CENTER)
        if (data.bankLine.isNotBlank()) {
            wrapText(data.bankLine, cols).forEach { out.writeLine(it) }
        }
        if (includeUpiQr && data.upiQrPayload.isNotBlank() && !data.hideAmounts) {
            out.writeLine("Scan & Pay via UPI")
            out.write(buildNativeQrCommands(data.upiQrPayload, moduleSize = if (width == ThermalPaperWidth.MM_58) 4 else 5))
            if (data.upiId.isNotBlank()) {
                out.writeLine(sanitizeAscii(data.upiId))
            }
        }
        if (data.termsText.isNotBlank()) {
            wrapText(data.termsText, cols).forEach { out.writeLine(it) }
        }
        out.writeLine("")
        out.write(CMD_BOLD_ON)
        wrapText(data.footerText.ifBlank { "Thank You! Visit Again" }, cols).forEach { out.writeLine(it) }
        out.write(CMD_BOLD_OFF)

        out.write(CMD_FEED_4)
        if (autoCut) {
            out.write(CMD_PARTIAL_CUT)
        }
        return out.toByteArray()
    }

    fun buildTestPrintBytes(
        firmName: String,
        width: ThermalPaperWidth = ThermalPaperWidth.MM_80,
        autoCut: Boolean = true
    ): ByteArray {
        val sample = ThermalReceiptData(
            firmName = firmName.ifBlank { "Salab Accounting" },
            title = "PRINTER TEST SLIP",
            billNo = "TEST-1",
            dateDisplay = width.id,
            partyName = "Bluetooth ESC/POS Check",
            lines = listOf(
                ThermalReceiptLine("Sample Item A", 2.0, "Pcs", 150.0, 300.0),
                ThermalReceiptLine("Sample Item B", 1.0, "Box", 450.0, 450.0)
            ),
            subtotal = 750.0,
            grandTotal = 750.0,
            paidAmount = 750.0,
            balanceDue = 0.0,
            payMode = "Cash",
            footerText = "Printer Connected OK!"
        )
        return buildReceiptBytes(sample, width = width, autoCut = autoCut, includeUpiQr = false)
    }

    fun buildReceiptPreviewText(
        data: ThermalReceiptData,
        width: ThermalPaperWidth = ThermalPaperWidth.MM_80
    ): String {
        val cols = width.cols
        val sb = StringBuilder()
        sb.appendLine(centerLine(data.firmName.uppercase(Locale.US), cols))
        if (data.gstin.isNotBlank()) sb.appendLine(centerLine("GSTIN: ${data.gstin}", cols))
        sb.appendLine(centerLine(data.title, cols))
        sb.appendLine(divider(cols))
        sb.appendLine(formatLeftRight("Bill: #${data.billNo.ifBlank { "-" }}", data.dateDisplay, cols))
        if (data.partyName.isNotBlank()) sb.appendLine("Party: ${sanitizeAscii(data.partyName).take(cols - 7)}")
        sb.appendLine(divider(cols))
        data.lines.forEach { ln ->
            wrapText(ln.name, cols).forEach { sb.appendLine(it) }
            if (!data.hideAmounts) {
                sb.appendLine(formatLeftRight("  ${fmtQty(ln.qty)} ${ln.unit} x ${fmtMoney(ln.rate)}", fmtMoney(ln.total), cols))
            }
        }
        sb.appendLine(divider(cols))
        if (!data.hideAmounts) {
            sb.appendLine(formatLeftRight("TOTAL", "Rs.${fmtMoney(data.grandTotal)}", cols))
            sb.appendLine(formatLeftRight("Paid: ${fmtMoney(data.paidAmount)}", "Due: ${fmtMoney(data.balanceDue)}", cols))
        }
        sb.appendLine(centerLine(data.footerText.ifBlank { "Thank You! Visit Again" }, cols))
        return sb.toString().trimEnd()
    }
}
