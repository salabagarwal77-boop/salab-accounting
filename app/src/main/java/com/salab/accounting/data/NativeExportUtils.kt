package com.salab.accounting.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.ItemExtraMeta
import com.salab.accounting.ui.PartyExtraMeta
import com.salab.accounting.ui.PartySettings
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.BomExtraCost
import com.salab.accounting.ui.BomMaterial
import com.salab.accounting.ui.parseBomExtras
import com.salab.accounting.ui.parseBomMaterials
import com.salab.accounting.ui.parseTransportDetails
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.parseVariants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class ReportKpi(
    val label: String,
    val value: String,
    val colorHex: String = "#1565C0"
)

data class ReportDataset(
    val reportId: String,
    val title: String,
    val category: String,
    val dateRangeLabel: String,
    val filterSummary: String = "",
    val kpis: List<ReportKpi> = emptyList(),
    val headers: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val totalsRow: List<String> = emptyList(),
    val colWeights: List<Float> = emptyList(),
    val numericCols: Set<Int> = emptySet(),
    val footnote: String = "",
    val summaryTitle: String = "",
    val summaryHeaders: List<String> = emptyList(),
    val summaryRows: List<List<String>> = emptyList(),
    val summaryTotalsRow: List<String> = emptyList(),
    val summaryNumericCols: Set<Int> = emptySet(),
    val summaryNote: String = ""
)

data class FyBackupResult(
    val ok: Boolean,
    val fileName: String = "",
    val displayPath: String = "",
    val jsonString: String = "",
    val savedFile: File? = null,
    val error: String = ""
)

object NativeExportUtils {

    private val sharedGson by lazy { GsonBuilder().create() }
    internal val sharedPrettyGson by lazy { GsonBuilder().setPrettyPrinting().create() }
    private val billLineListType by lazy { object : TypeToken<List<BillLine>>() {}.type }

    internal fun parseBillLines(itemsJson: String): List<BillLine> = try {
        sharedGson.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    internal fun sanitizePdfFileName(prefix: String, txnType: String, txnNo: String, suffix: String = ""): String {
        val raw = buildString {
            if (prefix.isNotBlank()) append(prefix).append('_')
            append(txnType.trim().ifBlank { "Invoice" })
            append('_')
            append(txnNo.trim().ifBlank { "Bill" })
            if (suffix.isNotBlank()) append('_').append(suffix)
        }
        val safe = raw
            .replace("..", "_").replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.')
            .take(86)
            .ifBlank { "Salab_Invoice" }
        return "$safe.pdf"
    }

    internal data class HsnSummaryRow(
        val label: String,
        val taxable: Double?, // null for Bill Tax row so Taxable Total is never double-counted
        val ratePct: Double?, // null for aggregated "Others" row
        val tax: Double
    )

    internal fun resolvePdfPartyGstin(txn: TxnEntity, party: PartyEntity?): String =
        AccountingEngine.resolvePartyGstinForTxn(
            txn,
            party?.let { mapOf(it.id to it) } ?: emptyMap(),
            party?.takeIf { it.name.isNotBlank() }?.let { mapOf(it.name.trim().lowercase(Locale.US) to it) } ?: emptyMap()
        )

    internal fun buildHsnSummaryRows(
        lines: List<BillLine>,
        discFactor: Double,
        billTaxExtra: Double,
        billTaxPct: Double
    ): List<HsnSummaryRow> {
        val grouped = lines.groupBy { it.hsn.ifBlank { "NA" } to it.gst }.entries.toList()
        val rows = mutableListOf<HsnSummaryRow>()
        val limit = if (grouped.size > 10) 9 else grouped.size
        grouped.take(limit).forEach { (key, grp) ->
            val gTx = AccountingEngine.round2(grp.sumOf { it.taxable } * discFactor)
            val gTax = AccountingEngine.round2(grp.sumOf { it.tax } * discFactor)
            rows.add(HsnSummaryRow(key.first.take(14), gTx, key.second, gTax))
        }
        if (grouped.size > 10) {
            val rest = grouped.drop(9).flatMap { it.value }
            val rTx = AccountingEngine.round2(rest.sumOf { it.taxable } * discFactor)
            val rTax = AccountingEngine.round2(rest.sumOf { it.tax } * discFactor)
            rows.add(HsnSummaryRow("Others", rTx, null, rTax))
        }
        if (billTaxExtra > 0.009) {
            val btLbl = "Bill Tax ${formatGstRateClean(billTaxPct)}"
            rows.add(HsnSummaryRow(btLbl, null, billTaxPct, AccountingEngine.round2(billTaxExtra)))
        }
        return rows
    }

    internal fun formatFreeQtyTag(line: BillLine, grouping: Boolean, shortThermal: Boolean = false): String {
        if (line.freeQty <= 0.0) return ""
        val qStr = formatIndianNumber(line.freeQty, 2, true, grouping)
        val fVar = line.freeVariantName?.trim().orEmpty()
        return if (shortThermal) {
            if (fVar.isNotBlank()) " +${qStr}F($fVar)" else " +${qStr}F"
        } else {
            if (fVar.isNotBlank()) "Free: $qStr ($fVar)" else "Free: $qStr"
        }
    }

    // Real system sans-serif Typefaces so Android PdfDocument (SkPDF) embeds true bold glyph widths & clean spacing.
    private val pdfNormalTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) } catch (_: Exception) { null }
    }
    internal val pdfBoldTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) } catch (_: Exception) { null }
    }
    internal val pdfItalicTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC) } catch (_: Exception) { null }
    }
    internal val pdfBoldItalicTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC) } catch (_: Exception) { null }
    }

    internal fun showToastSafe(context: Context, message: String, duration: Int = Toast.LENGTH_LONG) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            Toast.makeText(context, message, duration).show()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, message, duration).show()
            }
        }
    }

    // Flip to true later when Play Store branding / watermark tier work begins
    const val SHOW_INVOICE_APP_BRANDING = false

    internal fun sanitizeFileNameKeepExt(fileName: String, maxLen: Int = 90): String {
        val cleaned = fileName
            .replace("..", "_")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        val dotIdx = cleaned.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx >= cleaned.lastIndex) {
            return cleaned.take(maxLen).ifBlank { "Salab_File" }
        }
        val ext = cleaned.substring(dotIdx).take(12)
        val stemBudget = (maxLen - ext.length).coerceAtLeast(1)
        val stem = cleaned.substring(0, dotIdx).trim('_', '.').take(stemBudget).ifBlank { "Salab_File" }
        return "$stem$ext"
    }

    internal fun pruneOldCacheFiles(
        cacheDir: File,
        maxAgeMs: Long = 24L * 60L * 60L * 1000L,
        keepNewest: Int = 40
    ) {
        try {
            val allowedExt = setOf("pdf", "xlsx", "csv", "json")
            val cutoff = System.currentTimeMillis() - maxAgeMs
            val files = cacheDir.listFiles { f ->
                f.isFile && f.extension.lowercase(Locale.US) in allowedExt
            }?.sortedByDescending { it.lastModified() } ?: return
            files.drop(keepNewest).forEach { oldF ->
                if (oldF.lastModified() < cutoff) {
                    try { oldF.delete() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    internal fun writeBytesToDownloadsQ(
        context: Context,
        safeName: String,
        mimeType: String,
        bytes: ByteArray
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SalabAccounting")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        var uri: Uri? = null
        var committed = false
        return try {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Downloads entry create nahi ho saki")
            val os = resolver.openOutputStream(uri)
                ?: throw IOException("Downloads output stream open nahi hua")
            os.use {
                it.write(bytes)
                it.flush()
            }
            val doneVals = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            val updated = resolver.update(uri, doneVals, null, null)
            committed = updated > 0
            if (!committed) {
                throw IOException("Downloads finalize update failed")
            }
            true
        } catch (e: Exception) {
            if (uri != null && !committed) {
                try { resolver.delete(uri, null, null) } catch (_: Exception) {}
            }
            throw e
        }
    }

    internal fun shareFile(context: Context, file: File, mimeType: String, title: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
            true
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_LONG)
            false
        }
    }

    internal fun saveBytesToDownloadsOrShare(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        saveToDownloads: Boolean,
        shareTitle: String
    ): Boolean {
        val safeName = sanitizeFileNameKeepExt(fileName, 90)
        if (saveToDownloads) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    if (writeBytesToDownloadsQ(context, safeName, mimeType, bytes)) {
                        showToastSafe(context, "Saved: Downloads/SalabAccounting/$safeName", Toast.LENGTH_LONG)
                        return true
                    }
                } catch (e: Exception) {
                    showToastSafe(context, "Download fallback to share: ${e.message}", Toast.LENGTH_SHORT)
                }
            } else {
                showToastSafe(context, "Android 9 ya purane version par Share menu se Save karein", Toast.LENGTH_SHORT)
            }
        }
        return try {
            pruneOldCacheFiles(context.cacheDir)
            val file = File(context.cacheDir, safeName)
            FileOutputStream(file).use {
                it.write(bytes)
                it.flush()
            }
            shareFile(context, file, mimeType, shareTitle)
        } catch (e: Exception) {
            showToastSafe(context, "File export error: ${e.message}", Toast.LENGTH_LONG)
            false
        }
    }

    internal fun sanitizeFileSlug(title: String, dateLabel: String): String {
        val t = title.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(36)
        val d = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return if (t.isBlank()) "Salab_Report_$d" else "Salab_${t}_$d"
    }

    internal fun escapeXml(raw: String): String {
        val clean = raw.filter { ch ->
            ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && ch.code != 0xFFFE && ch.code != 0xFFFF)
        }
        return clean
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    internal fun colIndexToExcelRef(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.toString()
    }

    internal fun parseCleanNumberOrNull(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "-" || trimmed.contains("%") || trimmed.contains("/")) return null
        val cleaned = trimmed
            .replace("₹", "")
            .replace("Rs.", "", ignoreCase = true)
            .replace("Rs", "", ignoreCase = true)
            .replace(",", "")
            .replace("+", "")
            .trim()
        if (cleaned.isEmpty() || cleaned.any { ch -> !(ch.isDigit() || ch == '.' || ch == '-') }) return null
        return AccountingEngine.parseFiniteDoubleOrNull(cleaned)
    }


    // ---------- EXISTING BACKUP & INVOICE / LEDGER / RATE CARD HELPERS (PRESERVED) ----------

    fun amountToIndianWords(amount: Double): String {
        if (!amount.isFinite() || amount <= 0.0) return "Rupees Zero Only"
        val cappedAbs = kotlin.math.abs(amount).coerceAtMost(9.0e15)
        val totalPaise = (cappedAbs * 100.0).roundToLong()
        val rupees = totalPaise / 100L
        val paise = (totalPaise % 100L).toInt()
        val rWords = intToIndianWords(rupees)
        return if (paise > 0) {
            "Rupees $rWords and ${intToIndianWords(paise.toLong())} Paise Only"
        } else {
            "Rupees $rWords Only"
        }
    }

    internal fun drawBitmapFit(canvas: Canvas, bmp: Bitmap, left: Float, top: Float, maxW: Float, maxH: Float, centerH: Boolean = false, centerV: Boolean = false): Float {
        if (bmp.width <= 0 || bmp.height <= 0) return 0f
        val scale = min(maxW / bmp.width.toFloat(), maxH / bmp.height.toFloat())
        val dw = (bmp.width * scale).coerceAtLeast(1f)
        val dh = (bmp.height * scale).coerceAtLeast(1f)
        val dl = if (centerH) left + (maxW - dw) / 2f else left
        val dt = if (centerV) top + (maxH - dh) / 2f else top
        val dst = RectF(dl, dt, dl + dw, dt + dh)
        canvas.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        return dw
    }

    fun shareBankDetailsText(context: Context, firm: FirmEntity, bank: BankEntity, liveBal: Double) {
        val msg = buildString {
            appendLine("*${firm.name.uppercase()} — Bank Details*")
            appendLine("Bank: ${bank.name}")
            if (bank.ac.isNotBlank()) appendLine("A/C No: ${bank.ac}")
            if (bank.ifsc.isNotBlank()) appendLine("IFSC: ${bank.ifsc}")
            if (firm.upi.isNotBlank()) appendLine("UPI ID: ${firm.upi}")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${firm.name} Bank Details")
            putExtra(Intent.EXTRA_TEXT, msg.trim())
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Share Bank Details"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_SHORT)
        }
    }

    fun generateBankStatementPdf(context: Context, firm: FirmEntity, bank: BankEntity, entries: List<Pair<TxnEntity, Double>>, liveBal: Double) {
        var totIn = 0.0
        var totOut = 0.0
        val rows = entries.map { (t, imp) ->
            if (imp > 0) totIn += imp else totOut += -imp
            listOf(
                t.date,
                t.type,
                t.partyName.ifBlank { t.type },
                if (imp > 0) "%.2f".format(imp) else "-",
                if (imp < 0) "%.2f".format(-imp) else "-"
            )
        }
        val data = ReportDataset(
            reportId = "bank_statement_quick",
            title = "Bank Statement — ${bank.name}",
            category = "Banking",
            dateRangeLabel = "All Transactions",
            filterSummary = "A/C: ${bank.ac.ifBlank { "-" }} | IFSC: ${bank.ifsc.ifBlank { "-" }} | Opening: Rs. %.2f".format(bank.opening),
            kpis = listOf(
                ReportKpi("Total In", "Rs. %.2f".format(totIn), "#15803D"),
                ReportKpi("Total Out", "Rs. %.2f".format(totOut), "#E53935"),
                ReportKpi("Live Balance", "Rs. %.2f".format(liveBal), "#1565C0")
            ),
            headers = listOf("Date", "Type", "Party / Details", "Deposit", "Withdraw"),
            rows = rows,
            totalsRow = listOf("Closing", "${rows.size} txns", "Bal: %.2f".format(liveBal), "%.2f".format(totIn), "%.2f".format(totOut)),
            colWeights = listOf(1.0f, 1.1f, 2.2f, 1.0f, 1.0f),
            numericCols = setOf(3, 4)
        )
        generateMultiPageReportPdf(context, firm, data, orientation = "Portrait")
    }

    fun generateCashStatementPdf(context: Context, firm: FirmEntity, entries: List<Pair<TxnEntity, Double>>, cashBal: Double) {
        var totIn = 0.0
        var totOut = 0.0
        val rows = entries.map { (t, imp) ->
            if (imp > 0) totIn += imp else totOut += -imp
            listOf(
                t.date,
                t.type,
                t.partyName.ifBlank { t.type },
                if (imp > 0) "%.2f".format(imp) else "-",
                if (imp < 0) "%.2f".format(-imp) else "-"
            )
        }
        val data = ReportDataset(
            reportId = "cash_statement",
            title = "Cash In-Hand Statement",
            category = "Cash",
            dateRangeLabel = "All Transactions",
            kpis = listOf(
                ReportKpi("Cash In", "Rs. %.2f".format(totIn), "#15803D"),
                ReportKpi("Cash Out", "Rs. %.2f".format(totOut), "#E53935"),
                ReportKpi("Current Cash", "Rs. %.2f".format(cashBal), if (cashBal >= 0) "#15803D" else "#E53935")
            ),
            headers = listOf("Date", "Type", "Details", "Cash In", "Cash Out"),
            rows = rows,
            totalsRow = listOf("Balance", "${rows.size} txns", "Net: %.2f".format(cashBal), "%.2f".format(totIn), "%.2f".format(totOut)),
            colWeights = listOf(1.0f, 1.1f, 2.2f, 1.0f, 1.0f),
            numericCols = setOf(3, 4)
        )
        generateMultiPageReportPdf(context, firm, data, orientation = "Portrait")
    }

    // ---------- INDIAN NUMBER / DATE / STATE FORMATTING HELPERS ----------

    internal fun formatIndianNumber(amount: Double, decimals: Int = 2, trimZeroDecimals: Boolean = false, groupingEnabled: Boolean = true): String {
        val neg = amount < -0.0001
        val absVal = kotlin.math.abs(amount)
        val formatted = "%.${decimals.coerceIn(0, 4)}f".format(Locale.US, absVal)
        val dotIdx = formatted.indexOf('.')
        val intPart = if (dotIdx >= 0) formatted.substring(0, dotIdx) else formatted
        val decPart = if (dotIdx >= 0) formatted.substring(dotIdx) else ""
        val groupedInt = if (!groupingEnabled || intPart.length <= 3) {
            intPart
        } else {
            val last3 = intPart.takeLast(3)
            var rem = intPart.dropLast(3)
            val sb = StringBuilder()
            while (rem.length > 2) {
                sb.insert(0, "," + rem.takeLast(2))
                rem = rem.dropLast(2)
            }
            if (rem.isNotEmpty()) sb.insert(0, rem)
            sb.append(",").append(last3)
            sb.toString()
        }
        val finalDec = if (trimZeroDecimals && decPart.isNotEmpty() && decPart.drop(1).all { it == '0' }) "" else decPart
        return (if (neg) "-" else "") + groupedInt + finalDec
    }

    private fun intToIndianWords(numInput: Long): String {
        if (numInput <= 0L) return "Zero"
        val ones = arrayOf(
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"
        )
        val tens = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")
        fun twoDigits(n: Int): String = when {
            n < 20 -> ones[n]
            else -> tens[n / 10] + if (n % 10 != 0) " ${ones[n % 10]}" else ""
        }
        val sb = StringBuilder()
        var n = numInput
        val crore = n / 10_000_000L
        if (crore > 0L) {
            sb.append("${intToIndianWords(crore)} Crore ")
            n %= 10_000_000L
        }
        val lakh = (n / 100_000L).toInt()
        if (lakh > 0) { sb.append("${twoDigits(lakh)} Lakh "); n %= 100_000L }
        val thousand = (n / 1_000L).toInt()
        if (thousand > 0) { sb.append("${twoDigits(thousand)} Thousand "); n %= 1_000L }
        val hundred = (n / 100L).toInt()
        if (hundred > 0) { sb.append("${ones[hundred]} Hundred "); n %= 100L }
        if (n > 0L) { sb.append(twoDigits(n.toInt())).append(" ") }
        return sb.toString().trim()
    }

    private fun intToInternationalWords(numInput: Long): String {
        if (numInput <= 0L) return "Zero"
        val ones = arrayOf(
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"
        )
        val tens = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")
        fun belowThousand(num: Int): String {
            val sb = StringBuilder()
            var n = num
            if (n >= 100) { sb.append("${ones[n / 100]} Hundred "); n %= 100 }
            if (n >= 20) { sb.append("${tens[n / 10]} "); n %= 10 }
            if (n > 0) sb.append("${ones[n]} ")
            return sb.toString().trim()
        }
        val sb = StringBuilder()
        var n = numInput
        val billion = n / 1_000_000_000L
        if (billion > 0L) {
            sb.append("${intToInternationalWords(billion)} Billion ")
            n %= 1_000_000_000L
        }
        val million = (n / 1_000_000L).toInt()
        if (million > 0) { sb.append("${belowThousand(million)} Million "); n %= 1_000_000L }
        val thousand = (n / 1_000L).toInt()
        if (thousand > 0) { sb.append("${belowThousand(thousand)} Thousand "); n %= 1_000L }
        if (n > 0L) sb.append(belowThousand(n.toInt()))
        return sb.toString().trim()
    }

    internal fun amountToIndianWordsExact(amount: Double, useIndianRupeesPrefix: Boolean, lowercaseOnly: Boolean = false, international: Boolean = false): String {
        val safeAbs = if (amount.isFinite()) kotlin.math.abs(amount).coerceAtMost(9.0e15) else 0.0
        val totalPaise = (safeAbs * 100.0).roundToLong()
        val rupees = totalPaise / 100L
        val paise = (totalPaise % 100L).toInt()
        val rWords = if (international) intToInternationalWords(rupees) else intToIndianWords(rupees)
        val pWords = if (international) intToInternationalWords(paise.toLong()) else intToIndianWords(paise.toLong())
        val onlyWord = if (lowercaseOnly) "only" else "Only"
        return if (useIndianRupeesPrefix) {
            if (paise > 0) "Indian Rupees $rWords and $pWords paise $onlyWord"
            else "Indian Rupees $rWords $onlyWord"
        } else {
            if (paise > 0) "$rWords Rupees and $pWords Paise $onlyWord"
            else "$rWords Rupees $onlyWord"
        }
    }

    internal fun textSizeScaleFor(label: String): Float = when (label) {
        "Small" -> 0.88f
        "Large" -> 1.08f
        "Extra Large" -> 1.15f
        else -> 1.0f
    }

    internal fun companyNameSizeFor(basePt: Float, label: String): Float = when (label) {
        "Small" -> basePt * 0.85f
        "Large" -> basePt * 1.12f
        "Extra Large" -> basePt * 1.24f
        else -> basePt
    }

    private fun pageDimensionsFor(ps: com.salab.accounting.ui.InvoicePrintSettings): Pair<Int, Int> {
        val (w, h) = when (ps.pageSize) {
            "A5" -> 420 to 595
            "Letter" -> 612 to 792
            else -> 595 to 842
        }
        return if (ps.orientation == "Landscape") h to w else w to h
    }

    internal fun beginScaledInvoicePage(
        pdf: PdfDocument,
        pageNum: Int,
        designW: Float,
        designH: Float,
        ps: com.salab.accounting.ui.InvoicePrintSettings
    ): Pair<PdfDocument.Page, Canvas> {
        val (actualW, actualH) = pageDimensionsFor(ps)
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(actualW, actualH, pageNum).create())
        val canvas = page.canvas
        val extraTop = (ps.extraTopSpace.coerceIn(0, 10) * 12f)
        val usableH = (actualH - extraTop).coerceAtLeast(100f)
        val uniformScale = min(actualW / designW, usableH / designH)
        val offsetX = (actualW - designW * uniformScale) / 2f
        canvas.save()
        canvas.translate(offsetX, extraTop)
        canvas.scale(uniformScale, uniformScale)
        return page to canvas
    }

    internal fun endScaledInvoicePage(pdf: PdfDocument, page: PdfDocument.Page) {
        page.canvas.restore()
        pdf.finishPage(page)
    }

    internal fun buildPartyExtraPrintItems(
        party: PartyEntity?,
        pMeta: PartyExtraMeta,
        ptyCfg: PartySettings
    ): List<Pair<String, String>> = buildList {
        if (party != null && party.phone.isNotBlank() && pMeta.showPhoneOnInv) {
            add("Phone" to party.phone)
        }
        if (ptyCfg.field1Enabled && ptyCfg.field1ShowInPrint && pMeta.aadhar.isNotBlank() && pMeta.showAadharOnInv) {
            add(ptyCfg.field1Label.ifBlank { "Aadhaar" } to pMeta.aadhar)
        }
        if (ptyCfg.field2Enabled && ptyCfg.field2ShowInPrint && pMeta.pan.isNotBlank() && pMeta.showPanOnInv) {
            add(ptyCfg.field2Label.ifBlank { "PAN" } to pMeta.pan)
        }
        val f3 = pMeta.extraField3
        if (ptyCfg.field3Enabled && ptyCfg.field3ShowInPrint && !f3.isNullOrBlank() && pMeta.showExtra3OnInv) {
            add(ptyCfg.field3Label.ifBlank { "Field 3" } to f3)
        }
        val extraDt = pMeta.extraDate
        if (ptyCfg.dateFieldEnabled && ptyCfg.dateFieldShowInPrint && !extraDt.isNullOrBlank() && pMeta.showExtraDateOnInv) {
            add(ptyCfg.dateFieldLabel.ifBlank { "Date" } to formatDateDashDdMmYyyy(extraDt))
        }
    }

    internal fun extractStateNameAndCode(raw: String): Pair<String, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "" to ""
        val m = Regex("^(\\d{2})\\s*[-:]\\s*(.+)$").find(trimmed)
        return if (m != null) m.groupValues[2].trim() to m.groupValues[1] else trimmed to ""
    }

    internal fun formatDateDashDdMmYyyy(iso: String): String {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
            if (d != null) SimpleDateFormat("dd-MM-yyyy", Locale.US).format(d) else iso
        } catch (_: Exception) { iso }
    }

    internal fun formatDateTallyDdMmmYy(iso: String): String {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
            if (d != null) SimpleDateFormat("dd-MMM-yy", Locale.US).format(d) else iso
        } catch (_: Exception) { iso }
    }

    internal fun resolveInvoiceTitle(txn: TxnEntity, ps: com.salab.accounting.ui.InvoicePrintSettings, isComposite: Boolean = false): String {
        val lines = AccountingEngine.safeParseBillLines(txn.itemsJson)
        val totalTax = lines.sumOf { it.tax }
        val baseTitle = if (txn.type == "Sale" && (isComposite || (ps.printBillOfSupplyForNonTax && totalTax <= 0.005))) {
            "Bill of Supply"
        } else ps.customTitleFor(txn.type)
        return if (ps.alternateLanguage == "Hindi") {
            val hi = when (txn.type) {
                "Sale" -> if (baseTitle == "Bill of Supply") "बिल ऑफ सप्लाई" else "टैक्स इनवॉइस"
                "Purchase" -> "खरीद बिल"
                "Delivery Challan" -> "डिलीवरी चालान"
                "Quotation" -> "कोटेशन"
                "Proforma Invoice" -> "प्रोफॉर्मा इनवॉइस"
                "Sale Return" -> "क्रेडिट नोट"
                "Purchase Return" -> "डेबिट नोट"
                else -> ""
            }
            if (hi.isNotBlank()) "$baseTitle ($hi)" else baseTitle
        } else baseTitle
    }

    fun shareInvoiceTextSummary(context: Context, firm: FirmEntity, txn: TxnEntity, party: PartyEntity? = null) {
        val gs = AppPrefs.getGeneralSettings(context)
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan
        val lines = AccountingEngine.safeParseBillLines(txn.itemsJson)
        val sb = StringBuilder()
        sb.appendLine("*${firm.name.uppercase(Locale.US)}*")
        if (ps.printGstinOnSale && firm.gstin.isNotBlank()) sb.appendLine("GSTIN: ${firm.gstin}")
        sb.appendLine("*${resolveInvoiceTitle(txn, ps)} #${txn.no.ifBlank { "-" }}*")
        sb.appendLine("Date: ${formatDateDashDdMmYyyy(txn.date)}")
        sb.appendLine("Party: ${txn.partyName}")
        val gdnName = AccountingEngine.parseGodownName(txn.note)
        if (gdnName.isNotBlank() && gs.godownManagement) sb.appendLine("Dispatch From: $gdnName")
        sb.appendLine("-------------------")
        lines.forEachIndexed { idx, l ->
            val amtPart = if (hideAmt) "" else " = $cur ${formatIndianNumber(l.total, dec, !ps.amountWithDecimal, ps.amountGrouping)}"
            val fVarTag = l.freeVariantName?.trim()?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
            val freePart = if (l.freeQty > 0.0) " (+${formatIndianNumber(l.freeQty, 2, true)}$fVarTag Free)" else ""
            sb.appendLine("${idx + 1}. ${l.name} — ${formatIndianNumber(l.qty, 2, true)} ${l.unit}$freePart$amtPart")
        }
        if (!hideAmt) {
            sb.appendLine("-------------------")
            sb.appendLine("*Total: $cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, ps.amountGrouping)}*")
            if (ps.showReceivedAmount) sb.appendLine("Received: $cur ${formatIndianNumber(txn.paidAmt, dec, !ps.amountWithDecimal, ps.amountGrouping)}")
            if (ps.showBalanceAmount) sb.appendLine("Balance Due: $cur ${formatIndianNumber(txn.balDue, dec, !ps.amountWithDecimal, ps.amountGrouping)}")
        }
        if (ps.printPaymentMode) sb.appendLine("Payment Mode: ${AccountingEngine.formatPayModeDisplay(txn, cur)}")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${firm.name} — ${txn.type} #${txn.no}")
            putExtra(Intent.EXTRA_TEXT, sb.toString().trim())
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Share Invoice Summary"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_SHORT)
        }
    }

    internal fun resolveInvoiceCopyTokens(
        rawNote: String,
        ps: com.salab.accounting.ui.InvoicePrintSettings
    ): List<String> {
        val explicitMatch = Regex("\\[COPIES:([^\\]]*)]").find(rawNote)
        val raw = if (explicitMatch != null) {
            explicitMatch.groupValues[1].trim().ifBlank { ps.defaultCopies.ifBlank { "Original" } }
        } else {
            ps.defaultCopies.ifBlank { "Original" }
        }
        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .ifEmpty { listOf("Original") }
    }

    internal fun hasTransportInfo(trans: com.salab.accounting.ui.TransportDetails): Boolean =
        trans.transportName.isNotBlank() || trans.vehicle.isNotBlank() || trans.deliveryLocation.isNotBlank()

    private fun formatTransportLine(trans: com.salab.accounting.ui.TransportDetails): String =
        buildList {
            if (trans.transportName.isNotBlank()) add(trans.transportName)
            if (trans.vehicle.isNotBlank()) add("Veh: ${trans.vehicle}")
            if (hasTransportInfo(trans) && trans.nag.isNotBlank()) add("NAG: ${trans.nag}")
            if (trans.deliveryLocation.isNotBlank()) add("Del: ${trans.deliveryLocation}")
        }.joinToString(" / ")

    internal fun formatGstRateClean(pct: Double): String {
        val c = AccountingEngine.round2(pct)
        return if (c % 1.0 == 0.0) "${c.toInt()}%"
        else "${"%.2f".format(Locale.US, c).trimEnd('0').trimEnd('.')}%"
    }

    fun shareOrPrintInvoice(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity? = null,
        printingBank: BankEntity? = null,
        includeBankAndSign: Boolean? = null,
        template: String? = null,
        fitSinglePage: Boolean? = null
    ) {
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        if (ts.shareTxnAs == "Share as Text Summary") {
            shareInvoiceTextSummary(context, firm, txn, party)
            return
        }
        if (ps.defaultPrinter == "Thermal") {
            generateThermalReceiptPdf(context, firm, txn, printingBank, party)
        } else {
            generateInvoicePdf(
                context = context,
                firm = firm,
                txn = txn,
                includeBankAndSign = includeBankAndSign ?: ps.includeBankAndSign,
                shipAddr = party?.shipAddr.orEmpty(),
                template = template ?: ps.template,
                printingBank = printingBank,
                fitSinglePage = fitSinglePage ?: ps.fitSinglePage,
                party = party
            )
        }
    }

    fun generateInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean = true,
        shipAddr: String = "",
        template: String = "Boxed",
        printingBank: BankEntity? = null,
        fitSinglePage: Boolean = true,
        party: PartyEntity? = null
    ) {
        when (template) {
            "Boxed" -> this.generateBoxedTaxInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            "Traditional" -> this.generateTraditionalRoyalInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            "Tally" -> this.generateTallyGridInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            else -> this.generateClassicInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, template, printingBank, fitSinglePage, party)
        }
    }

    // ---------- VARIANT-WISE & SIZE-GROUPED RATE CARD BUILDER + BRANDED PDF ----------

    data class RateCardVariantRow(
        val sizesLabel: String,
        val rate: Double,
        val packing: String,
        val remark: String,
        val sizeNames: List<String>
    )

    data class RateCardItemBlock(
        val item: ItemEntity,
        val heading: String,
        val packingHeader: String,
        val packingCell: String,
        val rows: List<RateCardVariantRow>,
        val rangeKey: String
    )

    data class RateCardRangeSection(
        val index: Int,
        val title: String,
        val items: List<RateCardItemBlock>
    )

    // ---------- DELEGATING PUBLIC API WRAPPERS (IMPLEMENTATIONS IN SPLIT FILES) ----------

    fun buildMultiSheetXlsxBytes(
        firm: FirmEntity,
        sheets: List<Pair<String, ReportDataset>>
    ): ByteArray = this.buildMultiSheetXlsxBytesImpl(firm, sheets)

    fun exportMultiSheetXlsxReport(
        context: Context,
        firm: FirmEntity,
        sheets: List<Pair<String, ReportDataset>>,
        fileNameTitle: String,
        dateRangeLabel: String,
        saveToDownloads: Boolean = false
    ) = this.exportMultiSheetXlsxReportImpl(context, firm, sheets, fileNameTitle, dateRangeLabel, saveToDownloads)

    fun exportXlsxReport(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) = this.exportXlsxReportImpl(context, firm, data, saveToDownloads)

    fun exportReportCsv(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) = this.exportReportCsvImpl(context, firm, data, saveToDownloads)

    fun exportReportJson(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) = this.exportReportJsonImpl(context, firm, data, saveToDownloads)

    fun shareReportTextSummary(context: Context, firm: FirmEntity, data: ReportDataset) =
        this.shareReportTextSummaryImpl(context, firm, data)

    fun exportCsvReport(
        context: Context,
        fileName: String,
        header: List<String>,
        rows: List<List<String>>,
        saveToDownloads: Boolean = false
    ) = this.exportCsvReportImpl(context, fileName, header, rows, saveToDownloads)

    suspend fun buildMultiFirmBackupJson(
        context: Context,
        dao: AppDao,
        selectedFirms: List<FirmEntity>
    ): String? = this.buildMultiFirmBackupJsonImpl(context, dao, selectedFirms)

    suspend fun exportMultiFirmBackup(
        context: Context,
        dao: AppDao,
        selectedFirms: List<FirmEntity>,
        destination: String = "phone",
        autoSilent: Boolean = false
    ): Boolean = this.exportMultiFirmBackupImpl(context, dao, selectedFirms, destination, autoSilent)

    fun sanitizeFyFileName(firmName: String, fyLabel: String): String =
        this.sanitizeFyFileNameImpl(firmName, fyLabel)

    suspend fun exportFirmFyBackup(
        context: Context,
        dao: AppDao,
        firm: FirmEntity,
        fyLabel: String
    ): FyBackupResult = this.exportFirmFyBackupImpl(context, dao, firm, fyLabel)

    fun listRollingAutoBackups(context: Context): List<File> =
        this.listRollingAutoBackupsImpl(context)

    fun shareRollingBackupFile(context: Context, file: File) =
        this.shareRollingBackupFileImpl(context, file)

    fun shareSavedFyBackup(context: Context, savedFile: File, firmName: String, fyLabel: String) =
        this.shareSavedFyBackupImpl(context, savedFile, firmName, fyLabel)

    fun exportJsonBackup(
        context: Context,
        firms: List<FirmEntity>,
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        boms: List<BomEntity>,
        banks: List<BankEntity>,
        productions: List<ProductionEntity>,
        cheques: List<ChequeEntity> = emptyList(),
        loans: List<LoanEntity> = emptyList(),
        assets: List<AssetEntity> = emptyList(),
        godowns: List<GodownEntity> = emptyList()
    ) = this.exportJsonBackupImpl(
        context, firms, parties, items, txns, boms, banks, productions, cheques, loans, assets, godowns
    )

    fun generateMultiPageReportPdf(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        orientation: String = "Auto",
        saveToDownloads: Boolean = false
    ) = this.generateMultiPageReportPdfImpl(context, firm, data, orientation, saveToDownloads)

    fun generateThermalReceiptPdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        printingBank: BankEntity? = null,
        party: PartyEntity? = null
    ) = this.generateThermalReceiptPdfImpl(context, firm, txn, printingBank, party)

    fun compareSizeNames(a: String, b: String): Int =
        this.compareSizeNamesImpl(a, b)

    fun derivePackingLabels(item: ItemEntity, meta: ItemExtraMeta): Pair<String, String> =
        this.derivePackingLabelsImpl(item, meta)

    fun buildRateCardSections(
        context: Context,
        items: List<ItemEntity>,
        isWholesale: Boolean
    ): List<RateCardRangeSection> = this.buildRateCardSectionsImpl(context, items, isWholesale)

    fun generateRateCardPdf(
        context: Context,
        firm: FirmEntity,
        items: List<ItemEntity>,
        isWholesale: Boolean
    ) = this.generateRateCardPdfImpl(context, firm, items, isWholesale)

    fun generatePartyLedgerPdf(
        context: Context,
        firm: FirmEntity,
        party: PartyEntity,
        txns: List<TxnEntity>
    ) = this.generatePartyLedgerPdfImpl(context, firm, party, txns)

    fun sharePaymentReceiptText(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity? = null,
        allTxns: List<TxnEntity> = emptyList()
    ) = this.sharePaymentReceiptTextImpl(context, firm, txn, party, allTxns)

    fun generatePaymentReceiptPdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity? = null,
        allTxns: List<TxnEntity> = emptyList(),
        includeBankAndSign: Boolean = true,
        printingBank: BankEntity? = null,
        saveToDownloads: Boolean = false
    ) = this.generatePaymentReceiptPdfImpl(
        context, firm, txn, party, allTxns, includeBankAndSign, printingBank, saveToDownloads
    )

    fun shareProductionSlipText(
        context: Context,
        firm: FirmEntity?,
        prod: ProductionEntity,
        fgItem: ItemEntity? = null,
        bom: BomEntity? = null
    ) = this.shareProductionSlipTextImpl(context, firm, prod, fgItem, bom)

    fun generateProductionSlipPdf(
        context: Context,
        firm: FirmEntity?,
        prod: ProductionEntity,
        fgItem: ItemEntity? = null,
        bom: BomEntity? = null,
        includeSign: Boolean = true,
        saveToDownloads: Boolean = false
    ) = this.generateProductionSlipPdfImpl(context, firm, prod, fgItem, bom, includeSign, saveToDownloads)
}
