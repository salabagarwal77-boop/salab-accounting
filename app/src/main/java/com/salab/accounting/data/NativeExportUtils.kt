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
    private val sharedPrettyGson by lazy { GsonBuilder().setPrettyPrinting().create() }
    private val billLineListType by lazy { object : TypeToken<List<BillLine>>() {}.type }

    private fun parseBillLines(itemsJson: String): List<BillLine> = try {
        sharedGson.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun sanitizePdfFileName(prefix: String, txnType: String, txnNo: String, suffix: String = ""): String {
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

    private data class HsnSummaryRow(
        val label: String,
        val taxable: Double?, // null for Bill Tax row so Taxable Total is never double-counted
        val ratePct: Double?, // null for aggregated "Others" row
        val tax: Double
    )

    private fun resolvePdfPartyGstin(txn: TxnEntity, party: PartyEntity?): String =
        AccountingEngine.resolvePartyGstinForTxn(
            txn,
            party?.let { mapOf(it.id to it) } ?: emptyMap(),
            party?.takeIf { it.name.isNotBlank() }?.let { mapOf(it.name.trim().lowercase(Locale.US) to it) } ?: emptyMap()
        )

    private fun buildHsnSummaryRows(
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

    private fun formatFreeQtyTag(line: BillLine, grouping: Boolean, shortThermal: Boolean = false): String {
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
    private val pdfBoldTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) } catch (_: Exception) { null }
    }
    private val pdfItalicTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC) } catch (_: Exception) { null }
    }
    private val pdfBoldItalicTf: Typeface? by lazy {
        try { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC) } catch (_: Exception) { null }
    }

    private fun showToastSafe(context: Context, message: String, duration: Int = Toast.LENGTH_LONG) {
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

    private fun sanitizeFileNameKeepExt(fileName: String, maxLen: Int = 90): String {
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

    private fun pruneOldCacheFiles(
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

    private fun writeBytesToDownloadsQ(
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

    private fun shareFile(context: Context, file: File, mimeType: String, title: String): Boolean {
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

    private fun saveBytesToDownloadsOrShare(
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

    private fun sanitizeFileSlug(title: String, dateLabel: String): String {
        val t = title.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(36)
        val d = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return if (t.isBlank()) "Salab_Report_$d" else "Salab_${t}_$d"
    }

    private fun escapeXml(raw: String): String {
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

    private fun colIndexToExcelRef(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.toString()
    }

    private fun parseCleanNumberOrNull(raw: String): Double? {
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

    // ---------- REAL OPENXML .XLSX EXPORTER (NO EXTERNAL LIBS) ----------

    private const val XLSX_STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="5">
    <font><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="13"/><color rgb="FF1565C0"/><name val="Calibri"/></font>
    <font><i/><sz val="9"/><color rgb="FF64748B"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
  </fonts>
  <fills count="5">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1565C0"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE3F2FD"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="8">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" applyFont="1"/>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" applyFont="1"/>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
    <xf numFmtId="4" fontId="0" fillId="0" borderId="1" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="4" fontId="4" fillId="4" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyNumberFormat="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
  </cellXfs>
</styleSheet>"""

    private fun sanitizeExcelSheetName(raw: String, usedLower: MutableSet<String>): String {
        val base = raw.replace(Regex("[\\\\/*?:\\[\\]]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(31)
            .ifBlank { "Sheet" }
        var candidate = base
        var idx = 2
        while (candidate.lowercase(Locale.US) in usedLower) {
            val suffix = "_$idx"
            candidate = base.take((31 - suffix.length).coerceAtLeast(1)) + suffix
            idx += 1
        }
        usedLower.add(candidate.lowercase(Locale.US))
        return candidate
    }

    private fun buildXlsxWorksheetXml(firm: FirmEntity, data: ReportDataset): String {
        val colCount = maxOf(data.headers.size, data.summaryHeaders.size, 1)
        val maxLens = IntArray(colCount) { idx ->
            var m = max(data.headers.getOrNull(idx)?.length ?: 10, data.totalsRow.getOrNull(idx)?.length ?: 0)
            m = max(m, data.summaryHeaders.getOrNull(idx)?.length ?: 0)
            m = max(m, data.summaryTotalsRow.getOrNull(idx)?.length ?: 0)
            data.rows.take(200).forEach { r ->
                val rl = r.getOrNull(idx)?.length ?: 0
                if (rl > m) m = rl
            }
            data.summaryRows.take(100).forEach { r ->
                val rl = r.getOrNull(idx)?.length ?: 0
                if (rl > m) m = rl
            }
            (m + 4).coerceIn(11, 42)
        }

        val rowsXml = StringBuilder()
        var rNum = 1
        var headerRowIndex = 0
        fun addTextRow(values: List<String>, styleIdx: Int, height: Int = 20) {
            rowsXml.append("""<row r="$rNum" ht="$height" customHeight="1">""")
            values.forEachIndexed { cIdx, v ->
                val ref = "${colIndexToExcelRef(cIdx)}$rNum"
                rowsXml.append("""<c r="$ref" t="inlineStr" s="$styleIdx"><is><t>${escapeXml(v)}</t></is></c>""")
            }
            rowsXml.append("</row>")
            rNum += 1
        }

        fun addDataRow(values: List<String>, isZebra: Boolean, isTotal: Boolean, numCols: Set<Int>) {
            rowsXml.append("""<row r="$rNum">""")
            values.forEachIndexed { cIdx, v ->
                val ref = "${colIndexToExcelRef(cIdx)}$rNum"
                val isNumCol = cIdx in numCols || isTotal
                val numVal = if (isNumCol) parseCleanNumberOrNull(v) else null
                val sIdx = when {
                    isTotal && numVal != null -> 6
                    isTotal -> 7
                    numVal != null -> 5
                    isZebra -> 4
                    else -> 0
                }
                if (numVal != null) {
                    rowsXml.append("""<c r="$ref" t="n" s="$sIdx"><v>$numVal</v></c>""")
                } else {
                    rowsXml.append("""<c r="$ref" t="inlineStr" s="$sIdx"><is><t>${escapeXml(v)}</t></is></c>""")
                }
            }
            rowsXml.append("</row>")
            rNum += 1
        }

        val metaLine = buildString {
            if (firm.gstin.isNotBlank()) append("GSTIN: ${firm.gstin}  |  ")
            append("Period: ${data.dateRangeLabel}")
            if (data.filterSummary.isNotBlank()) append("  |  ${data.filterSummary}")
        }
        addTextRow(listOf("${firm.name.uppercase(Locale.US)} — ${data.title}"), 1, 24)
        addTextRow(listOf(metaLine), 2, 18)
        if (data.kpis.isNotEmpty()) {
            rNum += 1
            addTextRow(data.kpis.map { it.label }, 7, 18)
            addDataRow(data.kpis.map { it.value }, isZebra = false, isTotal = true, numCols = data.numericCols)
        }
        rNum += 1
        headerRowIndex = rNum
        addTextRow(data.headers, 3, 22)

        data.rows.forEachIndexed { idx, row ->
            addDataRow(row, isZebra = (idx % 2 == 1), isTotal = false, numCols = data.numericCols)
        }
        if (data.totalsRow.isNotEmpty()) {
            addDataRow(data.totalsRow, isZebra = false, isTotal = true, numCols = data.numericCols)
        }

        if (data.summaryHeaders.isNotEmpty() && data.summaryRows.isNotEmpty()) {
            rNum += 1
            if (data.summaryTitle.isNotBlank()) addTextRow(listOf(data.summaryTitle), 1, 20)
            addTextRow(data.summaryHeaders, 3, 20)
            data.summaryRows.forEachIndexed { idx, row ->
                addDataRow(row, isZebra = (idx % 2 == 1), isTotal = false, numCols = data.summaryNumericCols)
            }
            if (data.summaryTotalsRow.isNotEmpty()) {
                addDataRow(data.summaryTotalsRow, isZebra = false, isTotal = true, numCols = data.summaryNumericCols)
            }
            if (data.summaryNote.isNotBlank()) {
                addTextRow(listOf(data.summaryNote), 2, 18)
            }
        }

        if (data.footnote.isNotBlank()) {
            rNum += 1
            addTextRow(listOf("Note: ${data.footnote}"), 2, 18)
        }

        val sheet = StringBuilder()
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sheet.append("""<sheetViews><sheetView workbookViewId="0">""")
        val freezeY = headerRowIndex.coerceAtLeast(1)
        sheet.append("""<pane ySplit="$freezeY" topLeftCell="A${freezeY + 1}" activePane="bottomLeft" state="frozen"/>""")
        sheet.append("""</sheetView></sheetViews>""")
        sheet.append("<cols>")
        maxLens.forEachIndexed { idx, w ->
            sheet.append("""<col min="${idx + 1}" max="${idx + 1}" width="$w" customWidth="1"/>""")
        }
        sheet.append("</cols><sheetData>")
        sheet.append(rowsXml)
        sheet.append("</sheetData></worksheet>")
        return sheet.toString()
    }

    fun buildMultiSheetXlsxBytes(
        firm: FirmEntity,
        sheets: List<Pair<String, ReportDataset>>
    ): ByteArray {
        val usedLower = mutableSetOf<String>()
        val resolved = sheets.map { (rawName, ds) ->
            sanitizeExcelSheetName(rawName, usedLower) to ds
        }
        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            resolved.indices.forEach { idx ->
                append("""<Override PartName="/xl/worksheets/sheet${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            append("""</Types>""")
        }
        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
        val workbook = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
            append("<sheets>")
            resolved.forEachIndexed { idx, (name, _) ->
                append("""<sheet name="${escapeXml(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
            }
            append("</sheets></workbook>")
        }
        val wbRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            resolved.indices.forEach { idx ->
                append("""<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>""")
            }
            append("""<Relationship Id="rId${resolved.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("""</Relationships>""")
        }
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun put(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("[Content_Types].xml", contentTypes)
            put("_rels/.rels", rootRels)
            put("xl/workbook.xml", workbook)
            put("xl/_rels/workbook.xml.rels", wbRels)
            put("xl/styles.xml", XLSX_STYLES_XML)
            resolved.forEachIndexed { idx, (_, ds) ->
                put("xl/worksheets/sheet${idx + 1}.xml", buildXlsxWorksheetXml(firm, ds))
            }
        }
        return baos.toByteArray()
    }

    fun exportMultiSheetXlsxReport(
        context: Context,
        firm: FirmEntity,
        sheets: List<Pair<String, ReportDataset>>,
        fileNameTitle: String,
        dateRangeLabel: String,
        saveToDownloads: Boolean = false
    ) {
        if (sheets.isEmpty()) {
            showToastSafe(context, "No sheets to export", Toast.LENGTH_SHORT)
            return
        }
        try {
            val bytes = buildMultiSheetXlsxBytes(firm, sheets)
            val fileName = "${sanitizeFileSlug(fileNameTitle, dateRangeLabel)}.xlsx"
            saveBytesToDownloadsOrShare(
                context = context,
                fileName = fileName,
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                bytes = bytes,
                saveToDownloads = saveToDownloads,
                shareTitle = "Save / Share Excel (.xlsx)"
            )
        } catch (e: Exception) {
            showToastSafe(context, "Excel export error: ${e.message}", Toast.LENGTH_LONG)
        }
    }

    fun exportXlsxReport(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) {
        exportMultiSheetXlsxReport(
            context = context,
            firm = firm,
            sheets = listOf(data.title to data),
            fileNameTitle = data.title,
            dateRangeLabel = data.dateRangeLabel,
            saveToDownloads = saveToDownloads
        )
    }

    // ---------- UNIVERSAL REPORT CSV (UTF-8 BOM FOR EXCEL) ----------

    private val plainCsvNumberRegex = Regex("^[+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+)$")

    private fun csvEscapeCell(raw: String): String {
        val firstChar = raw.firstOrNull()
        val needsPrefix = when (firstChar) {
            '=', '@', '\t', '\r' -> true
            '+', '-' -> !plainCsvNumberRegex.matches(raw.trim())
            else -> false
        }
        val safe = if (needsPrefix) "'$raw" else raw
        return "\"${safe.replace("\"", "\"\"")}\""
    }

    fun exportReportCsv(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) {
        val sb = StringBuilder("\uFEFF")
        fun esc(s: String) = csvEscapeCell(s)
        sb.appendLine(esc("${firm.name.uppercase()} - ${data.title}"))
        sb.appendLine(esc("GSTIN: ${firm.gstin.ifBlank { "-" }} | Period: ${data.dateRangeLabel} | ${data.filterSummary}"))
        if (data.kpis.isNotEmpty()) {
            sb.appendLine(data.kpis.joinToString(",") { esc("${it.label}: ${it.value}") })
        }
        sb.appendLine()
        sb.appendLine(data.headers.joinToString(",") { esc(it) })
        data.rows.forEach { r ->
            sb.appendLine(r.joinToString(",") { esc(it) })
        }
        if (data.totalsRow.isNotEmpty()) {
            sb.appendLine(data.totalsRow.joinToString(",") { esc(it) })
        }
        if (data.summaryHeaders.isNotEmpty() && data.summaryRows.isNotEmpty()) {
            sb.appendLine()
            if (data.summaryTitle.isNotBlank()) {
                sb.appendLine(esc(data.summaryTitle))
            }
            sb.appendLine(data.summaryHeaders.joinToString(",") { esc(it) })
            data.summaryRows.forEach { sr ->
                sb.appendLine(sr.joinToString(",") { esc(it) })
            }
            if (data.summaryTotalsRow.isNotEmpty()) {
                sb.appendLine(data.summaryTotalsRow.joinToString(",") { esc(it) })
            }
            if (data.summaryNote.isNotBlank()) {
                sb.appendLine(esc(data.summaryNote))
            }
        }
        if (data.footnote.isNotBlank()) {
            sb.appendLine()
            sb.appendLine(esc("Note: ${data.footnote}"))
        }
        val fileName = "${sanitizeFileSlug(data.title, data.dateRangeLabel)}.csv"
        saveBytesToDownloadsOrShare(
            context, fileName, "text/csv",
            sb.toString().toByteArray(Charsets.UTF_8),
            saveToDownloads, "Save / Share CSV"
        )
    }

    // ---------- UNIVERSAL REPORT JSON ----------

    fun exportReportJson(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) {
        val payload = linkedMapOf<String, Any>(
            "app" to "Salab Accounting: GST & BOM",
            "generatedAt" to SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            "firm" to linkedMapOf("name" to firm.name, "gstin" to firm.gstin, "state" to firm.state, "phone" to firm.phone),
            "report" to data.title,
            "category" to data.category,
            "dateRange" to data.dateRangeLabel,
            "filters" to data.filterSummary,
            "kpis" to data.kpis.map { mapOf("label" to it.label, "value" to it.value) },
            "headers" to data.headers,
            "rows" to data.rows.map { r ->
                linkedMapOf<String, String>().apply {
                    data.headers.forEachIndexed { idx, h -> put(h, r.getOrElse(idx) { "" }) }
                }
            },
            "totals" to data.totalsRow,
            "footnote" to data.footnote
        )
        if (data.summaryHeaders.isNotEmpty() && data.summaryRows.isNotEmpty()) {
            payload["summary"] = linkedMapOf<String, Any>(
                "title" to data.summaryTitle,
                "headers" to data.summaryHeaders,
                "rows" to data.summaryRows.map { sr ->
                    linkedMapOf<String, String>().apply {
                        data.summaryHeaders.forEachIndexed { idx, h -> put(h, sr.getOrElse(idx) { "" }) }
                    }
                },
                "totals" to data.summaryTotalsRow,
                "note" to data.summaryNote
            )
        }
        val json = sharedPrettyGson.toJson(payload)
        val fileName = "${sanitizeFileSlug(data.title, data.dateRangeLabel)}.json"
        saveBytesToDownloadsOrShare(
            context, fileName, "application/json",
            json.toByteArray(Charsets.UTF_8),
            saveToDownloads, "Save / Share Report JSON"
        )
    }

    // ---------- WHATSAPP / TEXT QUICK SUMMARY FOR CA ----------

    fun shareReportTextSummary(context: Context, firm: FirmEntity, data: ReportDataset) {
        val sb = StringBuilder()
        sb.appendLine("*${firm.name.uppercase()}*")
        if (firm.gstin.isNotBlank()) sb.appendLine("GSTIN: ${firm.gstin}")
        sb.appendLine("*${data.title}*")
        sb.appendLine("Period: ${data.dateRangeLabel}")
        if (data.filterSummary.isNotBlank()) sb.appendLine(data.filterSummary)
        sb.appendLine("-----------------------")
        data.kpis.forEach { k -> sb.appendLine("${k.label}: *${k.value}*") }
        if (data.rows.isNotEmpty()) {
            sb.appendLine("-----------------------")
            data.rows.take(15).forEach { r ->
                sb.appendLine(r.filter { it.isNotBlank() }.take(4).joinToString(" | "))
            }
            if (data.rows.size > 15) sb.appendLine("... +${data.rows.size - 15} more rows (export PDF/Excel for full report)")
        }
        if (data.totalsRow.isNotEmpty()) {
            sb.appendLine("-----------------------")
            sb.appendLine(data.totalsRow.filter { it.isNotBlank() }.joinToString(" | "))
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${firm.name} - ${data.title}")
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Share Report Summary"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_SHORT)
        }
    }

    // ---------- MULTI-PAGE A4 PDF GENERATOR (AUTO PORTRAIT/LANDSCAPE + REPEATING HEADERS + EXACT PAGE X OF Y) ----------

    private fun wrapTextToWidth(text: String, paint: Paint, maxWidth: Float, maxLines: Int = 3): List<String> {
        val clean = text.replace("\r", "").replace("\n", " ").trim()
        if (clean.isEmpty()) return listOf("")
        val words = clean.split(Regex("\\s+"))
        val out = mutableListOf<String>()
        var cur = ""
        words.forEach { w ->
            val candidate = if (cur.isEmpty()) w else "$cur $w"
            if (paint.measureText(candidate) <= maxWidth) {
                cur = candidate
            } else {
                if (cur.isNotEmpty()) out.add(cur)
                if (paint.measureText(w) <= maxWidth) {
                    cur = w
                } else {
                    // Hard-break long token cleanly
                    var start = 0
                    while (start < w.length) {
                        val count = paint.breakText(w, start, w.length, true, maxWidth, null).coerceAtLeast(1)
                        val chunk = w.substring(start, start + count)
                        if (start + count < w.length) out.add(chunk) else cur = chunk
                        start += count
                    }
                }
            }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return if (out.size <= maxLines) out else {
            val trimmed = out.take(maxLines).toMutableList()
            trimmed[maxLines - 1] = trimmed[maxLines - 1].dropLast(2).trimEnd() + ".."
            trimmed
        }
    }

    private fun drawPdfSummaryTable(
        canvas: Canvas,
        startY: Float,
        margin: Float,
        contentW: Float,
        data: ReportDataset,
        rowsSlice: List<List<String>>,
        showTitleAndHeader: Boolean,
        showTotals: Boolean,
        showNote: Boolean
    ): Float {
        var y = startY
        val sCols = max(data.summaryHeaders.size, 1)
        val sWeights = List(sCols) { idx -> if (idx == 0) 1.3f else 1f }
        val wSum = sWeights.sum()
        val sWidths = sWeights.map { (it / wSum) * contentW }
        val sXs = mutableListOf<Float>()
        var sx = margin
        sWidths.forEach { w -> sXs.add(sx); sx += w }

        val titleBg = Paint().apply { color = Color.parseColor("#0F2942") }
        val hdrBg = Paint().apply { color = Color.parseColor("#1E3A5F") }
        val zebraBg = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val totBg = Paint().apply { color = Color.parseColor("#E3F2FD") }
        val borderP = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.65f }
        val strongP = Paint().apply { color = Color.parseColor("#0F2942"); strokeWidth = 1.1f }

        val titleTextP = Paint().apply { color = Color.WHITE; textSize = 8.8f; typeface = pdfBoldTf; isAntiAlias = true }
        val hdrTextP = Paint().apply { color = Color.WHITE; textSize = 7.6f; typeface = pdfBoldTf; isAntiAlias = true }
        val rowTextP = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 7.6f; isAntiAlias = true }
        val totTextP = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 7.7f; typeface = pdfBoldTf; isAntiAlias = true }
        val noteBg = Paint().apply { color = Color.parseColor("#EFF6FF") }
        val noteTextP = Paint().apply { color = Color.parseColor("#1E3A5F"); textSize = 7.8f; typeface = pdfBoldTf; isAntiAlias = true }

        if (showTitleAndHeader && data.summaryTitle.isNotBlank()) {
            canvas.drawRect(margin, y, margin + contentW, y + 19f, titleBg)
            canvas.drawText(data.summaryTitle.take(96), margin + 6f, y + 12.8f, titleTextP)
            y += 19f
        }
        if (showTitleAndHeader && data.summaryHeaders.isNotEmpty()) {
            canvas.drawRect(margin, y, margin + contentW, y + 18f, hdrBg)
            data.summaryHeaders.forEachIndexed { idx, h ->
                val txt = h.take(20)
                val isNum = idx in data.summaryNumericCols
                val x = if (isNum) sXs[idx] + sWidths[idx] - 4f - hdrTextP.measureText(txt) else sXs[idx] + 4f
                canvas.drawText(txt, x.coerceAtLeast(sXs[idx] + 2f), y + 12.2f, hdrTextP)
            }
            y += 18f
        }
        rowsSlice.forEachIndexed { rIdx, row ->
            val rH = 15.5f
            if (rIdx % 2 == 1) canvas.drawRect(margin, y, margin + contentW, y + rH, zebraBg)
            data.summaryHeaders.indices.forEach { cIdx ->
                val raw = row.getOrElse(cIdx) { "" }
                val txt = wrapTextToWidth(raw, rowTextP, (sWidths[cIdx] - 8f).coerceAtLeast(18f), maxLines = 1).firstOrNull().orEmpty()
                val isNum = cIdx in data.summaryNumericCols
                val x = if (isNum) sXs[cIdx] + sWidths[cIdx] - 4f - rowTextP.measureText(txt) else sXs[cIdx] + 4f
                canvas.drawText(txt, x.coerceAtLeast(sXs[cIdx] + 2f), y + 10.8f, rowTextP)
            }
            y += rH
            canvas.drawLine(margin, y, margin + contentW, y, borderP)
        }
        if (showTotals && data.summaryTotalsRow.isNotEmpty()) {
            val tH = 17f
            canvas.drawRect(margin, y, margin + contentW, y + tH, totBg)
            canvas.drawLine(margin, y, margin + contentW, y, strongP)
            data.summaryHeaders.indices.forEach { cIdx ->
                val raw = data.summaryTotalsRow.getOrElse(cIdx) { "" }
                val txt = wrapTextToWidth(raw, totTextP, (sWidths[cIdx] - 8f).coerceAtLeast(18f), maxLines = 1).firstOrNull().orEmpty()
                val isNum = cIdx in data.summaryNumericCols || parseCleanNumberOrNull(raw) != null
                val x = if (isNum) sXs[cIdx] + sWidths[cIdx] - 4f - totTextP.measureText(txt) else sXs[cIdx] + 4f
                canvas.drawText(txt, x.coerceAtLeast(sXs[cIdx] + 2f), y + 11.8f, totTextP)
            }
            y += tH
            canvas.drawLine(margin, y, margin + contentW, y, strongP)
        }
        if (showNote && data.summaryNote.isNotBlank()) {
            val nLines = wrapTextToWidth(data.summaryNote, noteTextP, contentW - 14f, maxLines = 2)
            val nH = nLines.size * 10.5f + 8f
            canvas.drawRect(margin, y, margin + contentW, y + nH, noteBg)
            canvas.drawLine(margin, y + nH, margin + contentW, y + nH, strongP)
            nLines.forEachIndexed { idx, line ->
                canvas.drawText(line, margin + 6f, y + 11.5f + idx * 10.5f, noteTextP)
            }
            y += nH
        }
        return y
    }

    fun generateMultiPageReportPdf(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        orientation: String = "Auto",
        saveToDownloads: Boolean = false
    ) {
        var pdfDocRef: PdfDocument? = null
        try {
            val useLandscape = when (orientation) {
                "Landscape" -> true
                "Portrait" -> false
                else -> data.headers.size >= 6
            }
            val pageW = if (useLandscape) 842 else 595
            val pageH = if (useLandscape) 595 else 842
            val margin = 28f
            val contentW = pageW - margin * 2f
            val footerY = pageH - 22f
            val maxContentY = pageH - 38f

            val rawWeights = if (data.colWeights.size == data.headers.size && data.headers.isNotEmpty()) {
                data.colWeights
            } else {
                List(max(data.headers.size, 1)) { idx -> if (idx == 0) 1.5f else 1f }
            }
            val weightSum = rawWeights.sum().coerceAtLeast(1f)
            val colWidths = rawWeights.map { (it / weightSum) * contentW }
            val colXs = mutableListOf<Float>()
            var cx = margin
            colWidths.forEach { w -> colXs.add(cx); cx += w }

            val accentPaint = Paint().apply { color = Color.parseColor("#1565C0"); isAntiAlias = true }
            val headerBgPaint = Paint().apply { color = Color.parseColor("#1565C0") }
            val zebraPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
            val kpiBgPaint = Paint().apply { color = Color.parseColor("#EBF4FD"); isAntiAlias = true }
            val totalBgPaint = Paint().apply { color = Color.parseColor("#E3F2FD") }
            val borderPaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.7f }
            val strongLinePaint = Paint().apply { color = Color.parseColor("#1565C0"); strokeWidth = 1.2f }

            val firmTitlePaint = Paint().apply { color = Color.WHITE; textSize = if (useLandscape) 14f else 15f; typeface = pdfBoldTf; isAntiAlias = true }
            val firmSubPaint = Paint().apply { color = Color.parseColor("#E3F2FD"); textSize = 8.5f; isAntiAlias = true }
            val repTitlePaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 12.5f; typeface = pdfBoldTf; isAntiAlias = true }
            val metaPaint = Paint().apply { color = Color.parseColor("#475569"); textSize = 8.2f; isAntiAlias = true }
            val kpiLabelPaint = Paint().apply { color = Color.parseColor("#475569"); textSize = 7.5f; isAntiAlias = true }
            val kpiValPaint = Paint().apply { textSize = 10.5f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHeaderPaint = Paint().apply { color = Color.WHITE; textSize = if (data.headers.size >= 8) 7.4f else 8.2f; typeface = pdfBoldTf; isAntiAlias = true }
            val cellPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = if (data.headers.size >= 8) 7.2f else 8.0f; isAntiAlias = true }
            val totalTextPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = if (data.headers.size >= 8) 7.4f else 8.2f; typeface = pdfBoldTf; isAntiAlias = true }
            val footerPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.5f; isAntiAlias = true }

            val lineH = if (data.headers.size >= 8) 9.8f else 10.8f
            val rowPadV = 4.2f
            val tableHeaderH = 22f

            // Pre-wrap every row & measure height
            data class WrappedRow(val cells: List<List<String>>, val height: Float, val isTotal: Boolean = false)

            fun wrapRow(cells: List<String>, paint: Paint): WrappedRow {
                val wrapped = data.headers.indices.map { cIdx ->
                    val raw = cells.getOrElse(cIdx) { "" }
                    wrapTextToWidth(raw, paint, (colWidths[cIdx] - 8f).coerceAtLeast(18f), maxLines = 3)
                }
                val maxL = wrapped.maxOfOrNull { it.size } ?: 1
                return WrappedRow(wrapped, maxL * lineH + rowPadV * 2f)
            }

            val firstPageHeaderBottom = margin + 46f + 36f + (if (data.kpis.isNotEmpty()) 44f else 0f) + tableHeaderH
            val nextPageHeaderBottom = margin + 32f + tableHeaderH

            val wrappedRows = data.rows.map { wrapRow(it, cellPaint) }
            val wrappedTotal = if (data.totalsRow.isNotEmpty()) wrapRow(data.totalsRow, totalTextPaint).copy(isTotal = true) else null

            // Pre-paginate all rows (and optional Summary/Ageing table) so Page X of Y is accurate
            data class PdfPageSlot(
                val mainRows: MutableList<WrappedRow>,
                val summarySlice: List<List<String>> = emptyList(),
                val showSummaryHeader: Boolean = false,
                val showSummaryTotals: Boolean = false,
                val showSummaryNote: Boolean = false
            )
            val pages = mutableListOf<PdfPageSlot>()
            var curPage = mutableListOf<WrappedRow>()
            var curY = firstPageHeaderBottom

            wrappedRows.forEach { wr ->
                if (curPage.isNotEmpty() && curY + wr.height > maxContentY) {
                    pages.add(PdfPageSlot(curPage))
                    curPage = mutableListOf()
                    curY = nextPageHeaderBottom
                }
                curPage.add(wr)
                curY += wr.height
            }

            if (wrappedTotal != null) {
                if (curPage.isNotEmpty() && curY + wrappedTotal.height + (if (data.footnote.isNotBlank()) 22f else 0f) > maxContentY) {
                    pages.add(PdfPageSlot(curPage))
                    curPage = mutableListOf()
                    curY = nextPageHeaderBottom
                }
                curPage.add(wrappedTotal)
                curY += wrappedTotal.height
            }
            if (curPage.isNotEmpty() || pages.isEmpty()) pages.add(PdfPageSlot(curPage))

            val hasSummaryBlock = data.summaryHeaders.isNotEmpty() && data.summaryRows.isNotEmpty()
            if (hasSummaryBlock) {
                val sumRowH = 15.5f
                val sumHdrH = (if (data.summaryTitle.isNotBlank()) 19f else 0f) + 18f
                val sumTotH = if (data.summaryTotalsRow.isNotEmpty()) 17f else 0f
                val sumNoteH = if (data.summaryNote.isNotBlank()) 30f else 0f
                val gapH = 16f
                val sumOnlyPageTop = margin + 32f
                val fullSumH = sumHdrH + data.summaryRows.size * sumRowH + sumTotH + sumNoteH

                val lastIdx = pages.lastIndex
                if (curY + gapH + fullSumH <= maxContentY) {
                    pages[lastIdx] = pages[lastIdx].copy(
                        summarySlice = data.summaryRows,
                        showSummaryHeader = true,
                        showSummaryTotals = data.summaryTotalsRow.isNotEmpty(),
                        showSummaryNote = data.summaryNote.isNotBlank()
                    )
                } else {
                    var remRows = data.summaryRows
                    while (remRows.isNotEmpty()) {
                        val availOnNew = (maxContentY - sumOnlyPageTop - sumHdrH).coerceAtLeast(sumRowH)
                        val maxRowsFit = (availOnNew / sumRowH).toInt().coerceAtLeast(1)
                        val fitsTotalsHere = remRows.size <= maxRowsFit &&
                            (sumOnlyPageTop + sumHdrH + remRows.size * sumRowH + sumTotH + sumNoteH <= maxContentY)
                        val takeCount = if (fitsTotalsHere) remRows.size else maxRowsFit
                        val slice = remRows.take(takeCount)
                        remRows = remRows.drop(takeCount)
                        val isFinal = remRows.isEmpty()
                        pages.add(
                            PdfPageSlot(
                                mainRows = mutableListOf(),
                                summarySlice = slice,
                                showSummaryHeader = true,
                                showSummaryTotals = isFinal && fitsTotalsHere && data.summaryTotalsRow.isNotEmpty(),
                                showSummaryNote = isFinal && fitsTotalsHere && data.summaryNote.isNotBlank()
                            )
                        )
                        if (isFinal && !fitsTotalsHere && (data.summaryTotalsRow.isNotEmpty() || data.summaryNote.isNotBlank())) {
                            pages.add(
                                PdfPageSlot(
                                    mainRows = mutableListOf(),
                                    summarySlice = emptyList(),
                                    showSummaryHeader = false,
                                    showSummaryTotals = data.summaryTotalsRow.isNotEmpty(),
                                    showSummaryNote = data.summaryNote.isNotBlank()
                                )
                            )
                        }
                    }
                }
            }

            val totalPages = pages.size
            val generatedAt = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).format(Date())
            val pdf = PdfDocument()
            pdfDocRef = pdf

            fun drawTableHeaders(canvas: Canvas, topY: Float): Float {
                canvas.drawRect(margin, topY, margin + contentW, topY + tableHeaderH, headerBgPaint)
                data.headers.forEachIndexed { idx, h ->
                    val wLines = wrapTextToWidth(h, tblHeaderPaint, (colWidths[idx] - 6f).coerceAtLeast(16f), maxLines = 2)
                    val ty = if (wLines.size == 1) topY + 14f else topY + 9.5f
                    wLines.forEachIndexed { lIdx, txt ->
                        val isNum = idx in data.numericCols
                        val x = if (isNum) colXs[idx] + colWidths[idx] - 4f - tblHeaderPaint.measureText(txt) else colXs[idx] + 4f
                        canvas.drawText(txt, x.coerceAtLeast(colXs[idx] + 2f), ty + lIdx * 9f, tblHeaderPaint)
                    }
                }
                return topY + tableHeaderH
            }

            pages.forEachIndexed { pIdx, slot ->
                val pRows = slot.mainRows
                val hasSummaryOnPage = slot.summarySlice.isNotEmpty() || slot.showSummaryTotals || slot.showSummaryNote
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pIdx + 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas
                var y = margin

                if (pIdx == 0) {
                    // Branded Top Banner (+ Firm Logo if uploaded)
                    canvas.drawRoundRect(RectF(margin, y, margin + contentW, y + 40f), 6f, 6f, accentPaint)
                    val repLogo = FirmMediaStore.loadBitmap(context, firm.id, "logo")
                    val txtStartX = if (repLogo != null) {
                        try {
                            drawBitmapFit(canvas, repLogo, margin + 6f, y + 4f, 32f, 32f, centerH = true, centerV = true)
                        } finally {
                            if (!repLogo.isRecycled) repLogo.recycle()
                        }
                        margin + 44f
                    } else margin + 10f
                    canvas.drawText(firm.name.uppercase().take(54), txtStartX, y + 17f, firmTitlePaint)
                    val sub = buildString {
                        if (firm.gstin.isNotBlank()) append("GSTIN: ${firm.gstin}  |  ")
                        if (firm.phone.isNotBlank()) append("Ph: ${firm.phone}  |  ")
                        append("State: ${firm.state}")
                    }
                    canvas.drawText(sub.take(90), txtStartX, y + 31f, firmSubPaint)
                    y += 46f

                    canvas.drawText(data.title, margin, y + 12f, repTitlePaint)
                    val rightInfo = "Period: ${data.dateRangeLabel}"
                    canvas.drawText(rightInfo, margin + contentW - metaPaint.measureText(rightInfo), y + 11f, metaPaint)
                    y += 18f
                    val filt = buildString {
                        append("Category: ${data.category}")
                        if (data.filterSummary.isNotBlank()) append("  •  ${data.filterSummary}")
                        append("  •  Rows: ${data.rows.size}")
                    }
                    canvas.drawText(filt.take(115), margin, y + 8f, metaPaint)
                    y += 18f

                    // KPI Cards Row
                    if (data.kpis.isNotEmpty()) {
                        val shownKpis = data.kpis.take(4)
                        val gap = 8f
                        val cardW = (contentW - gap * (shownKpis.size - 1)) / shownKpis.size
                        shownKpis.forEachIndexed { kIdx, k ->
                            val kx = margin + kIdx * (cardW + gap)
                            canvas.drawRoundRect(RectF(kx, y, kx + cardW, y + 36f), 5f, 5f, kpiBgPaint)
                            canvas.drawText(k.label.take(26), kx + 8f, y + 13f, kpiLabelPaint)
                            kpiValPaint.color = try { Color.parseColor(k.colorHex) } catch (_: Exception) { Color.parseColor("#1565C0") }
                            canvas.drawText(k.value.take(22), kx + 8f, y + 28f, kpiValPaint)
                        }
                        y += 44f
                    }
                } else {
                    // Compact Continuation Header
                    canvas.drawText("${firm.name.uppercase().take(36)}  —  ${data.title} (Cont.)", margin, y + 12f, repTitlePaint)
                    val rightInfo = "Period: ${data.dateRangeLabel}"
                    canvas.drawText(rightInfo, margin + contentW - metaPaint.measureText(rightInfo), y + 12f, metaPaint)
                    canvas.drawLine(margin, y + 18f, margin + contentW, y + 18f, strongLinePaint)
                    y += 32f
                }

                if (pRows.isNotEmpty() || !hasSummaryOnPage) {
                    // Table Header Bar (repeated on every main table page)
                    y = drawTableHeaders(canvas, y)
                    if (pRows.isEmpty()) {
                        canvas.drawText("No records found for the selected date range / filters.", margin + 8f, y + 20f, cellPaint)
                        y += 32f
                    } else {
                        pRows.forEachIndexed { rIdx, wr ->
                            if (wr.isTotal) {
                                canvas.drawRect(margin, y, margin + contentW, y + wr.height, totalBgPaint)
                                canvas.drawLine(margin, y, margin + contentW, y, strongLinePaint)
                            } else if (rIdx % 2 == 1) {
                                canvas.drawRect(margin, y, margin + contentW, y + wr.height, zebraPaint)
                            }
                            val paintToUse = if (wr.isTotal) totalTextPaint else cellPaint
                            wr.cells.forEachIndexed { cIdx, cLines ->
                                val isNum = cIdx in data.numericCols || (wr.isTotal && parseCleanNumberOrNull(cLines.firstOrNull() ?: "") != null)
                                cLines.forEachIndexed { lIdx, txt ->
                                    val ly = y + rowPadV + (lIdx + 1) * lineH - 2.2f
                                    val lx = if (isNum) colXs[cIdx] + colWidths[cIdx] - 4f - paintToUse.measureText(txt) else colXs[cIdx] + 4f
                                    canvas.drawText(txt, lx.coerceAtLeast(colXs[cIdx] + 2f), ly, paintToUse)
                                }
                            }
                            y += wr.height
                            canvas.drawLine(margin, y, margin + contentW, y, if (wr.isTotal) strongLinePaint else borderPaint)
                        }
                    }
                }

                if (hasSummaryOnPage) {
                    val sumStartY = if (pRows.isNotEmpty()) y + 14f else y
                    y = drawPdfSummaryTable(
                        canvas = canvas,
                        startY = sumStartY,
                        margin = margin,
                        contentW = contentW,
                        data = data,
                        rowsSlice = slot.summarySlice,
                        showTitleAndHeader = slot.showSummaryHeader,
                        showTotals = slot.showSummaryTotals,
                        showNote = slot.showSummaryNote
                    )
                }

                // Draw footnote on last page
                if (pIdx == totalPages - 1 && data.footnote.isNotBlank() && y + 14f < footerY - 6f) {
                    val fnLines = wrapTextToWidth("Note: ${data.footnote}", footerPaint, contentW, maxLines = 2)
                    fnLines.forEachIndexed { idx, line ->
                        canvas.drawText(line, margin, y + 14f + idx * 9.5f, footerPaint)
                    }
                }

                // Footer with exact Page X of Y
                canvas.drawLine(margin, footerY - 11f, margin + contentW, footerY - 11f, borderPaint)
                canvas.drawText("Salab Accounting (Offline)  •  Generated: $generatedAt", margin, footerY, footerPaint)
                val pageLbl = "Page ${pIdx + 1} of $totalPages"
                canvas.drawText(pageLbl, margin + contentW - footerPaint.measureText(pageLbl), footerY, footerPaint)

                pdf.finishPage(page)
            }

            val baos = ByteArrayOutputStream()
            pdf.writeTo(baos)
            pdf.close()

            val fileName = "${sanitizeFileSlug(data.title, data.dateRangeLabel)}.pdf"
            saveBytesToDownloadsOrShare(
                context = context,
                fileName = fileName,
                mimeType = "application/pdf",
                bytes = baos.toByteArray(),
                saveToDownloads = saveToDownloads,
                shareTitle = "Save / Share Report PDF"
            )
        } catch (e: Exception) {
            showToastSafe(context, "PDF export error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            try { pdfDocRef?.close() } catch (_: Exception) {}
        }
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

    private fun drawBitmapFit(canvas: Canvas, bmp: Bitmap, left: Float, top: Float, maxW: Float, maxH: Float, centerH: Boolean = false, centerV: Boolean = false): Float {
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

    /**
     * Multi-firm backup exporter.
     * destination: "phone" (Downloads/SalabAccounting), "email" (mail chooser), "share" (generic share), or "auto" (silent local save)
     */
    suspend fun exportMultiFirmBackup(
        context: Context,
        dao: AppDao,
        selectedFirms: List<FirmEntity>,
        destination: String = "phone",
        autoSilent: Boolean = false
    ): Boolean {
        return try {
            if (selectedFirms.isEmpty()) return false
            val partiesAll = mutableListOf<PartyEntity>()
            val itemsAll = mutableListOf<ItemEntity>()
            val txnsAll = mutableListOf<TxnEntity>()
            val bomsAll = mutableListOf<BomEntity>()
            val banksAll = mutableListOf<BankEntity>()
            val prodsAll = mutableListOf<ProductionEntity>()
            val chequesAll = mutableListOf<ChequeEntity>()
            val loansAll = mutableListOf<LoanEntity>()
            val assetsAll = mutableListOf<AssetEntity>()
            val godownsAll = mutableListOf<GodownEntity>()
            val firmMedia = linkedMapOf<String, Map<String, String>>()
            val partyMetaMap = linkedMapOf<String, PartyExtraMeta>()
            val itemMetaMap = linkedMapOf<String, ItemExtraMeta>()

            selectedFirms.forEach { f ->
                val fParties = dao.getPartiesForFirm(f.id)
                val fItems = dao.getItemsForFirm(f.id)
                partiesAll.addAll(fParties)
                itemsAll.addAll(fItems)
                fParties.forEach { p -> partyMetaMap[p.id.toString()] = AppPrefs.getPartyMeta(context, p.id) }
                fItems.forEach { itm -> itemMetaMap[itm.id.toString()] = AppPrefs.getItemMeta(context, itm.id) }
                txnsAll.addAll(dao.getTxnsForFirm(f.id))
                bomsAll.addAll(dao.getBomsForFirm(f.id))
                val fBanks = dao.getBanksForFirm(f.id)
                banksAll.addAll(fBanks)
                prodsAll.addAll(dao.getProductionsForFirm(f.id))
                chequesAll.addAll(dao.getChequesForFirm(f.id))
                loansAll.addAll(dao.getLoansForFirm(f.id))
                assetsAll.addAll(dao.getAssetsForFirm(f.id))
                godownsAll.addAll(dao.getGodownsForFirm(f.id))

                val printId = AppPrefs.getPrintingBankId(context, f.id)
                val printName = fBanks.find { it.id == printId }?.name ?: ""
                val logoB64 = FirmMediaStore.encodeFirmImageBase64(context, f.id, "logo")
                val signB64 = FirmMediaStore.encodeFirmImageBase64(context, f.id, "sign")
                firmMedia[f.id.toString()] = mapOf(
                    "logoBase64" to logoB64,
                    "signatureBase64" to signB64,
                    "printingBankName" to printName
                )
            }

            val payload = linkedMapOf<String, Any>(
                "app" to "Salab Accounting: GST & BOM",
                "version" to 23,
                "exportedAt" to SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
                "firms" to selectedFirms,
                "parties" to partiesAll,
                "items" to itemsAll,
                "txns" to txnsAll,
                "boms" to bomsAll,
                "banks" to banksAll,
                "productions" to prodsAll,
                "cheques" to chequesAll,
                "loans" to loansAll,
                "assets" to assetsAll,
                "godowns" to godownsAll,
                "firmMedia" to firmMedia,
                "firmPrefixes" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getFirmPrefixes(context, f.id) },
                "rateCardHiddenItems" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getRateCardHiddenItemIds(context, f.id).toList() },
                "generalSettings" to AppPrefs.getGeneralSettings(context),
                "transactionSettings" to AppPrefs.getTransactionSettings(context),
                "invoicePrintSettings" to AppPrefs.getInvoicePrintSettings(context),
                "partySettings" to AppPrefs.getPartySettings(context),
                "itemSettings" to AppPrefs.getItemSettings(context),
                "taxGstSettings" to AppPrefs.getTaxGstSettings(context),
                "firmLockDates" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getFirmLockDate(context, f.id) },
                "reconciledTxnIds" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getReconciledTxnIds(context, f.id).toList() },
                "openingAuditLogs" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getOpeningAuditLog(context, f.id) },
                "auditLogs" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getAuditLogs(context, f.id) },
                "favReports" to AppPrefs.getFavReports(context).toList(),
                "autoBackupMode" to AppPrefs.getAutoBackupMode(context),
                "firmActiveFy" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getFirmActiveFy(context, f.id) },
                "trash" to selectedFirms.associate { f -> f.id.toString() to AppPrefs.getTrashEntries(context, f.id) },
                "partyMeta" to partyMetaMap,
                "itemMeta" to itemMetaMap
            )
            val json = sharedPrettyGson.toJson(payload)
            val bytes = json.toByteArray(Charsets.UTF_8)
            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val fileName = if (selectedFirms.size == 1) {
                val slug = selectedFirms.first().name.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(26).ifBlank { "Firm" }
                "Salab_${slug}_$ts.json"
            } else {
                "Salab_AllFirms_${selectedFirms.size}_$ts.json"
            }

            if (autoSilent) {
                val dir = File(context.filesDir, "auto_backups").apply { if (!exists()) mkdirs() }
                File(dir, "Salab_AutoBackup_Latest.json").writeBytes(bytes)
                val dayStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                File(dir, "Salab_AutoBackup_$dayStamp.json").writeBytes(bytes)
                // Keep only the latest 7 rolling daily backups
                val dailyFiles = dir.listFiles { f ->
                    f.isFile && f.name.startsWith("Salab_AutoBackup_") && f.name != "Salab_AutoBackup_Latest.json" && f.name.endsWith(".json")
                }?.sortedByDescending { it.name } ?: emptyList()
                dailyFiles.drop(7).forEach { oldF -> try { oldF.delete() } catch (_: Exception) {} }
                // Also drop a copy in Downloads/SalabAccounting on Android 10+ (cleans up IS_PENDING row on error)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        writeBytesToDownloadsQ(context, "Salab_AutoBackup_$ts.json", "application/json", bytes)
                    } catch (_: Exception) {}
                }
                AppPrefs.markBackupNow(context)
                true
            } else if (destination == "email") {
                pruneOldCacheFiles(context.cacheDir)
                val file = File(context.cacheDir, sanitizeFileNameKeepExt(fileName, 90))
                FileOutputStream(file).use {
                    it.write(bytes)
                    it.flush()
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val subjectNames = selectedFirms.joinToString(", ") { it.name }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Salab Accounting Backup — $subjectNames ($ts)")
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "Attached offline JSON backup for: $subjectNames\nParties: ${partiesAll.size} | Items: ${itemsAll.size} | Bills: ${txnsAll.size} | Banks: ${banksAll.size}\n\nNote: Restore backup always creates a separate new firm so existing active firms stay safe."
                    )
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Send Backup to E-mail / Share"))
                AppPrefs.markBackupNow(context)
                true
            } else {
                val ok = saveBytesToDownloadsOrShare(
                    context = context,
                    fileName = fileName,
                    mimeType = "application/json",
                    bytes = bytes,
                    saveToDownloads = (destination == "phone"),
                    shareTitle = "Save / Share Backup JSON"
                )
                if (ok) AppPrefs.markBackupNow(context)
                ok
            }
        } catch (e: Exception) {
            if (!autoSilent) {
                showToastSafe(context, "Backup error: ${e.message}", Toast.LENGTH_LONG)
            }
            false
        }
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

    fun sanitizeFyFileName(firmName: String, fyLabel: String): String {
        val fSlug = firmName.trim().replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(32).ifBlank { "Firm" }
        val ySlug = fyLabel.trim().replace(Regex("[^a-zA-Z0-9-]+"), "_").trim('_').take(16).ifBlank { "FY" }
        return "${fSlug}_${ySlug}.json"
    }

    /**
     * Builds & verifies a firm-specific Financial Year JSON backup (including logo, signature & printing bank).
     * Always saves to internal filesDir/fy_archives AND Downloads/SalabAccounting on Android 10+.
     * Never deletes or modifies Room data.
     */
    suspend fun exportFirmFyBackup(
        context: Context,
        dao: AppDao,
        firm: FirmEntity,
        fyLabel: String
    ): FyBackupResult {
        return try {
            val partiesAll = dao.getPartiesForFirm(firm.id)
            val itemsAll = dao.getItemsForFirm(firm.id)
            val txnsAll = dao.getTxnsForFirm(firm.id)
            val bomsAll = dao.getBomsForFirm(firm.id)
            val banksAll = dao.getBanksForFirm(firm.id)
            val prodsAll = dao.getProductionsForFirm(firm.id)
            val chequesAll = dao.getChequesForFirm(firm.id)
            val loansAll = dao.getLoansForFirm(firm.id)
            val assetsAll = dao.getAssetsForFirm(firm.id)
            val godownsAll = dao.getGodownsForFirm(firm.id)

            val printId = AppPrefs.getPrintingBankId(context, firm.id)
            val printName = banksAll.find { it.id == printId }?.name ?: ""
            val firmMedia = mapOf(
                firm.id.toString() to mapOf(
                    "logoBase64" to FirmMediaStore.encodeFirmImageBase64(context, firm.id, "logo"),
                    "signatureBase64" to FirmMediaStore.encodeFirmImageBase64(context, firm.id, "sign"),
                    "printingBankName" to printName
                )
            )

            val payload = linkedMapOf<String, Any>(
                "app" to "Salab Accounting: GST & BOM",
                "version" to 23,
                "backupType" to "FinancialYearClose",
                "financialYear" to fyLabel.trim(),
                "exportedAt" to SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
                "firms" to listOf(firm),
                "parties" to partiesAll,
                "items" to itemsAll,
                "txns" to txnsAll,
                "boms" to bomsAll,
                "banks" to banksAll,
                "productions" to prodsAll,
                "cheques" to chequesAll,
                "loans" to loansAll,
                "assets" to assetsAll,
                "godowns" to godownsAll,
                "firmMedia" to firmMedia,
                "firmPrefixes" to mapOf(firm.id.toString() to AppPrefs.getFirmPrefixes(context, firm.id)),
                "rateCardHiddenItems" to mapOf(firm.id.toString() to AppPrefs.getRateCardHiddenItemIds(context, firm.id).toList()),
                "generalSettings" to AppPrefs.getGeneralSettings(context),
                "transactionSettings" to AppPrefs.getTransactionSettings(context),
                "invoicePrintSettings" to AppPrefs.getInvoicePrintSettings(context),
                "partySettings" to AppPrefs.getPartySettings(context),
                "itemSettings" to AppPrefs.getItemSettings(context),
                "taxGstSettings" to AppPrefs.getTaxGstSettings(context),
                "firmLockDates" to mapOf(firm.id.toString() to AppPrefs.getFirmLockDate(context, firm.id)),
                "reconciledTxnIds" to mapOf(firm.id.toString() to AppPrefs.getReconciledTxnIds(context, firm.id).toList()),
                "openingAuditLogs" to mapOf(firm.id.toString() to AppPrefs.getOpeningAuditLog(context, firm.id)),
                "auditLogs" to mapOf(firm.id.toString() to AppPrefs.getAuditLogs(context, firm.id)),
                "favReports" to AppPrefs.getFavReports(context).toList(),
                "autoBackupMode" to AppPrefs.getAutoBackupMode(context),
                "firmActiveFy" to mapOf(firm.id.toString() to AppPrefs.getFirmActiveFy(context, firm.id)),
                "trash" to mapOf(firm.id.toString() to AppPrefs.getTrashEntries(context, firm.id)),
                "partyMeta" to partiesAll.associate { p -> p.id.toString() to AppPrefs.getPartyMeta(context, p.id) },
                "itemMeta" to itemsAll.associate { itm -> itm.id.toString() to AppPrefs.getItemMeta(context, itm.id) }
            )
            val json = sharedPrettyGson.toJson(payload)
            val bytes = json.toByteArray(Charsets.UTF_8)
            if (bytes.isEmpty()) {
                return FyBackupResult(ok = false, error = "Generated backup JSON is empty")
            }

            val fileName = sanitizeFyFileName(firm.name, fyLabel)
            // 1. Always save verified copy inside app's internal fy_archives folder
            val archiveDir = File(context.filesDir, "fy_archives").apply { if (!exists()) mkdirs() }
            val internalFile = File(archiveDir, fileName)
            FileOutputStream(internalFile).use { it.write(bytes) }
            if (!internalFile.exists() || internalFile.length() == 0L) {
                return FyBackupResult(ok = false, error = "Failed to verify internal backup file")
            }

            // 2. Also write visible copy into Downloads/SalabAccounting on Android 10+
            var displayPath = "Internal: fy_archives/$fileName"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    if (writeBytesToDownloadsQ(context, sanitizeFileNameKeepExt(fileName, 90), "application/json", bytes)) {
                        displayPath = "Downloads/SalabAccounting/${sanitizeFileNameKeepExt(fileName, 90)}"
                    }
                } catch (_: Exception) {
                    // Internal verified copy already exists — keep going safely
                }
            }

            AppPrefs.markBackupNow(context)
            FyBackupResult(
                ok = true,
                fileName = fileName,
                displayPath = displayPath,
                jsonString = json,
                savedFile = internalFile
            )
        } catch (e: Exception) {
            FyBackupResult(ok = false, error = e.message ?: "Backup write error")
        }
    }

    fun listRollingAutoBackups(context: Context): List<File> {
        val dir = File(context.filesDir, "auto_backups")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f ->
            f.isFile && f.name.startsWith("Salab_AutoBackup_") && f.name != "Salab_AutoBackup_Latest.json" && f.name.endsWith(".json")
        }?.sortedByDescending { it.name }?.take(7) ?: emptyList()
    }

    fun shareRollingBackupFile(context: Context, file: File) {
        try {
            val cacheCopy = File(context.cacheDir, file.name)
            file.copyTo(cacheCopy, overwrite = true)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheCopy)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Salab Accounting Rolling Backup — ${file.name}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Rolling Backup (Drive / Email / WhatsApp)"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_LONG)
        }
    }

    fun shareSavedFyBackup(context: Context, savedFile: File, firmName: String, fyLabel: String) {
        try {
            val cacheCopy = File(context.cacheDir, savedFile.name)
            savedFile.copyTo(cacheCopy, overwrite = true)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheCopy)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "FY Backup — $firmName ($fyLabel)")
                putExtra(Intent.EXTRA_TEXT, "Financial Year $fyLabel backup for $firmName.\nRestore backup always creates a separate new firm.")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share / Email FY Backup"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_LONG)
        }
    }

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
    ) {
        val payload = mapOf(
            "app" to "Salab Accounting: GST & BOM",
            "version" to 23,
            "firms" to firms,
            "parties" to parties,
            "items" to items,
            "txns" to txns,
            "boms" to boms,
            "banks" to banks,
            "productions" to productions,
            "cheques" to cheques,
            "loans" to loans,
            "assets" to assets,
            "godowns" to godowns,
            "firmMedia" to firms.associate { f ->
                val pid = AppPrefs.getPrintingBankId(context, f.id)
                val pName = banks.find { it.id == pid && it.firmId == f.id }?.name ?: ""
                f.id.toString() to mapOf(
                    "logoBase64" to FirmMediaStore.encodeFirmImageBase64(context, f.id, "logo"),
                    "signatureBase64" to FirmMediaStore.encodeFirmImageBase64(context, f.id, "sign"),
                    "printingBankName" to pName
                )
            },
            "firmPrefixes" to firms.associate { f -> f.id.toString() to AppPrefs.getFirmPrefixes(context, f.id) },
            "rateCardHiddenItems" to firms.associate { f -> f.id.toString() to AppPrefs.getRateCardHiddenItemIds(context, f.id).toList() },
            "generalSettings" to AppPrefs.getGeneralSettings(context),
            "transactionSettings" to AppPrefs.getTransactionSettings(context),
            "invoicePrintSettings" to AppPrefs.getInvoicePrintSettings(context),
            "partySettings" to AppPrefs.getPartySettings(context),
            "itemSettings" to AppPrefs.getItemSettings(context),
            "taxGstSettings" to AppPrefs.getTaxGstSettings(context),
            "firmLockDates" to firms.associate { f -> f.id.toString() to AppPrefs.getFirmLockDate(context, f.id) },
            "reconciledTxnIds" to firms.associate { f -> f.id.toString() to AppPrefs.getReconciledTxnIds(context, f.id).toList() },
            "openingAuditLogs" to firms.associate { f -> f.id.toString() to AppPrefs.getOpeningAuditLog(context, f.id) },
            "auditLogs" to firms.associate { f -> f.id.toString() to AppPrefs.getAuditLogs(context, f.id) },
            "favReports" to AppPrefs.getFavReports(context).toList(),
            "autoBackupMode" to AppPrefs.getAutoBackupMode(context),
            "firmActiveFy" to firms.associate { f -> f.id.toString() to AppPrefs.getFirmActiveFy(context, f.id) },
            "trash" to firms.associate { f -> f.id.toString() to AppPrefs.getTrashEntries(context, f.id) },
            "partyMeta" to parties.associate { p -> p.id.toString() to AppPrefs.getPartyMeta(context, p.id) },
            "itemMeta" to items.associate { itm -> itm.id.toString() to AppPrefs.getItemMeta(context, itm.id) }
        )
        try {
            pruneOldCacheFiles(context.cacheDir)
            val json = sharedPrettyGson.toJson(payload)
            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val file = File(context.cacheDir, sanitizeFileNameKeepExt("Salab_Accounting_Backup_$ts.json", 90))
            file.writeText(json, Charsets.UTF_8)
            if (shareFile(context, file, "application/json", "Save / Share JSON Backup")) {
                AppPrefs.markBackupNow(context)
            }
        } catch (e: Exception) {
            showToastSafe(context, "Backup error: ${e.message}", Toast.LENGTH_LONG)
        }
    }

    fun exportCsvReport(
        context: Context,
        fileName: String,
        header: List<String>,
        rows: List<List<String>>,
        saveToDownloads: Boolean = false
    ) {
        val sb = StringBuilder("\uFEFF")
        sb.appendLine(header.joinToString(",") { csvEscapeCell(it) })
        rows.forEach { r ->
            sb.appendLine(r.joinToString(",") { csvEscapeCell(it) })
        }
        saveBytesToDownloadsOrShare(
            context = context,
            fileName = fileName,
            mimeType = "text/csv",
            bytes = sb.toString().toByteArray(Charsets.UTF_8),
            saveToDownloads = saveToDownloads,
            shareTitle = "Save / Share CSV"
        )
    }

    // ---------- INDIAN NUMBER / DATE / STATE FORMATTING HELPERS ----------

    private fun formatIndianNumber(amount: Double, decimals: Int = 2, trimZeroDecimals: Boolean = false, groupingEnabled: Boolean = true): String {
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

    private fun amountToIndianWordsExact(amount: Double, useIndianRupeesPrefix: Boolean, lowercaseOnly: Boolean = false, international: Boolean = false): String {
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

    private fun textSizeScaleFor(label: String): Float = when (label) {
        "Small" -> 0.88f
        "Large" -> 1.08f
        "Extra Large" -> 1.15f
        else -> 1.0f
    }

    private fun companyNameSizeFor(basePt: Float, label: String): Float = when (label) {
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

    private fun beginScaledInvoicePage(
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

    private fun endScaledInvoicePage(pdf: PdfDocument, page: PdfDocument.Page) {
        page.canvas.restore()
        pdf.finishPage(page)
    }

    private fun buildPartyExtraPrintItems(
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

    private fun extractStateNameAndCode(raw: String): Pair<String, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "" to ""
        val m = Regex("^(\\d{2})\\s*[-:]\\s*(.+)$").find(trimmed)
        return if (m != null) m.groupValues[2].trim() to m.groupValues[1] else trimmed to ""
    }

    private fun formatDateDashDdMmYyyy(iso: String): String {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
            if (d != null) SimpleDateFormat("dd-MM-yyyy", Locale.US).format(d) else iso
        } catch (_: Exception) { iso }
    }

    private fun formatDateTallyDdMmmYy(iso: String): String {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
            if (d != null) SimpleDateFormat("dd-MMM-yy", Locale.US).format(d) else iso
        } catch (_: Exception) { iso }
    }

    private fun resolveInvoiceTitle(txn: TxnEntity, ps: com.salab.accounting.ui.InvoicePrintSettings, isComposite: Boolean = false): String {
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

    private fun resolveInvoiceCopyTokens(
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

    private fun hasTransportInfo(trans: com.salab.accounting.ui.TransportDetails): Boolean =
        trans.transportName.isNotBlank() || trans.vehicle.isNotBlank() || trans.deliveryLocation.isNotBlank()

    private fun formatTransportLine(trans: com.salab.accounting.ui.TransportDetails): String =
        buildList {
            if (trans.transportName.isNotBlank()) add(trans.transportName)
            if (trans.vehicle.isNotBlank()) add("Veh: ${trans.vehicle}")
            if (hasTransportInfo(trans) && trans.nag.isNotBlank()) add("NAG: ${trans.nag}")
            if (trans.deliveryLocation.isNotBlank()) add("Del: ${trans.deliveryLocation}")
        }.joinToString(" / ")

    private fun formatGstRateClean(pct: Double): String {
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
            "Boxed" -> generateBoxedTaxInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            "Traditional" -> generateTraditionalRoyalInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            "Tally" -> generateTallyGridInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, printingBank, party, fitSinglePage)
            else -> generateClassicInvoicePdf(context, firm, txn, includeBankAndSign, shipAddr, template, printingBank, fitSinglePage, party)
        }
    }

    // ---------- FORMAT 1: BOXED GST TAX INVOICE (OM ENTERPRISES / VYAPAR-STYLE BORDERED FORMAT) ----------

    private fun generateBoxedTaxInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean,
        shipAddr: String,
        printingBank: BankEntity?,
        party: PartyEntity?,
        fitSinglePage: Boolean = true
    ) {
        val pdf = PdfDocument()
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val gs = AppPrefs.getGeneralSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val isComp = taxCfg.compositeScheme
        val showHsnCol = ps.showColHsn && taxCfg.gstEnabled && taxCfg.hsnSacEnabled && !isComp
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val grp = ps.amountGrouping
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan
        val txtScale = textSizeScaleFor(ps.printTextSize)
        val effBankSign = includeBankAndSign && ps.includeBankAndSign
        val pageW = 595f
        val pageH = 842f
        val leftX = 22f
        val rightX = 573f
        val contentW = rightX - leftX // 551f

        val meta = parseTxnMeta(txn.note, if (txn.isInterState) "" else firm.state)
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = parseBillLines(txn.itemsJson)

        val copyLabels = resolveInvoiceCopyTokens(txn.note, ps).map { c ->
            when {
                c.equals("Original", true) -> "ORIGINAL"
                c.equals("Duplicate", true) -> "DUPLICATE"
                c.equals("Triplicate", true) -> "TRIPLICATE"
                else -> c.uppercase(Locale.US)
            }
        }

        // High-contrast monochrome print palette (razor-sharp on B&W laser/inkjet & screen)
        val borderDark = Color.BLACK
        val borderLight = Color.parseColor("#222222")
        val shadeBg = Color.parseColor("#EAEAEA")
        val borderP = Paint().apply { color = borderDark; strokeWidth = 1.15f; style = Paint.Style.STROKE }
        val gridThinP = Paint().apply { color = borderLight; strokeWidth = 0.65f; style = Paint.Style.STROKE }
        val shadeFillP = Paint().apply { color = shadeBg }

        val autoFitFs = when {
            !fitSinglePage -> 1.0f
            lines.size <= 4 -> 1.05f
            lines.size <= 8 -> 1.0f
            lines.size <= 14 -> 0.90f
            lines.size <= 22 -> 0.80f
            lines.size <= 30 -> 0.72f
            else -> 0.68f
        }
        val fs = (txtScale * autoFitFs).coerceIn(0.66f, 1.12f)
        val inkCharcoal = Color.parseColor("#1A1A1A")
        val inkSub = Color.parseColor("#2B2B2B")
        val titleCenterP = Paint().apply { color = Color.BLACK; textSize = 14.5f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val copyRightP = Paint().apply { color = Color.BLACK; textSize = 8.4f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val firmNameP = Paint().apply { color = Color.BLACK; textSize = companyNameSizeFor(16.0f, ps.companyNameTextSize) * autoFitFs.coerceIn(0.76f, 1.06f); typeface = pdfBoldTf; isAntiAlias = true }
        val partyNameP = Paint().apply { color = Color.BLACK; textSize = 12.2f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val metaLblP = Paint().apply { color = inkSub; textSize = 7.7f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val metaValP = Paint().apply { color = Color.BLACK; textSize = 8.6f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val bodyP = Paint().apply { color = inkCharcoal; textSize = 8.7f * fs; isAntiAlias = true }
        val bodyBoldP = Paint().apply { color = Color.BLACK; textSize = 9.1f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val grandTotValP = Paint().apply { color = Color.BLACK; textSize = 10.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val descP = Paint().apply { color = inkCharcoal; textSize = 8.1f * fs; isAntiAlias = true }
        val tblHdrP = Paint().apply { color = Color.BLACK; textSize = 8.6f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val tblHdrC = Paint().apply { color = Color.BLACK; textSize = 8.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val tblHdrR = Paint().apply { color = Color.BLACK; textSize = 8.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val cellC = Paint().apply { color = Color.BLACK; textSize = 8.7f * fs; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        val cellR = Paint().apply { color = Color.BLACK; textSize = 8.7f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val cellBoldR = Paint().apply { color = Color.BLACK; textSize = 9.2f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val footP = Paint().apply { color = inkSub; textSize = 7.8f * fs; isAntiAlias = true }

        // Column X bounds across contentW = 551f
        val xNo = leftX                        // 22, w=25
        val xItem = xNo + 25f                  // 47, w=209
        val xHsn = xItem + 209f                // 256, w=50
        val xQty = xHsn + 50f                  // 306, w=45
        val xUnit = xQty + 45f                 // 351, w=38
        val xGst = xUnit + 38f                 // 389, w=40
        val xRate = xGst + 40f                 // 429, w=66
        val xAmt = xRate + 66f                 // 495, w=78 -> ends at 573
        val tblCols = listOf(xNo, xItem, xHsn, xQty, xUnit, xGst, xRate, xAmt, rightX)

        val midSplitX = leftX + contentW * 0.505f // ~300f for top meta grid / amounts / bank box
        val metaSubMidX = midSplitX + (rightX - midSplitX) / 2f

        val logoBmp = if (ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
        val signBmp = if (effBankSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null
        try {
        val ptyCfg = AppPrefs.getPartySettings(context)
        val pMeta = party?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()
        val buyerLines = mutableListOf<String>()
        if (party != null && party.addr.isNotBlank()) buyerLines.add(party.addr.replace("\n", " ").trim())
        if (ptyCfg.shippingAddressEnabled && shipAddr.isNotBlank() && !shipAddr.trim().equals(party?.addr?.trim().orEmpty(), ignoreCase = true)) {
            buyerLines.add("Ship To: ${shipAddr.replace("\n", " ").trim()}")
        }
        val extraIds = buildPartyExtraPrintItems(party, pMeta, ptyCfg).joinToString("  |  ") { (k, v) -> "$k: $v" }
        val boxedBuyerGstin = resolvePdfPartyGstin(txn, party)
        if (ptyCfg.gstinEnabled && boxedBuyerGstin.isNotBlank()) buyerLines.add("GSTIN Number: $boxedBuyerGstin")
        if (extraIds.isNotBlank()) buyerLines.add(extraIds)
        val buyerStateStr = meta.stateOfSupply.ifBlank { party?.state.orEmpty() }
        if (buyerStateStr.isNotBlank()) buyerLines.add("State: $buyerStateStr")

        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val discFactor = taxBd.discFactor
        val hsnRows = buildHsnSummaryRows(lines, discFactor, taxBd.billTaxExtra, meta.billTaxPct)
        val totalQty = lines.sumOf { it.qty }
        val totalLinesAmt = lines.sumOf { it.total }

        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val bIfsc = printingBank?.ifsc?.takeIf { it.isNotBlank() } ?: firm.ifsc

        val headerTitle = resolveInvoiceTitle(txn, ps, isComp)
        val totalItemSavings = lines.sumOf { it.discountAmt } + meta.billDiscAmt
        val effPartyName = meta.billingName.ifBlank { txn.partyName }
        val effectiveTerms = if (ps.printTermsAndConditions && ts.termsAndConditionsEnabled) ts.termsText.trim() else ""

        // Prepare wrapped line heights
        data class BRow(val idx: Int, val line: BillLine, val nameL: List<String>, val descL: List<String>, val batchStr: String, val h: Float)
        val prepRows = lines.mapIndexed { idx, l ->
            val nL = wrapTextToWidth(l.name.uppercase(Locale.US), bodyBoldP, (xHsn - xItem) - 10f, maxLines = 2)
            val dClean = l.description.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            val dParts = mutableListOf<String>()
            if (ps.showColItemDesc && dClean.isNotBlank()) dParts.add(dClean)
            if (ps.showColFreeQty && l.freeQty > 0.0) dParts.add(formatFreeQtyTag(l, grp))
            if (ps.showColCount && l.countVal.isNotBlank()) dParts.add("${ts.countLabel.ifBlank { "Count" }}: ${l.countVal}")
            val dL = if (dParts.isNotEmpty()) wrapTextToWidth(dParts.joinToString(" | "), descP, (xHsn - xItem) - 10f, maxLines = 4) else emptyList()
            val bStr = if (ps.showColBatchMfg) buildString {
                if (l.batchNo.isNotBlank()) append("Batch: ${l.batchNo}")
                if (l.batchNo.isNotBlank() && l.mfgDate.isNotBlank()) append("  |  ")
                if (l.mfgDate.isNotBlank()) append("Mfg: ${l.mfgDate}")
            } else ""
            val rowH = (nL.size * (12.0f * fs) + dL.size * (10.5f * fs) + (if (bStr.isNotBlank()) 10.2f * fs else 0f) + 12f * fs).coerceAtLeast(26f * fs)
            BRow(idx + 1, l, nL, dL, bStr, rowH)
        }

        // Measure bottom section height (Amounts/Words + HSN Table + Bank/Sign)
        val amtRowList = mutableListOf<Pair<String, String>>()
        if (!hideAmt) {
            amtRowList.add("Sub Total" to "$cur ${formatIndianNumber(totalLinesAmt, dec, !ps.amountWithDecimal, grp)}")
            if (meta.billDiscAmt > 0.0) amtRowList.add("Discount (${"%.1f".format(meta.billDiscPct)}%)" to "-$cur ${formatIndianNumber(meta.billDiscAmt, dec, !ps.amountWithDecimal, grp)}")
            if (taxBd.billTaxExtra > 0.009) amtRowList.add("Bill Tax (${"%.1f".format(meta.billTaxPct)}%)" to "$cur ${formatIndianNumber(taxBd.billTaxExtra, dec, !ps.amountWithDecimal, grp)}")
            if (txn.extraCharge != 0.0) amtRowList.add(meta.extraChargeLabel.ifBlank { ts.additionalChargeLabel.ifBlank { "Packing / Freight" } } to "$cur ${formatIndianNumber(txn.extraCharge, dec, !ps.amountWithDecimal, grp)}")
            if (meta.tcsAmt > 0.0) amtRowList.add("TCS (${"%.2f".format(meta.tcsPct)}%)" to "$cur ${formatIndianNumber(meta.tcsAmt, dec, !ps.amountWithDecimal, grp)}")
            if (meta.tdsAmt > 0.0) amtRowList.add("TDS (${"%.2f".format(meta.tdsPct)}%)" to "-$cur ${formatIndianNumber(meta.tdsAmt, dec, !ps.amountWithDecimal, grp)}")
            if (txn.roundOff != 0.0) amtRowList.add("Round Off" to "$cur ${formatIndianNumber(txn.roundOff, 2, false, grp)}")
            if (ps.showReceivedAmount) amtRowList.add("Received" to "$cur ${formatIndianNumber(txn.paidAmt, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showBalanceAmount) amtRowList.add("Balance Due" to "$cur ${formatIndianNumber(txn.balDue, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showPartyCurrentBalance && party != null) amtRowList.add("Party Cur. Bal" to "$cur ${formatIndianNumber(kotlin.math.abs(party.bal), dec, !ps.amountWithDecimal, grp)} ${if (party.bal >= 0) "Dr" else "Cr"}")
        }
        val boxedWordsLines = wrapTextToWidth(
            amountToIndianWordsExact(txn.total, useIndianRupeesPrefix = false, lowercaseOnly = true, international = ps.amountInWordsFormat == "International"),
            bodyBoldP, (midSplitX - leftX) - 12f, maxLines = 3
        )
        val boxedLeftMaxW = (midSplitX - leftX) - 12f
        val boxedLeftExtraLines: List<Pair<String, Paint>> = buildList {
            if (ps.printPaymentMode) {
                wrapTextToWidth("Payment Mode: ${AccountingEngine.formatPayModeDisplay(txn, cur)}", descP, boxedLeftMaxW, maxLines = 2).forEach { add(it to descP) }
            }
            if (isComp) add("Composition taxable person, not eligible to collect tax" to descP)
            if (meta.reverseCharge && !isComp) add("Tax Payable on Reverse Charge: YES" to bodyBoldP)
            if (meta.addField1.isNotBlank() || meta.addField2.isNotBlank()) {
                val afTxt = listOfNotNull(
                    if (meta.addField1.isNotBlank()) "${ts.additionalField1Label}: ${meta.addField1}" else null,
                    if (meta.addField2.isNotBlank()) "${ts.additionalField2Label}: ${meta.addField2}" else null
                ).joinToString(" | ")
                wrapTextToWidth(afTxt, descP, boxedLeftMaxW, maxLines = 2).forEach { add(it to descP) }
            }
            if (ps.showYouSaved && totalItemSavings > 0.01) {
                add("You Saved: $cur ${formatIndianNumber(totalItemSavings, dec, !ps.amountWithDecimal, grp)}" to bodyBoldP)
            }
            val boxedCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
            if (ps.printDescription && boxedCleanNote.isNotBlank()) {
                wrapTextToWidth("Note: $boxedCleanNote", descP, boxedLeftMaxW, maxLines = 2).forEach { add(it to descP) }
            }
        }
        val amtStep = 15.0f * fs
        val leftWordsStep = 11.4f * fs
        val leftExtraStep = 10.4f * fs
        val leftWordsNeededH = 24f * fs + boxedWordsLines.size * leftWordsStep +
            (if (boxedLeftExtraLines.isNotEmpty()) 6f * fs + boxedLeftExtraLines.size * leftExtraStep else 0f) + 6f * fs
        val rightAmtNeededH = 16f * fs + amtRowList.size * amtStep + 22f * fs
        val wordsBoxH = if (hideAmt) 0f else maxOf(leftWordsNeededH, rightAmtNeededH, 74f * fs)
        val showHsnTbl = ps.showTaxDetails && taxCfg.gstEnabled && !isComp && !hideAmt && hsnRows.isNotEmpty()
        val hsnHdrH = 26f * fs
        val hsnRowH = 16.5f * fs
        val hsnTotH = 18.5f * fs
        val hsnTableH = if (showHsnTbl) (hsnHdrH + hsnRows.size * hsnRowH + hsnTotH) else 0f
        val extraHandoverH = if (ps.printReceivedBy || ps.printDeliveredBy) 20f * fs else 0f
        val ackH = if (ps.printAcknowledgement) 26f * fs else 0f

        // Pre-wrap Bank Details & Terms cleanly so nothing truncates!
        val bBankAvailW = (midSplitX - leftX) - 12f
        val bBankLines: List<String> = if (effBankSign) buildList {
            if (bName.isNotBlank()) addAll(wrapTextToWidth("Name: $bName", bodyP, bBankAvailW, maxLines = 2))
            if (bAc.isNotBlank()) add("Account No.: $bAc")
            if (bIfsc.isNotBlank()) add("Bank IFSC code: $bIfsc")
            addAll(wrapTextToWidth("A/C Holder: ${firm.name.uppercase(Locale.US)}", bodyP, bBankAvailW, maxLines = 2))
            if (firm.upi.isNotBlank()) addAll(wrapTextToWidth("UPI ID: ${firm.upi}", bodyBoldP, bBankAvailW, maxLines = 2))
        } else emptyList()
        val bTermsWrapped: List<String> = if (effectiveTerms.isNotBlank()) {
            val cleanTerms = effectiveTerms.replace("\n", " | ")
            wrapTextToWidth("Terms: $cleanTerms", if (effBankSign) footP else bodyP, bBankAvailW, maxLines = 3)
        } else emptyList()
        val bBankLineStep = 11.8f * fs
        val bTermsStep = 9.8f * fs
        val bankLeftNeededH = if (effBankSign) {
            16f * fs + bBankLines.size * bBankLineStep +
                (if (bTermsWrapped.isNotEmpty()) 4f * fs + bTermsWrapped.size * bTermsStep else 0f) + 8f * fs
        } else {
            16f * fs + (if (bTermsWrapped.isNotEmpty()) bTermsWrapped.size * (10.6f * fs) else 0f) + 10f * fs
        }
        val bankSignH = maxOf(bankLeftNeededH, if (effBankSign) 86f * fs else 64f * fs)
        val footerReserveY = pageH - 24f
        val bottomTotalH = wordsBoxH + (if (hsnTableH > 0f) hsnTableH else 0f) + bankSignH + extraHandoverH + ackH

        // Pre-compute Boxed header & dynamic 2x4 meta grid heights (NO 1-line clipping on Transport/Del/PO!)
        val bFirmLineStartX = if (logoBmp != null) leftX + 54f else leftX + 7f
        val bFirmAvailW = (midSplitX - bFirmLineStartX) - 6f
        val bFirmNameLines = if (ps.printCompanyName) wrapTextToWidth(firm.name.uppercase(Locale.US), firmNameP, bFirmAvailW, maxLines = 2) else emptyList()
        val bFirmAddrLines = if (ps.printAddress && firm.addr.isNotBlank()) wrapTextToWidth(firm.addr.replace("\n", " "), bodyP, bFirmAvailW, maxLines = 3) else emptyList()
        val bFirmMetaLines = buildList {
            if (ps.printPhone && firm.phone.isNotBlank()) add("Phone no.: ${firm.phone}")
            if (ps.printEmail && firm.email.isNotBlank()) add("Email: ${firm.email}")
            if (ps.printGstinOnSale && firm.gstin.isNotBlank()) add("GSTIN: ${firm.gstin}")
            if (firm.state.isNotBlank()) add("State: ${firm.state}")
        }
        val bFirmLineStep = 12.2f * fs
        val bLeftNeededH = 14f * fs + bFirmNameLines.size * (17.5f * fs) + bFirmAddrLines.size * bFirmLineStep + bFirmMetaLines.size * bFirmLineStep + 8f * fs

        val bDateDisp = if (ts.addTimeOnTransactions && meta.txnTime.isNotBlank()) "${formatDateDashDdMmYyyy(txn.date)} ${meta.txnTime}" else formatDateDashDdMmYyyy(txn.date)
        val bPoOrEway = buildList {
            if (meta.poNumber.isNotBlank()) add("PO: ${meta.poNumber}${if (meta.poDate.isNotBlank()) " (${formatDateDashDdMmYyyy(meta.poDate)})" else ""}")
            if (meta.ewayBillNo.isNotBlank()) add(meta.ewayBillNo)
        }.joinToString(" | ")
        val bMetaCells = listOf(
            ("Invoice No." to if (ts.showInvoiceNumber) txn.no.ifBlank { "-" } else "") to ("Date" to bDateDisp),
            ((if (meta.poNumber.isNotBlank() && meta.ewayBillNo.isBlank()) "PO No." else "E-Way / PO") to bPoOrEway) to ("Place of supply" to meta.stateOfSupply.ifBlank { firm.state }),
            ("Transport Name" to trans.transportName) to ("Vehicle" to trans.vehicle),
            ("NAG" to if (hasTransportInfo(trans)) trans.nag.ifBlank { "1" } else "") to ("Delivery location" to trans.deliveryLocation)
        )
        val bMetaLW = (metaSubMidX - midSplitX) - 10f
        val bMetaRW = (rightX - metaSubMidX) - 10f
        val bMetaValStep = 10.2f * fs
        val bMetaWrappedRows = bMetaCells.map { (cL, cR) ->
            val lLines = if (cL.second.isNotBlank()) wrapTextToWidth(cL.second, metaValP, bMetaLW, maxLines = 3) else emptyList()
            val rLines = if (cR.second.isNotBlank()) wrapTextToWidth(cR.second, metaValP, bMetaRW, maxLines = 3) else emptyList()
            val maxL = maxOf(lLines.size, rLines.size, 1)
            val neededH = maxOf(26f * fs, 13.5f * fs + maxL * bMetaValStep + 4f * fs)
            Triple(Triple(cL.first, lLines, cR.first), rLines, neededH)
        }
        val bRightNeededH = bMetaWrappedRows.sumOf { it.third.toDouble() }.toFloat()
        val bTopBoxH = maxOf(bLeftNeededH, bRightNeededH, if (logoBmp != null) 78f * fs else 0f)
        val bExtraMetaH = (bTopBoxH - bRightNeededH).coerceAtLeast(0f) / bMetaWrappedRows.size.toFloat()

        val bBuyerLineStep = 12.6f * fs
        val bWrappedPartyName = wrapTextToWidth(effPartyName.uppercase(Locale.US), partyNameP, contentW - 16f, maxLines = 2)
        val bWrappedBuyer = buyerLines.flatMap { wrapTextToWidth(it, bodyP, contentW - 18f, maxLines = 2) }
        val bBtH = 14f * fs + bWrappedPartyName.size * (14.5f * fs) + 4f * fs + bWrappedBuyer.size * bBuyerLineStep + 7f * fs
        val bThH = 22f * fs
        val bContStripH = 22f
        val boxedPage1ItemsTopY = 26f + 16f + bTopBoxH + bBtH + bThH
        val boxedContItemsTopY = if (ps.repeatHeaderAllPages) boxedPage1ItemsTopY else (26f + 16f + bContStripH + bThH)

        fun drawTopAndBillTo(canvas: Canvas, copyLbl: String, isCont: Boolean): Float {
            var y = 26f
            canvas.drawText(headerTitle, (leftX + rightX) / 2f, y + 10f, titleCenterP)
            if (ps.printOriginalDuplicate) canvas.drawText(copyLbl, rightX, y + 9f, copyRightP)
            y += 16f

            if (isCont && !ps.repeatHeaderAllPages) {
                val stripH = bContStripH
                canvas.drawRect(leftX, y, rightX, y + stripH, borderP)
                canvas.drawText("${if (ps.printCompanyName) firm.name.uppercase(Locale.US) else ""}  —  Inv No: ${txn.no.ifBlank { "-" }}  |  Date: ${formatDateDashDdMmYyyy(txn.date)} (Cont.)", leftX + 6f, y + 14f, bodyBoldP)
                y += stripH
            } else {
                val topBoxTop = y
                val firmLineStartX = bFirmLineStartX
                val firmAvailW = bFirmAvailW
                val firmNameLines = bFirmNameLines
                val firmAddrLines = bFirmAddrLines
                val firmMetaLines = bFirmMetaLines
                val firmLineStep = bFirmLineStep
                val topBoxH = bTopBoxH

                canvas.drawRect(leftX, topBoxTop, rightX, topBoxTop + topBoxH, borderP)
                canvas.drawLine(midSplitX, topBoxTop, midSplitX, topBoxTop + topBoxH, borderP)

                if (logoBmp != null) {
                    drawBitmapFit(canvas, logoBmp, leftX + 6f, topBoxTop + 10f * fs, 44f, 44f, centerH = true, centerV = true)
                }
                var fy = topBoxTop + 20f * fs
                firmNameLines.forEach { ln ->
                    canvas.drawText(ln, firmLineStartX, fy, firmNameP); fy += 17.5f * fs
                }
                firmAddrLines.forEach { ln ->
                    canvas.drawText(ln, firmLineStartX, fy, bodyP); fy += firmLineStep
                }
                firmMetaLines.forEach { ln ->
                    canvas.drawText(wrapTextToWidth(ln, bodyP, firmAvailW, maxLines = 1).firstOrNull().orEmpty(), firmLineStartX, fy, bodyP); fy += firmLineStep
                }

                // Right 2x4 Sub-grid with dynamic row heights & 2-line wrapping (zero truncation!)
                var cyMeta = topBoxTop
                bMetaWrappedRows.forEachIndexed { rIdx, (leftMeta, rLines, neededH) ->
                    val (lLbl, lLines, rLbl) = leftMeta
                    val rh = neededH + bExtraMetaH
                    if (rIdx > 0) canvas.drawLine(midSplitX, cyMeta, rightX, cyMeta, gridThinP)
                    canvas.drawLine(metaSubMidX, cyMeta, metaSubMidX, cyMeta + rh, gridThinP)
                    canvas.drawText(lLbl, midSplitX + 5f, cyMeta + 9.5f * fs, metaLblP)
                    lLines.forEachIndexed { li, txt ->
                        canvas.drawText(txt, midSplitX + 5f, cyMeta + 20.5f * fs + li * bMetaValStep, metaValP)
                    }
                    canvas.drawText(rLbl, metaSubMidX + 5f, cyMeta + 9.5f * fs, metaLblP)
                    rLines.forEachIndexed { ri, txt ->
                        canvas.drawText(txt, metaSubMidX + 5f, cyMeta + 20.5f * fs + ri * bMetaValStep, metaValP)
                    }
                    cyMeta += rh
                }
                y = topBoxTop + topBoxH

                // Bill To Full-Width Box (BIG bold pure black Party Name!)
                val btTop = y
                val buyerLineStep = bBuyerLineStep
                val wrappedBuyer = bWrappedBuyer
                val btH = bBtH
                canvas.drawRect(leftX, btTop, rightX, btTop + btH, borderP)
                canvas.drawText("Bill To", leftX + 7f, btTop + 11.5f * fs, metaLblP)
                var pyName = btTop + 26.0f * fs
                bWrappedPartyName.forEach { pn ->
                    canvas.drawText(pn, leftX + 7f, pyName, partyNameP)
                    pyName += 14.5f * fs
                }
                var by = pyName + 1.5f * fs
                wrappedBuyer.forEach { ln ->
                    canvas.drawText(ln, leftX + 7f, by, bodyP); by += buyerLineStep
                }
                y = btTop + btH
            }

            // Item Table Header
            val thH = bThH
            canvas.drawRect(leftX, y, rightX, y + thH, shadeFillP)
            canvas.drawRect(leftX, y, rightX, y + thH, borderP)
            tblCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, y, cx, y + thH, gridThinP) }
            val hb = y + thH * 0.66f
            canvas.drawText("No.", (xNo + xItem) / 2f, hb, tblHdrC)
            canvas.drawText("Item name", xItem + 4f, hb, tblHdrP)
            if (showHsnCol) canvas.drawText("HSN", (xHsn + xQty) / 2f, hb, tblHdrC)
            canvas.drawText("Qty", xUnit - 4f, hb, tblHdrR)
            if (ps.showColUnit) canvas.drawText("Unit", (xUnit + xGst) / 2f, hb, tblHdrC)
            if (ps.showColGst && !hideAmt) canvas.drawText("GST", (xGst + xRate) / 2f, hb, tblHdrC)
            if (!hideAmt) canvas.drawText("Rate", xAmt - 4f, hb, tblHdrR)
            if (!hideAmt) canvas.drawText("Amount", rightX - 4f, hb, tblHdrR)
            return y + thH
        }

        fun drawBoxedBottomSections(canvas: Canvas, topY: Float) {
            var y = topY
            if (!hideAmt && wordsBoxH > 0f) {
                canvas.drawRect(leftX, y, rightX, y + wordsBoxH, borderP)
                canvas.drawLine(midSplitX, y, midSplitX, y + wordsBoxH, borderP)
                canvas.drawText("Invoice Amount in words", leftX + 6f, y + 11.5f * fs, metaLblP)
                var wy = y + 24f * fs
                boxedWordsLines.forEach { ln ->
                    canvas.drawText(ln, leftX + 6f, wy, bodyBoldP)
                    wy += leftWordsStep
                }
                if (boxedLeftExtraLines.isNotEmpty()) {
                    val bottomAnchoredStart = y + wordsBoxH - 6f * fs - (boxedLeftExtraLines.size - 1) * leftExtraStep
                    var extraLeftY = maxOf(wy + 3f * fs, bottomAnchoredStart)
                    boxedLeftExtraLines.forEach { (txt, pnt) ->
                        canvas.drawText(txt, leftX + 6f, extraLeftY, pnt)
                        extraLeftY += leftExtraStep
                    }
                }

                canvas.drawText("Amounts", midSplitX + 6f, y + 12.5f * fs, metaLblP)
                var rowTopY = y + 16f * fs
                amtRowList.forEach { (lbl, valS) ->
                    canvas.drawLine(midSplitX, rowTopY, rightX, rowTopY, gridThinP)
                    val baseLineY = rowTopY + amtStep * 0.72f
                    canvas.drawText(lbl, midSplitX + 6f, baseLineY, bodyP)
                    canvas.drawText(valS, rightX - 6f, baseLineY, cellR)
                    rowTopY += amtStep
                }
                val totStripTop = y + wordsBoxH - 22f * fs
                canvas.drawRect(midSplitX, totStripTop, rightX, y + wordsBoxH, shadeFillP)
                canvas.drawRect(midSplitX, totStripTop, rightX, y + wordsBoxH, borderP)
                canvas.drawText("Total", midSplitX + 6f, totStripTop + 14.8f * fs, bodyBoldP)
                canvas.drawText("$cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, grp)}", rightX - 6f, totStripTop + 14.8f * fs, grandTotValP)
                y += wordsBoxH
            }

            if (showHsnTbl) {
                val hx0 = leftX                          // HSN, w=82
                val hx1 = hx0 + 82f                      // Taxable, w=94
                val hTop = y
                val hhHdr = hsnHdrH
                canvas.drawRect(leftX, hTop, rightX, hTop + hhHdr, borderP)
                if (txn.isInterState) {
                    val hx2 = hx1 + 110f                 // Taxable ends -> IGST (Rate 65 | Amt 105)
                    val hx3 = hx2 + 65f
                    val hx4 = hx3 + 105f                 // Total Tax ends 567
                    listOf(hx1, hx2, hx4).forEach { canvas.drawLine(it, hTop, it, hTop + hsnTableH, gridThinP) }
                    val hMidY = hTop + hsnHdrH * 0.46f
                    canvas.drawLine(hx2, hMidY, hx4, hMidY, gridThinP)
                    canvas.drawLine(hx3, hMidY, hx3, hTop + hsnTableH, gridThinP)
                    canvas.drawText("HSN", (hx0 + hx1) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)
                    canvas.drawText("Taxable amount", (hx1 + hx2) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)
                    canvas.drawText("IGST", (hx2 + hx4) / 2f, hTop + hsnHdrH * 0.34f, tblHdrC)
                    canvas.drawText("Rate", (hx2 + hx3) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("Amount", (hx3 + hx4) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("Total Tax Amount", (hx4 + rightX) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)

                    var ry = hTop + hhHdr
                    hsnRows.forEach { hRow ->
                        canvas.drawLine(leftX, ry + hsnRowH, rightX, ry + hsnRowH, gridThinP)
                        canvas.drawText(hRow.label.take(14), hx0 + 5f, ry + hsnRowH * 0.70f, bodyP)
                        canvas.drawText(if (hRow.taxable != null) "₹ ${formatIndianNumber(hRow.taxable, 2)}" else "-", hx2 - 5f, ry + hsnRowH * 0.70f, cellR)
                        canvas.drawText(if (hRow.ratePct != null) formatGstRateClean(hRow.ratePct) else "-", (hx2 + hx3) / 2f, ry + hsnRowH * 0.70f, cellC)
                        canvas.drawText("₹ ${formatIndianNumber(hRow.tax, 2)}", hx4 - 5f, ry + hsnRowH * 0.70f, cellR)
                        canvas.drawText("₹ ${formatIndianNumber(hRow.tax, 2)}", rightX - 5f, ry + hsnRowH * 0.70f, cellR)
                        ry += hsnRowH
                    }
                    canvas.drawRect(leftX, ry, rightX, ry + hsnTotH, borderP)
                    canvas.drawText("Total", hx1 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(AccountingEngine.round2(taxBd.netTaxable), 2)}", hx2 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2)}", hx4 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2)}", rightX - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                } else {
                    val hx2 = hx1 + 92f                  // CGST starts
                    val hx3 = hx2 + 52f                  // CGST Amt starts
                    val hx4 = hx3 + 76f                  // SGST starts
                    val hx5 = hx4 + 52f                  // SGST Amt starts
                    val hx6 = hx5 + 76f                  // Total Tax starts -> w=109
                    listOf(hx1, hx2, hx4, hx6).forEach { canvas.drawLine(it, hTop, it, hTop + hsnTableH, gridThinP) }
                    val hMidY = hTop + hsnHdrH * 0.46f
                    canvas.drawLine(hx2, hMidY, hx6, hMidY, gridThinP)
                    canvas.drawLine(hx3, hMidY, hx3, hTop + hsnTableH, gridThinP)
                    canvas.drawLine(hx5, hMidY, hx5, hTop + hsnTableH, gridThinP)

                    canvas.drawText("HSN", (hx0 + hx1) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)
                    canvas.drawText("Taxable amount", (hx1 + hx2) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)
                    canvas.drawText("CGST", (hx2 + hx4) / 2f, hTop + hsnHdrH * 0.34f, tblHdrC)
                    canvas.drawText("Rate", (hx2 + hx3) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("Amount", (hx3 + hx4) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("SGST", (hx4 + hx6) / 2f, hTop + hsnHdrH * 0.34f, tblHdrC)
                    canvas.drawText("Rate", (hx4 + hx5) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("Amount", (hx5 + hx6) / 2f, hTop + hsnHdrH * 0.80f, tblHdrC)
                    canvas.drawText("Total Tax Amount", (hx6 + rightX) / 2f, hTop + hsnHdrH * 0.58f, tblHdrC)

                    var ry = hTop + hhHdr
                    hsnRows.forEach { hRow ->
                        val gTax = hRow.tax
                        val (rowCgst, rowSgst) = AccountingEngine.splitCgstSgst(gTax)
                        val halfRate = if (hRow.ratePct != null) formatGstRateClean(hRow.ratePct / 2.0) else "-"
                        canvas.drawLine(leftX, ry + hsnRowH, rightX, ry + hsnRowH, gridThinP)
                        canvas.drawText(hRow.label.take(14), hx0 + 5f, ry + hsnRowH * 0.70f, bodyP)
                        canvas.drawText(if (hRow.taxable != null) "₹ ${formatIndianNumber(hRow.taxable, 2)}" else "-", hx2 - 5f, ry + hsnRowH * 0.70f, cellR)
                        canvas.drawText(halfRate, (hx2 + hx3) / 2f, ry + hsnRowH * 0.70f, cellC)
                        canvas.drawText("₹ ${formatIndianNumber(rowCgst, 2)}", hx4 - 5f, ry + hsnRowH * 0.70f, cellR)
                        canvas.drawText(halfRate, (hx4 + hx5) / 2f, ry + hsnRowH * 0.70f, cellC)
                        canvas.drawText("₹ ${formatIndianNumber(rowSgst, 2)}", hx6 - 5f, ry + hsnRowH * 0.70f, cellR)
                        canvas.drawText("₹ ${formatIndianNumber(gTax, 2)}", rightX - 5f, ry + hsnRowH * 0.70f, cellR)
                        ry += hsnRowH
                    }
                    val (totCgstBox, totSgstBox) = AccountingEngine.splitCgstSgst(taxBd.netTax)
                    canvas.drawRect(leftX, ry, rightX, ry + hsnTotH, borderP)
                    canvas.drawText("Total", hx1 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(AccountingEngine.round2(taxBd.netTaxable), 2)}", hx2 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(totCgstBox, 2)}", hx4 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(totSgstBox, 2)}", hx6 - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                    canvas.drawText("₹ ${formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2)}", rightX - 5f, ry + hsnTotH * 0.68f, cellBoldR)
                }
                canvas.drawRect(leftX, hTop, rightX, hTop + hsnTableH, borderP)
                y = hTop + hsnTableH
            }

            // 3. Bottom Bank Details (left) | For Firm + Sign (right)
            canvas.drawRect(leftX, y, rightX, y + bankSignH, borderP)
            canvas.drawLine(midSplitX, y, midSplitX, y + bankSignH, borderP)

            if (effBankSign) {
                var bY = y + 13.5f * fs
                canvas.drawText("Bank Details", leftX + 6f, bY, bodyBoldP); bY += bBankLineStep + 1.0f * fs
                bBankLines.forEach { ln ->
                    canvas.drawText(ln, leftX + 6f, bY, if (ln.startsWith("UPI ID:")) bodyBoldP else bodyP); bY += bBankLineStep
                }
                if (bTermsWrapped.isNotEmpty()) {
                    var tY = maxOf(bY + 1.5f * fs, y + bankSignH - 6f - (bTermsWrapped.size - 1) * bTermsStep)
                    bTermsWrapped.forEach { tl ->
                        canvas.drawText(tl, leftX + 6f, tY, footP); tY += bTermsStep
                    }
                }
            } else if (bTermsWrapped.isNotEmpty()) {
                canvas.drawText("Terms & Conditions:", leftX + 6f, y + 13f * fs, bodyBoldP)
                bTermsWrapped.forEachIndexed { idx, ln ->
                    canvas.drawText(ln, leftX + 6f, y + 25f * fs + idx * (10.6f * fs), bodyP)
                }
            }

            val forLabel = "For: ${firm.name.uppercase(Locale.US)}"
            val rCenter = (midSplitX + rightX) / 2f
            val fCenterP = Paint(bodyBoldP).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText(wrapTextToWidth(forLabel, bodyBoldP, (rightX - midSplitX) - 12f, maxLines = 1).firstOrNull().orEmpty(), rCenter, y + 13f * fs, fCenterP)
            if (effBankSign && signBmp != null) {
                drawBitmapFit(canvas, signBmp, midSplitX + 36f, y + 19f * fs, (rightX - midSplitX) - 72f, (bankSignH - 36f * fs).coerceAtLeast(16f), centerH = true, centerV = true)
            }
            if (ps.printSignatureText) {
                val authP = Paint(bodyBoldP).apply { textAlign = Paint.Align.CENTER; textSize = 8.4f * fs }
                canvas.drawText(ps.customSignatureText.ifBlank { "Authorized Signatory" }, rCenter, y + bankSignH - 7f * fs, authP)
            }
            y += bankSignH

            if (ps.printReceivedBy || ps.printDeliveredBy) {
                canvas.drawRect(leftX, y, rightX, y + extraHandoverH, borderP)
                if (ps.printReceivedBy) canvas.drawText("Received by: ___________________", leftX + 6f, y + extraHandoverH * 0.65f, footP)
                if (ps.printDeliveredBy) canvas.drawText("Delivered by: ___________________", midSplitX + 6f, y + extraHandoverH * 0.65f, footP)
                y += extraHandoverH
            }
            if (ps.printAcknowledgement) {
                canvas.drawRect(leftX, y, rightX, y + ackH, borderP)
                canvas.drawText("Acknowledgement: Received above goods in good condition. Inv #${txn.no.ifBlank { "-" }}   Sign: ______________", leftX + 6f, y + ackH * 0.62f, footP)
            }
        }

        // Paginate items using exact measured header heights & pre-compute overflow summary page for accurate Page X of Y
        val boxedTableTotRowH = 17f * fs
        var pageNum = 0
        copyLabels.forEach { copyLbl ->
            val pagesOfRows = mutableListOf<MutableList<BRow>>()
            var curList = mutableListOf<BRow>()
            var estY = boxedPage1ItemsTopY
            prepRows.forEach { br ->
                if (curList.isNotEmpty() && estY + br.h > footerReserveY - 12f) {
                    pagesOfRows.add(curList)
                    curList = mutableListOf()
                    estY = boxedContItemsTopY
                }
                curList.add(br)
                estY += br.h
            }
            pagesOfRows.add(curList)
            val lastStartY = if (pagesOfRows.size == 1) boxedPage1ItemsTopY else boxedContItemsTopY
            val lastRowsH = pagesOfRows.last().sumOf { it.h.toDouble() }.toFloat()
            val appendBottomPage = (lastStartY + lastRowsH + boxedTableTotRowH + bottomTotalH) > (footerReserveY + 2f)
            val totalCopyPages = pagesOfRows.size + (if (appendBottomPage) 1 else 0)

            pagesOfRows.forEachIndexed { idx, rowsOnPage ->
                pageNum += 1
                val isLastPage = idx == pagesOfRows.lastIndex
                val (page, canvas) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                val itemsTopY = drawTopAndBillTo(canvas, copyLbl, isCont = idx > 0)
                var cy = itemsTopY
                val tableTotRowH = boxedTableTotRowH

                rowsOnPage.forEach { br ->
                    val l = br.line
                    val top = cy
                    val rBase = top + 13.5f * fs
                    canvas.drawText("${br.idx}", (xNo + xItem) / 2f, rBase, cellC)
                    br.nameL.forEachIndexed { i, t -> canvas.drawText(t, xItem + 4f, rBase + i * (12.0f * fs), bodyBoldP) }
                    var dY = rBase + br.nameL.size * (12.0f * fs) - 0.5f * fs
                    br.descL.forEach { t -> canvas.drawText(t, xItem + 4f, dY, descP); dY += 10.5f * fs }
                    if (br.batchStr.isNotBlank()) canvas.drawText(br.batchStr, xItem + 4f, dY, footP)
                    if (showHsnCol) canvas.drawText(l.hsn.ifBlank { "-" }.take(10), (xHsn + xQty) / 2f, rBase, cellC)
                    canvas.drawText(formatIndianNumber(l.qty, 2, true, grp), xUnit - 4f, rBase, cellR)
                    if (ps.showColUnit) canvas.drawText(l.unit.take(7), (xUnit + xGst) / 2f, rBase, cellC)
                    if (ps.showColGst && !hideAmt) canvas.drawText("${formatIndianNumber(l.gst, 1, false, grp)}%", (xGst + xRate) / 2f, rBase, cellC)
                    if (!hideAmt) canvas.drawText("$cur ${formatIndianNumber(l.rate, dec, !ps.amountWithDecimal, grp)}", xAmt - 4f, rBase, cellR)
                    if (!hideAmt) canvas.drawText("$cur ${formatIndianNumber(l.total, dec, !ps.amountWithDecimal, grp)}", rightX - 4f, rBase, cellR)
                    cy += br.h
                    canvas.drawLine(leftX, cy, rightX, cy, gridThinP)
                }

                val desiredTableBottom = if (fitSinglePage || ps.expandTableFullPage || !isLastPage) {
                    val roomBottom = if (isLastPage) footerReserveY - bottomTotalH else footerReserveY - 12f
                    if (cy + tableTotRowH <= roomBottom) roomBottom - tableTotRowH else cy + 6f
                } else (cy + 14f).coerceAtMost(footerReserveY - bottomTotalH - tableTotRowH).coerceAtLeast(cy)
                val finalTableBottom = desiredTableBottom.coerceAtLeast(cy)
                canvas.drawRect(leftX, itemsTopY, rightX, finalTableBottom, borderP)
                tblCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, itemsTopY, cx, finalTableBottom, gridThinP) }

                if (isLastPage) {
                    // Bold Item Table Total Row (never place tax inside Rate column; match column sum or txn.total clearly)
                    canvas.drawRect(leftX, finalTableBottom, rightX, finalTableBottom + tableTotRowH, borderP)
                    tblCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, finalTableBottom, cx, finalTableBottom + tableTotRowH, gridThinP) }
                    val tb = finalTableBottom + tableTotRowH * 0.68f
                    val hasPostItemAdj = kotlin.math.abs(txn.total - totalLinesAmt) > 0.01
                    canvas.drawText(if (hasPostItemAdj) "Sub Total" else "Total", xItem + 4f, tb, bodyBoldP)
                    if (ps.showTotalItemQty) canvas.drawText(formatIndianNumber(totalQty, 2, true, grp), xUnit - 4f, tb, cellBoldR)
                    if (!hideAmt) {
                        val tblTotalVal = if (hasPostItemAdj) totalLinesAmt else txn.total
                        canvas.drawText("$cur ${formatIndianNumber(tblTotalVal, dec, !ps.amountWithDecimal, grp)}", rightX - 4f, tb, cellBoldR)
                    }

                    val bottomStartY = finalTableBottom + tableTotRowH
                    if (!appendBottomPage && bottomStartY + bottomTotalH <= footerReserveY + 6f) {
                        drawBoxedBottomSections(canvas, bottomStartY)
                    } else {
                        if (SHOW_INVOICE_APP_BRANDING) {
                            canvas.drawText("Generated by Salab Accounting", leftX, pageH - 12f, footP)
                        }
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLblMid = "Page ${idx + 1} of $totalCopyPages"
                            canvas.drawText(pgLblMid, rightX - footP.measureText(pgLblMid), pageH - 12f, footP)
                        }
                        endScaledInvoicePage(pdf, page)
                        pageNum += 1
                        val (p2, c2) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                        val nextY = drawTopAndBillTo(c2, copyLbl, isCont = true)
                        drawBoxedBottomSections(c2, nextY + 8f * fs)
                        if (SHOW_INVOICE_APP_BRANDING) {
                            c2.drawText("Generated by Salab Accounting", leftX, pageH - 12f, footP)
                        }
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLbl2 = "Page $totalCopyPages of $totalCopyPages"
                            c2.drawText(pgLbl2, rightX - footP.measureText(pgLbl2), pageH - 12f, footP)
                        }
                        endScaledInvoicePage(pdf, p2)
                        return@forEachIndexed
                    }
                }

                if (SHOW_INVOICE_APP_BRANDING) {
                    canvas.drawText("Generated by Salab Accounting", leftX, pageH - 12f, footP)
                }
                if (ps.printPageNumbers || totalCopyPages > 1) {
                    val pgLbl = "Page ${idx + 1} of $totalCopyPages"
                    canvas.drawText(pgLbl, rightX - footP.measureText(pgLbl), pageH - 12f, footP)
                }
                endScaledInvoicePage(pdf, page)
            }
        }

        val file = File(context.cacheDir, sanitizePdfFileName("", txn.type, txn.no))
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
        } catch (e: Exception) {
            showToastSafe(context, "Invoice PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdf.close() } catch (_: Exception) {}
        }
    }


    // ---------- FORMAT 5: TRADITIONAL ROYAL MAROON & GOLD INVOICE (SHREE GANESHAY NAMAH) ----------

    private fun drawTraditionalSwastika(canvas: Canvas, cx: Float, cy: Float, halfSize: Float, paint: Paint) {
        val arm = halfSize
        val hook = halfSize * 0.65f
        val dotOffset = halfSize * 0.45f
        // Main cross
        canvas.drawLine(cx - arm, cy, cx + arm, cy, paint)
        canvas.drawLine(cx, cy - arm, cx, cy + arm, paint)
        // Clockwise hooks
        canvas.drawLine(cx, cy - arm, cx + hook, cy - arm, paint)
        canvas.drawLine(cx + arm, cy, cx + arm, cy + hook, paint)
        canvas.drawLine(cx, cy + arm, cx - hook, cy + arm, paint)
        canvas.drawLine(cx - arm, cy, cx - arm, cy - hook, paint)
        // Four auspicious dots
        val dotPaint = Paint(paint).apply { style = Paint.Style.FILL }
        val r = (halfSize * 0.14f).coerceAtLeast(1.1f)
        canvas.drawCircle(cx - dotOffset, cy - dotOffset, r, dotPaint)
        canvas.drawCircle(cx + dotOffset, cy - dotOffset, r, dotPaint)
        canvas.drawCircle(cx - dotOffset, cy + dotOffset, r, dotPaint)
        canvas.drawCircle(cx + dotOffset, cy + dotOffset, r, dotPaint)
    }

    private fun drawOrnamentalGoldBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        fillPaint: Paint,
        outerGoldPaint: Paint,
        innerGoldPaint: Paint
    ) {
        canvas.drawRect(left, top, right, bottom, fillPaint)
        canvas.drawRect(left, top, right, bottom, outerGoldPaint)
        val inset = 2.6f
        if (right - left > 16f && bottom - top > 16f) {
            canvas.drawRect(left + inset, top + inset, right - inset, bottom - inset, innerGoldPaint)
            // Corner key brackets
            val k = 7.5f
            // Top-left
            canvas.drawLine(left, top + k, left + k, top + k, outerGoldPaint)
            canvas.drawLine(left + k, top, left + k, top + k, outerGoldPaint)
            // Top-right
            canvas.drawLine(right - k, top, right - k, top + k, outerGoldPaint)
            canvas.drawLine(right - k, top + k, right, top + k, outerGoldPaint)
            // Bottom-left
            canvas.drawLine(left, bottom - k, left + k, bottom - k, outerGoldPaint)
            canvas.drawLine(left + k, bottom - k, left + k, bottom, outerGoldPaint)
            // Bottom-right
            canvas.drawLine(right - k, bottom - k, right, bottom - k, outerGoldPaint)
            canvas.drawLine(right - k, bottom - k, right - k, bottom, outerGoldPaint)
        }
    }

    private fun formatStateWithCodeTraditional(rawState: String): String {
        val (sName, sCode) = extractStateNameAndCode(rawState)
        return when {
            sName.isNotBlank() && sCode.isNotBlank() -> "$sName ($sCode)"
            sName.isNotBlank() -> sName
            else -> "N/A"
        }
    }

    private fun generateTraditionalRoyalInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean,
        shipAddr: String,
        printingBank: BankEntity?,
        party: PartyEntity?,
        fitSinglePage: Boolean = true
    ) {
        val pdf = PdfDocument()
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val gs = AppPrefs.getGeneralSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val isComp = taxCfg.compositeScheme
        val showHsnCol = ps.showColHsn && taxCfg.gstEnabled && taxCfg.hsnSacEnabled && !isComp
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val grp = ps.amountGrouping
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan
        val txtScale = textSizeScaleFor(ps.printTextSize)
        val effBankSign = includeBankAndSign && ps.includeBankAndSign

        val pageW = 595f
        val pageH = 842f
        val leftX = 24f
        val rightX = 571f
        val contentW = rightX - leftX // 547f

        // Crisp Royal Traditional Monochrome Palette (razor-sharp on B&W printers, zero muddy grey toner waste)
        val inkBlack = Color.BLACK
        val inkDark = Color.parseColor("#111111")
        val inkMuted = Color.parseColor("#262626")
        val borderGrey = Color.parseColor("#222222")
        val tblHdrShade = Color.parseColor("#EAEAEA")
        val rowAltTint = Color.parseColor("#F7F7F7")
        val watermarkStroke = Color.parseColor("#EBEBEB")

        val pageBgFill = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val boxCreamFill = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val whiteFill = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val rowAltFill = Paint().apply { color = rowAltTint; style = Paint.Style.FILL }
        val maroonFill = Paint().apply { color = inkDark; style = Paint.Style.FILL }
        val tblHdrBgFill = Paint().apply { color = tblHdrShade; style = Paint.Style.FILL }
        val grandTotFill = Paint().apply { color = tblHdrShade; style = Paint.Style.FILL }

        val outerGoldStroke = Paint().apply { color = inkBlack; strokeWidth = 1.25f; style = Paint.Style.STROKE; isAntiAlias = true }
        val innerGoldStroke = Paint().apply { color = borderGrey; strokeWidth = 0.55f; style = Paint.Style.STROKE; isAntiAlias = true }
        val gridGoldStroke = Paint().apply { color = borderGrey; strokeWidth = 0.70f; style = Paint.Style.STROKE }
        val swastikaPaint = Paint().apply { color = inkBlack; strokeWidth = 1.75f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; isAntiAlias = true }
        val bandGoldStroke = Paint().apply { color = Color.WHITE; strokeWidth = 0.9f; style = Paint.Style.STROKE; isAntiAlias = true }
        val bandGoldFill = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL; isAntiAlias = true }
        val wmPaint = Paint().apply { color = watermarkStroke; strokeWidth = 0.6f; style = Paint.Style.STROKE; isAntiAlias = true }
        val signRulePaint = Paint().apply { color = inkBlack; strokeWidth = 1.0f; style = Paint.Style.STROKE }

        val omPaint = Paint().apply { color = inkBlack; textSize = 15.5f; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val invocationPaint = Paint().apply { color = inkBlack; textSize = 15.5f; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val lineCountForFit = parseBillLines(txn.itemsJson).size.coerceAtLeast(1)
        val autoFitFs = when {
            !fitSinglePage -> 1.0f
            lineCountForFit <= 4 -> 1.04f
            lineCountForFit <= 8 -> 0.98f
            lineCountForFit <= 14 -> 0.88f
            lineCountForFit <= 22 -> 0.78f
            else -> 0.69f
        }
        val fs = (txtScale * autoFitFs).coerceIn(0.65f, 1.10f)
        val mainTitlePaint = Paint().apply {
            color = inkBlack
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 17.0f * fs
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        val copySubPaint = Paint().apply { color = inkBlack; textSize = 9.0f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val secHdrPaint = Paint().apply { color = inkBlack; textSize = 9.2f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val sellerNamePaint = Paint().apply { color = inkBlack; textSize = companyNameSizeFor(13.8f, ps.companyNameTextSize) * autoFitFs.coerceIn(0.76f, 1.06f); typeface = pdfBoldTf; isAntiAlias = true }
        val buyerNamePaint = Paint().apply { color = inkBlack; textSize = 12.2f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val bodyPaint = Paint().apply { color = inkDark; textSize = 8.7f * fs; isAntiAlias = true }
        val bodyBoldPaint = Paint().apply { color = inkBlack; textSize = 9.0f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val mutedPaint = Paint().apply { color = inkMuted; textSize = 8.0f * fs; isAntiAlias = true }
        val tblHdrC = Paint().apply { color = inkBlack; textSize = 8.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val tblHdrL = Paint().apply { color = inkBlack; textSize = 8.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.LEFT; isAntiAlias = true }
        val tblHdrR = Paint().apply { color = inkBlack; textSize = 8.6f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val cellC = Paint().apply { color = inkBlack; textSize = 8.6f * fs; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val cellL = Paint().apply { color = inkBlack; textSize = 8.6f * fs; textAlign = Paint.Align.LEFT; isAntiAlias = true }
        val cellR = Paint().apply { color = inkBlack; textSize = 8.7f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val grandLblPaint = Paint().apply { color = inkBlack; textSize = 10.2f * fs; typeface = pdfBoldTf; isAntiAlias = true }
        val grandValPaint = Paint().apply { color = inkBlack; textSize = 11.2f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }

        val meta = parseTxnMeta(txn.note, if (txn.isInterState) "" else firm.state)
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = parseBillLines(txn.itemsJson)

        val copyLabels = resolveInvoiceCopyTokens(txn.note, ps).map { c ->
            when {
                c.equals("Original", true) -> "(Original for Recipient)"
                c.equals("Duplicate", true) -> "(Duplicate for Transporter)"
                c.equals("Triplicate", true) -> "(Triplicate for Supplier)"
                else -> "($c)"
            }
        }

        val logoBmp = if (ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
        val signBmp = if (effBankSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null
        try {
        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val discFactor = taxBd.discFactor
        val taxableOnlyVal = AccountingEngine.round2(
            lines.filter { it.gst > 0.001 }.sumOf { it.taxable } * discFactor
        )
        val exemptedVal = AccountingEngine.round2(
            lines.filter { it.gst <= 0.001 }.sumOf { it.taxable } * discFactor
        )
        val activeHalfRatesLabel = lines.filter { it.gst > 0.001 }
            .map { AccountingEngine.round2(it.gst / 2.0) }
            .distinct()
            .sorted()
            .joinToString(" / ") { AccountingEngine.formatGstPct(it) }
        val activeFullRatesLabel = lines.filter { it.gst > 0.001 }
            .map { AccountingEngine.round2(it.gst) }
            .distinct()
            .sorted()
            .joinToString(" / ") { AccountingEngine.formatGstPct(it) }

        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val bIfsc = printingBank?.ifsc?.takeIf { it.isNotBlank() } ?: firm.ifsc
        val headerTitle = resolveInvoiceTitle(txn, ps, isComp).uppercase(Locale.US)
        val effPartyName = meta.billingName.ifBlank { txn.partyName }.ifBlank { "Cash Customer" }
        val rawTerms = if (ps.printTermsAndConditions && ts.termsAndConditionsEnabled) {
            ts.termsText.trim().ifBlank { "1. Goods once sold will not be taken back.\n2. Subject to jurisdiction." }
        } else ""
        val termLines = rawTerms.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { idx, ln ->
            if (Regex("^\\d+[.)]").containsMatchIn(ln)) ln else "${idx + 1}. $ln"
        }

        // Column X coordinates across contentW = 539f:
        // Sr. No. (42) | Description of Goods (202) | HSN Code (56) | Qty (52) | Rate (62) | GST % (46) | Amount (79)
        val xSr = leftX                        // 24
        val xDesc = xSr + 38f                  // 62
        val xHsn = xDesc + 210f                // 272
        val xQty = xHsn + 56f                  // 328
        val xRate = xQty + 55f                 // 383
        val xGst = xRate + 62f                 // 445
        val xAmt = xGst + 46f                  // 491 -> rightX = 571
        val tblCols = listOf(xSr, xDesc, xHsn, xQty, xRate, xGst, xAmt, rightX)

        data class TRow(val idx: Int, val line: BillLine, val nameL: List<String>, val subStr: String, val h: Float)
        val prepRows = lines.mapIndexed { idx, l ->
            val descMaxW = (xHsn - xDesc) - 12f
            val nL = wrapTextToWidth(l.name, bodyBoldPaint, descMaxW, maxLines = 2)
            val subParts = mutableListOf<String>()
            val dClean = l.description.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            if (ps.showColItemDesc && dClean.isNotBlank()) subParts.add(dClean)
            if (ps.showColFreeQty && l.freeQty > 0.0) subParts.add(formatFreeQtyTag(l, grp))
            if (ps.showColBatchMfg && l.batchNo.isNotBlank()) subParts.add("Batch: ${l.batchNo}")
            val subS = if (subParts.isNotEmpty()) wrapTextToWidth(subParts.joinToString(" | "), mutedPaint, descMaxW, maxLines = 1).firstOrNull().orEmpty() else ""
            val rowH = (nL.size * (12.6f * fs) + (if (subS.isNotBlank()) 10.8f * fs else 0f) + 12f * fs).coerceAtLeast(27f * fs)
            TRow(idx + 1, l, nL, subS, rowH)
        }

        // Totals rows on bottom-right
        val totRows = mutableListOf<Pair<String, String>>()
        if (!hideAmt) {
            totRows.add("Taxable Value:" to "$cur ${formatIndianNumber(taxableOnlyVal, dec, !ps.amountWithDecimal, grp)}")
            if (exemptedVal > 0.001 || (taxCfg.gstEnabled && !isComp)) {
                totRows.add("Exempted Value:" to "$cur ${formatIndianNumber(exemptedVal, dec, !ps.amountWithDecimal, grp)}")
            }
            val tradLineGst = AccountingEngine.round2((taxBd.netTax - taxBd.billTaxExtra).coerceAtLeast(0.0))
            if (taxCfg.gstEnabled && !isComp && tradLineGst > 0.001) {
                if (txn.isInterState) {
                    val igstLbl = if (activeFullRatesLabel.isNotBlank()) "IGST ($activeFullRatesLabel):" else "IGST:"
                    totRows.add(igstLbl to "$cur ${formatIndianNumber(tradLineGst, dec, !ps.amountWithDecimal, grp)}")
                } else {
                    val (tradCgst, tradSgst) = AccountingEngine.splitCgstSgst(tradLineGst)
                    val cgstLbl = if (activeHalfRatesLabel.isNotBlank()) "CGST ($activeHalfRatesLabel):" else "CGST:"
                    val sgstLbl = if (activeHalfRatesLabel.isNotBlank()) "SGST ($activeHalfRatesLabel):" else "SGST:"
                    totRows.add(cgstLbl to "$cur ${formatIndianNumber(tradCgst, dec, !ps.amountWithDecimal, grp)}")
                    totRows.add(sgstLbl to "$cur ${formatIndianNumber(tradSgst, dec, !ps.amountWithDecimal, grp)}")
                }
            }
            if (taxCfg.gstEnabled && !isComp && taxBd.billTaxExtra > 0.009) {
                totRows.add("Bill Tax (${AccountingEngine.formatGstPct(meta.billTaxPct)}):" to "$cur ${formatIndianNumber(taxBd.billTaxExtra, dec, !ps.amountWithDecimal, grp)}")
            }
            if (txn.extraCharge != 0.0) {
                totRows.add("${meta.extraChargeLabel.ifBlank { ts.additionalChargeLabel.ifBlank { "Extra Charge" } }}:" to "$cur ${formatIndianNumber(txn.extraCharge, dec, !ps.amountWithDecimal, grp)}")
            }
            if (meta.tcsAmt > 0.0) {
                totRows.add("TCS (${AccountingEngine.formatGstPct(meta.tcsPct)}):" to "$cur ${formatIndianNumber(meta.tcsAmt, dec, !ps.amountWithDecimal, grp)}")
            }
            if (meta.tdsAmt > 0.0) {
                totRows.add("TDS (${AccountingEngine.formatGstPct(meta.tdsPct)}):" to "(-) $cur ${formatIndianNumber(meta.tdsAmt, dec, !ps.amountWithDecimal, grp)}")
            }
            val roSign = if (txn.roundOff < 0.0) "(-) " else ""
            if (kotlin.math.abs(txn.roundOff) > 0.001) {
                totRows.add("Round Off:" to "$roSign$cur ${formatIndianNumber(kotlin.math.abs(txn.roundOff), 2, false, grp)}")
            }
            if (ps.showReceivedAmount) totRows.add("Received:" to "$cur ${formatIndianNumber(txn.paidAmt, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showBalanceAmount) totRows.add("Balance Due:" to "$cur ${formatIndianNumber(txn.balDue, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showPartyCurrentBalance && party != null) {
                totRows.add("Party Cur. Bal:" to "$cur ${formatIndianNumber(kotlin.math.abs(party.bal), dec, !ps.amountWithDecimal, grp)} ${if (party.bal >= 0) "Dr" else "Cr"}")
            }
        }

        val ptyCfgTrad = AppPrefs.getPartySettings(context)
        val pMetaTrad = party?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()
        val extraBuyerItemsTrad = buildPartyExtraPrintItems(party, pMetaTrad, ptyCfgTrad)
        val totalItemSavingsTrad = lines.sumOf { it.discountAmt } + meta.billDiscAmt
        val extraLeftTradLines = buildList {
            if (ps.printPaymentMode) add("Payment Mode: ${AccountingEngine.formatPayModeDisplay(txn, cur)}")
            if (isComp) add("Composition taxable person, not eligible to collect tax")
            if (meta.reverseCharge && !isComp) add("Tax Payable on Reverse Charge: YES")
            if (meta.addField1.isNotBlank()) add("${ts.additionalField1Label}: ${meta.addField1}")
            if (meta.addField2.isNotBlank()) add("${ts.additionalField2Label}: ${meta.addField2}")
            if (ps.showYouSaved && totalItemSavingsTrad > 0.01) add("You Saved: $cur ${formatIndianNumber(totalItemSavingsTrad, dec, !ps.amountWithDecimal, grp)}")
            val tradCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
            if (ps.printDescription && tradCleanNote.isNotBlank()) add("Note: $tradCleanNote")
        }

        val totRowH = 18.5f * fs
        val grandRowH = 22.5f * fs
        val rightSummaryH = if (hideAmt) 0f else (totRows.size * totRowH + grandRowH)
        val signBlockH = if (effBankSign || ps.printSignatureText) 72f * fs else 20f * fs
        val rightBottomH = rightSummaryH + 10f * fs + signBlockH

        val tradLeftColRight = leftX + contentW * 0.565f
        val tradWordsLines = wrapTextToWidth(
            amountToIndianWordsExact(
                txn.total,
                useIndianRupeesPrefix = true,
                lowercaseOnly = false,
                international = ps.amountInWordsFormat == "International"
            ),
            bodyBoldPaint, (tradLeftColRight - leftX) - 16f, maxLines = 3
        )
        val wordsBoxH = if (hideAmt) 0f else (26f * fs + tradWordsLines.size * (11.5f * fs) +
            (if (extraLeftTradLines.isNotEmpty()) 4f * fs + extraLeftTradLines.size * (10.5f * fs) else 0f) + 6f * fs).coerceAtLeast(46f * fs)

        // Pre-wrap Traditional bank lines (omit UPI when blank — no ugly "N/A"!)
        val tQrReserve = if (firm.upi.isNotBlank()) 52f * fs else 0f
        val tBankTextW = (tradLeftColRight - leftX) - 16f - tQrReserve
        val tBankWrapped = if (effBankSign) buildList {
            val l1 = buildList {
                if (bName.isNotBlank()) add(bName)
                if (bAc.isNotBlank()) add("A/C: $bAc")
            }.joinToString(" | ").ifBlank { "A/C Holder: ${firm.name.uppercase(Locale.US)}" }
            addAll(wrapTextToWidth(l1, bodyPaint, tBankTextW, maxLines = 2))
            val l2 = buildList {
                if (bIfsc.isNotBlank()) add("IFSC: $bIfsc")
                add("A/C Name: ${firm.name.uppercase(Locale.US)}")
            }.joinToString(" | ")
            addAll(wrapTextToWidth(l2, bodyPaint, tBankTextW, maxLines = 2))
            if (firm.upi.isNotBlank()) {
                addAll(wrapTextToWidth("UPI ID: ${firm.upi}", bodyBoldPaint, tBankTextW, maxLines = 2))
            }
        } else emptyList()
        val bankBoxH = if (effBankSign) maxOf(62f * fs, 22f * fs + tBankWrapped.size * (11.4f * fs) + 8f * fs) else 0f
        val tTermWrapped = termLines.take(4).flatMap { wrapTextToWidth(it, bodyPaint, (tradLeftColRight - leftX) - 4f, maxLines = 2) }
        val termsH = if (tTermWrapped.isNotEmpty()) (18f * fs + tTermWrapped.size * (11.4f * fs)) else 0f
        val handoverH = if (ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement) 24f * fs else 0f
        val leftBottomH = wordsBoxH + (if (wordsBoxH > 0f && bankBoxH > 0f) 7f * fs else 0f) + bankBoxH + (if (termsH > 0f) 8f * fs + termsH else 0f)
        val bottomTotalH = maxOf(rightBottomH, leftBottomH) + handoverH + 10f * fs
        val footerReserveY = pageH - 28f

        // Pre-compute exact Traditional top heights with SEPARATE wrapped Transport, Vehicle, NAG & Delivery lines!
        val tGap = 10f
        val tSellerRight = leftX + contentW * 0.525f
        val tInvLeft = tSellerRight + tGap
        val tLogoSz = 38f * fs
        val tSellerAvailW = (tSellerRight - leftX) - (if (logoBmp != null) tLogoSz + 18f else 18f)
        val tSellerLines = mutableListOf<Pair<String, Paint>>()
        if (ps.printCompanyName) {
            wrapTextToWidth(firm.name.uppercase(Locale.US), sellerNamePaint, tSellerAvailW, maxLines = 2).forEach {
                tSellerLines.add(it to sellerNamePaint)
            }
        }
        if (ps.printAddress && firm.addr.isNotBlank()) {
            wrapTextToWidth(firm.addr.replace("\n", ", ").trim(), bodyPaint, tSellerAvailW, maxLines = 3).forEach {
                tSellerLines.add(it to bodyPaint)
            }
        }
        if (ps.printGstinOnSale) {
            tSellerLines.add("GSTIN: ${firm.gstin.ifBlank { "Unregistered" }}" to bodyBoldPaint)
        }
        tSellerLines.add("State & Code: ${formatStateWithCodeTraditional(firm.state)}" to bodyPaint)
        if (ps.printPhone && firm.phone.isNotBlank()) tSellerLines.add("Phone: ${firm.phone}" to bodyPaint)
        if (ps.printEmail && firm.email.isNotBlank()) {
            wrapTextToWidth("Email: ${firm.email}", bodyPaint, tSellerAvailW, maxLines = 1).forEach {
                tSellerLines.add(it to bodyPaint)
            }
        }
        val tDateDisp = if (ts.addTimeOnTransactions && meta.txnTime.isNotBlank()) {
            "${formatDateDashDdMmYyyy(txn.date)} ${meta.txnTime}"
        } else formatDateDashDdMmYyyy(txn.date)
        val tPosDisp = formatStateWithCodeTraditional(meta.stateOfSupply.ifBlank { party?.state.orEmpty().ifBlank { firm.state } })
        val tInvMaxW = (rightX - tInvLeft) - 18f
        val tInvWrappedLines: List<Pair<String, Paint>> = buildList {
            fun addMetaRow(txt: String, pnt: Paint = bodyPaint, maxL: Int = 2) {
                wrapTextToWidth(txt, pnt, tInvMaxW, maxLines = maxL).forEach { add(it to pnt) }
            }
            addMetaRow("Invoice No: ${if (ts.showInvoiceNumber) txn.no.ifBlank { "-" } else "-"}", bodyBoldPaint, 1)
            addMetaRow("Date: $tDateDisp", bodyBoldPaint, 1)
            addMetaRow("Place of Supply: $tPosDisp", bodyPaint, 2)
            addMetaRow("Reverse Charge: ${if (meta.reverseCharge) "Yes" else "No"}", bodyPaint, 1)
            if (meta.poNumber.isNotBlank()) addMetaRow("PO No: ${meta.poNumber}${if (meta.poDate.isNotBlank()) " (${formatDateDashDdMmYyyy(meta.poDate)})" else ""}", bodyPaint, 1)
            if (meta.ewayBillNo.isNotBlank()) addMetaRow("E-Way Bill: ${meta.ewayBillNo}", bodyBoldPaint, 1)
            if (hasTransportInfo(trans)) {
                if (trans.transportName.isNotBlank()) addMetaRow("Transport: ${trans.transportName}", bodyPaint, 2)
                val vehNag = buildList {
                    if (trans.vehicle.isNotBlank()) add("Vehicle: ${trans.vehicle}")
                    add("NAG: ${trans.nag.ifBlank { "1" }}")
                }.joinToString("   |   ")
                addMetaRow(vehNag, bodyBoldPaint, 1)
                if (trans.deliveryLocation.isNotBlank()) addMetaRow("Delivery: ${trans.deliveryLocation}", bodyPaint, 2)
            } else {
                addMetaRow("Transport: N/A", bodyPaint, 1)
            }
        }
        val tSellerStep = 12.2f * fs
        val tInvStep = 11.8f * fs
        val tSellerNeededH = 26f * fs + tSellerLines.sumOf { (if (it.second == sellerNamePaint) 15.8f * fs else tSellerStep).toDouble() }.toFloat() + 8f * fs
        val tInvNeededH = 26f * fs + tInvWrappedLines.size * tInvStep + 8f * fs
        val tTopRowH = maxOf(tSellerNeededH, tInvNeededH, 96f * fs)

        val tBillAddr = party?.addr.orEmpty().replace("\n", ", ").trim()
        val tShipDiff = ptyCfgTrad.shippingAddressEnabled && shipAddr.isNotBlank() && !shipAddr.trim().equals(party?.addr?.trim().orEmpty(), ignoreCase = true)
        val tBuyerState = formatStateWithCodeTraditional(meta.stateOfSupply.ifBlank { party?.state ?: firm.state })
        val tBuyerNameWrapped = wrapTextToWidth(effPartyName.uppercase(Locale.US), buyerNamePaint, contentW - 20f, maxLines = 2)
        val tBuyerInfoLines = buildList {
            if (tBillAddr.isNotBlank()) add("Address: $tBillAddr")
            if (tShipDiff) add("Ship To: ${shipAddr.replace("\n", ", ").trim()}")
            val tradBuyerGstin = resolvePdfPartyGstin(txn, party)
            if (ptyCfgTrad.gstinEnabled) add("GSTIN: ${tradBuyerGstin.ifBlank { "Unregistered (URP)" }}")
            add("State & Code: $tBuyerState")
            val extrasJoined = extraBuyerItemsTrad.joinToString("   |   ") { (k, v) -> "$k: $v" }
            if (extrasJoined.isNotBlank()) add(extrasJoined)
        }
        val tBuyerWrapped = tBuyerInfoLines.flatMap { wrapTextToWidth(it, bodyPaint, contentW - 20f, maxLines = 2) }
        val tBStep = 12.2f * fs
        val tBuyerBoxH = 25f * fs + tBuyerNameWrapped.size * (14.5f * fs) + 3f * fs + tBuyerWrapped.size * tBStep + 8f * fs
        val tradBannerBaseH = 22f + (if (ps.showTraditionalSymbols) 17f else 0f) + 21f + 13f + 6f + 17f + (if (ps.printOriginalDuplicate) 13f else 0f) + 4f
        val tradThH = 22f * fs
        val tradPage1ItemsTopY = tradBannerBaseH + tTopRowH + 8f * fs + tBuyerBoxH + 8f * fs + tradThH
        val tradContItemsTopY = if (ps.repeatHeaderAllPages) tradPage1ItemsTopY else (tradBannerBaseH + 22f + 6f + tradThH)

        fun drawPageBackdrop(canvas: Canvas) {
            canvas.drawRect(0f, 0f, pageW, pageH, pageBgFill)
            canvas.drawRect(14f, 14f, pageW - 14f, pageH - 14f, outerGoldStroke)
            canvas.drawRect(17.5f, 17.5f, pageW - 17.5f, pageH - 17.5f, innerGoldStroke)
            // Subtle central lotus/mandala geometric watermark
            val wCx = pageW / 2f
            val wCy = pageH * 0.48f
            canvas.drawCircle(wCx, wCy, 118f, wmPaint)
            canvas.drawCircle(wCx, wCy, 92f, wmPaint)
            canvas.drawCircle(wCx, wCy, 64f, wmPaint)
            for (deg in 0 until 360 step 30) {
                val rad = Math.toRadians(deg.toDouble())
                val px = wCx + (105f * kotlin.math.cos(rad)).toFloat()
                val py = wCy + (105f * kotlin.math.sin(rad)).toFloat()
                canvas.drawCircle(px, py, 16f, wmPaint)
            }
        }

        fun drawTopAndBuyer(canvas: Canvas, copyLbl: String, isCont: Boolean): Float {
            drawPageBackdrop(canvas)
            var y = 22f
            val midX = (leftX + rightX) / 2f

            // 1. Auspicious Om + Swastika Invocation Header
            val invText = ps.traditionalHeaderText.trim().ifBlank { "|| श्री गणेशाय नमः ||" }
            if (ps.showTraditionalSymbols) {
                canvas.drawText("ॐ", midX, y + 12f, omPaint)
                y += 17f
            }
            val invW = invocationPaint.measureText(invText)
            canvas.drawText(invText, midX, y + 13f, invocationPaint)
            if (ps.showTraditionalSymbols) {
                drawTraditionalSwastika(canvas, midX - invW / 2f - 18f, y + 7.5f, 7.5f, swastikaPaint)
                drawTraditionalSwastika(canvas, midX + invW / 2f + 18f, y + 7.5f, 7.5f, swastikaPaint)
            }
            y += 21f

            // 2. Ornamental Maroon & Gold Horizontal Divider Band
            val bandH = 13f
            canvas.drawRect(leftX, y, rightX, y + bandH, maroonFill)
            canvas.drawLine(leftX, y, rightX, y, outerGoldStroke)
            canvas.drawLine(leftX, y + bandH, rightX, y + bandH, outerGoldStroke)
            var mx = leftX + 12f
            val bandMidY = y + bandH / 2f
            while (mx < rightX - 10f) {
                canvas.drawCircle(mx, bandMidY, 3.2f, bandGoldStroke)
                canvas.drawCircle(mx, bandMidY, 1.1f, bandGoldFill)
                canvas.drawLine(mx + 4.5f, bandMidY, mx + 11.5f, bandMidY, bandGoldStroke)
                mx += 16f
            }
            y += bandH + 6f

            // 3. TAX INVOICE & Copy Subtitle
            canvas.drawText(headerTitle, midX, y + 13f, mainTitlePaint)
            y += 17f
            if (ps.printOriginalDuplicate) {
                canvas.drawText(copyLbl, midX, y + 9f, copySubPaint)
                y += 13f
            }
            y += 4f

            if (isCont && !ps.repeatHeaderAllPages) {
                val stripH = 22f
                drawOrnamentalGoldBox(canvas, leftX, y, rightX, y + stripH, boxCreamFill, outerGoldStroke, innerGoldStroke)
                canvas.drawText(
                    "${firm.name.uppercase(Locale.US)}  —  Invoice No: ${txn.no.ifBlank { "-" }}  |  Date: ${formatDateDashDdMmYyyy(txn.date)} (Cont.)",
                    leftX + 10f, y + 14f, bodyBoldPaint
                )
                y += stripH + 6f
            } else {
                // 4. Two-Column Seller Details & Invoice Details Boxes
                val sellerRight = tSellerRight
                val invLeft = tInvLeft
                val sellerLines = tSellerLines
                val invMetaRows = tInvMetaRows
                val topRowH = tTopRowH

                drawOrnamentalGoldBox(canvas, leftX, y, sellerRight, y + topRowH, boxCreamFill, outerGoldStroke, innerGoldStroke)
                drawOrnamentalGoldBox(canvas, invLeft, y, rightX, y + topRowH, boxCreamFill, outerGoldStroke, innerGoldStroke)

                canvas.drawText("SELLER DETAILS", leftX + 9f, y + 16f * fs, secHdrPaint)
                if (logoBmp != null) {
                    drawBitmapFit(canvas, logoBmp, sellerRight - tLogoSz - 8f, y + 8f * fs, tLogoSz, tLogoSz, centerH = true, centerV = true)
                }
                var sy = y + 28f * fs
                sellerLines.forEach { (txt, pnt) ->
                    canvas.drawText(txt, leftX + 9f, sy, pnt)
                    sy += if (pnt == sellerNamePaint) 15.8f * fs else tSellerStep
                }

                canvas.drawText("INVOICE DETAILS", invLeft + 9f, y + 16f * fs, secHdrPaint)
                var iy = y + 28f * fs
                tInvWrappedLines.forEach { (txt, pnt) ->
                    canvas.drawText(txt, invLeft + 9f, iy, pnt)
                    iy += tInvStep
                }
                y += topRowH + 8f * fs

                // 5. Full-Width BILL TO (BUYER DETAILS) Box — BIG bold pure black Party Name!
                val buyerWrapped = tBuyerWrapped
                val bStep = tBStep
                val buyerBoxH = tBuyerBoxH
                drawOrnamentalGoldBox(canvas, leftX, y, rightX, y + buyerBoxH, boxCreamFill, outerGoldStroke, innerGoldStroke)

                canvas.drawText("BILL TO (BUYER DETAILS)", leftX + 9f, y + 15.5f * fs, secHdrPaint)
                var by = y + 30.0f * fs
                tBuyerNameWrapped.forEach { pn ->
                    canvas.drawText(pn, leftX + 9f, by, buyerNamePaint)
                    by += 14.5f * fs
                }
                by += 1.0f * fs
                buyerWrapped.forEach { ln ->
                    canvas.drawText(ln, leftX + 9f, by, bodyPaint)
                    by += bStep
                }
                y += buyerBoxH + 8f * fs
            }

            // 6. Items Table Header (Crisp Light Tint + Bold Pure Black Text & Heavy Rules for B&W Print!)
            val thH = tradThH
            canvas.drawRect(leftX, y, rightX, y + thH, tblHdrBgFill)
            canvas.drawRect(leftX, y, rightX, y + thH, outerGoldStroke)
            tblCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, y, cx, y + thH, gridGoldStroke) }
            val hb = y + thH * 0.66f
            canvas.drawText("Sr. No.", (xSr + xDesc) / 2f, hb, tblHdrC)
            canvas.drawText("Description of Goods", (xDesc + xHsn) / 2f, hb, tblHdrC)
            if (showHsnCol) canvas.drawText("HSN Code", (xHsn + xQty) / 2f, hb, tblHdrC)
            canvas.drawText("Qty", (xQty + xRate) / 2f, hb, tblHdrC)
            if (!hideAmt) canvas.drawText("Rate ($cur)", (xRate + xGst) / 2f, hb, tblHdrC)
            if (ps.showColGst && !hideAmt) canvas.drawText("GST %", (xGst + xAmt) / 2f, hb, tblHdrC)
            if (!hideAmt) canvas.drawText("Amount ($cur)", (xAmt + rightX) / 2f, hb, tblHdrC)
            return y + thH
        }

        fun drawTraditionalBottomSections(canvas: Canvas, topY: Float) {
            val y = topY + 8f * fs
            val leftColRight = tradLeftColRight
            val rightColLeft = leftColRight + 14f

            // LEFT COLUMN: Amount in Words + Bank/UPI Box + Terms & Conditions (fully scaled by fs)
            var ly = y
            if (!hideAmt && wordsBoxH > 0f) {
                canvas.drawRoundRect(RectF(leftX, ly, leftColRight, ly + wordsBoxH), 4f, 4f, boxCreamFill)
                canvas.drawRoundRect(RectF(leftX, ly, leftColRight, ly + wordsBoxH), 4f, 4f, outerGoldStroke)
                canvas.drawText("Amount in Words:", leftX + 8f, ly + 13.5f * fs, bodyBoldPaint)
                tradWordsLines.forEachIndexed { i, ln ->
                    canvas.drawText(ln, leftX + 8f, ly + 26f * fs + i * (11.5f * fs), bodyBoldPaint)
                }
                var exLy = ly + 26f * fs + tradWordsLines.size * (11.5f * fs) + 3f * fs
                extraLeftTradLines.forEach { exStr ->
                    canvas.drawText(wrapTextToWidth(exStr, mutedPaint, (leftColRight - leftX) - 16f, maxLines = 1).firstOrNull().orEmpty(), leftX + 8f, exLy, mutedPaint)
                    exLy += 10.5f * fs
                }
                ly += wordsBoxH + 7f * fs
            }

            if (effBankSign && bankBoxH > 0f) {
                canvas.drawRoundRect(RectF(leftX, ly, leftColRight, ly + bankBoxH), 4f, 4f, boxCreamFill)
                canvas.drawRoundRect(RectF(leftX, ly, leftColRight, ly + bankBoxH), 4f, 4f, outerGoldStroke)
                canvas.drawText("Bank Details:", leftX + 8f, ly + 14.0f * fs, bodyBoldPaint)
                var tbY = ly + 26.0f * fs
                tBankWrapped.forEach { ln ->
                    canvas.drawText(ln, leftX + 8f, tbY, if (ln.startsWith("UPI ID:")) bodyBoldPaint else bodyPaint)
                    tbY += 11.4f * fs
                }

                // Vector QR badge scaled cleanly with fs
                if (firm.upi.isNotBlank()) {
                    val qrSize = 42f * fs
                    val qx = leftColRight - qrSize - 8f * fs
                    val qy = ly + (bankBoxH - qrSize) / 2f
                    canvas.drawRect(qx, qy, qx + qrSize, qy + qrSize, whiteFill)
                    canvas.drawRect(qx, qy, qx + qrSize, qy + qrSize, outerGoldStroke)
                    val qrFill = Paint().apply { color = inkDark; style = Paint.Style.FILL }
                    val cell = qrSize / 9f
                    val hashSeed = firm.upi.hashCode()
                    for (r in 0 until 9) {
                        for (c in 0 until 9) {
                            val isFinder = (r < 3 && c < 3) || (r < 3 && c >= 6) || (r >= 6 && c < 3)
                            val isBit = isFinder || (((hashSeed ushr ((r * 9 + c) % 31)) and 1) == 1 && (r + c) % 2 == 0)
                            if (isBit) {
                                canvas.drawRect(qx + c * cell + 0.5f * fs, qy + r * cell + 0.5f * fs, qx + (c + 1) * cell - 0.5f * fs, qy + (r + 1) * cell - 0.5f * fs, qrFill)
                            }
                        }
                    }
                }
                ly += bankBoxH + 8f * fs
            }

            if (tTermWrapped.isNotEmpty()) {
                canvas.drawText("Terms & Conditions:", leftX + 2f, ly + 11f * fs, bodyBoldPaint)
                var ty = ly + 22.5f * fs
                tTermWrapped.forEach { tl ->
                    canvas.drawText(tl, leftX + 2f, ty, bodyPaint)
                    ty += 11.4f * fs
                }
                ly = ty
            }

            // RIGHT COLUMN: Totals Box + Authorised Signatory (fully scaled by fs)
            var ry = y
            if (!hideAmt && rightSummaryH > 0f) {
                val valSplitX = rightColLeft + (rightX - rightColLeft) * 0.56f
                canvas.drawRect(rightColLeft, ry, rightX, ry + rightSummaryH, whiteFill)
                totRows.forEachIndexed { idx, (lbl, valStr) ->
                    val rTop = ry + idx * totRowH
                    val rBot = rTop + totRowH
                    canvas.drawLine(rightColLeft, rBot, rightX, rBot, gridGoldStroke)
                    canvas.drawText(lbl, rightColLeft + 7f, rTop + totRowH * 0.68f, bodyPaint)
                    canvas.drawText(valStr, rightX - 7f, rTop + totRowH * 0.68f, cellR)
                }
                val gTop = ry + totRows.size * totRowH
                val gBot = gTop + grandRowH
                canvas.drawRect(rightColLeft, gTop, rightX, gBot, grandTotFill)
                canvas.drawText("GRAND TOTAL:", rightColLeft + 7f, gTop + grandRowH * 0.66f, grandLblPaint)
                canvas.drawText("$cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, grp)}", rightX - 7f, gTop + grandRowH * 0.66f, grandValPaint)
                canvas.drawRect(rightColLeft, ry, rightX, gBot, outerGoldStroke)
                canvas.drawLine(valSplitX, ry, valSplitX, gBot, gridGoldStroke)
                ry = gBot + 12f * fs
            }

            // Signatory block
            val forFirmTxt = "For ${firm.name.uppercase(Locale.US)}"
            val forPaint = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText(
                wrapTextToWidth(forFirmTxt, bodyBoldPaint, (rightX - rightColLeft), maxLines = 1).firstOrNull().orEmpty(),
                rightX, ry + 10f * fs, forPaint
            )
            if (effBankSign && signBmp != null) {
                drawBitmapFit(canvas, signBmp, rightX - 110f * fs, ry + 14f * fs, 100f * fs, 30f * fs, centerH = true, centerV = true)
            }
            val lineY = ry + 48f * fs
            canvas.drawLine(rightX - 135f * fs, lineY, rightX, lineY, signRulePaint)
            if (ps.printSignatureText) {
                val authCenterPaint = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.CENTER }
                canvas.drawText(ps.customSignatureText.ifBlank { "Authorised Signatory" }, rightX - 67.5f * fs, lineY + 12f * fs, authCenterPaint)
            }
            if (ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement) {
                val hy = maxOf(ly, lineY + 20f * fs)
                val parts = buildList {
                    if (ps.printReceivedBy) add("Received by: ______________")
                    if (ps.printDeliveredBy) add("Delivered by: ______________")
                    if (ps.printAcknowledgement) add("Ack: Goods received ok")
                }.joinToString("    ")
                canvas.drawText(parts, leftX + 2f, hy.coerceAtMost(pageH - 22f), mutedPaint)
            }
        }

        // Paginate using exact measured heights & pre-compute overflow summary page for accurate Page X of Y
        var pageNum = 0
        copyLabels.forEach { copyLbl ->
            val pagesOfRows = mutableListOf<MutableList<TRow>>()
            var curList = mutableListOf<TRow>()
            var estY = tradPage1ItemsTopY
            prepRows.forEach { tr ->
                if (curList.isNotEmpty() && estY + tr.h > footerReserveY - 12f) {
                    pagesOfRows.add(curList)
                    curList = mutableListOf()
                    estY = tradContItemsTopY
                }
                curList.add(tr)
                estY += tr.h
            }
            pagesOfRows.add(curList)
            val tLastStartY = if (pagesOfRows.size == 1) tradPage1ItemsTopY else tradContItemsTopY
            val tLastRowsH = pagesOfRows.last().sumOf { it.h.toDouble() }.toFloat()
            val tAppendBottomPage = (tLastStartY + tLastRowsH + bottomTotalH) > (footerReserveY + 6f)
            val totalCopyPages = pagesOfRows.size + (if (tAppendBottomPage) 1 else 0)

            pagesOfRows.forEachIndexed { idx, rowsOnPage ->
                pageNum += 1
                val isLastPage = idx == pagesOfRows.lastIndex
                val (page, canvas) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                val itemsTopY = drawTopAndBuyer(canvas, copyLbl, isCont = idx > 0)
                var cy = itemsTopY

                rowsOnPage.forEachIndexed { rIdx, tr ->
                    val l = tr.line
                    val top = cy
                    val bot = top + tr.h
                    canvas.drawRect(leftX, top, rightX, bot, if (rIdx % 2 == 1) rowAltFill else whiteFill)
                    val rBase = top + 15.0f * fs
                    canvas.drawText("${tr.idx}", (xSr + xDesc) / 2f, rBase, cellC)
                    tr.nameL.forEachIndexed { i, t -> canvas.drawText(t, xDesc + 6f, rBase + i * (12.6f * fs), cellL) }
                    if (tr.subStr.isNotBlank()) {
                        canvas.drawText(tr.subStr, xDesc + 6f, rBase + tr.nameL.size * (12.6f * fs) - 0.5f, mutedPaint)
                    }
                    if (showHsnCol) canvas.drawText(l.hsn.ifBlank { "-" }.take(10), (xHsn + xQty) / 2f, rBase, cellC)
                    val qtyUnitTxt = buildString {
                        append(formatIndianNumber(l.qty, 2, true, grp))
                        if (ps.showColUnit && l.unit.isNotBlank()) append(" ${l.unit.take(6)}")
                    }
                    canvas.drawText(qtyUnitTxt, (xQty + xRate) / 2f, rBase, cellC)
                    if (!hideAmt) canvas.drawText(formatIndianNumber(l.rate, dec, !ps.amountWithDecimal, grp), xGst - 6f, rBase, cellR)
                    if (ps.showColGst && !hideAmt) canvas.drawText(AccountingEngine.formatGstPct(l.gst), (xGst + xAmt) / 2f, rBase, cellC)
                    if (!hideAmt) {
                        val lineBaseAmt = if (taxCfg.gstEnabled && !isComp) l.taxable else l.total
                        canvas.drawText(formatIndianNumber(lineBaseAmt, dec, !ps.amountWithDecimal, grp), rightX - 6f, rBase, cellR)
                    }
                    cy = bot
                    canvas.drawLine(leftX, cy, rightX, cy, gridGoldStroke)
                }

                val desiredTableBottom = if (fitSinglePage || ps.expandTableFullPage || !isLastPage) {
                    val roomBottom = if (isLastPage) footerReserveY - bottomTotalH else footerReserveY - 10f
                    if (cy <= roomBottom) roomBottom else cy
                } else cy
                val finalTableBottom = desiredTableBottom.coerceAtLeast(cy)
                if (finalTableBottom > cy) {
                    canvas.drawRect(leftX, cy, rightX, finalTableBottom, whiteFill)
                }
                canvas.drawRect(leftX, itemsTopY, rightX, finalTableBottom, outerGoldStroke)
                tblCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, itemsTopY, cx, finalTableBottom, gridGoldStroke) }

                if (isLastPage) {
                    if (!tAppendBottomPage && finalTableBottom + bottomTotalH <= footerReserveY + 6f) {
                        drawTraditionalBottomSections(canvas, finalTableBottom)
                    } else {
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLblMid = "Page ${idx + 1} of $totalCopyPages"
                            canvas.drawText(pgLblMid, rightX - mutedPaint.measureText(pgLblMid), pageH - 10f, mutedPaint)
                        }
                        endScaledInvoicePage(pdf, page)
                        pageNum += 1
                        val (p2, c2) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                        val nextY = drawTopAndBuyer(c2, copyLbl, isCont = true)
                        drawTraditionalBottomSections(c2, nextY + 6f * fs)
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLbl2 = "Page $totalCopyPages of $totalCopyPages"
                            c2.drawText(pgLbl2, rightX - mutedPaint.measureText(pgLbl2), pageH - 10f, mutedPaint)
                        }
                        endScaledInvoicePage(pdf, p2)
                        return@forEachIndexed
                    }
                }

                if (ps.printPageNumbers || totalCopyPages > 1) {
                    val pgLbl = "Page ${idx + 1} of $totalCopyPages"
                    canvas.drawText(pgLbl, rightX - mutedPaint.measureText(pgLbl), pageH - 10f, mutedPaint)
                }
                endScaledInvoicePage(pdf, page)
            }
        }

        val file = File(context.cacheDir, sanitizePdfFileName("", txn.type, txn.no, "Traditional"))
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
        } catch (e: Exception) {
            showToastSafe(context, "Invoice PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdf.close() } catch (_: Exception) {}
        }
    }

    // ---------- FORMAT 2: TALLY GRID TAX INVOICE (AYUSH TRADING COMPANY CLASSIC LAYOUT) ----------

    private fun generateTallyGridInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean,
        shipAddr: String,
        printingBank: BankEntity?,
        party: PartyEntity?,
        fitSinglePage: Boolean = true
    ) {
        val pdf = PdfDocument()
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val gs = AppPrefs.getGeneralSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val isComp = taxCfg.compositeScheme
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val grp = ps.amountGrouping
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan
        val effBankSign = includeBankAndSign && ps.includeBankAndSign
        val pageW = 595f
        val pageH = 842f
        val leftX = 24f
        val rightX = 571f
        val contentW = rightX - leftX // 547f

        val meta = parseTxnMeta(txn.note, if (txn.isInterState) "" else firm.state)
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = parseBillLines(txn.itemsJson)

        val copyLabels = resolveInvoiceCopyTokens(txn.note, ps).map { c ->
            when {
                c.equals("Original", true) -> "(ORIGINAL FOR RECIPIENT)"
                c.equals("Duplicate", true) -> "(DUPLICATE FOR TRANSPORTER)"
                c.equals("Triplicate", true) -> "(TRIPLICATE FOR SUPPLIER)"
                else -> "(${c.uppercase(Locale.US)})"
            }
        }

        val borderP = Paint().apply { color = Color.BLACK; strokeWidth = 1.15f; style = Paint.Style.STROKE }
        val thinP = Paint().apply { color = Color.parseColor("#222222"); strokeWidth = 0.65f; style = Paint.Style.STROKE }
        val underLineP = Paint().apply { color = Color.BLACK; strokeWidth = 0.7f }

        val titleCenterP = Paint().apply { color = Color.BLACK; textSize = 13.0f; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val copyRightP = Paint().apply { color = Color.BLACK; textSize = 7.8f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val firmBoldP = Paint().apply { color = Color.BLACK; textSize = 10.6f; typeface = pdfBoldTf; isAntiAlias = true }
        val partyBoldP = Paint().apply { color = Color.BLACK; textSize = 11.4f; typeface = pdfBoldTf; isAntiAlias = true }
        val bodyP = Paint().apply { color = Color.parseColor("#111111"); textSize = 8.4f; isAntiAlias = true }
        val bodyBoldP = Paint().apply { color = Color.BLACK; textSize = 8.8f; typeface = pdfBoldTf; isAntiAlias = true }
        val smallP = Paint().apply { color = Color.parseColor("#1A1A1A"); textSize = 7.7f; isAntiAlias = true }
        val smallBoldP = Paint().apply { color = Color.BLACK; textSize = 7.8f; typeface = pdfBoldTf; isAntiAlias = true }
        val smallItalicP = Paint().apply { color = Color.BLACK; textSize = 7.4f; typeface = pdfItalicTf; isAntiAlias = true }
        val taxLblP = Paint().apply { color = Color.BLACK; textSize = 8.1f; typeface = pdfBoldItalicTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val tblHdrC = Paint().apply { color = Color.BLACK; textSize = 7.9f; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val cellC = Paint().apply { color = Color.BLACK; textSize = 8.0f; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        val cellR = Paint().apply { color = Color.BLACK; textSize = 8.1f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val cellBoldR = Paint().apply { color = Color.BLACK; textSize = 8.6f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val footCenterP = Paint().apply { color = Color.BLACK; textSize = 7.6f; isAntiAlias = true }

        val midX = leftX + contentW * 0.50f // ~297.5f
        val rSubMidX = midX + (rightX - midX) * 0.52f // ~440f

        // Item Table columns across 547pt
        val cSl = leftX                       // 24, w=20
        val cDesc = cSl + 20f                 // 44, w=230
        val cHsn = cDesc + 230f               // 274, w=56
        val cQty = cHsn + 56f                 // 330, w=68
        val cRate = cQty + 68f                // 398, w=54
        val cPer = cRate + 54f                // 452, w=32
        val cAmt = cPer + 32f                 // 484, w=87 -> ends at 571
        val tCols = listOf(cSl, cDesc, cHsn, cQty, cRate, cPer, cAmt, rightX)

        val logoBmp = if (ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
        val signBmp = if (effBankSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null
        try {
        val (firmStateName, firmStateCode) = extractStateNameAndCode(firm.state)
        val buyerStateRaw = meta.stateOfSupply.ifBlank { party?.state.orEmpty() }
        val (buyerStateName, buyerStateCode) = extractStateNameAndCode(buyerStateRaw)
        val ptyCfg = AppPrefs.getPartySettings(context)
        val pMeta = party?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()

        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val discFactor = taxBd.discFactor
        val taxableDiscAmt = (taxBd.grossLinesTaxable - taxBd.netTaxable).coerceAtLeast(0.0)
        val hsnRows = buildHsnSummaryRows(lines, discFactor, taxBd.billTaxExtra, meta.billTaxPct)
        val totalQty = lines.sumOf { it.qty }
        val commonUnit = lines.map { it.unit.trim() }.filter { it.isNotEmpty() }.distinct().singleOrNull().orEmpty()
        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val bIfsc = printingBank?.ifsc?.takeIf { it.isNotBlank() } ?: firm.ifsc

        val headerTitle = resolveInvoiceTitle(txn, ps, isComp)
        val effPartyName = meta.billingName.ifBlank { txn.partyName }
        val effectiveTerms = if (ps.printTermsAndConditions && ts.termsAndConditionsEnabled) ts.termsText.trim() else ""

        // Prepare tax/adjustment summary rows displayed right inside the table below items
        val extraTblRows = mutableListOf<Pair<String, Double>>()
        if (taxableDiscAmt > 0.009) extraTblRows.add("Less: Bill Discount" to -taxableDiscAmt)
        val lineGstNet = (taxBd.netTax - taxBd.billTaxExtra).coerceAtLeast(0.0)
        if (!isComp && taxCfg.gstEnabled) {
            if (txn.isInterState) {
                if (lineGstNet > 0.005) extraTblRows.add("IGST" to lineGstNet)
            } else {
                if (lineGstNet > 0.005) {
                    val (tCgst, tSgst) = AccountingEngine.splitCgstSgst(lineGstNet)
                    extraTblRows.add("CGST" to tCgst)
                    extraTblRows.add("SGST" to tSgst)
                }
            }
        }
        if (!isComp && taxCfg.gstEnabled && taxBd.billTaxExtra > 0.009) extraTblRows.add("Bill Tax (${"%.1f".format(meta.billTaxPct)}%)" to taxBd.billTaxExtra)
        if (kotlin.math.abs(txn.extraCharge) > 0.009) extraTblRows.add(meta.extraChargeLabel.ifBlank { "Packing / Freight" } to txn.extraCharge)
        if (meta.tcsAmt > 0.009) extraTblRows.add("TCS (${"%.2f".format(meta.tcsPct)}%)" to meta.tcsAmt)
        if (meta.tdsAmt > 0.009) extraTblRows.add("TDS (${"%.2f".format(meta.tdsPct)}%)" to -meta.tdsAmt)
        if (kotlin.math.abs(txn.roundOff) > 0.009) extraTblRows.add("Round Off" to txn.roundOff)

        data class TRow(val sl: Int, val line: BillLine, val nameL: List<String>, val descL: List<String>, val h: Float)
        val prepRows = lines.mapIndexed { idx, l ->
            val nL = wrapTextToWidth(l.name, bodyBoldP, (cHsn - cDesc) - 8f, maxLines = 2)
            val dParts = mutableListOf<String>()
            val dRaw = l.description.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            if (ps.showColItemDesc && dRaw.isNotBlank()) dParts.add(dRaw)
            if (ps.showColFreeQty && l.freeQty > 0.0) dParts.add(formatFreeQtyTag(l, grp))
            if (ps.showColCount && l.countVal.isNotBlank()) dParts.add("${ts.countLabel.ifBlank { "Count" }}: ${l.countVal}")
            if (ps.showColDiscount && l.discountPct > 0.0) dParts.add("Disc: ${formatIndianNumber(l.discountPct, 1, true, grp)}%")
            if (ps.showColBatchMfg && l.batchNo.isNotBlank()) dParts.add("Batch: ${l.batchNo}")
            if (ps.showColBatchMfg && l.mfgDate.isNotBlank()) dParts.add("Mfg: ${l.mfgDate}")
            val dL = if (dParts.isNotEmpty()) wrapTextToWidth(dParts.joinToString(" | "), smallP, (cHsn - cDesc) - 10f, maxLines = 3) else emptyList()
            val h = (nL.size * 11.4f + dL.size * 9.6f + 8f).coerceAtLeast(22f)
            TRow(idx + 1, l, nL, dL, h)
        }

        // Bottom blocks height (Amount in words + HSN table + Tax in words + Declaration/Sign)
        val amtWordsH = 30f
        val showTallyHsn = ps.showTaxDetails && taxCfg.gstEnabled && !isComp && !hideAmt && hsnRows.isNotEmpty()
        val hsnTableH = if (showTallyHsn) (24f + hsnRows.size * 14f + 16f) else 0f
        val taxWordsText = amountToIndianWordsExact(taxBd.netTax, useIndianRupeesPrefix = true, lowercaseOnly = false, international = ps.amountInWordsFormat == "International")
        val taxWordsLines = wrapTextToWidth(taxWordsText, bodyBoldP, contentW - 115f, maxLines = 2)
        val taxWordsH = 8f + taxWordsLines.size * 10.5f + 6f
        val declSplitX = leftX + contentW * 0.56f
        val tallyExtra = buildList {
            if (ps.showReceivedAmount) add("Recv: $cur ${formatIndianNumber(txn.paidAmt, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showBalanceAmount) add("Bal: $cur ${formatIndianNumber(txn.balDue, dec, !ps.amountWithDecimal, grp)}")
            if (ps.showPartyCurrentBalance && party != null) add("Cur Bal: $cur ${formatIndianNumber(kotlin.math.abs(party.bal), dec, !ps.amountWithDecimal, grp)} ${if (party.bal >= 0) "Dr" else "Cr"}")
            if (meta.reverseCharge && !isComp) add("RCM: YES")
            if (ps.printPaymentMode) add("Mode: ${AccountingEngine.formatPayModeDisplay(txn, cur)}")
            if (meta.addField1.isNotBlank()) add("${ts.additionalField1Label}: ${meta.addField1}")
            if (meta.addField2.isNotBlank()) add("${ts.additionalField2Label}: ${meta.addField2}")
            val tSav = lines.sumOf { it.discountAmt } + meta.billDiscAmt
            if (ps.showYouSaved && tSav > 0.01) add("Saved: $cur ${formatIndianNumber(tSav, dec, !ps.amountWithDecimal, grp)}")
        }.joinToString(" | ")
        val declText = if (effectiveTerms.isNotBlank()) effectiveTerms.replace("\n", " ") else "We declare that this invoice shows the actual price of the goods described and that all particulars are true and correct."
        val declLines = wrapTextToWidth(declText, smallP, (declSplitX - leftX) - 14f, maxLines = 3)
        val hasTallyHandover = ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement
        val tallyCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
        val tallyBottomBankLines = if (includeBankAndSign && (bName.isNotBlank() || bAc.isNotBlank())) {
            wrapTextToWidth("Bank: $bName | A/C: ${bAc.ifBlank { "-" }} | IFSC: ${bIfsc.ifBlank { "-" }}", smallP, (declSplitX - leftX) - 10f, maxLines = 2)
        } else if (tallyCleanNote.isNotBlank()) {
            wrapTextToWidth("Note: $tallyCleanNote", smallP, (declSplitX - leftX) - 10f, maxLines = 2)
        } else emptyList()
        val declSignH = maxOf(
            82f,
            24f + declLines.size * 10.2f +
                (if (tallyExtra.isNotBlank()) 12f else 0f) +
                (if (hasTallyHandover) 12f else 0f) +
                (if (tallyBottomBankLines.isNotEmpty()) tallyBottomBankLines.size * 10.0f + 8f else 8f)
        )
        val outerBottomY = pageH - 26f
        val belowTableH = amtWordsH + hsnTableH + taxWordsH + declSignH

        // Pre-compute relaxed Tally Seller/Buyer + dynamic 6-row Meta Grid heights (2-line wrapping, zero cutoff!)
        val tLineStep = 10.4f
        val tallySellerStartX = if (logoBmp != null) leftX + 38f else leftX + 5f
        val tallySellerW = (midX - tallySellerStartX) - 5f
        val tallyFirmLines = if (ps.printCompanyName) wrapTextToWidth(firm.name, firmBoldP, tallySellerW, maxLines = 2) else emptyList()
        val tallySAddr = if (firm.addr.isNotBlank()) wrapTextToWidth(firm.addr.replace("\n", " "), bodyP, tallySellerW, maxLines = 3) else emptyList()
        val tallySMeta = buildList {
            if (firm.gstin.isNotBlank()) add("GSTIN/UIN: ${firm.gstin}")
            if (firmStateName.isNotBlank()) add("State Name : $firmStateName${if (firmStateCode.isNotBlank()) ", Code : $firmStateCode" else ""}")
            if (firm.phone.isNotBlank()) add("Contact : ${firm.phone}")
            if (firm.email.isNotBlank()) add("E-Mail : ${firm.email}")
        }
        val tallySMetaShown = tallySMeta.filter { ln ->
            when {
                ln.startsWith("GSTIN") -> ps.printGstinOnSale
                ln.startsWith("Contact") -> ps.printPhone
                ln.startsWith("E-Mail") -> ps.printEmail
                else -> true
            }
        }
        val tallySellerH = (12f + tallyFirmLines.size * 12.6f +
            (if (ps.printAddress) tallySAddr.size * tLineStep else 0f) +
            tallySMetaShown.size * tLineStep + 6f).coerceAtLeast(if (logoBmp != null) 50f else 46f)

        val tallyPartyLines = wrapTextToWidth(effPartyName.uppercase(Locale.US), partyBoldP, (midX - leftX) - 10f, maxLines = 2)
        val tallyBAddr = if (party != null && party.addr.isNotBlank()) wrapTextToWidth(party.addr.replace("\n", " "), bodyP, (midX - leftX) - 10f, maxLines = 3) else emptyList()
        val tallyBShip = if (ptyCfg.shippingAddressEnabled && shipAddr.isNotBlank() && !shipAddr.trim().equals(party?.addr?.trim().orEmpty(), ignoreCase = true)) wrapTextToWidth("Ship To: ${shipAddr.replace("\n", " ")}", bodyP, (midX - leftX) - 10f, maxLines = 2) else emptyList()
        val tallyBMeta = buildList {
            val tallyBuyerGstin = resolvePdfPartyGstin(txn, party)
            if (ptyCfg.gstinEnabled && tallyBuyerGstin.isNotBlank()) add("GSTIN/UIN   : $tallyBuyerGstin")
            if (buyerStateName.isNotBlank()) add("State Name  : $buyerStateName${if (buyerStateCode.isNotBlank()) ", Code : $buyerStateCode" else ""}")
            buildPartyExtraPrintItems(party, pMeta, ptyCfg).forEach { (k, v) -> add("$k : $v") }
        }
        val tallyBuyerH = (12f + tallyPartyLines.size * 13.4f + (tallyBAddr.size + tallyBShip.size + tallyBMeta.size) * tLineStep + 8f).coerceAtLeast(56f)

        val invSplitX = midX + (rSubMidX - midX) * 0.44f
        val lrTextTally = if (hasTransportInfo(trans)) "NAG: ${trans.nag.ifBlank { "1" }}" else ""
        val tallyMetaRowsNeeded = listOf(
            maxOf(
                wrapTextToWidth(txn.no.ifBlank { "-" }, bodyBoldP, (invSplitX - midX - 6f).coerceAtLeast(18f), 2).size,
                wrapTextToWidth(meta.ewayBillNo, bodyBoldP, (rSubMidX - invSplitX - 6f).coerceAtLeast(18f), 2).size,
                wrapTextToWidth(formatDateTallyDdMmmYy(txn.date), bodyBoldP, (rightX - rSubMidX - 6f).coerceAtLeast(18f), 2).size
            ),
            maxOf(1, wrapTextToWidth(AccountingEngine.formatPayModeDisplay(txn, cur, includeBankName = false), bodyBoldP, (rightX - rSubMidX - 6f).coerceAtLeast(18f), 2).size),
            maxOf(1, wrapTextToWidth(meta.poNumber, bodyBoldP, (rSubMidX - midX - 6f).coerceAtLeast(18f), 2).size),
            1,
            maxOf(
                wrapTextToWidth(trans.transportName, bodyBoldP, (rSubMidX - midX - 6f).coerceAtLeast(18f), 2).size,
                wrapTextToWidth(trans.deliveryLocation, bodyBoldP, (rightX - rSubMidX - 6f).coerceAtLeast(18f), 2).size,
                1
            ),
            maxOf(
                wrapTextToWidth(lrTextTally, bodyBoldP, (rSubMidX - midX - 6f).coerceAtLeast(18f), 2).size,
                wrapTextToWidth(trans.vehicle, bodyBoldP, (rightX - rSubMidX - 6f).coerceAtLeast(18f), 2).size,
                1
            )
        ).map { maxL -> maxOf(22f, 10.5f + maxL * 9.8f + 3f) }
        val tallyRightNeededH = tallyMetaRowsNeeded.sumOf { it.toDouble() }.toFloat()
        val tallyTopBoxH = maxOf(tallySellerH + tallyBuyerH, tallyRightNeededH)
        val tallyMetaExtraH = (tallyTopBoxH - tallyRightNeededH).coerceAtLeast(0f) / 6f
        val tallySellerBoxEndYOffset = tallySellerH.coerceAtLeast(tallyTopBoxH * 0.48f)
        val tallyThH = 22f
        val tallyPage1ItemsTopY = 22f + 14f + tallyTopBoxH + tallyThH
        val tallyContItemsTopY = if (ps.repeatHeaderAllPages) tallyPage1ItemsTopY else (22f + 14f + 22f + tallyThH)

        fun drawTallyHeader(canvas: Canvas, copyLbl: String, isCont: Boolean): Float {
            var y = 22f
            canvas.drawText(headerTitle, (leftX + rightX) / 2f, y + 10f, titleCenterP)
            if (ps.printOriginalDuplicate) canvas.drawText(copyLbl, rightX, y + 9f, copyRightP)
            y += 14f

            if (isCont && !ps.repeatHeaderAllPages) {
                canvas.drawRect(leftX, y, rightX, y + 22f, borderP)
                canvas.drawText("${if (ps.printCompanyName) firm.name else ""}  —  Inv No: ${txn.no.ifBlank { "-" }}  |  Dated: ${formatDateTallyDdMmmYy(txn.date)} (Cont.)", leftX + 6f, y + 14f, firmBoldP)
                y += 22f
            } else {
                val topBoxY = y
                val sellerStartX = tallySellerStartX
                val sellerW = tallySellerW
                val topBoxH = tallyTopBoxH
                val sellerBoxEndY = topBoxY + tallySellerBoxEndYOffset

                canvas.drawRect(leftX, topBoxY, rightX, topBoxY + topBoxH, borderP)
                canvas.drawLine(midX, topBoxY, midX, topBoxY + topBoxH, borderP)
                canvas.drawLine(leftX, sellerBoxEndY, midX, sellerBoxEndY, thinP)

                // Draw Seller (relaxed 10.4pt line step)
                if (logoBmp != null) {
                    drawBitmapFit(canvas, logoBmp, leftX + 4f, topBoxY + 5f, 30f, 30f, centerH = true, centerV = true)
                }
                var sy = topBoxY + 13f
                tallyFirmLines.forEach { ln -> canvas.drawText(ln, sellerStartX, sy, firmBoldP); sy += 12.6f }
                if (ps.printAddress) tallySAddr.forEach { ln -> canvas.drawText(ln, sellerStartX, sy, bodyP); sy += tLineStep }
                tallySMetaShown.forEach { ln ->
                    canvas.drawText(wrapTextToWidth(ln, bodyP, sellerW, maxLines = 1).firstOrNull().orEmpty(), sellerStartX, sy, bodyP); sy += tLineStep
                }

                var by = sellerBoxEndY + 10.5f
                canvas.drawText("Buyer (Bill to)", leftX + 5f, by, smallBoldP); by += 12.6f
                tallyPartyLines.forEach { pn -> canvas.drawText(pn, leftX + 5f, by, partyBoldP); by += 13.4f }
                tallyBAddr.forEach { ln -> canvas.drawText(ln, leftX + 5f, by, bodyP); by += tLineStep }
                tallyBShip.forEach { ln -> canvas.drawText(ln, leftX + 5f, by, bodyP); by += tLineStep }
                tallyBMeta.forEach { ln -> canvas.drawText(wrapTextToWidth(ln, bodyP, (midX - leftX) - 10f, maxLines = 1).firstOrNull().orEmpty(), leftX + 5f, by, bodyP); by += tLineStep }

                // Right 6-row Tally Metadata Grid with dynamic row heights & 2-line wrapping (zero cutoff!)
                val rowHeights = tallyMetaRowsNeeded.map { it + tallyMetaExtraH }
                val rowYs = mutableListOf<Float>()
                var accY = topBoxY
                rowHeights.forEach { rh -> rowYs.add(accY); accY += rh }
                for (rIdx in 1..5) {
                    canvas.drawLine(midX, rowYs[rIdx], rightX, rowYs[rIdx], thinP)
                }
                canvas.drawLine(rSubMidX, topBoxY, rSubMidX, topBoxY + topBoxH, thinP)
                canvas.drawLine(invSplitX, topBoxY, invSplitX, rowYs[1], thinP)

                fun drawMetaCell(x: Float, cy: Float, maxW: Float, lbl: String, v: String) {
                    canvas.drawText(lbl, x + 3f, cy + 8.2f, smallP)
                    if (v.isNotBlank()) {
                        wrapTextToWidth(v, bodyBoldP, (maxW - 6f).coerceAtLeast(18f), maxLines = 2).forEachIndexed { li, txt ->
                            canvas.drawText(txt, x + 3f, cy + 17.8f + li * 9.8f, bodyBoldP)
                        }
                    }
                }
                drawMetaCell(midX, rowYs[0], invSplitX - midX, "Invoice No.", txn.no.ifBlank { "-" })
                drawMetaCell(invSplitX, rowYs[0], rSubMidX - invSplitX, "e-Way Bill No.", meta.ewayBillNo)
                drawMetaCell(rSubMidX, rowYs[0], rightX - rSubMidX, "Dated", formatDateTallyDdMmmYy(txn.date))

                drawMetaCell(midX, rowYs[1], rSubMidX - midX, "Delivery Note", "")
                drawMetaCell(rSubMidX, rowYs[1], rightX - rSubMidX, "Mode/Terms of Payment", AccountingEngine.formatPayModeDisplay(txn, cur, includeBankName = false))

                drawMetaCell(midX, rowYs[2], rSubMidX - midX, "Buyer's Order No.", meta.poNumber)
                drawMetaCell(rSubMidX, rowYs[2], rightX - rSubMidX, "Dated", meta.poDate)

                drawMetaCell(midX, rowYs[3], rSubMidX - midX, "Dispatch Doc No.", "")
                drawMetaCell(rSubMidX, rowYs[3], rightX - rSubMidX, "Delivery Note Date", "")

                drawMetaCell(midX, rowYs[4], rSubMidX - midX, "Dispatched through", trans.transportName)
                drawMetaCell(rSubMidX, rowYs[4], rightX - rSubMidX, "Destination", trans.deliveryLocation)

                drawMetaCell(midX, rowYs[5], rSubMidX - midX, "Bill of Lading/LR-RR No.", lrTextTally)
                drawMetaCell(rSubMidX, rowYs[5], rightX - rSubMidX, "Motor Vehicle No.", trans.vehicle)

                y = topBoxY + topBoxH
            }

            // Item Table Header
            val thH = 22f
            canvas.drawRect(leftX, y, rightX, y + thH, borderP)
            tCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, y, cx, y + thH, thinP) }
            canvas.drawText("Sl", (cSl + cDesc) / 2f, y + 9.5f, tblHdrC)
            canvas.drawText("No.", (cSl + cDesc) / 2f, y + 18f, tblHdrC)
            canvas.drawText("Description of Goods", (cDesc + cHsn) / 2f, y + 13.5f, tblHdrC)
            canvas.drawText("HSN/SAC", (cHsn + cQty) / 2f, y + 13.5f, tblHdrC)
            canvas.drawText("Quantity", (cQty + cRate) / 2f, y + 13.5f, tblHdrC)
            canvas.drawText("Rate", (cRate + cPer) / 2f, y + 13.5f, tblHdrC)
            canvas.drawText("per", (cPer + cAmt) / 2f, y + 13.5f, tblHdrC)
            canvas.drawText("Amount", (cAmt + rightX) / 2f, y + 13.5f, tblHdrC)
            return y + thH
        }

        fun drawTallyBottomSections(canvas: Canvas, topY: Float) {
            var y = topY
            // 1. Amount Chargeable (in words) + E. & O.E
            canvas.drawRect(leftX, y, rightX, y + amtWordsH, borderP)
            canvas.drawText("Amount Chargeable (in words)", leftX + 5f, y + 9.5f, smallP)
            canvas.drawText("E. & O.E", rightX - 6f - smallItalicP.measureText("E. & O.E"), y + 9.5f, smallItalicP)
            val amtWords = amountToIndianWordsExact(txn.total, useIndianRupeesPrefix = true, lowercaseOnly = false, international = ps.amountInWordsFormat == "International")
            canvas.drawText(wrapTextToWidth(amtWords, bodyBoldP, contentW - 12f, maxLines = 1).firstOrNull().orEmpty(), leftX + 5f, y + 22f, bodyBoldP)
            y += amtWordsH

            // 2. HSN/SAC Summary Table
            if (showTallyHsn) {
                val hTop = y
                val hh = 24f
                canvas.drawRect(leftX, hTop, rightX, hTop + hsnTableH, borderP)
                val hx0 = leftX
                val hx1 = hx0 + 188f // HSN/SAC wide like Tally
                if (txn.isInterState) {
                    val hx2 = hx1 + 92f  // Taxable Value
                    val hx3 = hx2 + 56f  // IGST Rate
                    val hx4 = hx3 + 115f // IGST Amt
                    listOf(hx1, hx2, hx4).forEach { canvas.drawLine(it, hTop, it, hTop + hsnTableH, thinP) }
                    canvas.drawLine(hx2, hTop + 12f, hx4, hTop + 12f, thinP)
                    canvas.drawLine(hx3, hTop + 12f, hx3, hTop + hsnTableH, thinP)
                    canvas.drawLine(leftX, hTop + hh, rightX, hTop + hh, thinP)

                    canvas.drawText("HSN/SAC", (hx0 + hx1) / 2f, hTop + 15f, tblHdrC)
                    canvas.drawText("Taxable", (hx1 + hx2) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Value", (hx1 + hx2) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("IGST", (hx2 + hx4) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Rate", (hx2 + hx3) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("Amount", (hx3 + hx4) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("Total", (hx4 + rightX) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Tax Amount", (hx4 + rightX) / 2f, hTop + 20f, tblHdrC)

                    var ry = hTop + hh
                    hsnRows.forEach { hRow ->
                        canvas.drawLine(leftX, ry + 14f, rightX, ry + 14f, thinP)
                        canvas.drawText(hRow.label.take(16), hx0 + 5f, ry + 10f, bodyP)
                        canvas.drawText(if (hRow.taxable != null) formatIndianNumber(hRow.taxable, 2) else "-", hx2 - 4f, ry + 10f, cellR)
                        canvas.drawText(if (hRow.ratePct != null) formatGstRateClean(hRow.ratePct) else "-", (hx2 + hx3) / 2f, ry + 10f, cellC)
                        canvas.drawText(formatIndianNumber(hRow.tax, 2), hx4 - 4f, ry + 10f, cellR)
                        canvas.drawText(formatIndianNumber(hRow.tax, 2), rightX - 4f, ry + 10f, cellR)
                        ry += 14f
                    }
                    canvas.drawText("Total", hx1 - 5f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(AccountingEngine.round2(taxBd.netTaxable), 2), hx2 - 4f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2), hx4 - 4f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2), rightX - 4f, ry + 10.5f, cellBoldR)
                } else {
                    val hx2 = hx1 + 68f  // Taxable Value
                    val hx3 = hx2 + 44f  // CGST Rate
                    val hx4 = hx3 + 64f  // CGST Amt
                    val hx5 = hx4 + 44f  // SGST Rate
                    val hx6 = hx5 + 64f  // SGST Amt -> Total Tax ends 571 (75pt)
                    listOf(hx1, hx2, hx4, hx6).forEach { canvas.drawLine(it, hTop, it, hTop + hsnTableH, thinP) }
                    canvas.drawLine(hx2, hTop + 12f, hx6, hTop + 12f, thinP)
                    canvas.drawLine(hx3, hTop + 12f, hx3, hTop + hsnTableH, thinP)
                    canvas.drawLine(hx5, hTop + 12f, hx5, hTop + hsnTableH, thinP)
                    canvas.drawLine(leftX, hTop + hh, rightX, hTop + hh, thinP)

                    canvas.drawText("HSN/SAC", (hx0 + hx1) / 2f, hTop + 15f, tblHdrC)
                    canvas.drawText("Taxable", (hx1 + hx2) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Value", (hx1 + hx2) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("CGST", (hx2 + hx4) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Rate", (hx2 + hx3) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("Amount", (hx3 + hx4) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("SGST/UTGST", (hx4 + hx6) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Rate", (hx4 + hx5) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("Amount", (hx5 + hx6) / 2f, hTop + 20f, tblHdrC)
                    canvas.drawText("Total", (hx6 + rightX) / 2f, hTop + 9.5f, tblHdrC)
                    canvas.drawText("Tax Amount", (hx6 + rightX) / 2f, hTop + 20f, tblHdrC)

                    var ry = hTop + hh
                    hsnRows.forEach { hRow ->
                        val gTax = hRow.tax
                        val (tRowC, tRowS) = AccountingEngine.splitCgstSgst(gTax)
                        val halfRate = if (hRow.ratePct != null) formatGstRateClean(hRow.ratePct / 2.0) else "-"
                        canvas.drawLine(leftX, ry + 14f, rightX, ry + 14f, thinP)
                        canvas.drawText(hRow.label.take(16), hx0 + 5f, ry + 10f, bodyP)
                        canvas.drawText(if (hRow.taxable != null) formatIndianNumber(hRow.taxable, 2) else "-", hx2 - 4f, ry + 10f, cellR)
                        canvas.drawText(halfRate, (hx2 + hx3) / 2f, ry + 10f, cellC)
                        canvas.drawText(formatIndianNumber(tRowC, 2), hx4 - 4f, ry + 10f, cellR)
                        canvas.drawText(halfRate, (hx4 + hx5) / 2f, ry + 10f, cellC)
                        canvas.drawText(formatIndianNumber(tRowS, 2), hx6 - 4f, ry + 10f, cellR)
                        canvas.drawText(formatIndianNumber(gTax, 2), rightX - 4f, ry + 10f, cellR)
                        ry += 14f
                    }
                    val (totCTally, totSTally) = AccountingEngine.splitCgstSgst(taxBd.netTax)
                    canvas.drawText("Total", hx1 - 5f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(AccountingEngine.round2(taxBd.netTaxable), 2), hx2 - 4f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(totCTally, 2), hx4 - 4f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(totSTally, 2), hx6 - 4f, ry + 10.5f, cellBoldR)
                    canvas.drawText(formatIndianNumber(AccountingEngine.round2(taxBd.netTax), 2), rightX - 4f, ry + 10.5f, cellBoldR)
                }
                y = hTop + hsnTableH
            }

            // 3. Tax Amount (in words)
            canvas.drawRect(leftX, y, rightX, y + taxWordsH, borderP)
            canvas.drawText("Tax Amount (in words)  :", leftX + 5f, y + 12f, smallP)
            taxWordsLines.forEachIndexed { idx, ln ->
                canvas.drawText(ln, leftX + 102f, y + 12f + idx * 10.5f, bodyBoldP)
            }
            y += taxWordsH

            // 4. Declaration (left) | for Firm + Sign (right)
            canvas.drawRect(leftX, y, rightX, y + declSignH, borderP)
            canvas.drawLine(declSplitX, y, declSplitX, y + declSignH, thinP)

            canvas.drawText("Declaration", leftX + 5f, y + 12f, smallP)
            canvas.drawLine(leftX + 5f, y + 13.5f, leftX + 44f, y + 13.5f, underLineP)
            var dy = y + 24f
            declLines.forEach { ln ->
                canvas.drawText(ln, leftX + 5f, dy, smallP)
                dy += 10.5f
            }
            if (tallyExtra.isNotBlank()) {
                dy += 2f
                canvas.drawText(wrapTextToWidth(tallyExtra, smallP, (declSplitX - leftX) - 10f, maxLines = 1).firstOrNull().orEmpty(), leftX + 5f, dy, smallP)
                dy += 10.5f
            }
            if (hasTallyHandover) {
                val hParts = buildList {
                    if (ps.printReceivedBy) add("Recv by: _________")
                    if (ps.printDeliveredBy) add("Del by: _________")
                    if (ps.printAcknowledgement) add("Ack: Goods ok")
                }.joinToString("  ")
                dy += 1.5f
                canvas.drawText(hParts, leftX + 5f, dy, smallP)
            }
            if (tallyBottomBankLines.isNotEmpty()) {
                var byB = y + declSignH - 6f - (tallyBottomBankLines.size - 1) * 10.0f
                tallyBottomBankLines.forEach { ln ->
                    canvas.drawText(ln, leftX + 5f, byB, smallP)
                    byB += 10.0f
                }
            }

            val forText = "for ${firm.name}"
            val forRightP = Paint(smallBoldP).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText(wrapTextToWidth(forText, smallBoldP, (rightX - declSplitX) - 10f, maxLines = 1).firstOrNull().orEmpty(), rightX - 6f, y + 13f, forRightP)
            if (includeBankAndSign && signBmp != null) {
                drawBitmapFit(canvas, signBmp, declSplitX + 40f, y + 18f, (rightX - declSplitX) - 80f, declSignH - 34f, centerH = true, centerV = true)
            }
            val authRightP = Paint(bodyP).apply { textAlign = Paint.Align.RIGHT }
            if (ps.printSignatureText) canvas.drawText(ps.customSignatureText.ifBlank { "Authorised Signatory" }, rightX - 6f, y + declSignH - 7f, authRightP)
        }

        // Paginate using exact measured heights & pre-compute overflow summary page for accurate Page X of Y
        val tallyTableTotRowH = 16.5f
        val extraRowsH = if (extraTblRows.isNotEmpty()) (8f + extraTblRows.size * 12.5f) else 0f
        var pageNum = 0
        copyLabels.forEach { copyLbl ->
            val pagesOfRows = mutableListOf<MutableList<TRow>>()
            var curList = mutableListOf<TRow>()
            var estY = tallyPage1ItemsTopY + 3f
            prepRows.forEach { tr ->
                if (curList.isNotEmpty() && estY + tr.h > outerBottomY - 14f) {
                    pagesOfRows.add(curList)
                    curList = mutableListOf()
                    estY = tallyContItemsTopY + 3f
                }
                curList.add(tr)
                estY += tr.h
            }
            pagesOfRows.add(curList)
            val yLastStart = (if (pagesOfRows.size == 1) tallyPage1ItemsTopY else tallyContItemsTopY) + 3f
            val yLastRowsH = pagesOfRows.last().sumOf { it.h.toDouble() }.toFloat()
            val yAppendBottomPage = (yLastStart + yLastRowsH + extraRowsH + tallyTableTotRowH + belowTableH) > (outerBottomY + 6f)
            val totalCopyPages = pagesOfRows.size + (if (yAppendBottomPage) 1 else 0)

            pagesOfRows.forEachIndexed { idx, rowsOnPage ->
                pageNum += 1
                val isLastPage = idx == pagesOfRows.lastIndex
                val (page, canvas) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                val itemsTopY = drawTallyHeader(canvas, copyLbl, isCont = idx > 0)
                var cy = itemsTopY + 3f

                rowsOnPage.forEach { tr ->
                    val l = tr.line
                    val taxableUnit = if (l.qty > 0.0) l.taxable / l.qty else l.rate
                    val rBase = cy + 9.5f
                    canvas.drawText("${tr.sl}", (cSl + cDesc) / 2f, rBase, cellC)
                    tr.nameL.forEachIndexed { i, t -> canvas.drawText(t, cDesc + 4f, rBase + i * 10.0f, bodyBoldP) }
                    var dY = rBase + tr.nameL.size * 10.0f - 0.8f
                    tr.descL.forEach { t -> canvas.drawText(t, cDesc + 6f, dY, smallP); dY += 8.6f }
                    canvas.drawText(l.hsn.ifBlank { "-" }.take(10), (cHsn + cQty) / 2f, rBase, cellC)
                    val qStr = "${formatIndianNumber(l.qty, 2, true)} ${l.unit}".trim()
                    canvas.drawText(qStr, cRate - 4f, rBase, cellBoldR)
                    canvas.drawText(formatIndianNumber(taxableUnit, 2), cPer - 4f, rBase, cellR)
                    canvas.drawText(l.unit.take(6), (cPer + cAmt) / 2f, rBase, cellC)
                    canvas.drawText(formatIndianNumber(l.taxable, 2), rightX - 5f, rBase, cellBoldR)
                    cy += tr.h
                }

                // Draw tax/discount/roundOff rows inside table on last page
                if (isLastPage && extraTblRows.isNotEmpty()) {
                    cy += 8f
                    extraTblRows.forEach { (lbl, amt) ->
                        canvas.drawText(lbl, cHsn - 10f, cy + 8.5f, taxLblP)
                        canvas.drawText(formatIndianNumber(amt, 2), rightX - 5f, cy + 8.5f, cellBoldR)
                        cy += 12.5f
                    }
                }

                val tableTotRowH = 16.5f
                val desiredTableBottom = if (isLastPage && (fitSinglePage || ps.expandTableFullPage)) {
                    val roomBottom = outerBottomY - belowTableH
                    if (cy + tableTotRowH <= roomBottom) roomBottom - tableTotRowH else cy + 6f
                } else if (!isLastPage) outerBottomY - 12f else cy + 8f
                val finalTableBottom = desiredTableBottom.coerceAtLeast(cy)
                canvas.drawRect(leftX, itemsTopY, rightX, finalTableBottom, borderP)
                tCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, itemsTopY, cx, finalTableBottom, thinP) }

                if (isLastPage) {
                    canvas.drawRect(leftX, finalTableBottom, rightX, finalTableBottom + tableTotRowH, borderP)
                    tCols.drop(1).dropLast(1).forEach { cx -> canvas.drawLine(cx, finalTableBottom, cx, finalTableBottom + tableTotRowH, thinP) }
                    val tb = finalTableBottom + 11.2f
                    canvas.drawText("Total", cHsn - 8f, tb, Paint(bodyP).apply { textAlign = Paint.Align.RIGHT })
                    if (ps.showTotalItemQty) {
                        val totQtyLabel = "${formatIndianNumber(totalQty, 2, true, grp)}${if (commonUnit.isNotBlank()) " $commonUnit" else ""}"
                        canvas.drawText(totQtyLabel, cRate - 4f, tb, cellBoldR)
                    }
                    if (!hideAmt) canvas.drawText("$cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, grp)}", rightX - 5f, tb, cellBoldR)

                    val belowStart = finalTableBottom + tableTotRowH
                    if (!yAppendBottomPage && belowStart + belowTableH <= outerBottomY + 8f) {
                        drawTallyBottomSections(canvas, belowStart)
                    } else {
                        val midFootStr = if (SHOW_INVOICE_APP_BRANDING) "This is a Computer Generated Invoice  •  Generated by Salab Accounting" else "This is a Computer Generated Invoice"
                        canvas.drawText(midFootStr, (leftX + rightX) / 2f, pageH - 18f, footCenterP)
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLblMid = "Page ${idx + 1} of $totalCopyPages"
                            canvas.drawText(pgLblMid, rightX - smallP.measureText(pgLblMid), pageH - 18f, smallP)
                        }
                        endScaledInvoicePage(pdf, page)
                        pageNum += 1
                        val (p2, c2) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                        val nextY = drawTallyHeader(c2, copyLbl, isCont = true)
                        drawTallyBottomSections(c2, nextY + 6f)
                        c2.drawText(midFootStr, (leftX + rightX) / 2f, pageH - 18f, footCenterP)
                        if (ps.printPageNumbers || totalCopyPages > 1) {
                            val pgLbl2 = "Page $totalCopyPages of $totalCopyPages"
                            c2.drawText(pgLbl2, rightX - smallP.measureText(pgLbl2), pageH - 18f, smallP)
                        }
                        endScaledInvoicePage(pdf, p2)
                        return@forEachIndexed
                    }
                }

                val footStr = if (SHOW_INVOICE_APP_BRANDING) "This is a Computer Generated Invoice  •  Generated by Salab Accounting" else "This is a Computer Generated Invoice"
                canvas.drawText(footStr, (leftX + rightX) / 2f, pageH - 18f, footCenterP)
                if (ps.printPageNumbers || totalCopyPages > 1) {
                    val pgLbl = "Page ${idx + 1} of $totalCopyPages"
                    canvas.drawText(pgLbl, rightX - smallP.measureText(pgLbl), pageH - 18f, smallP)
                }
                endScaledInvoicePage(pdf, page)
            }
        }

        val file = File(context.cacheDir, sanitizePdfFileName("", txn.type, txn.no))
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
        } catch (e: Exception) {
            showToastSafe(context, "Invoice PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdf.close() } catch (_: Exception) {}
        }
    }

    private fun generateClassicInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean = true,
        shipAddr: String = "",
        template: String = "Classic",
        printingBank: BankEntity? = null,
        fitSinglePage: Boolean = true,
        party: PartyEntity? = null
    ) {
        val pdf = PdfDocument()
        val accentColor = Color.BLACK
        val headerBgColor = Color.parseColor("#EAEAEA")
        val softGrayBg = Color.parseColor("#F2F2F2")

        val meta = parseTxnMeta(txn.note, if (txn.isInterState) "" else firm.state)
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = parseBillLines(txn.itemsJson)

        val ps = AppPrefs.getInvoicePrintSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val copyLabels = resolveInvoiceCopyTokens(txn.note, ps).map { c ->
            when {
                c.equals("Original", true) -> "ORIGINAL FOR RECIPIENT"
                c.equals("Duplicate", true) -> "DUPLICATE FOR TRANSPORTER"
                c.equals("Triplicate", true) -> "TRIPLICATE FOR SUPPLIER"
                else -> c.uppercase(Locale.US)
            }
        }

        val pageW = 595f
        val pageH = 842f
        val leftX = 22f
        val rightX = 573f
        val contentW = rightX - leftX // 551f

        // Razor-sharp aligned column coordinates across 551pt A4 content width
        val colItemLeft = leftX + 4f        // 26
        val colItemMaxW = 198f              // ends at 224
        val colHsnLeft = 232f               // width ~48
        val colQtyRight = 340f              // width ~58 (right aligned)
        val colRateRight = 402f             // width ~58
        val colDiscRight = 444f             // width ~38
        val colGstRight = 486f              // width ~38
        val colTotalRight = rightX - 4f     // 569, width ~74
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val ptyCfg = AppPrefs.getPartySettings(context)
        val isComp = taxCfg.compositeScheme
        val logoBmp = if (ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
        val signBmp = if (includeBankAndSign && ps.includeBankAndSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null
        try {
        val pMeta = party?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()
        val classicBuyerGstin = resolvePdfPartyGstin(txn, party)
        val classicCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
        val partyContactLineText = buildList {
            if (ptyCfg.gstinEnabled && classicBuyerGstin.isNotBlank()) add("GSTIN: $classicBuyerGstin")
            buildPartyExtraPrintItems(party, pMeta, ptyCfg).forEach { (k, v) -> add("$k: $v") }
        }.joinToString("  |  ")

        val shipLineText = if ((ptyCfg.shippingAddressEnabled && shipAddr.isNotBlank()) || meta.stateOfSupply.isNotBlank()) {
            buildString {
                if (ptyCfg.shippingAddressEnabled && shipAddr.isNotBlank()) append("Ship To: ${shipAddr.replace("\n", " ").trim()}  ")
                if (meta.stateOfSupply.isNotBlank()) append("State of Supply: ${meta.stateOfSupply}")
            }.trim()
        } else ""

        val logisticsText = buildList {
            if (meta.poNumber.isNotBlank()) add("PO: ${meta.poNumber}${if (meta.poDate.isNotBlank()) " (${formatDateDashDdMmYyyy(meta.poDate)})" else ""}")
            if (meta.ewayBillNo.isNotBlank()) add("E-Way: ${meta.ewayBillNo}")
            if (trans.transportName.isNotBlank()) add("Trans: ${trans.transportName}")
            if (trans.vehicle.isNotBlank()) add("Veh: ${trans.vehicle}")
            if (hasTransportInfo(trans)) add("NAG: ${trans.nag.ifBlank { "1" }}")
            if (trans.deliveryLocation.isNotBlank()) add("Del: ${trans.deliveryLocation}")
            if (txn.dueDate.isNotBlank()) add("Due: ${txn.dueDate}")
            if (meta.reverseCharge && !isComp) add("RCM: YES")
        }.joinToString("  |  ")

        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val totalTaxable = taxBd.netTaxable
        val totalTax = taxBd.netTax
        val discFactor = taxBd.discFactor
        val hsnRows = buildHsnSummaryRows(lines, discFactor, taxBd.billTaxExtra, meta.billTaxPct)
        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val bIfsc = printingBank?.ifsc?.takeIf { it.isNotBlank() } ?: firm.ifsc
        val hasBankLine = includeBankAndSign && (bName.isNotBlank() || bAc.isNotBlank())
        val hasUpiLine = includeBankAndSign && firm.upi.isNotBlank()

        data class InvMetrics(
            val s: Float,
            val topY: Float,
            val footerY: Float,
            val titleP: Paint,
            val partyP: Paint,
            val boldP: Paint,
            val boldRightP: Paint,
            val textP: Paint,
            val textRightP: Paint,
            val descP: Paint,
            val smallP: Paint,
            val smallRightP: Paint,
            val lineP: Paint,
            val headerBgP: Paint,
            val softBgP: Paint,
            val tblBorderP: Paint,
            val logoBoxW: Float,
            val logoBoxH: Float,
            val signBoxW: Float,
            val signBoxH: Float,
            val itemLineH: Float,
            val descLineH: Float,
            val metaLineH: Float,
            val rowGap: Float,
            val tblHdrH: Float
        )

        fun metricsFor(scale: Float): InvMetrics {
            val baseTitle = if (template == "Compact") 16.0f else 18.5f
            val baseBody = if (template == "Compact") 9.0f else 9.6f
            val s = scale.coerceIn(0.45f, 1.0f)
            return InvMetrics(
                s = s,
                topY = 14f + 16f * s,
                footerY = pageH - (10f + 10f * s),
                titleP = Paint().apply { color = accentColor; textSize = baseTitle * s; typeface = pdfBoldTf; isAntiAlias = true },
                partyP = Paint().apply { color = Color.BLACK; textSize = (baseBody + 2.6f) * s; typeface = pdfBoldTf; isAntiAlias = true },
                boldP = Paint().apply { color = Color.BLACK; textSize = (baseBody + 0.6f) * s; typeface = pdfBoldTf; isAntiAlias = true },
                boldRightP = Paint().apply { color = Color.BLACK; textSize = (baseBody + 0.6f) * s; typeface = pdfBoldTf; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                textP = Paint().apply { color = Color.parseColor("#1A1A1A"); textSize = baseBody * s; isAntiAlias = true },
                textRightP = Paint().apply { color = Color.BLACK; textSize = baseBody * s; typeface = pdfBoldTf; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                descP = Paint().apply { color = Color.parseColor("#1A1A1A"); textSize = 8.1f * s; isAntiAlias = true },
                smallP = Paint().apply { color = Color.parseColor("#262626"); textSize = 8.0f * s; isAntiAlias = true },
                smallRightP = Paint().apply { color = Color.parseColor("#262626"); textSize = 8.0f * s; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                lineP = Paint().apply { color = Color.BLACK; strokeWidth = (1.1f * s).coerceAtLeast(0.65f) },
                headerBgP = Paint().apply { color = headerBgColor },
                softBgP = Paint().apply { color = softGrayBg },
                tblBorderP = Paint().apply { color = Color.parseColor("#222222"); strokeWidth = (0.65f * s).coerceAtLeast(0.45f) },
                logoBoxW = 46f * s,
                logoBoxH = 40f * s,
                signBoxW = 108f * s,
                signBoxH = 38f * s,
                itemLineH = 12.6f * s,
                descLineH = 10.6f * s,
                metaLineH = 10.2f * s,
                rowGap = 5.4f * s,
                tblHdrH = 20.5f * s
            )
        }

        data class PreparedLine(
            val line: BillLine,
            val nameLines: List<String>,
            val descLines: List<String>,
            val batchLine: String,
            val height: Float
        )

        fun prepareLines(m: InvMetrics): List<PreparedLine> {
            return lines.map { l ->
                val nameLines = wrapTextToWidth(l.name, m.boldP, colItemMaxW, maxLines = 2)
                val cleanDesc = l.description.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ")
                val cDescParts = mutableListOf<String>()
                if (cleanDesc.isNotBlank()) cDescParts.add(cleanDesc)
                if (ps.showColFreeQty && l.freeQty > 0.0) cDescParts.add(formatFreeQtyTag(l, ps.amountGrouping))
                val descLines = if (cDescParts.isNotEmpty()) wrapTextToWidth(cDescParts.joinToString(" | "), m.descP, colItemMaxW - 6f, maxLines = 2) else emptyList()
                val batchStr = buildString {
                    if (l.batchNo.isNotBlank()) append("Batch: ${l.batchNo}")
                    if (l.batchNo.isNotBlank() && l.mfgDate.isNotBlank()) append("  |  ")
                    if (l.mfgDate.isNotBlank()) append("Mfg: ${l.mfgDate}")
                }
                val h = (nameLines.size * m.itemLineH) +
                    (descLines.size * m.descLineH) +
                    (if (batchStr.isNotBlank()) m.metaLineH else 0f) +
                    m.rowGap
                PreparedLine(l, nameLines, descLines, batchStr, h)
            }
        }

        fun measureHeaderHeight(m: InvMetrics): Float {
            var h = 0f
            val firmBlockStart = h
            h += 15f * m.s // firm name line
            if (firm.addr.isNotBlank()) h += 11f * m.s
            if (firm.gstin.isNotBlank() || firm.phone.isNotBlank()) h += 11f * m.s
            if (logoBmp != null && (h - firmBlockStart) < m.logoBoxH + 2f * m.s) {
                h = firmBlockStart + m.logoBoxH + 2f * m.s
            }
            h += 5f * m.s // divider gap
            h += 15.0f * m.s // Bill To (BIG party name) / Bill No line
            if (partyContactLineText.isNotBlank()) h += wrapTextToWidth(partyContactLineText, m.smallP, contentW, maxLines = 2).size * (10.2f * m.s)
            if (shipLineText.isNotBlank()) h += wrapTextToWidth(shipLineText, m.smallP, contentW, maxLines = 2).size * (10.5f * m.s)
            if (logisticsText.isNotBlank()) h += wrapTextToWidth(logisticsText, m.smallP, contentW, maxLines = 3).size * (10.5f * m.s)
            h += 5f * m.s // space before table header
            h += m.tblHdrH
            h += 4f * m.s // breathing gap before first item
            return h
        }

        fun measureSummaryAndFooterHeight(m: InvMetrics): Float {
            var h = 11.5f * m.s // divider + Payment Mode / Taxable row
            h += 11.2f * m.s
            if (!isComp && taxCfg.gstEnabled) h += 11.2f * m.s // IGST or CGST+SGST
            if (meta.billDiscAmt > 0.0) h += 11f * m.s
            if (!isComp && taxCfg.gstEnabled && taxBd.billTaxExtra > 0.009) h += 11f * m.s
            if (txn.extraCharge != 0.0) h += 11f * m.s
            if (meta.tcsAmt > 0.009) h += 11f * m.s
            if (meta.tdsAmt > 0.009) h += 11f * m.s
            if (txn.roundOff != 0.0) h += 11f * m.s
            h += 12.5f * m.s // Grand Total
            val hasPayOrSaveLine = ps.showReceivedAmount || ps.showBalanceAmount ||
                (ps.showPartyCurrentBalance && party != null) ||
                (ps.showYouSaved && (lines.sumOf { it.discountAmt } + meta.billDiscAmt) > 0.01)
            if (hasPayOrSaveLine) h += 12f * m.s
            h += 11f * m.s // Amount in words
            if (ps.showTaxDetails && taxCfg.gstEnabled && !isComp && hsnRows.isNotEmpty()) {
                h += 12f * m.s + 8.5f * m.s + hsnRows.size * (10.2f * m.s) + 3f * m.s
            }
            if (meta.addField1.isNotBlank() || meta.addField2.isNotBlank()) h += 10.5f * m.s
            if (ps.printDescription && classicCleanNote.isNotBlank()) h += wrapTextToWidth("Note: $classicCleanNote", m.smallP, contentW, maxLines = 2).size * (10.5f * m.s) + 1f * m.s
            if (ps.printTermsAndConditions && ts.termsAndConditionsEnabled && ts.termsText.isNotBlank()) h += wrapTextToWidth("Terms: ${ts.termsText.replace("\n", " | ")}", m.smallP, contentW - 140f, maxLines = 3).size * (10.2f * m.s)
            if (ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement) h += 10f * m.s
            if (includeBankAndSign) {
                val leftBankH = (if (hasBankLine) 11.5f * m.s else 0f) + (if (hasUpiLine) 11f * m.s else 0f)
                val rightSignH = (if (signBmp != null) m.signBoxH + 2f * m.s else 18f * m.s) + 12f * m.s
                h += 4f * m.s + max(leftBankH, rightSignH)
            }
            h += 18f * m.s // bottom footer clearance
            return h
        }

        // Compute optimal uniform scale factor so 1 invoice copy fits cleanly on ONE A4 page!
        val chosenScale: Float
        val useSinglePageMode: Boolean
        if (!fitSinglePage) {
            chosenScale = 1.0f
            useSinglePageMode = false
        } else {
            var bestScale = 0.46f
            var foundFit = false
            // Test downward in fine 0.02 steps for crispest largest legible typography
            var cand = 1.0f
            while (cand >= 0.46f) {
                val m = metricsFor(cand)
                val availH = m.footerY - m.topY
                val reqH = measureHeaderHeight(m) + prepareLines(m).sumOf { it.height.toDouble() }.toFloat() + measureSummaryAndFooterHeight(m)
                if (reqH <= availH) {
                    bestScale = cand
                    foundFit = true
                    break
                }
                cand -= 0.02f
            }
            chosenScale = if (foundFit) bestScale else 0.56f
            useSinglePageMode = foundFit
        }

        val m = metricsFor(chosenScale)
        val prepLines = prepareLines(m)
        val maxItemsEndY = m.footerY - measureSummaryAndFooterHeight(m) + 16f * m.s
        var pageNum = 0

        fun drawHeader(canvas: Canvas, copyLabel: String, pageLabel: String): Float {
            var y = m.topY
            val blockStartTop = y - 12f * m.s
            val textX = if (logoBmp != null) {
                drawBitmapFit(canvas, logoBmp, leftX, blockStartTop, m.logoBoxW, m.logoBoxH, centerH = true, centerV = true)
                leftX + m.logoBoxW + 8f * m.s
            } else leftX
            val titleMaxW = (rightX - textX) - 142f * m.s
            val firmTitle = wrapTextToWidth(firm.name.uppercase(), m.titleP, titleMaxW.coerceAtLeast(150f), maxLines = 1).firstOrNull() ?: firm.name.uppercase()
            canvas.drawText(firmTitle, textX, y, m.titleP)
            canvas.drawText(pageLabel, rightX, y - 2f * m.s, m.boldRightP)
            if (ps.printOriginalDuplicate) canvas.drawText(copyLabel, rightX, y + 9f * m.s, m.smallRightP)
            y += 13f * m.s
            if (firm.addr.isNotBlank()) {
                val addrLine = wrapTextToWidth(firm.addr.replace("\n", " "), m.textP, titleMaxW + 10f, maxLines = 1).firstOrNull() ?: ""
                canvas.drawText(addrLine, textX, y, m.textP)
                y += 10.8f * m.s
            }
            if (firm.gstin.isNotBlank() || firm.phone.isNotBlank()) {
                val metaFirm = buildList {
                    if (ps.printGstinOnSale && firm.gstin.isNotBlank()) add("GSTIN: ${firm.gstin}")
                    if (ps.printPhone && firm.phone.isNotBlank()) add("Ph: ${firm.phone}")
                    if (ps.printEmail && firm.email.isNotBlank()) add("Email: ${firm.email}")
                    if (firm.state.isNotBlank()) add("State: ${firm.state}")
                }.joinToString("  |  ")
                canvas.drawText(wrapTextToWidth(metaFirm, m.textP, rightX - textX - 4f, maxLines = 1).firstOrNull() ?: metaFirm, textX, y, m.textP)
                y += 10.8f * m.s
            }
            val logoBottom = blockStartTop + m.logoBoxH + 2f * m.s
            if (logoBmp != null && y < logoBottom) y = logoBottom

            y += 2f * m.s
            canvas.drawLine(leftX, y, rightX, y, m.lineP)
            y += 11f * m.s

            val classicPartyDisp = meta.billingName.ifBlank { txn.partyName }.uppercase(Locale.US)
            val classicDateDisp = if (ts.addTimeOnTransactions && meta.txnTime.isNotBlank()) "${formatDateDashDdMmYyyy(txn.date)} ${meta.txnTime}" else formatDateDashDdMmYyyy(txn.date)
            canvas.drawText(wrapTextToWidth("Bill To: $classicPartyDisp", m.partyP, contentW * 0.62f, maxLines = 1).firstOrNull().orEmpty(), leftX, y + 1.5f * m.s, m.partyP)
            canvas.drawText("Bill No: ${txn.no.ifBlank { "-" }}   Date: $classicDateDisp", rightX, y + 1.0f * m.s, m.textRightP)
            y += 13.0f * m.s
            if (partyContactLineText.isNotBlank()) {
                wrapTextToWidth(partyContactLineText, m.smallP, contentW, maxLines = 2).forEach { ln ->
                    canvas.drawText(ln, leftX, y, m.smallP); y += 10.2f * m.s
                }
            }
            if (shipLineText.isNotBlank()) {
                wrapTextToWidth(shipLineText, m.smallP, contentW, maxLines = 2).forEach { ln ->
                    canvas.drawText(ln, leftX, y, m.smallP); y += 10.5f * m.s
                }
            }
            if (logisticsText.isNotBlank()) {
                wrapTextToWidth(logisticsText, m.smallP, contentW, maxLines = 3).forEach { ln ->
                    canvas.drawText(ln, leftX, y, m.smallP); y += 10.5f * m.s
                }
            }
            y += 2f * m.s

            // Column Header Bar
            canvas.drawRect(leftX, y, rightX, y + m.tblHdrH, m.headerBgP)
            val hdrBaseY = y + m.tblHdrH * 0.68f
            canvas.drawText("Item & Description", colItemLeft, hdrBaseY, m.boldP)
            canvas.drawText("HSN", colHsnLeft, hdrBaseY, m.boldP)
            canvas.drawText("Qty", colQtyRight, hdrBaseY, m.boldRightP)
            canvas.drawText("Rate", colRateRight, hdrBaseY, m.boldRightP)
            canvas.drawText("Disc", colDiscRight, hdrBaseY, m.boldRightP)
            canvas.drawText("GST%", colGstRight, hdrBaseY, m.boldRightP)
            canvas.drawText("Total", colTotalRight, hdrBaseY, m.boldRightP)
            return y + m.tblHdrH + 4f * m.s
        }

        fun drawTotalsAndFooter(canvas: Canvas, startY: Float, copyPageLabel: String) {
            val sumNeedH = measureSummaryAndFooterHeight(m)
            val bottomAnchorStart = m.footerY - sumNeedH - 4f * m.s
            var y = if (useSinglePageMode && (ps.expandTableFullPage || fitSinglePage) && bottomAnchorStart > startY) {
                canvas.drawRect(leftX, startY - 2f * m.s, rightX, bottomAnchorStart, m.tblBorderP)
                bottomAnchorStart
            } else startY + 2f * m.s
            canvas.drawLine(leftX, y, rightX, y, m.lineP)
            y += 11.5f * m.s

            canvas.drawText(wrapTextToWidth("Payment Mode: ${AccountingEngine.formatPayModeDisplay(txn, "Rs.")}", m.textP, (rightX - leftX) * 0.56f, maxLines = 1).firstOrNull().orEmpty(), leftX, y, m.textP)
            canvas.drawText("${if (discFactor < 0.9999) "Net Taxable (Post Disc)" else "Taxable Value"}: Rs. %.2f".format(totalTaxable), rightX, y, m.textRightP)
            y += 11.2f * m.s

            val classicLineGst = (totalTax - taxBd.billTaxExtra).coerceAtLeast(0.0)
            if (!isComp && taxCfg.gstEnabled) {
                if (txn.isInterState) {
                    canvas.drawText("IGST: Rs. %.2f".format(classicLineGst), rightX, y, m.textRightP)
                } else {
                    val (clCgst, clSgst) = AccountingEngine.splitCgstSgst(classicLineGst)
                    canvas.drawText("CGST: Rs. %.2f  |  SGST: Rs. %.2f".format(Locale.US, clCgst, clSgst), rightX, y, m.textRightP)
                }
                y += 11.2f * m.s
            }
            if (meta.billDiscAmt > 0.0) {
                canvas.drawText("Bill Discount (%.1f%%): -Rs. %.2f".format(meta.billDiscPct, meta.billDiscAmt), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (!isComp && taxCfg.gstEnabled && taxBd.billTaxExtra > 0.009) {
                canvas.drawText("Bill Tax (%.1f%%): Rs. %.2f".format(meta.billTaxPct, taxBd.billTaxExtra), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (txn.extraCharge != 0.0) {
                canvas.drawText("${meta.extraChargeLabel.ifBlank { "Packing / Freight" }}: Rs. %.2f".format(txn.extraCharge), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (meta.tcsAmt > 0.009) {
                canvas.drawText("TCS (%.2f%%): Rs. %.2f".format(meta.tcsPct, meta.tcsAmt), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (meta.tdsAmt > 0.009) {
                canvas.drawText("TDS (%.2f%%): -Rs. %.2f".format(meta.tdsPct, meta.tdsAmt), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (txn.roundOff != 0.0) {
                canvas.drawText("Round Off: Rs. %.2f".format(txn.roundOff), rightX, y, m.textRightP)
                y += 11f * m.s
            }

            canvas.drawText("Grand Total: Rs. %.2f".format(txn.total), rightX, y + 1f * m.s, m.boldRightP)
            y += 12.5f * m.s
            val payLineParts = buildList {
                if (ps.showReceivedAmount) add("Paid: Rs. %.2f".format(txn.paidAmt))
                if (ps.showBalanceAmount) add("Due: Rs. %.2f".format(txn.balDue))
                if (ps.showPartyCurrentBalance && party != null) add("Cur Bal: Rs. %.2f %s".format(kotlin.math.abs(party.bal), if (party.bal >= 0) "Dr" else "Cr"))
            }.joinToString("   |   ")
            val cSaved = lines.sumOf { it.discountAmt } + meta.billDiscAmt
            val drawSaved = ps.showYouSaved && cSaved > 0.01
            if (payLineParts.isNotBlank()) canvas.drawText(payLineParts, rightX, y, m.textRightP)
            if (drawSaved) canvas.drawText("You Saved: Rs. %.2f".format(cSaved), leftX, y, m.boldP)
            if (payLineParts.isNotBlank() || drawSaved) y += 12f * m.s

            val wordsLine = "Amount in Words: ${amountToIndianWords(txn.total)}"
            canvas.drawText(wrapTextToWidth(wordsLine, m.boldP, contentW, maxLines = 1).firstOrNull() ?: wordsLine, leftX, y, m.boldP)
            y += 11f * m.s

            if (ps.showTaxDetails && taxCfg.gstEnabled && !isComp && hsnRows.isNotEmpty()) {
                val hRowH = 12f * m.s
                canvas.drawRect(leftX, y, rightX, y + hRowH, m.softBgP)
                val hBase = y + hRowH * 0.72f
                canvas.drawText("HSN", leftX + 4f, hBase, m.smallP)
                canvas.drawText("Taxable", 200f, hBase, m.smallRightP)
                canvas.drawText("GST%", 268f, hBase, m.smallRightP)
                if (txn.isInterState) {
                    canvas.drawText("IGST", 390f, hBase, m.smallRightP)
                } else {
                    canvas.drawText("CGST", 345f, hBase, m.smallRightP)
                    canvas.drawText("SGST", 435f, hBase, m.smallRightP)
                }
                canvas.drawText("Total Tax", rightX - 4f, hBase, m.smallRightP)
                y += hRowH + 8.5f * m.s
                hsnRows.forEach { hRow ->
                    val grpTax = hRow.tax
                    canvas.drawText(hRow.label.take(14), leftX + 4f, y, m.smallP)
                    canvas.drawText(if (hRow.taxable != null) "%.2f".format(hRow.taxable) else "-", 200f, y, m.smallRightP)
                    canvas.drawText(if (hRow.ratePct != null) AccountingEngine.formatGstPct(hRow.ratePct) else "-", 268f, y, m.smallRightP)
                    if (txn.isInterState) {
                        canvas.drawText("%.2f".format(grpTax), 390f, y, m.smallRightP)
                    } else {
                        val (grpCgst, grpSgst) = AccountingEngine.splitCgstSgst(grpTax)
                        canvas.drawText("%.2f".format(Locale.US, grpCgst), 345f, y, m.smallRightP)
                        canvas.drawText("%.2f".format(Locale.US, grpSgst), 435f, y, m.smallRightP)
                    }
                    canvas.drawText("%.2f".format(grpTax), rightX - 4f, y, m.smallRightP)
                    y += 10.2f * m.s
                }
                y += 3f * m.s
            }

            if (meta.addField1.isNotBlank() || meta.addField2.isNotBlank()) {
                val afLine = listOfNotNull(
                    if (meta.addField1.isNotBlank()) "${ts.additionalField1Label}: ${meta.addField1}" else null,
                    if (meta.addField2.isNotBlank()) "${ts.additionalField2Label}: ${meta.addField2}" else null
                ).joinToString("  |  ")
                canvas.drawText(afLine, leftX, y + 2f * m.s, m.smallP)
                y += 10.5f * m.s
            }
            if (ps.printDescription && classicCleanNote.isNotBlank()) {
                wrapTextToWidth("Note: $classicCleanNote", m.smallP, contentW, maxLines = 2).forEach { ln ->
                    canvas.drawText(ln, leftX, y + 2.5f * m.s, m.smallP); y += 10.5f * m.s
                }
            }
            if (ps.printTermsAndConditions && ts.termsAndConditionsEnabled && ts.termsText.isNotBlank()) {
                wrapTextToWidth("Terms: ${ts.termsText.replace("\n", " | ")}", m.smallP, contentW - 140f, maxLines = 3).forEach { ln ->
                    canvas.drawText(ln, leftX, y + 2.0f * m.s, m.smallP); y += 10.2f * m.s
                }
            }
            if (ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement) {
                val hStr = buildList {
                    if (ps.printReceivedBy) add("Recv by: _________")
                    if (ps.printDeliveredBy) add("Del by: _________")
                    if (ps.printAcknowledgement) add("Ack: Goods ok")
                }.joinToString("   ")
                canvas.drawText(hStr, leftX, y + 2f * m.s, m.smallP)
                y += 10f * m.s
            }

            // Pin Bank/UPI & Signature cleanly near bottom when room permits, else sit right below totals
            val signAreaHeight = (if (signBmp != null) m.signBoxH + 2f * m.s else 18f * m.s) + 12f * m.s
            val minSignTop = y + 4f * m.s
            val pinnedSignTop = (m.footerY - 14f * m.s) - signAreaHeight
            val signTop = if (pinnedSignTop > minSignTop) pinnedSignTop else minSignTop

            if (includeBankAndSign) {
                var bankY = signTop + signAreaHeight - 24f * m.s
                if (hasBankLine) {
                    val bText = "Bank: $bName  |  A/C: ${bAc.ifBlank { "-" }}  |  IFSC: ${bIfsc.ifBlank { "-" }}"
                    canvas.drawText(wrapTextToWidth(bText, m.smallP, contentW - 140f, maxLines = 1).firstOrNull() ?: bText, leftX, bankY, m.smallP)
                    bankY += 10.5f * m.s
                }
                if (hasUpiLine) {
                    canvas.drawText("UPI: ${firm.upi}".take(54), leftX, bankY, m.smallP)
                }
                if (signBmp != null) {
                    drawBitmapFit(canvas, signBmp, rightX - m.signBoxW, signTop, m.signBoxW, m.signBoxH, centerH = true, centerV = true)
                }
                canvas.drawText("Authorized Signatory", rightX, signTop + signAreaHeight - 2f * m.s, m.boldRightP)
            }

            canvas.drawLine(leftX, m.footerY - 8.5f * m.s, rightX, m.footerY - 8.5f * m.s, m.tblBorderP)
            val leftFoot = if (SHOW_INVOICE_APP_BRANDING) { if (useSinglePageMode && m.s < 0.99f) "Generated by Salab Accounting  •  Auto-Fit A4 (${(m.s * 100).toInt()}%)" else "Generated by Salab Accounting" } else "This is a Computer Generated Invoice"
            canvas.drawText(leftFoot, leftX, m.footerY, m.smallP)
            canvas.drawText(copyPageLabel, rightX, m.footerY, m.smallRightP)
        }

        copyLabels.forEach { copyLabel ->
            val headerTag = resolveInvoiceTitle(txn, ps, isComp).uppercase(Locale.US)
            var copyPageIdx = 1
            pageNum += 1
            var (page, canvas) = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
            var y = drawHeader(canvas, copyLabel, if (useSinglePageMode) headerTag else "$headerTag (P$copyPageIdx)")

            prepLines.forEach { pl ->
                if (!useSinglePageMode && y + pl.height > m.footerY - 22f * m.s) {
                    canvas.drawText("Continued on next page...", rightX, m.footerY, m.smallRightP)
                    if (SHOW_INVOICE_APP_BRANDING) canvas.drawText("Generated by Salab Accounting", leftX, m.footerY, m.smallP)
                    endScaledInvoicePage(pdf, page)
                    copyPageIdx += 1
                    pageNum += 1
                    val nextPair1 = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                    page = nextPair1.first; canvas = nextPair1.second
                    y = drawHeader(canvas, copyLabel, "$headerTag (P$copyPageIdx)")
                }

                val l = pl.line
                var rowY = y + m.itemLineH * 0.78f
                pl.nameLines.forEachIndexed { idx, nl ->
                    canvas.drawText(nl, colItemLeft, rowY + idx * m.itemLineH, m.boldP)
                }
                canvas.drawText(l.hsn.ifBlank { "-" }.take(10), colHsnLeft, rowY, m.smallP)
                canvas.drawText("${l.qty} ${l.unit}", colQtyRight, rowY, m.textRightP)
                canvas.drawText("%.2f".format(l.rate), colRateRight, rowY, m.textRightP)
                canvas.drawText(if (l.discountPct > 0) AccountingEngine.formatGstPct(l.discountPct) else "-", colDiscRight, rowY, m.textRightP)
                canvas.drawText(AccountingEngine.formatGstPct(l.gst), colGstRight, rowY, m.textRightP)
                canvas.drawText("%.2f".format(l.total), colTotalRight, rowY, m.textRightP)

                rowY += pl.nameLines.size * m.itemLineH
                pl.descLines.forEach { dl ->
                    canvas.drawText(dl, colItemLeft + 4f, rowY - 1.5f * m.s, m.descP)
                    rowY += m.descLineH
                }
                if (pl.batchLine.isNotBlank()) {
                    canvas.drawText(pl.batchLine.take(66), colItemLeft + 4f, rowY - 1.5f * m.s, m.smallP)
                }
                y += pl.height
                canvas.drawLine(leftX, y - m.rowGap * 0.35f, rightX, y - m.rowGap * 0.35f, m.tblBorderP)
            }

            if (!useSinglePageMode && y > maxItemsEndY) {
                canvas.drawText("Totals on next page...", rightX, m.footerY, m.smallRightP)
                if (SHOW_INVOICE_APP_BRANDING) canvas.drawText("Generated by Salab Accounting", leftX, m.footerY, m.smallP)
                endScaledInvoicePage(pdf, page)
                copyPageIdx += 1
                pageNum += 1
                val nextPair2 = beginScaledInvoicePage(pdf, pageNum, pageW, pageH, ps)
                page = nextPair2.first; canvas = nextPair2.second
                y = drawHeader(canvas, copyLabel, "$headerTag (P$copyPageIdx)")
            }

            val pageLbl = if (useSinglePageMode) "Page 1 of 1" else "Page $copyPageIdx"
            drawTotalsAndFooter(canvas, y, pageLbl)
            endScaledInvoicePage(pdf, page)
        }

        val file = File(context.cacheDir, sanitizePdfFileName("", txn.type, txn.no))
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
        } catch (e: Exception) {
            showToastSafe(context, "Invoice PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdf.close() } catch (_: Exception) {}
        }
    }

    fun generateThermalReceiptPdf(context: Context, firm: FirmEntity, txn: TxnEntity, printingBank: BankEntity? = null, party: PartyEntity? = null) {
        val meta = parseTxnMeta(txn.note, "")
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = parseBillLines(txn.itemsJson)

        val ps = AppPrefs.getInvoicePrintSettings(context)
        val gs = AppPrefs.getGeneralSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan
        val thScale = if (ps.thermalTextSize == "Large") 1.12f else 1.0f
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val ptyCfg = AppPrefs.getPartySettings(context)
        val isComp = taxCfg.compositeScheme
        val thLogo = if (ps.thermalPrintLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
        val thSign = if (ps.thermalPrintSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null
        var pdf: PdfDocument? = null
        try {
        val pMeta = party?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()
        val thBuyerGstin = resolvePdfPartyGstin(txn, party)
        val thCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
        val thShowPayMode = ps.printPaymentMode && (txn.payMode == "Split" || txn.payMode.isNotBlank())
        val thPartyExtras = buildList {
            if (ptyCfg.gstinEnabled && thBuyerGstin.isNotBlank()) add("GSTIN: $thBuyerGstin")
            buildPartyExtraPrintItems(party, pMeta, ptyCfg).forEach { (k, v) -> add("$k: $v") }
        }
        val width = if (ps.thermalPaperWidth == "58mm") 164 else 226
        val innerW = width - 20f
        val centerBold = Paint().apply { color = Color.BLACK; textSize = 11.8f * thScale; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val centerSmall = Paint().apply { color = Color.BLACK; textSize = 8.1f * thScale; textAlign = Paint.Align.CENTER; isAntiAlias = true }
        val leftBold = Paint().apply { color = Color.BLACK; textSize = 8.8f * thScale; typeface = pdfBoldTf; isAntiAlias = true }
        val partyBoldTh = Paint().apply { color = Color.BLACK; textSize = 10.0f * thScale; typeface = pdfBoldTf; isAntiAlias = true }
        val leftText = Paint().apply { color = Color.BLACK; textSize = 8.1f * thScale; isAntiAlias = true }
        val descText = Paint().apply { color = Color.parseColor("#1A1A1A"); textSize = 7.7f * thScale; isAntiAlias = true }
        val rightText = Paint().apply { color = Color.BLACK; textSize = 8.5f * thScale; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val linePaint = Paint().apply { color = Color.BLACK; strokeWidth = 1.0f }

        val thFirmWrapped = wrapTextToWidth(firm.name.uppercase(Locale.US), centerBold, innerW, maxLines = 2)
        val thAddrWrapped = if (ps.thermalPrintAddress && firm.addr.isNotBlank()) wrapTextToWidth(firm.addr.replace("\n", " "), centerSmall, innerW, maxLines = 3) else emptyList()
        val thPartyWrapped = wrapTextToWidth("Party: ${txn.partyName.uppercase(Locale.US)}", partyBoldTh, innerW, maxLines = 2)
        val thExtraLog = buildList {
            if (meta.stateOfSupply.isNotBlank()) add("State: ${meta.stateOfSupply.substringAfter("-", meta.stateOfSupply)}")
            if (meta.poNumber.isNotBlank()) add("PO: ${meta.poNumber}")
            if (meta.ewayBillNo.isNotBlank()) add("EWB: ${meta.ewayBillNo}")
            if (hasTransportInfo(trans)) {
                if (trans.transportName.isNotBlank()) add("Trans: ${trans.transportName}")
                val vn = buildList {
                    if (trans.vehicle.isNotBlank()) add("Veh: ${trans.vehicle}")
                    add("NAG: ${trans.nag.ifBlank { "1" }}")
                }.joinToString(" | ")
                add(vn)
                if (trans.deliveryLocation.isNotBlank()) add("Del: ${trans.deliveryLocation}")
            }
        }.flatMap { wrapTextToWidth(it, leftText, innerW, maxLines = 2) }
        val bNameTh = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAcTh = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val thBankWrapped = if (ps.thermalPrintBank && (bNameTh.isNotBlank() || bAcTh.isNotBlank())) wrapTextToWidth("$bNameTh | A/C:${bAcTh.ifBlank { "-" }}", centerSmall, innerW, maxLines = 2) else emptyList()
        val thTermsWrapped = if (ps.thermalPrintTerms && ts.termsText.isNotBlank()) wrapTextToWidth(ts.termsText.replace("\n", " "), centerSmall, innerW, maxLines = 3) else emptyList()
        val thNoteWrapped = if (thCleanNote.isNotBlank()) wrapTextToWidth(thCleanNote, leftText, innerW, maxLines = 2) else emptyList()

        val thItemMaxW = if (hideAmt) innerW else (innerW - 46f).coerceAtLeast(70f)
        val thPrepItems = lines.map { l ->
            val nW = wrapTextToWidth(l.name, leftBold, thItemMaxW, maxLines = 3)
            val dW = if (l.description.isNotBlank()) wrapTextToWidth(l.description.replace("\n", " "), descText, innerW - 4f, maxLines = 3) else emptyList()
            val bW = if (l.batchNo.isNotBlank() || l.mfgDate.isNotBlank()) wrapTextToWidth("Batch:${l.batchNo} Mfg:${l.mfgDate}".trim(), leftText, innerW - 4f, maxLines = 2) else emptyList()
            Triple(l, nW, dW to bW)
        }
        val thItemsHeight = thPrepItems.sumOf { (_, nW, db) -> (nW.size * 10.5 + db.first.size * 10.0 + db.second.size * 10.0 + 13.0) }.toInt()
        val extraLineCount = thPartyExtras.sumOf { wrapTextToWidth(it, leftText, innerW, maxLines = 2).size } + thExtraLog.size + thFirmWrapped.size + thAddrWrapped.size + thPartyWrapped.size + thBankWrapped.size + thTermsWrapped.size + thNoteWrapped.size
        val extraMediaH = (if (thLogo != null) 42 else 0) + (if (thSign != null) 38 else 0)
        val extraTaxLines = (if (meta.tcsAmt > 0.0) 11 else 0) + (if (meta.tdsAmt > 0.0) 11 else 0) + (if (meta.billDiscAmt > 0.0) 11 else 0) + (if (txn.extraCharge != 0.0) 11 else 0) + (if (meta.billTaxPct > 0.0) 11 else 0) + (if (thShowPayMode) 12 else 0)
        val height = (280 + extraMediaH + extraTaxLines + thItemsHeight + extraLineCount * 11).coerceAtLeast(330)
        val pdfDoc = PdfDocument()
        pdf = pdfDoc
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        var y = 16f
        if (thLogo != null) {
            drawBitmapFit(canvas, thLogo, (width - 42f) / 2f, y, 42f, 36f, centerH = true, centerV = true)
            y += 42f
        } else {
            y = 20f
        }
        thFirmWrapped.forEach { ln -> canvas.drawText(ln, width / 2f, y, centerBold); y += 13f }
        thAddrWrapped.forEach { ln -> canvas.drawText(ln, width / 2f, y, centerSmall); y += 10.5f }
        if (ps.thermalPrintGstin && firm.gstin.isNotBlank()) {
            canvas.drawText("GSTIN: ${firm.gstin}", width / 2f, y, centerSmall)
            y += 10.5f
        }
        if (ps.thermalPrintPhone && firm.phone.isNotBlank()) {
            canvas.drawText("Ph: ${firm.phone}", width / 2f, y, centerSmall)
            y += 10.5f
        }
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f

        canvas.drawText("${resolveInvoiceTitle(txn, ps, isComp)} #${txn.no}", 10f, y, leftBold)
        canvas.drawText(txn.date, width - 10f, y, rightText)
        y += 13f
        thPartyWrapped.forEach { ln -> canvas.drawText(ln, 10f, y, partyBoldTh); y += 11.5f }
        thPartyExtras.forEach { peLine ->
            wrapTextToWidth(peLine, leftText, innerW, maxLines = 2).forEach { ln ->
                canvas.drawText(ln, 10f, y, leftText); y += 10f
            }
        }
        thExtraLog.forEach { line ->
            canvas.drawText(line, 10f, y, leftText)
            y += 10f
        }
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f

        canvas.drawText("Item", 10f, y, leftBold)
        canvas.drawText("Amt", width - 10f, y, rightText)
        y += 11f

        thPrepItems.forEach { (l, nameWrapped, dbPair) ->
            val (descWrapped, batchWrapped) = dbPair
            if (!hideAmt) canvas.drawText("%.2f".format(Locale.US, l.total), width - 10f, y, rightText)
            nameWrapped.forEach { ln ->
                canvas.drawText(ln, 10f, y, leftBold)
                y += 10.5f
            }
            descWrapped.forEach { ln ->
                canvas.drawText(ln, 12f, y, descText)
                y += 10f
            }
            batchWrapped.forEach { ln ->
                canvas.drawText(ln, 12f, y, leftText)
                y += 10f
            }
            val freeS = formatFreeQtyTag(l, grouping = false, shortThermal = true)
            val sub = if (hideAmt) "${l.qty} ${l.unit}$freeS" else "${l.qty} ${l.unit}$freeS x ${"%.2f".format(Locale.US, l.rate)} (GST ${AccountingEngine.formatGstPct(l.gst)})"
            canvas.drawText(sub, 10f, y, leftText)
            y += 12f
        }

        val thTaxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val thLineGst = AccountingEngine.round2((thTaxBd.netTax - thTaxBd.billTaxExtra).coerceAtLeast(0.0))
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f
        if (!hideAmt && taxCfg.gstEnabled && !isComp && thLineGst > 0.005) {
            if (txn.isInterState) {
                canvas.drawText("IGST", 10f, y, leftText)
                canvas.drawText("%.2f".format(thLineGst), width - 10f, y, rightText)
                y += 11f
            } else {
                canvas.drawText("CGST + SGST", 10f, y, leftText)
                canvas.drawText("%.2f".format(thLineGst), width - 10f, y, rightText)
                y += 11f
            }
        }
        if (!hideAmt && meta.billDiscAmt > 0.0) {
            canvas.drawText("Bill Disc", 10f, y, leftText)
            canvas.drawText("-%.2f".format(meta.billDiscAmt), width - 10f, y, rightText)
            y += 11f
        }
        if (!hideAmt && taxCfg.gstEnabled && !isComp && thTaxBd.billTaxExtra > 0.009) {
            canvas.drawText("Bill Tax (${AccountingEngine.formatGstPct(meta.billTaxPct)})", 10f, y, leftText)
            canvas.drawText("%.2f".format(thTaxBd.billTaxExtra), width - 10f, y, rightText)
            y += 11f
        }
        if (!hideAmt && txn.extraCharge != 0.0) {
            canvas.drawText(meta.extraChargeLabel.ifBlank { "Freight/Pack" }.take(16), 10f, y, leftText)
            canvas.drawText("%.2f".format(txn.extraCharge), width - 10f, y, rightText)
            y += 11f
        }
        if (!hideAmt && meta.tcsAmt > 0.009) {
            canvas.drawText("TCS (${"%.2f".format(meta.tcsPct)}%)", 10f, y, leftText)
            canvas.drawText("%.2f".format(meta.tcsAmt), width - 10f, y, rightText)
            y += 11f
        }
        if (!hideAmt && meta.tdsAmt > 0.009) {
            canvas.drawText("TDS (${"%.2f".format(meta.tdsPct)}%)", 10f, y, leftText)
            canvas.drawText("-%.2f".format(meta.tdsAmt), width - 10f, y, rightText)
            y += 11f
        }
        if (!hideAmt && txn.roundOff != 0.0) {
            canvas.drawText("Round Off", 10f, y, leftText)
            canvas.drawText("%.2f".format(txn.roundOff), width - 10f, y, rightText)
            y += 11f
        }

        if (!hideAmt) {
            canvas.drawText("TOTAL", 10f, y + 2f, leftBold)
            canvas.drawText("$cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, ps.amountGrouping)}", width - 10f, y + 2f, rightText)
            y += 14f
            canvas.drawText("Paid: ${formatIndianNumber(txn.paidAmt, dec, !ps.amountWithDecimal, false)} | Due: ${formatIndianNumber(txn.balDue, dec, !ps.amountWithDecimal, false)}", 10f, y, leftText)
        }
        if (thShowPayMode) {
            y += 11f
            val modeLbl = AccountingEngine.formatPayModeDisplay(txn, cur, includeBankName = false)
            canvas.drawText("Mode: $modeLbl".take(if (width < 200) 26 else 38), 10f, y, leftText)
        }
        thNoteWrapped.forEach { ln ->
            y += 11f
            canvas.drawText(ln, 10f, y, leftText)
        }
        thBankWrapped.forEach { ln ->
            y += 11f
            canvas.drawText(ln, width / 2f, y, centerSmall)
        }
        thTermsWrapped.forEach { ln ->
            y += 10.5f
            canvas.drawText(ln, width / 2f, y, centerSmall)
        }
        if (thSign != null) {
            y += 8f
            drawBitmapFit(canvas, thSign, (width - 80f) / 2f, y, 80f, 26f, centerH = true, centerV = true)
            y += 30f
            canvas.drawText(ps.customSignatureText.ifBlank { "Authorized Signatory" }, width / 2f, y, centerSmall)
        }
        y += 16f
        canvas.drawText(ps.thermalFooterText.ifBlank { "Thank You! Visit Again" }, width / 2f, y, centerSmall)

        pdfDoc.finishPage(page)
        val file = File(context.cacheDir, sanitizePdfFileName("Thermal", txn.type, txn.no))
        FileOutputStream(file).use { pdfDoc.writeTo(it) }
        pdfDoc.close()
        shareFile(context, file, "application/pdf", "Share Thermal 80mm Receipt")
        } catch (e: Exception) {
            showToastSafe(context, "Thermal PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            thLogo?.takeIf { !it.isRecycled }?.recycle()
            thSign?.takeIf { !it.isRecycled }?.recycle()
            try { pdf?.close() } catch (_: Exception) {}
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

    private fun fmtRateCardNum(v: Double): String =
        if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

    private fun apparelSizeRank(s: String): Int? = when (s.trim().uppercase(Locale.US)) {
        "XXS", "2XS" -> 1
        "XS" -> 2
        "S", "SMALL" -> 3
        "M", "MEDIUM" -> 4
        "L", "LARGE" -> 5
        "XL" -> 6
        "XXL", "2XL" -> 7
        "XXXL", "3XL" -> 8
        "4XL" -> 9
        "5XL" -> 10
        "FREE", "FREE SIZE", "FS" -> 99
        else -> null
    }

    fun compareSizeNames(a: String, b: String): Int {
        val na = Regex("^(\\d+(?:\\.\\d+)?)").find(a.trim())?.value?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }
        val nb = Regex("^(\\d+(?:\\.\\d+)?)").find(b.trim())?.value?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }
        if (na != null && nb != null) {
            val c = na.compareTo(nb)
            return if (c != 0) c else a.compareTo(b, ignoreCase = true)
        }
        if (na != null) return -1
        if (nb != null) return 1
        val ra = apparelSizeRank(a)
        val rb = apparelSizeRank(b)
        if (ra != null && rb != null) return ra.compareTo(rb)
        if (ra != null) return -1
        if (rb != null) return 1
        return a.compareTo(b, ignoreCase = true)
    }

    fun derivePackingLabels(item: ItemEntity, meta: ItemExtraMeta): Pair<String, String> {
        val custom = meta.packingLabel?.trim().orEmpty()
        if (custom.isNotEmpty()) {
            return custom to custom
        }
        if (item.secUnit.isNotBlank() && item.conv > 0.0) {
            val convStr = fmtRateCardNum(item.conv)
            val u = item.unit.trim().replaceFirstChar { it.uppercase() }
            val su = item.secUnit.trim().replaceFirstChar { it.uppercase() }
            return if (item.name.contains("LOOSE", ignoreCase = true)) {
                "$convStr $su Poly Packing" to "$convStr $su Poly Pack"
            } else {
                "$convStr $su $u Packing" to "$convStr $su / $u"
            }
        }
        val fallback = item.unit.trim().ifBlank { "Unit" }
        return fallback to fallback
    }

    fun buildRateCardSections(
        context: Context,
        items: List<ItemEntity>,
        isWholesale: Boolean
    ): List<RateCardRangeSection> {
        if (items.isEmpty()) return emptyList()

        // First pass: count leading-word prefixes so smart auto-grouping works without bogus 1-item ranges
        val prefixCounts = mutableMapOf<String, Int>()
        val itemMetas = items.associate { it.id to AppPrefs.getItemMeta(context, it.id) }
        items.forEach { itm ->
            val meta = itemMetas[itm.id] ?: ItemExtraMeta()
            if (meta.rateRangeGroup.isNullOrBlank()) {
                val pfx = Regex("^[A-Za-z0-9]+").find(itm.name.trim())?.value?.uppercase(Locale.US).orEmpty()
                if (pfx.length >= 2) {
                    prefixCounts[pfx] = (prefixCounts[pfx] ?: 0) + 1
                }
            }
        }
        val hasAnyMultiPrefix = prefixCounts.values.any { it >= 2 }

        val groupedBlocks = linkedMapOf<String, MutableList<RateCardItemBlock>>()

        items.forEach { itm ->
            val meta = itemMetas[itm.id] ?: ItemExtraMeta()
            val (packHdr, packCell) = derivePackingLabels(itm, meta)
            val defaultRemark = meta.rateRemark?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (isWholesale || meta.saleTaxIncl) "GST Included" else if (itm.gst > 0.0) "GST ${fmtRateCardNum(itm.gst)}% Extra" else "Net Rate"

            val explicitRange = meta.rateRangeGroup?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US)
            val rangeKey = if (explicitRange != null) {
                explicitRange
            } else {
                val pfx = Regex("^[A-Za-z0-9]+").find(itm.name.trim())?.value?.uppercase(Locale.US).orEmpty()
                when {
                    pfx.isNotEmpty() && (prefixCounts[pfx] ?: 0) >= 2 -> "$pfx RANGE"
                    hasAnyMultiPrefix -> "OTHER ITEMS"
                    else -> "RATE LIST"
                }
            }

            val rawVariants = parseVariants(itm.variantsJson)
                .filterNot { it.name.trim().equals("Unassigned", ignoreCase = true) }
                .sortedWith { a, b -> compareSizeNames(a.name, b.name) }

            val rows: List<RateCardVariantRow> = if (rawVariants.isEmpty()) {
                val baseR = if (isWholesale && itm.wholeRate > 0.0) itm.wholeRate else itm.saleRate
                listOf(
                    RateCardVariantRow(
                        sizesLabel = "Standard",
                        rate = baseR,
                        packing = packCell,
                        remark = defaultRemark,
                        sizeNames = emptyList()
                    )
                )
            } else {
                // Group sizes having identical effective rate (rounded to paise) & remark
                val bucket = linkedMapOf<Pair<Long, String>, MutableList<String>>()
                val rateByKey = mutableMapOf<Pair<Long, String>, Double>()
                rawVariants.forEach { v ->
                    val effRate = if (isWholesale) {
                        when {
                            v.wholeRate > 0.0 -> v.wholeRate
                            v.rate > 0.0 -> v.rate
                            itm.wholeRate > 0.0 -> itm.wholeRate
                            else -> itm.saleRate
                        }
                    } else {
                        if (v.rate > 0.0) v.rate else itm.saleRate
                    }
                    val effRemark = v.remark?.trim()?.takeIf { it.isNotEmpty() } ?: defaultRemark
                    val key = (effRate * 100.0).roundToLong() to effRemark
                    bucket.getOrPut(key) { mutableListOf() }.add(v.name.trim())
                    rateByKey.putIfAbsent(key, effRate)
                }
                bucket.entries
                    .sortedWith(
                        compareBy<Map.Entry<Pair<Long, String>, MutableList<String>>> { it.key.first }
                            .thenComparator { e1, e2 ->
                                compareSizeNames(e1.value.firstOrNull().orEmpty(), e2.value.firstOrNull().orEmpty())
                            }
                    )
                    .map { (key, sNames) ->
                        RateCardVariantRow(
                            sizesLabel = sNames.joinToString(", "),
                            rate = rateByKey[key] ?: (key.first / 100.0),
                            packing = packCell,
                            remark = key.second,
                            sizeNames = sNames.toList()
                        )
                    }
            }

            val block = RateCardItemBlock(
                item = itm,
                heading = itm.name.trim().uppercase(Locale.US),
                packingHeader = packHdr,
                packingCell = packCell,
                rows = rows,
                rangeKey = rangeKey
            )
            groupedBlocks.getOrPut(rangeKey) { mutableListOf() }.add(block)
        }

        // Put "OTHER ITEMS" last for clean presentation
        val orderedEntries = groupedBlocks.entries.sortedBy { if (it.key == "OTHER ITEMS") 1 else 0 }
        return orderedEntries.mapIndexed { idx, entry ->
            RateCardRangeSection(
                index = idx + 1,
                title = entry.key,
                items = entry.value
            )
        }
    }

    fun generateRateCardPdf(context: Context, firm: FirmEntity, items: List<ItemEntity>, isWholesale: Boolean) {
        var logoBmp: Bitmap? = null
        var pdfDocRef: PdfDocument? = null
        try {
            val hiddenIds = com.salab.accounting.ui.AppPrefs.getRateCardHiddenItemIds(context, firm.id)
            val printableItems = items.filterNot { it.id in hiddenIds }
            val sections = buildRateCardSections(context, printableItems, isWholesale)
            val pageW = 595f
            val pageH = 842f
            val leftX = 30f
            val rightX = 565f
            val contentW = rightX - leftX // 535f
            val topMargin = 32f
            val footerY = pageH - 24f
            val maxBodyY = footerY - 18f

            // Exact column positions matching reference rate list (535pt content width)
            val colSizeX = leftX + 8f
            val colSizeMaxW = 148f
            val colRateRight = leftX + 224f
            val colPackX = leftX + 238f
            val colPackMaxW = 102f
            val colRemX = leftX + 348f
            val colRemMaxW = contentW - 356f

            val navyColor = Color.parseColor("#0F2942")
            val crimsonColor = Color.parseColor("#9F1239")
            val subBgColor = Color.parseColor("#F1F5F9")
            val calloutBgColor = Color.parseColor("#F8FAFC")
            val zebraBgColor = Color.parseColor("#FAFCFF")
            val borderColor = Color.parseColor("#CBD5E1")

            val navyFill = Paint().apply { color = navyColor; isAntiAlias = true }
            val crimsonFill = Paint().apply { color = crimsonColor; isAntiAlias = true }
            val subBgFill = Paint().apply { color = subBgColor }
            val calloutFill = Paint().apply { color = calloutBgColor; isAntiAlias = true }
            val zebraFill = Paint().apply { color = zebraBgColor }
            val borderStroke = Paint().apply { color = borderColor; strokeWidth = 0.65f; style = Paint.Style.STROKE }
            val hairline = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.6f }
            val navyRule = Paint().apply { color = navyColor; strokeWidth = 1.4f }

            val firmPaint = Paint().apply { color = navyColor; textSize = 18f; typeface = pdfBoldTf; isAntiAlias = true }
            val subtitlePaint = Paint().apply { color = crimsonColor; textSize = 9.0f; typeface = pdfBoldTf; isAntiAlias = true }
            val topRightBold = Paint().apply { color = navyColor; textSize = 8.2f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val topRightText = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.0f; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val calloutBold = Paint().apply { color = navyColor; textSize = 8.0f; typeface = pdfBoldTf; isAntiAlias = true }
            val calloutText = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.0f; isAntiAlias = true }
            val sectionPaint = Paint().apply { color = navyColor; textSize = 11.2f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHdrPaint = Paint().apply { color = Color.WHITE; textSize = 8.6f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHdrRight = Paint().apply { color = Color.WHITE; textSize = 8.6f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val itemNamePaint = Paint().apply { color = navyColor; textSize = 8.8f; typeface = pdfBoldTf; isAntiAlias = true }
            val itemPackPaint = Paint().apply { color = crimsonColor; textSize = 8.2f; isAntiAlias = true }
            val cellSizePaint = Paint().apply { color = Color.parseColor("#1E293B"); textSize = 8.6f; isAntiAlias = true }
            val cellRatePaint = Paint().apply { color = navyColor; textSize = 8.8f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val cellPackPaint = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.4f; isAntiAlias = true }
            val cellRemPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 8.2f; isAntiAlias = true }
            val footLeft = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; isAntiAlias = true }
            val footRight = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; textAlign = Paint.Align.RIGHT; isAntiAlias = true }

            val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())
            val taxStatusLine = if (isWholesale) "Tax Status: All Rates GST Included" else "Tax Status: Retail Price List"

            val distinctPacks = sections.flatMap { it.items }
                .map { it.packingHeader }
                .filter { it.isNotBlank() }
                .distinct()
                .take(3)

            // Flatten into renderable elements for exact 2-pass pagination & keep-together breaks
            data class RcItem(
                val kind: String, // "section", "tbl_hdr", "item_hdr", "row", "gap"
                val height: Float,
                val sectionTitle: String = "",
                val itemHeading: String = "",
                val itemPackHdr: String = "",
                val row: RateCardVariantRow? = null,
                val sizeLines: List<String> = emptyList(),
                val packLines: List<String> = emptyList(),
                val remLines: List<String> = emptyList(),
                val rowIndexInItem: Int = 0
            )

            val tblHdrH = 21f
            val secHdrH = 19f
            val itemHdrH = 20f
            val lineH = 10.6f
            val rowPadV = 4.6f

            fun buildRowRc(r: RateCardVariantRow, rIdx: Int): RcItem {
                val sL = wrapTextToWidth(r.sizesLabel, cellSizePaint, colSizeMaxW, maxLines = 3)
                val pL = wrapTextToWidth(r.packing, cellPackPaint, colPackMaxW, maxLines = 2)
                val mL = wrapTextToWidth(r.remark, cellRemPaint, colRemMaxW, maxLines = 2)
                val maxL = maxOf(sL.size, pL.size, mL.size, 1)
                return RcItem(
                    kind = "row",
                    height = maxL * lineH + rowPadV * 2f,
                    row = r,
                    sizeLines = sL,
                    packLines = pL,
                    remLines = mL,
                    rowIndexInItem = rIdx
                )
            }

            // First page header height calculation
            logoBmp = FirmMediaStore.loadBitmap(context, firm.id, "logo")
            val termsBody = buildString {
                if (isWholesale) append("All listed wholesale rates are inclusive of GST. ")
                else append("Retail selling prices as of $dateStr. ")
                if (distinctPacks.isNotEmpty()) {
                    append("Packing: ${distinctPacks.joinToString(" | ")}. ")
                }
                append("Same-rate sizes are grouped together; size-wise rate differences are shown in the remarks column.")
            }
            val calloutLines = wrapTextToWidth("Packing & Pricing Terms: $termsBody", calloutText, contentW - 34f, maxLines = 3)
            val calloutH = calloutLines.size * 10.8f + 12f
            val topHeaderH = maxOf(44f, 16f + (1 + distinctPacks.size.coerceAtMost(2)) * 11f)
            val firstPageStartY = topMargin + topHeaderH + 10f + calloutH + 14f
            val contPageStartY = topMargin + 22f

            // Two-pass pagination with keep-together rules
            val pages = mutableListOf<MutableList<RcItem>>()
            var curPage = mutableListOf<RcItem>()
            var curY = firstPageStartY

            fun startNewPage() {
                if (curPage.isNotEmpty()) pages.add(curPage)
                curPage = mutableListOf()
                curY = contPageStartY
            }

            if (sections.isEmpty()) {
                pages.add(curPage)
            } else {
                sections.forEach { sec ->
                    val firstItem = sec.items.firstOrNull()
                    val firstItemRows = firstItem?.rows?.mapIndexed { rIdx, r -> buildRowRc(r, rIdx) } ?: emptyList()
                    val minSecNeed = secHdrH + tblHdrH + (if (firstItem != null) itemHdrH + (firstItemRows.firstOrNull()?.height ?: 18f) else 0f)
                    if (curPage.isNotEmpty() && curY + minSecNeed > maxBodyY) {
                        startNewPage()
                    }
                    curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title}"))
                    curY += secHdrH
                    curPage.add(RcItem("tbl_hdr", tblHdrH))
                    curY += tblHdrH

                    sec.items.forEach { blk ->
                        val rowItems = blk.rows.mapIndexed { rIdx, r -> buildRowRc(r, rIdx) }
                        val keepCount = if (rowItems.size <= 4) rowItems.size else 2
                        val needForItem = itemHdrH + rowItems.take(keepCount).sumOf { it.height.toDouble() }.toFloat()
                        if (curY + needForItem > maxBodyY && curPage.any { it.kind == "row" }) {
                            startNewPage()
                            curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title} (Cont.)"))
                            curY += secHdrH
                            curPage.add(RcItem("tbl_hdr", tblHdrH))
                            curY += tblHdrH
                        }
                        curPage.add(RcItem("item_hdr", itemHdrH, itemHeading = blk.heading, itemPackHdr = blk.packingHeader))
                        curY += itemHdrH

                        rowItems.forEach { rItem ->
                            if (curY + rItem.height > maxBodyY) {
                                startNewPage()
                                curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title} (Cont.)"))
                                curY += secHdrH
                                curPage.add(RcItem("tbl_hdr", tblHdrH))
                                curY += tblHdrH
                                curPage.add(RcItem("item_hdr", itemHdrH, itemHeading = "${blk.heading} (Cont.)", itemPackHdr = blk.packingHeader))
                                curY += itemHdrH
                            }
                            curPage.add(rItem)
                            curY += rItem.height
                        }
                    }

                    // Breathing gap after each range section
                    if (curY + 12f <= maxBodyY) {
                        curPage.add(RcItem("gap", 12f))
                        curY += 12f
                    }
                }
                if (curPage.isNotEmpty() || pages.isEmpty()) pages.add(curPage)
            }

            val totalPages = pages.size
            val pdf = PdfDocument()
            pdfDocRef = pdf

            pages.forEachIndexed { pIdx, pItems ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pIdx + 1).create())
                val canvas = page.canvas
                var y = topMargin

                if (pIdx == 0) {
                    // Branded Header matching screenshot 1000179891.jpg
                    val titleLeftX = if (logoBmp != null) {
                        drawBitmapFit(canvas, logoBmp, leftX, y, 36f, 36f, centerH = true, centerV = true)
                        leftX + 44f
                    } else leftX
                    val firmTitle = wrapTextToWidth(firm.name.uppercase(Locale.US), firmPaint, 300f, maxLines = 1).firstOrNull() ?: firm.name.uppercase(Locale.US)
                    canvas.drawText(firmTitle, titleLeftX, y + 17f, firmPaint)
                    val subTitle = if (isWholesale) "WHOLESALE RATE LIST  •  DATE: $dateStr" else "RETAIL RATE LIST  •  DATE: $dateStr"
                    canvas.drawText(subTitle, titleLeftX, y + 31f, subtitlePaint)

                    // Right-side Tax Status + Packing lines
                    var ry = y + 11f
                    canvas.drawText(taxStatusLine, rightX, ry, topRightBold)
                    distinctPacks.take(2).forEach { pl ->
                        ry += 11f
                        canvas.drawText(pl.take(36), rightX, ry, topRightText)
                    }
                    y += topHeaderH
                    canvas.drawLine(leftX, y, rightX, y, navyRule)
                    y += 10f

                    // Soft Callout Box with crimson left stripe
                    canvas.drawRect(leftX, y, rightX, y + calloutH, calloutFill)
                    canvas.drawRect(leftX, y, leftX + 3.2f, y + calloutH, crimsonFill)
                    canvas.drawRect(leftX, y, rightX, y + calloutH, hairline)
                    calloutLines.forEachIndexed { idx, ln ->
                        val lx = leftX + 10f
                        val ly = y + 12.5f + idx * 10.8f
                        if (idx == 0 && ln.startsWith("Packing & Pricing Terms:")) {
                            val prefix = "Packing & Pricing Terms: "
                            canvas.drawText(prefix, lx, ly, calloutBold)
                            val pw = calloutBold.measureText(prefix)
                            canvas.drawText(ln.removePrefix("Packing & Pricing Terms:").trimStart(), lx + pw, ly, calloutText)
                        } else {
                            canvas.drawText(ln, lx, ly, calloutText)
                        }
                    }
                    y += calloutH + 14f
                } else {
                    // Minimal Continuation Header
                    canvas.drawText("${firm.name.uppercase(Locale.US)} — ${if (isWholesale) "Wholesale Rate List" else "Retail Rate List"}", leftX, y + 10f, calloutBold)
                    canvas.drawText("Date: $dateStr", rightX, y + 10f, topRightText)
                    canvas.drawLine(leftX, y + 15f, rightX, y + 15f, navyRule)
                    y += 22f
                }

                if (pItems.isEmpty()) {
                    canvas.drawText("No items available to display in the rate card.", leftX + 8f, y + 20f, cellSizePaint)
                } else {
                    pItems.forEach { el ->
                        when (el.kind) {
                            "section" -> {
                                canvas.drawText(el.sectionTitle, leftX, y + 13f, sectionPaint)
                                y += el.height
                            }
                            "tbl_hdr" -> {
                                canvas.drawRect(leftX, y, rightX, y + el.height, navyFill)
                                val base = y + 13.5f
                                canvas.drawText("Size", colSizeX, base, tblHdrPaint)
                                canvas.drawText("Rate (₹)", colRateRight, base, tblHdrRight)
                                canvas.drawText("Packing", colPackX, base, tblHdrPaint)
                                canvas.drawText("Size-wise Rate Difference / Remarks", colRemX, base, tblHdrPaint)
                                y += el.height
                            }
                            "item_hdr" -> {
                                canvas.drawRect(leftX, y, rightX, y + el.height, subBgFill)
                                canvas.drawRect(leftX, y, rightX, y + el.height, hairline)
                                val base = y + 13.2f
                                val nameTxt = wrapTextToWidth(el.itemHeading, itemNamePaint, contentW - 140f, maxLines = 1).firstOrNull() ?: el.itemHeading
                                canvas.drawText(nameTxt, colSizeX, base, itemNamePaint)
                                if (el.itemPackHdr.isNotBlank()) {
                                    val nw = itemNamePaint.measureText(nameTxt)
                                    val sep = " — ${el.itemPackHdr}"
                                    val avail = (rightX - 8f) - (colSizeX + nw)
                                    if (avail > 50f) {
                                        canvas.drawText(wrapTextToWidth(sep, itemPackPaint, avail, maxLines = 1).firstOrNull().orEmpty(), colSizeX + nw, base, itemPackPaint)
                                    }
                                }
                                y += el.height
                            }
                            "row" -> {
                                if (el.rowIndexInItem % 2 == 1) {
                                    canvas.drawRect(leftX, y, rightX, y + el.height, zebraFill)
                                }
                                canvas.drawRect(leftX, y, rightX, y + el.height, hairline)
                                // Subtle vertical column separators matching clean table grid
                                canvas.drawLine(colPackX - 6f, y, colPackX - 6f, y + el.height, hairline)
                                canvas.drawLine(colRemX - 6f, y, colRemX - 6f, y + el.height, hairline)
                                val rObj = el.row ?: return@forEach
                                val rateStr = "₹${fmtRateCardNum(rObj.rate)}"
                                el.sizeLines.forEachIndexed { i, t ->
                                    canvas.drawText(t, colSizeX, y + rowPadV + (i + 1) * lineH - 2.4f, cellSizePaint)
                                }
                                canvas.drawText(rateStr, colRateRight, y + rowPadV + lineH - 2.4f, cellRatePaint)
                                el.packLines.forEachIndexed { i, t ->
                                    canvas.drawText(t, colPackX, y + rowPadV + (i + 1) * lineH - 2.4f, cellPackPaint)
                                }
                                el.remLines.forEachIndexed { i, t ->
                                    canvas.drawText(t, colRemX, y + rowPadV + (i + 1) * lineH - 2.4f, cellRemPaint)
                                }
                                y += el.height
                            }
                            "gap" -> {
                                y += el.height
                            }
                        }
                    }
                }

                // Footer matching screenshot 1000179891.jpg
                canvas.drawLine(leftX, footerY - 11f, rightX, footerY - 11f, borderStroke)
                val fTag = if (isWholesale) "Wholesale Rate List (All Rates GST Included)" else "Retail Rate List"
                canvas.drawText("${firm.name.uppercase(Locale.US)} • $fTag", leftX, footerY, footLeft)
                canvas.drawText("Page ${pIdx + 1} of $totalPages", rightX, footerY, footRight)

                pdf.finishPage(page)
            }

            val slug = firm.name.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "Firm" }
            val modeTag = if (isWholesale) "Wholesale" else "Retail"
            val file = File(context.cacheDir, "${slug}_${modeTag}_Rate_Card.pdf")
            FileOutputStream(file).use { pdf.writeTo(it) }
            pdf.close()
            shareFile(context, file, "application/pdf", "Save / Share $modeTag Rate Card PDF")
        } catch (e: Exception) {
            showToastSafe(context, "Rate Card PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdfDocRef?.close() } catch (_: Exception) {}
        }
    }

    fun generatePartyLedgerPdf(context: Context, firm: FirmEntity, party: PartyEntity, txns: List<TxnEntity>) {
        val sorted = txns.filter { AccountingEngine.txnTouchesParty(it, party) }
            .sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
        val netAll = sorted.sumOf { t ->
            val (dr, cr) = AccountingEngine.partyDebitCreditOf(t, party.id, party.name)
            dr - cr
        }
        val openingBal = party.bal - netAll
        var runBal = openingBal
        var totalDr = 0.0
        var totalCr = 0.0
        val rows = mutableListOf<List<String>>()
        rows.add(listOf(
            "-",
            if (openingBal >= 0) "Opening Receivable" else "Opening Payable",
            "-",
            if (openingBal > 0) "%.2f".format(openingBal) else "-",
            if (openingBal < 0) "%.2f".format(-openingBal) else "-",
            "%.2f".format(runBal)
        ))
        sorted.forEach { t ->
            val (dr, cr) = AccountingEngine.partyDebitCreditOf(t, party.id, party.name)
            totalDr += dr
            totalCr += cr
            runBal += (dr - cr)
            val cleanNote = AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote)
            val desc = buildString {
                append(t.type)
                if (t.no.isNotBlank()) append(" #${t.no}")
                if (t.type == "Transfer") append(" (${t.partyName})")
                else if (cleanNote.isNotBlank() && t.type in setOf("Sale Return", "Purchase Return", "Opening Adj")) append(" • ${cleanNote.take(24)}")
            }.trim()
            rows.add(listOf(
                t.date,
                desc,
                AccountingEngine.formatPayModeDisplay(t, "₹", includeBankName = false),
                if (dr > 0) "%.2f".format(dr) else "-",
                if (cr > 0) "%.2f".format(cr) else "-",
                "%.2f".format(runBal)
            ))
        }
        val balLabel = if (party.bal >= 0) "Receivable" else "Payable"
        val isRecv = party.bal >= 0.0
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val pendingBills = if (kotlin.math.abs(party.bal) > 0.005) {
            AccountingEngine.computePendingBills(party.id, isRecv, txns, todayStr)
        } else emptyList()
        var b0 = 0.0; var b30 = 0.0; var b60 = 0.0; var b90 = 0.0
        var totOrig = 0.0; var totPaid = 0.0; var totRem = 0.0; var maxAge = 0L
        val pendingRows = pendingBills.map { pb ->
            totOrig += pb.originalDue
            totPaid += pb.allocatedPaid
            totRem += pb.remainingDue
            if (pb.ageDays > maxAge) maxAge = pb.ageDays
            when {
                pb.ageDays <= 30L -> b0 += pb.remainingDue
                pb.ageDays <= 60L -> b30 += pb.remainingDue
                pb.ageDays <= 90L -> b60 += pb.remainingDue
                else -> b90 += pb.remainingDue
            }
            listOf(
                pb.txn.no.ifBlank { "Bill" },
                pb.txn.date,
                "${pb.ageDays}d",
                "%.2f".format(Locale.US, pb.originalDue),
                "%.2f".format(Locale.US, pb.allocatedPaid),
                "%.2f".format(Locale.US, pb.remainingDue)
            )
        }
        val ageingSummaryNote = if (pendingBills.isNotEmpty()) {
            "Ageing Buckets — 0-30d: Rs. ${"%.2f".format(Locale.US, b0)}  |  31-60d: Rs. ${"%.2f".format(Locale.US, b30)}  |  61-90d: Rs. ${"%.2f".format(Locale.US, b60)}  |  90+d Overdue: Rs. ${"%.2f".format(Locale.US, b90)}"
        } else ""
        val data = ReportDataset(
            reportId = "party_statement",
            title = "Party Statement — ${party.name}",
            category = "Party reports",
            dateRangeLabel = "All Transactions",
            filterSummary = "Ph: ${party.phone.ifBlank { "-" }} | GSTIN: ${party.gstin.ifBlank { "-" }}",
            kpis = listOf(
                ReportKpi("Total Debit", "Rs. %.2f".format(totalDr), "#1565C0"),
                ReportKpi("Total Credit", "Rs. %.2f".format(totalCr), "#15803D"),
                ReportKpi("Closing ($balLabel)", "Rs. %.2f".format(kotlin.math.abs(runBal)), if (runBal >= 0) "#15803D" else "#EA580C")
            ),
            headers = listOf("Date", "Type / No", "Mode", "Debit", "Credit", "Balance"),
            rows = rows,
            totalsRow = listOf("Closing", "${sorted.size} entries", "", "%.2f".format(totalDr), "%.2f".format(totalCr), "%.2f".format(runBal)),
            colWeights = listOf(1.1f, 2.2f, 0.9f, 1.0f, 1.0f, 1.1f),
            numericCols = setOf(3, 4, 5),
            summaryTitle = if (pendingBills.isNotEmpty()) "Pending Bills & Ageing Summary (${if (isRecv) "Receivable" else "Payable"} • As on $todayStr)" else "",
            summaryHeaders = if (pendingBills.isNotEmpty()) listOf("Bill No", "Date", "Age", "Orig. Due", "Paid / Adj", "Pending Due") else emptyList(),
            summaryRows = pendingRows,
            summaryTotalsRow = if (pendingBills.isNotEmpty()) listOf("TOTAL", "${pendingBills.size} bills", "${maxAge}d max", "%.2f".format(Locale.US, totOrig), "%.2f".format(Locale.US, totPaid), "%.2f".format(Locale.US, totRem)) else emptyList(),
            summaryNumericCols = if (pendingBills.isNotEmpty()) setOf(3, 4, 5) else emptySet(),
            summaryNote = ageingSummaryNote
        )
        generateMultiPageReportPdf(context, firm, data, orientation = "Portrait")
    }

    fun sharePaymentReceiptText(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity? = null,
        allTxns: List<TxnEntity> = emptyList()
    ) {
        val gs = AppPrefs.getGeneralSettings(context)
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val grp = ps.amountGrouping
        val isPayIn = txn.type == "Payment-In"
        val meta = parseTxnMeta(txn.note, "")
        val allocs = AccountingEngine.parseBillAllocTag(txn.note)
        val billById = allTxns.associateBy { it.id }
        val totalCredit = AccountingEngine.round2(txn.total + meta.paymentDiscount)
        val titleStr = if (isPayIn) "PAYMENT RECEIPT" else "PAYMENT VOUCHER"
        val partyLbl = if (isPayIn) "Received From" else "Paid To"

        val sb = StringBuilder()
        sb.appendLine("*${firm.name.uppercase(Locale.US)}*")
        if (ps.printGstinOnSale && firm.gstin.isNotBlank()) sb.appendLine("GSTIN: ${firm.gstin}")
        sb.appendLine("*$titleStr${if (txn.no.isNotBlank()) " #${txn.no}" else ""}*")
        sb.appendLine("Date: ${formatDateDashDdMmYyyy(txn.date)}")
        sb.appendLine("$partyLbl: ${party?.name ?: txn.partyName}")
        sb.appendLine("-------------------")
        sb.appendLine("*Amount: $cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, grp)}*")
        if (meta.paymentDiscount > 0.005) {
            sb.appendLine("Discount: $cur ${formatIndianNumber(meta.paymentDiscount, dec, !ps.amountWithDecimal, grp)}")
            sb.appendLine("Total Settled: $cur ${formatIndianNumber(totalCredit, dec, !ps.amountWithDecimal, grp)}")
        }
        sb.appendLine("Mode: ${AccountingEngine.formatPayModeDisplay(txn, cur)}")
        if (allocs.isNotEmpty()) {
            sb.appendLine("-------------------")
            sb.appendLine("Settled Bills:")
            var allocSum = 0.0
            allocs.forEach { a ->
                allocSum += a.amount
                val bill = billById[a.txnId]
                val refLbl = bill?.no?.ifBlank { "Bill" } ?: "Ref #${a.txnId.toString().takeLast(6)}"
                val dtLbl = bill?.date?.takeIf { it.isNotBlank() }?.let { " (${formatDateDashDdMmYyyy(it)})" }.orEmpty()
                sb.appendLine("- $refLbl$dtLbl: $cur ${formatIndianNumber(a.amount, dec, !ps.amountWithDecimal, grp)}")
            }
            val unalloc = AccountingEngine.round2((totalCredit - allocSum).coerceAtLeast(0.0))
            if (unalloc > 0.005) {
                sb.appendLine("- On-Account: $cur ${formatIndianNumber(unalloc, dec, !ps.amountWithDecimal, grp)}")
            }
        }
        val cleanNote = AccountingEngine.stripInternalTags(meta.userNote).trim()
        if (cleanNote.isNotBlank()) sb.appendLine("Note: $cleanNote")
        if (ps.showPartyCurrentBalance && party != null) {
            sb.appendLine("Current Balance: $cur ${formatIndianNumber(kotlin.math.abs(party.bal), dec, !ps.amountWithDecimal, grp)} ${if (party.bal >= 0.0) "To Get" else "To Give"}")
        }
        sb.appendLine("Thank you!")

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${firm.name} — $titleStr ${txn.no}")
            putExtra(Intent.EXTRA_TEXT, sb.toString().trim())
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Share Payment Receipt"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_SHORT)
        }
    }

    fun generatePaymentReceiptPdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity? = null,
        allTxns: List<TxnEntity> = emptyList(),
        includeBankAndSign: Boolean = true,
        printingBank: BankEntity? = null,
        saveToDownloads: Boolean = false
    ) {
        var logoBmp: Bitmap? = null
        var signBmp: Bitmap? = null
        var pdfDocRef: PdfDocument? = null
        try {
            val gs = AppPrefs.getGeneralSettings(context)
            val ps = AppPrefs.getInvoicePrintSettings(context)
            val cur = gs.businessCurrency.ifBlank { "₹" }
            val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
            val grp = ps.amountGrouping
            val isPayIn = txn.type == "Payment-In"
            val titleText = if (isPayIn) "PAYMENT RECEIPT" else if (txn.type == "Payment-Out") "PAYMENT VOUCHER" else "${txn.type.uppercase(Locale.US)} VOUCHER"
            val partyHeading = if (isPayIn) "Received With Thanks From" else "Paid To"
            val accentHex = if (isPayIn) "#15803D" else "#1565C0"
            val lightBgHex = if (isPayIn) "#ECFDF5" else "#EFF6FF"
            val effBankSign = includeBankAndSign && ps.includeBankAndSign

            val meta = parseTxnMeta(txn.note, "")
            val cleanNote = AccountingEngine.stripInternalTags(meta.userNote).trim()
            val allocs = AccountingEngine.parseBillAllocTag(txn.note)
            val billById = allTxns.associateBy { it.id }
            val totalSettled = AccountingEngine.round2(txn.total + meta.paymentDiscount)
            val allocSum = AccountingEngine.round2(allocs.sumOf { it.amount })
            val unallocAmt = AccountingEngine.round2((totalSettled - allocSum).coerceAtLeast(0.0))

            val pageW = 595
            val pageH = 842
            val leftX = 32f
            val rightX = 563f
            val contentW = rightX - leftX // 531f
            val footerY = pageH - 28f

            val accentPaint = Paint().apply { color = Color.parseColor(accentHex); isAntiAlias = true }
            val lightBgPaint = Paint().apply { color = Color.parseColor(lightBgHex); isAntiAlias = true }
            val boxBgPaint = Paint().apply { color = Color.parseColor("#F8FAFC"); isAntiAlias = true }
            val zebraPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
            val borderPaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.8f; style = Paint.Style.STROKE }
            val strongLinePaint = Paint().apply { color = Color.parseColor(accentHex); strokeWidth = 1.2f }
            val hdrFillPaint = Paint().apply { color = Color.parseColor("#0F2942") }

            val firmNamePaint = Paint().apply { color = Color.WHITE; textSize = 15.5f; typeface = pdfBoldTf; isAntiAlias = true }
            val firmSubPaint = Paint().apply { color = Color.parseColor("#E2E8F0"); textSize = 8.4f; isAntiAlias = true }
            val badgeTitlePaint = Paint().apply { color = Color.WHITE; textSize = 11.5f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val lblPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 8.0f; isAntiAlias = true }
            val valPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 9.5f; typeface = pdfBoldTf; isAntiAlias = true }
            val bodyPaint = Paint().apply { color = Color.parseColor("#1E293B"); textSize = 8.7f; isAntiAlias = true }
            val bigAmtPaint = Paint().apply { color = Color.parseColor(accentHex); textSize = 17.5f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val tblHdrPaint = Paint().apply { color = Color.WHITE; textSize = 8.2f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHdrR = Paint(tblHdrPaint).apply { textAlign = Paint.Align.RIGHT }
            val cellPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 8.4f; isAntiAlias = true }
            val cellR = Paint(cellPaint).apply { textAlign = Paint.Align.RIGHT }
            val cellBold = Paint(cellPaint).apply { typeface = pdfBoldTf }
            val cellBoldR = Paint(cellR).apply { typeface = pdfBoldTf }
            val footPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; isAntiAlias = true }

            logoBmp = if (ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
            signBmp = if (effBankSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null

            val pdf = PdfDocument()
            pdfDocRef = pdf
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val canvas = page.canvas
            var y = 30f

            // Outer frame
            val cardTop = y
            // 1. Header Band
            val hdrH = 68f
            canvas.drawRect(leftX, y, rightX, y + hdrH, accentPaint)
            val txtX = if (logoBmp != null) {
                drawBitmapFit(canvas, logoBmp, leftX + 10f, y + 12f, 44f, 44f, centerH = true, centerV = true)
                leftX + 62f
            } else leftX + 14f
            val fNameShown = wrapTextToWidth(firm.name.uppercase(Locale.US), firmNamePaint, 300f, maxLines = 1).firstOrNull().orEmpty()
            canvas.drawText(fNameShown, txtX, y + 25f, firmNamePaint)
            val fSub1 = buildList {
                if (ps.printAddress && firm.addr.isNotBlank()) add(firm.addr.replace("\n", ", ").trim())
            }.joinToString("").take(64)
            if (fSub1.isNotBlank()) canvas.drawText(fSub1, txtX, y + 39f, firmSubPaint)
            val fSub2 = buildList {
                if (ps.printGstinOnSale && firm.gstin.isNotBlank()) add("GSTIN: ${firm.gstin}")
                if (ps.printPhone && firm.phone.isNotBlank()) add("Ph: ${firm.phone}")
                if (firm.state.isNotBlank()) add(firm.state.substringAfter("-", firm.state))
            }.joinToString("  |  ").take(70)
            if (fSub2.isNotBlank()) canvas.drawText(fSub2, txtX, y + 53f, firmSubPaint)

            canvas.drawText(titleText, rightX - 14f, y + 30f, badgeTitlePaint)
            canvas.drawText(
                if (txn.no.isNotBlank()) "No: ${txn.no}" else "Ref ID: ${txn.id.toString().takeLast(6)}",
                rightX - 14f, y + 46f,
                Paint(firmSubPaint).apply { textAlign = Paint.Align.RIGHT; typeface = pdfBoldTf }
            )
            y += hdrH

            // 2. Meta Strip (Date | Mode | Bank)
            val metaH = 38f
            canvas.drawRect(leftX, y, rightX, y + metaH, boxBgPaint)
            canvas.drawLine(leftX, y + metaH, rightX, y + metaH, borderPaint)
            val col3 = contentW / 3f
            canvas.drawLine(leftX + col3, y, leftX + col3, y + metaH, borderPaint)
            canvas.drawLine(leftX + col3 * 2f, y, leftX + col3 * 2f, y + metaH, borderPaint)

            canvas.drawText("Receipt Date", leftX + 12f, y + 14f, lblPaint)
            canvas.drawText(formatDateDashDdMmYyyy(txn.date), leftX + 12f, y + 29f, valPaint)

            val prSplit = if (txn.payMode == "Split") AccountingEngine.parseSplitPayment(txn.note) else null
            val prModeLabel = if (prSplit != null) "Split (C:${"%.0f".format(Locale.US, prSplit.cashAmt)}/B:${"%.0f".format(Locale.US, prSplit.bankAmt)})" else txn.payMode.ifBlank { "Cash" }
            canvas.drawText("Payment Mode", leftX + col3 + 12f, y + 14f, lblPaint)
            canvas.drawText(prModeLabel.take(24), leftX + col3 + 12f, y + 29f, valPaint)

            val bankLabel = when {
                txn.payMode == "Bank / UPI" -> txn.bankName.ifBlank { printingBank?.name ?: "-" }
                prSplit != null && prSplit.bankAmt > 0.005 -> prSplit.bankName.ifBlank { txn.bankName.ifBlank { printingBank?.name ?: "-" } }
                else -> "-"
            }
            canvas.drawText("Bank / Account", leftX + col3 * 2f + 12f, y + 14f, lblPaint)
            canvas.drawText(bankLabel.take(26), leftX + col3 * 2f + 12f, y + 29f, valPaint)
            y += metaH + 14f

            // 3. Party Box
            val partyName = (party?.name?.takeIf { it.isNotBlank() } ?: txn.partyName).uppercase(Locale.US)
            val pMetaLines = buildList {
                if (party != null && party.phone.isNotBlank()) add("Phone: ${party.phone}")
                val prBuyerGstin = resolvePdfPartyGstin(txn, party)
                if (prBuyerGstin.isNotBlank()) add("GSTIN: $prBuyerGstin")
                if (party != null && party.addr.isNotBlank()) add(party.addr.replace("\n", ", ").trim().take(72))
            }
            val partyH = 38f + pMetaLines.size * 12f
            canvas.drawRoundRect(RectF(leftX + 12f, y, rightX - 12f, y + partyH), 6f, 6f, boxBgPaint)
            canvas.drawRoundRect(RectF(leftX + 12f, y, rightX - 12f, y + partyH), 6f, 6f, borderPaint)
            canvas.drawText(partyHeading, leftX + 24f, y + 15f, lblPaint)
            canvas.drawText(wrapTextToWidth(partyName, valPaint, contentW - 180f, maxLines = 1).firstOrNull().orEmpty(), leftX + 24f, y + 30f, Paint(valPaint).apply { textSize = 11.5f })
            if (ps.showPartyCurrentBalance && party != null) {
                val balTxt = "Cur. Bal: $cur ${formatIndianNumber(kotlin.math.abs(party.bal), dec, !ps.amountWithDecimal, grp)} ${if (party.bal >= 0.0) "Dr" else "Cr"}"
                canvas.drawText(balTxt, rightX - 24f, y + 29f, Paint(lblPaint).apply { textAlign = Paint.Align.RIGHT; color = Color.parseColor(accentHex); typeface = pdfBoldTf })
            }
            var py = y + 43f
            pMetaLines.forEach { ln ->
                canvas.drawText(ln, leftX + 24f, py, bodyPaint)
                py += 12f
            }
            y += partyH + 14f

            // 4. Amount Highlight Box
            val hasDisc = meta.paymentDiscount > 0.005
            val amtBoxH = if (hasDisc) 82f else 64f
            canvas.drawRoundRect(RectF(leftX + 12f, y, rightX - 12f, y + amtBoxH), 6f, 6f, lightBgPaint)
            canvas.drawRoundRect(RectF(leftX + 12f, y, rightX - 12f, y + amtBoxH), 6f, 6f, strongLinePaint)
            canvas.drawText(if (isPayIn) "AMOUNT RECEIVED" else "AMOUNT PAID", leftX + 24f, y + 18f, Paint(lblPaint).apply { typeface = pdfBoldTf; color = Color.parseColor(accentHex) })
            val wordsStr = amountToIndianWordsExact(
                txn.total,
                useIndianRupeesPrefix = false,
                lowercaseOnly = false,
                international = ps.amountInWordsFormat == "International"
            )
            val wLines = wrapTextToWidth(wordsStr, bodyPaint, contentW - 220f, maxLines = 2)
            wLines.forEachIndexed { i, ln ->
                canvas.drawText(ln, leftX + 24f, y + 34f + i * 11.5f, Paint(bodyPaint).apply { typeface = pdfBoldTf })
            }
            canvas.drawText("$cur ${formatIndianNumber(txn.total, dec, !ps.amountWithDecimal, grp)}", rightX - 24f, y + 34f, bigAmtPaint)
            if (hasDisc) {
                canvas.drawLine(leftX + 24f, y + 58f, rightX - 24f, y + 58f, borderPaint)
                val discStr = "Payment Discount: $cur ${formatIndianNumber(meta.paymentDiscount, dec, !ps.amountWithDecimal, grp)}   |   Total Settled Credit: $cur ${formatIndianNumber(totalSettled, dec, !ps.amountWithDecimal, grp)}"
                canvas.drawText(discStr, leftX + 24f, y + 73f, cellBold)
            }
            y += amtBoxH + 16f

            // 5. Settled Bills Allocation Table
            val tLeft = leftX + 12f
            val tRight = rightX - 12f
            val tW = tRight - tLeft
            val cNo = tLeft
            val cDate = tLeft + tW * 0.28f
            val cSettled = tLeft + tW * 0.78f

            if (allocs.isNotEmpty()) {
                canvas.drawText("BILL-WISE SETTLEMENT DETAILS (${allocs.size})", tLeft, y, Paint(valPaint).apply { textSize = 9.0f; color = Color.parseColor("#0F2942") })
                y += 7f
                val thH = 20f
                canvas.drawRect(tLeft, y, tRight, y + thH, hdrFillPaint)
                canvas.drawText("Bill / Inv No", cNo + 6f, y + 13.5f, tblHdrPaint)
                canvas.drawText("Bill Date", cDate + 6f, y + 13.5f, tblHdrPaint)
                canvas.drawText("Bill Total", cSettled - 6f, y + 13.5f, tblHdrR)
                canvas.drawText("Settled Now", tRight - 6f, y + 13.5f, tblHdrR)
                y += thH

                val maxVisibleRows = 16
                val visibleAllocs = allocs.take(maxVisibleRows)
                visibleAllocs.forEachIndexed { idx, a ->
                    val rH = 18f
                    if (idx % 2 == 1) canvas.drawRect(tLeft, y, tRight, y + rH, zebraPaint)
                    val bill = billById[a.txnId]
                    val bNo = bill?.no?.ifBlank { "Bill" } ?: "Ref #${a.txnId.toString().takeLast(6)}"
                    val bDate = bill?.date?.takeIf { it.isNotBlank() }?.let { formatDateDashDdMmYyyy(it) } ?: "-"
                    val bTot = bill?.let { "$cur ${formatIndianNumber(it.total, dec, !ps.amountWithDecimal, grp)}" } ?: "-"
                    canvas.drawText(bNo.take(22), cNo + 6f, y + 12.2f, cellPaint)
                    canvas.drawText(bDate, cDate + 6f, y + 12.2f, cellPaint)
                    canvas.drawText(bTot, cSettled - 6f, y + 12.2f, cellR)
                    canvas.drawText("$cur ${formatIndianNumber(a.amount, dec, !ps.amountWithDecimal, grp)}", tRight - 6f, y + 12.2f, cellBoldR)
                    y += rH
                    canvas.drawLine(tLeft, y, tRight, y, borderPaint)
                }
                if (allocs.size > maxVisibleRows) {
                    canvas.drawText("+ ${allocs.size - maxVisibleRows} more settled bill(s) linked to this payment", tLeft + 6f, y + 13f, footPaint)
                    y += 18f
                }
                val totH = 20f
                canvas.drawRect(tLeft, y, tRight, y + totH, lightBgPaint)
                canvas.drawLine(tLeft, y, tRight, y, strongLinePaint)
                canvas.drawText("TOTAL ALLOCATED", cNo + 6f, y + 13.5f, cellBold)
                canvas.drawText("$cur ${formatIndianNumber(allocSum, dec, !ps.amountWithDecimal, grp)}", tRight - 6f, y + 13.5f, cellBoldR)
                y += totH
                canvas.drawLine(tLeft, y, tRight, y, strongLinePaint)

                if (unallocAmt > 0.005) {
                    canvas.drawText("Unallocated / On-Account Advance: $cur ${formatIndianNumber(unallocAmt, dec, !ps.amountWithDecimal, grp)}", tLeft + 6f, y + 14f, footPaint)
                    y += 18f
                }
                y += 12f
            } else {
                canvas.drawRoundRect(RectF(tLeft, y, tRight, y + 26f), 5f, 5f, boxBgPaint)
                canvas.drawRoundRect(RectF(tLeft, y, tRight, y + 26f), 5f, 5f, borderPaint)
                canvas.drawText("Allocation: On-Account / General Ledger Settlement", tLeft + 10f, y + 16.5f, bodyPaint)
                y += 40f
            }

            // 6. Remarks / Note
            if (cleanNote.isNotBlank()) {
                val nLines = wrapTextToWidth("Remarks / Ref: $cleanNote", bodyPaint, contentW - 24f, maxLines = 3)
                nLines.forEachIndexed { idx, ln ->
                    canvas.drawText(ln, leftX + 12f, y + 10f + idx * 11.5f, bodyPaint)
                }
                y += nLines.size * 11.5f + 16f
            }

            // 7. Signatures & Bank Info
            val sigTop = max(y + 12f, 410f).coerceAtMost(footerY - 96f)
            val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
            val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
            val bIfsc = printingBank?.ifsc?.takeIf { it.isNotBlank() } ?: firm.ifsc
            if (effBankSign && (bName.isNotBlank() || bAc.isNotBlank() || firm.upi.isNotBlank())) {
                var by = sigTop + 10f
                canvas.drawText("Bank Details", leftX + 14f, by, cellBold); by += 11f
                if (bName.isNotBlank()) { canvas.drawText("Bank: ${bName.take(36)}", leftX + 14f, by, footPaint); by += 10f }
                if (bAc.isNotBlank()) { canvas.drawText("A/C: $bAc  ${if (bIfsc.isNotBlank()) "| IFSC: $bIfsc" else ""}", leftX + 14f, by, footPaint); by += 10f }
                if (firm.upi.isNotBlank()) { canvas.drawText("UPI: ${firm.upi}".take(38), leftX + 14f, by, footPaint) }
            }

            if (isPayIn) {
                canvas.drawLine(leftX + 14f, sigTop + 62f, leftX + 150f, sigTop + 62f, borderPaint)
                canvas.drawText("Payer's Signature", leftX + 14f, sigTop + 74f, footPaint)
            } else {
                canvas.drawLine(leftX + 14f, sigTop + 62f, leftX + 150f, sigTop + 62f, borderPaint)
                canvas.drawText("Receiver's Signature", leftX + 14f, sigTop + 74f, footPaint)
            }

            val forLbl = "For ${firm.name.uppercase(Locale.US)}"
            val rCenterX = rightX - 92f
            canvas.drawText(wrapTextToWidth(forLbl, cellBold, 170f, maxLines = 1).firstOrNull().orEmpty(), rCenterX, sigTop + 12f, Paint(cellBold).apply { textAlign = Paint.Align.CENTER })
            if (effBankSign && signBmp != null) {
                drawBitmapFit(canvas, signBmp, rCenterX - 52f, sigTop + 18f, 104f, 38f, centerH = true, centerV = true)
            }
            canvas.drawLine(rightX - 170f, sigTop + 62f, rightX - 14f, sigTop + 62f, borderPaint)
            if (ps.printSignatureText) {
                canvas.drawText(ps.customSignatureText.ifBlank { "Authorized Signatory" }, rCenterX, sigTop + 74f, Paint(footPaint).apply { textAlign = Paint.Align.CENTER })
            }

            val cardBottom = (sigTop + 88f).coerceAtMost(footerY - 14f)
            canvas.drawRect(leftX, cardTop, rightX, cardBottom, borderPaint)

            // Footer
            val footText = if (SHOW_INVOICE_APP_BRANDING) "Generated by Salab Accounting (Offline)" else "This is a Computer Generated Receipt"
            canvas.drawText(footText, leftX, footerY, footPaint)
            val genAt = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).format(Date())
            canvas.drawText("Generated: $genAt", rightX, footerY, Paint(footPaint).apply { textAlign = Paint.Align.RIGHT })

            pdf.finishPage(page)

            val baos = ByteArrayOutputStream()
            pdf.writeTo(baos)
            pdf.close()

            val slugNo = txn.no.ifBlank { txn.id.toString().takeLast(6) }
            val fileName = "${sanitizeFileSlug("${txn.type}_$slugNo", txn.date)}.pdf"
            saveBytesToDownloadsOrShare(
                context = context,
                fileName = fileName,
                mimeType = "application/pdf",
                bytes = baos.toByteArray(),
                saveToDownloads = saveToDownloads,
                shareTitle = if (isPayIn) "Save / Share Payment Receipt PDF" else "Save / Share Payment Voucher PDF"
            )
        } catch (e: Exception) {
            showToastSafe(context, "Receipt PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdfDocRef?.close() } catch (_: Exception) {}
        }
    }

    private fun fmtProdQty(v: Double): String = AccountingEngine.formatQtyCompact4(v)

    private fun resolveProductionSlipData(
        prod: ProductionEntity,
        bom: BomEntity?
    ): Pair<List<BomMaterial>, List<BomExtraCost>> {
        val scale = if (bom != null && bom.outQty > 0.0) prod.qtyProduced / bom.outQty else 1.0
        val mats = AccountingEngine.parseProdMatsSnapshot(prod).ifEmpty {
            if (bom != null && bom.outQty > 0.0) {
                parseBomMaterials(bom.materialsJson).map { m -> m.copy(qty = m.qty * scale) }
            } else emptyList()
        }
        val parsedExtras = AccountingEngine.parseProdExtrasSnapshot(prod).ifEmpty {
            if (bom != null && bom.outQty > 0.0) {
                parseBomExtras(bom.extraListJson).map { e -> e.copy(amount = e.amount * scale) }
            } else emptyList()
        }
        val taggedOh = AccountingEngine.parseProdOverhead(prod)
        val extras = if (parsedExtras.isNotEmpty()) parsedExtras
        else if (taggedOh > 0.005) listOf(BomExtraCost("Overhead / Mfg Charges", taggedOh))
        else emptyList()
        return mats to extras
    }

    fun shareProductionSlipText(
        context: Context,
        firm: FirmEntity?,
        prod: ProductionEntity,
        fgItem: ItemEntity? = null,
        bom: BomEntity? = null
    ) {
        val gs = AppPrefs.getGeneralSettings(context)
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val cur = gs.businessCurrency.ifBlank { "₹" }
        val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
        val grp = ps.amountGrouping
        val unitLbl = fgItem?.unit?.ifBlank { "Unit" } ?: "Unit"
        val variant = AccountingEngine.parseProdVariant(prod)
        val payMode = AccountingEngine.parseProdPayMode(prod)
        val bankName = AccountingEngine.parseProdBankName(prod)
        val godownName = AccountingEngine.parseProdGodownName(prod.note)
        val cleanNote = AccountingEngine.stripInternalTags(prod.note).trim()
        val (mats, extras) = resolveProductionSlipData(prod, bom)
        val rmTotal = AccountingEngine.round2(mats.sumOf { it.qty * it.rate })
        val exTotal = AccountingEngine.round2(extras.sumOf { it.amount })

        val sb = StringBuilder()
        if (firm != null) sb.appendLine("*${firm.name.uppercase(Locale.US)}*")
        sb.appendLine("*PRODUCTION SLIP #${prod.id.toString().takeLast(6)}*")
        sb.appendLine("Date: ${formatDateDashDdMmYyyy(prod.date)}")
        sb.appendLine("Product: ${prod.fgName}${if (variant.isNotBlank()) " ($variant)" else ""}")
        sb.appendLine("Qty Produced: ${fmtProdQty(prod.qtyProduced)} $unitLbl")
        if (godownName.isNotBlank()) sb.appendLine("Godown: $godownName")
        val ohBreakupText = AccountingEngine.formatProdOverheadBreakup(prod, cur).ifBlank { "Cost Only" }
        sb.appendLine("Overhead Mode: $ohBreakupText")
        if (mats.isNotEmpty()) {
            sb.appendLine("-------------------")
            sb.appendLine("Raw Materials:")
            mats.forEach { m ->
                val lineAmt = AccountingEngine.round2(m.qty * m.rate)
                sb.appendLine("- ${m.name}: ${fmtProdQty(m.qty)} ${m.unit} @ $cur ${formatIndianNumber(m.rate, 2, true, grp)} = $cur ${formatIndianNumber(lineAmt, dec, !ps.amountWithDecimal, grp)}")
            }
            sb.appendLine("RM Subtotal: $cur ${formatIndianNumber(rmTotal, dec, !ps.amountWithDecimal, grp)}")
        }
        if (extras.isNotEmpty()) {
            sb.appendLine("-------------------")
            sb.appendLine("Overheads / Add. Costs:")
            extras.forEach { e ->
                val eMode = AccountingEngine.resolveExtraPayMode(e, payMode)
                val eBank = AccountingEngine.resolveExtraBankName(e, bankName, payMode)
                val eTag = if (eMode == "Bank / UPI" && eBank.isNotBlank()) "Bank: $eBank" else eMode
                sb.appendLine("- ${e.name} [$eTag]: $cur ${formatIndianNumber(e.amount, dec, !ps.amountWithDecimal, grp)}")
            }
            sb.appendLine("Overhead Subtotal: $cur ${formatIndianNumber(exTotal, dec, !ps.amountWithDecimal, grp)}")
        }
        sb.appendLine("-------------------")
        sb.appendLine("*Total Batch Cost: $cur ${formatIndianNumber(prod.totalCost, dec, !ps.amountWithDecimal, grp)}*")
        sb.appendLine("*Unit Cost / $unitLbl: $cur ${formatIndianNumber(prod.unitCost, 2, false, grp)}*")
        if (cleanNote.isNotBlank()) sb.appendLine("Note: $cleanNote")

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Production Slip — ${prod.fgName} (${prod.date})")
            putExtra(Intent.EXTRA_TEXT, sb.toString().trim())
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Share Production Slip"))
        } catch (e: Exception) {
            showToastSafe(context, "Share error: ${e.message}", Toast.LENGTH_SHORT)
        }
    }

    fun generateProductionSlipPdf(
        context: Context,
        firm: FirmEntity?,
        prod: ProductionEntity,
        fgItem: ItemEntity? = null,
        bom: BomEntity? = null,
        includeSign: Boolean = true,
        saveToDownloads: Boolean = false
    ) {
        var logoBmp: Bitmap? = null
        var signBmp: Bitmap? = null
        var pdfDocRef: PdfDocument? = null
        try {
            val gs = AppPrefs.getGeneralSettings(context)
            val ps = AppPrefs.getInvoicePrintSettings(context)
            val cur = gs.businessCurrency.ifBlank { "₹" }
            val dec = if (ps.amountWithDecimal) gs.decimalPlaces.coerceIn(0, 4) else 0
            val grp = ps.amountGrouping
            val unitLbl = fgItem?.unit?.ifBlank { "Unit" } ?: "Unit"
            val variant = AccountingEngine.parseProdVariant(prod)
            val payMode = AccountingEngine.parseProdPayMode(prod)
            val bankName = AccountingEngine.parseProdBankName(prod)
            val godownName = AccountingEngine.parseProdGodownName(prod.note)
            val cleanNote = AccountingEngine.stripInternalTags(prod.note).trim()
            val (mats, extras) = resolveProductionSlipData(prod, bom)
            val rmTotal = AccountingEngine.round2(mats.sumOf { it.qty * it.rate })
            val exTotal = AccountingEngine.round2(extras.sumOf { it.amount })
            val computedTotal = AccountingEngine.round2(rmTotal + exTotal)
            val effSign = includeSign && ps.includeBankAndSign && firm != null

            val pageW = 595
            val pageH = 842
            val leftX = 32f
            val rightX = 563f
            val contentW = rightX - leftX // 531f
            val footerY = pageH - 26f
            val maxContentY = pageH - 48f

            val navyColor = Color.parseColor("#0F2942")
            val tealColor = Color.parseColor("#0F766E")
            val tealLight = Color.parseColor("#F0FDFA")
            val boxBg = Color.parseColor("#F8FAFC")
            val zebraColor = Color.parseColor("#F1F5F9")

            val navyFill = Paint().apply { color = navyColor; isAntiAlias = true }
            val tealFill = Paint().apply { color = tealColor; isAntiAlias = true }
            val tealBgFill = Paint().apply { color = tealLight; isAntiAlias = true }
            val boxBgFill = Paint().apply { color = boxBg; isAntiAlias = true }
            val zebraFill = Paint().apply { color = zebraColor }
            val borderStroke = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.8f; style = Paint.Style.STROKE }
            val strongTealLine = Paint().apply { color = tealColor; strokeWidth = 1.2f }

            val firmNameP = Paint().apply { color = Color.WHITE; textSize = 15.0f; typeface = pdfBoldTf; isAntiAlias = true }
            val firmSubP = Paint().apply { color = Color.parseColor("#CCFBF1"); textSize = 8.4f; isAntiAlias = true }
            val badgeP = Paint().apply { color = Color.WHITE; textSize = 11.5f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
            val lblP = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.9f; isAntiAlias = true }
            val valP = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 9.5f; typeface = pdfBoldTf; isAntiAlias = true }
            val bodyP = Paint().apply { color = Color.parseColor("#1E293B"); textSize = 8.6f; isAntiAlias = true }
            val secTitleP = Paint().apply { color = navyColor; textSize = 9.2f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHdrP = Paint().apply { color = Color.WHITE; textSize = 8.1f; typeface = pdfBoldTf; isAntiAlias = true }
            val tblHdrR = Paint(tblHdrP).apply { textAlign = Paint.Align.RIGHT }
            val tblHdrC = Paint(tblHdrP).apply { textAlign = Paint.Align.CENTER }
            val cellP = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 8.3f; isAntiAlias = true }
            val cellR = Paint(cellP).apply { textAlign = Paint.Align.RIGHT }
            val cellC = Paint(cellP).apply { textAlign = Paint.Align.CENTER }
            val cellBold = Paint(cellP).apply { typeface = pdfBoldTf }
            val cellBoldR = Paint(cellR).apply { typeface = pdfBoldTf }
            val footP = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; isAntiAlias = true }

            logoBmp = if (firm != null && ps.printCompanyLogo) FirmMediaStore.loadBitmap(context, firm.id, "logo") else null
            signBmp = if (effSign && firm != null) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null

            val batchCode = prod.id.toString().takeLast(6)
            val generatedAt = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).format(Date())

            val tLeft = leftX + 12f
            val tRight = rightX - 12f
            val tW = tRight - tLeft
            val cIdx = tLeft
            val cName = tLeft + 28f
            val cUnit = tLeft + tW * 0.44f
            val cQty = tLeft + tW * 0.54f
            val cRate = tLeft + tW * 0.68f
            val cAmt = tRight

            val pdf = PdfDocument()
            pdfDocRef = pdf
            var pageNo = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            var canvas = page.canvas
            var y = 28f

            fun drawFooter(curPageNum: Int) {
                val footTxt = if (SHOW_INVOICE_APP_BRANDING) "Generated by Salab Accounting (Offline)" else "This is a Computer Generated Production Slip"
                canvas.drawLine(leftX, footerY - 10f, rightX, footerY - 10f, borderStroke)
                canvas.drawText(footTxt, leftX, footerY, footP)
                canvas.drawText("Page $curPageNum  •  $generatedAt", rightX, footerY, Paint(footP).apply { textAlign = Paint.Align.RIGHT })
            }

            fun drawHeaderBanner(isCont: Boolean) {
                val hdrH = if (isCont) 40f else 66f
                canvas.drawRect(leftX, y, rightX, y + hdrH, tealFill)
                val titleStr = (firm?.name?.takeIf { it.isNotBlank() } ?: "SALAB ACCOUNTING").uppercase(Locale.US)
                if (isCont) {
                    canvas.drawText(
                        wrapTextToWidth("$titleStr — PRODUCTION SLIP (Cont.)", firmNameP, 360f, maxLines = 1).firstOrNull().orEmpty(),
                        leftX + 14f, y + 25f, firmNameP
                    )
                    canvas.drawText("Batch #$batchCode", rightX - 14f, y + 25f, badgeP)
                } else {
                    val curLogo = logoBmp
                    val tx = if (curLogo != null) {
                        drawBitmapFit(canvas, curLogo, leftX + 10f, y + 11f, 44f, 44f, centerH = true, centerV = true)
                        leftX + 62f
                    } else leftX + 14f
                    canvas.drawText(wrapTextToWidth(titleStr, firmNameP, 290f, maxLines = 1).firstOrNull().orEmpty(), tx, y + 24f, firmNameP)
                    if (firm != null && ps.printAddress && firm.addr.isNotBlank()) {
                        canvas.drawText(firm.addr.replace("\n", ", ").trim().take(62), tx, y + 38f, firmSubP)
                    }
                    val metaLine = buildList {
                        if (firm != null && ps.printGstinOnSale && firm.gstin.isNotBlank()) add("GSTIN: ${firm.gstin}")
                        if (firm != null && ps.printPhone && firm.phone.isNotBlank()) add("Ph: ${firm.phone}")
                    }.joinToString("  |  ")
                    if (metaLine.isNotBlank()) canvas.drawText(metaLine.take(66), tx, y + 52f, firmSubP)

                    canvas.drawText("PRODUCTION SLIP", rightX - 14f, y + 28f, badgeP)
                    canvas.drawText(
                        "Batch #$batchCode",
                        rightX - 14f, y + 44f,
                        Paint(firmSubP).apply { textAlign = Paint.Align.RIGHT; typeface = pdfBoldTf }
                    )
                }
                y += hdrH
            }

            fun drawRmTableHeader() {
                val thH = 20f
                canvas.drawRect(tLeft, y, tRight, y + thH, navyFill)
                canvas.drawText("#", cIdx + 12f, y + 13.5f, tblHdrC)
                canvas.drawText("Raw Material / Input", cName + 4f, y + 13.5f, tblHdrP)
                canvas.drawText("Unit", (cUnit + cQty) / 2f, y + 13.5f, tblHdrC)
                canvas.drawText("Qty Used", cRate - 6f, y + 13.5f, tblHdrR)
                canvas.drawText("Rate ($cur)", cAmt - 82f, y + 13.5f, tblHdrR)
                canvas.drawText("Amount ($cur)", cAmt - 6f, y + 13.5f, tblHdrR)
                y += thH
            }

            fun startContPage(withRmHeader: Boolean) {
                drawFooter(pageNo)
                pdf.finishPage(page)
                pageNo += 1
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
                canvas = page.canvas
                y = 28f
                drawHeaderBanner(isCont = true)
                y += 14f
                if (withRmHeader) {
                    canvas.drawText("RAW MATERIALS CONSUMED (Cont.)", tLeft, y, secTitleP)
                    y += 7f
                    drawRmTableHeader()
                }
            }

            drawHeaderBanner(isCont = false)

            val metaH = 38f
            canvas.drawRect(leftX, y, rightX, y + metaH, boxBgFill)
            canvas.drawLine(leftX, y + metaH, rightX, y + metaH, borderStroke)
            val col3 = contentW / 3f
            canvas.drawLine(leftX + col3, y, leftX + col3, y + metaH, borderStroke)
            canvas.drawLine(leftX + col3 * 2f, y, leftX + col3 * 2f, y + metaH, borderStroke)

            canvas.drawText("Production Date", leftX + 12f, y + 14f, lblP)
            canvas.drawText(formatDateDashDdMmYyyy(prod.date), leftX + 12f, y + 29f, valP)

            canvas.drawText("Overhead Accounting", leftX + col3 + 12f, y + 13f, lblP)
            val ohPdfText = AccountingEngine.formatProdOverheadBreakup(prod, cur).ifBlank { "Cost Only" }
            val ohPdfPaint = Paint(valP).apply { textSize = if (ohPdfText.length > 22) 7.4f else 9.2f }
            val ohPdfLines = wrapTextToWidth(ohPdfText, ohPdfPaint, col3 - 20f, maxLines = 2)
            if (ohPdfLines.size <= 1) {
                canvas.drawText(ohPdfLines.firstOrNull().orEmpty(), leftX + col3 + 12f, y + 29f, ohPdfPaint)
            } else {
                canvas.drawText(ohPdfLines[0], leftX + col3 + 12f, y + 24f, ohPdfPaint)
                canvas.drawText(ohPdfLines[1], leftX + col3 + 12f, y + 33f, ohPdfPaint)
            }

            canvas.drawText("Bank / BOM Ref", leftX + col3 * 2f + 12f, y + 14f, lblP)
            val refText = when {
                bankName.isNotBlank() -> bankName.take(24)
                bom != null -> "BOM #${bom.id.toString().takeLast(5)} (Out ${fmtProdQty(bom.outQty)})"
                else -> "BOM #${prod.bomId.toString().takeLast(5)}"
            }
            canvas.drawText(refText, leftX + col3 * 2f + 12f, y + 29f, valP)
            y += metaH + 14f

            val fgBoxH = 62f
            canvas.drawRoundRect(RectF(tLeft, y, tRight, y + fgBoxH), 6f, 6f, tealBgFill)
            canvas.drawRoundRect(RectF(tLeft, y, tRight, y + fgBoxH), 6f, 6f, strongTealLine)
            canvas.drawText("FINISHED GOOD PRODUCED", tLeft + 12f, y + 16f, Paint(lblP).apply { color = tealColor; typeface = pdfBoldTf })
            val fgHeading = "${prod.fgName.uppercase(Locale.US)}${if (variant.isNotBlank()) " — $variant" else ""}"
            canvas.drawText(
                wrapTextToWidth(fgHeading, valP, tW - 180f, maxLines = 1).firstOrNull().orEmpty(),
                tLeft + 12f, y + 34f, Paint(valP).apply { textSize = 12.2f }
            )
            val subFg = buildList {
                add("Qty Produced: ${fmtProdQty(prod.qtyProduced)} $unitLbl")
                if (fgItem != null && fgItem.hsn.isNotBlank()) add("HSN: ${fgItem.hsn}")
                if (variant.isNotBlank()) add("Variant: $variant")
                if (godownName.isNotBlank()) add("Godown: $godownName")
            }.joinToString("  |  ")
            canvas.drawText(wrapTextToWidth(subFg, bodyP, tW - 180f, maxLines = 1).firstOrNull().orEmpty(), tLeft + 12f, y + 49f, bodyP)

            canvas.drawText("UNIT COST / $unitLbl", tRight - 12f, y + 16f, Paint(lblP).apply { textAlign = Paint.Align.RIGHT; color = tealColor; typeface = pdfBoldTf })
            canvas.drawText(
                "$cur ${formatIndianNumber(prod.unitCost, 2, false, grp)}",
                tRight - 12f, y + 35f,
                Paint(valP).apply { textSize = 14.5f; textAlign = Paint.Align.RIGHT; color = tealColor }
            )
            canvas.drawText(
                "Batch Total: $cur ${formatIndianNumber(prod.totalCost, dec, !ps.amountWithDecimal, grp)}",
                tRight - 12f, y + 50f,
                Paint(bodyP).apply { textAlign = Paint.Align.RIGHT; typeface = pdfBoldTf }
            )
            y += fgBoxH + 16f

            canvas.drawText("RAW MATERIALS CONSUMED (${mats.size})", tLeft, y, secTitleP)
            y += 7f
            if (mats.isEmpty()) {
                canvas.drawRoundRect(RectF(tLeft, y, tRight, y + 26f), 5f, 5f, boxBgFill)
                canvas.drawRoundRect(RectF(tLeft, y, tRight, y + 26f), 5f, 5f, borderStroke)
                canvas.drawText("No raw material snapshot recorded for this batch.", tLeft + 10f, y + 16.5f, bodyP)
                y += 38f
            } else {
                drawRmTableHeader()
                val rowH = 19f
                mats.forEachIndexed { idx, m ->
                    if (y + rowH > maxContentY - 12f) startContPage(withRmHeader = true)
                    if (idx % 2 == 1) canvas.drawRect(tLeft, y, tRight, y + rowH, zebraFill)
                    val lineAmt = AccountingEngine.round2(m.qty * m.rate)
                    canvas.drawText("${idx + 1}", cIdx + 12f, y + 12.6f, cellC)
                    val nmFit = wrapTextToWidth(m.name, cellP, (cUnit - cName) - 10f, maxLines = 1).firstOrNull().orEmpty()
                    canvas.drawText(nmFit, cName + 4f, y + 12.6f, cellP)
                    canvas.drawText(m.unit.take(7), (cUnit + cQty) / 2f, y + 12.6f, cellC)
                    canvas.drawText(fmtProdQty(m.qty), cRate - 6f, y + 12.6f, cellR)
                    canvas.drawText(formatIndianNumber(m.rate, 2, true, grp), cAmt - 82f, y + 12.6f, cellR)
                    canvas.drawText(formatIndianNumber(lineAmt, dec, !ps.amountWithDecimal, grp), cAmt - 6f, y + 12.6f, cellBoldR)
                    y += rowH
                    canvas.drawLine(tLeft, y, tRight, y, borderStroke)
                }
                val totH = 20f
                if (y + totH > maxContentY) startContPage(withRmHeader = true)
                canvas.drawRect(tLeft, y, tRight, y + totH, tealBgFill)
                canvas.drawLine(tLeft, y, tRight, y, strongTealLine)
                canvas.drawText("TOTAL RAW MATERIAL COST", cName + 4f, y + 13.5f, cellBold)
                canvas.drawText("$cur ${formatIndianNumber(rmTotal, dec, !ps.amountWithDecimal, grp)}", cAmt - 6f, y + 13.5f, cellBoldR)
                y += totH
                canvas.drawLine(tLeft, y, tRight, y, strongTealLine)
                y += 14f
            }

            if (extras.isNotEmpty()) {
                val estExH = 28f + extras.size * 18f + 20f
                if (y + estExH > maxContentY) startContPage(withRmHeader = false)
                canvas.drawText("ADDITIONAL COSTS / OVERHEADS (${extras.size})", tLeft, y, secTitleP)
                y += 7f
                canvas.drawRect(tLeft, y, tRight, y + 19f, navyFill)
                canvas.drawText("#", cIdx + 12f, y + 13f, tblHdrC)
                canvas.drawText("Cost Head / Description", cName + 4f, y + 13f, tblHdrP)
                canvas.drawText("Amount ($cur)", cAmt - 6f, y + 13f, tblHdrR)
                y += 19f

                extras.forEachIndexed { idx, ex ->
                    if (y + 18f > maxContentY) startContPage(withRmHeader = false)
                    if (idx % 2 == 1) canvas.drawRect(tLeft, y, tRight, y + 18f, zebraFill)
                    canvas.drawText("${idx + 1}", cIdx + 12f, y + 12.2f, cellC)
                    val exMode = AccountingEngine.resolveExtraPayMode(ex, payMode)
                    val exBank = AccountingEngine.resolveExtraBankName(ex, bankName, payMode)
                    val exModeLbl = if (exMode == "Bank / UPI" && exBank.isNotBlank()) "Bank: $exBank" else exMode
                    val exDisplayName = "${ex.name}  ($exModeLbl)"
                    val exNameFit = wrapTextToWidth(exDisplayName, cellP, tW - 140f, maxLines = 1).firstOrNull().orEmpty()
                    canvas.drawText(exNameFit, cName + 4f, y + 12.2f, cellP)
                    canvas.drawText(formatIndianNumber(ex.amount, dec, !ps.amountWithDecimal, grp), cAmt - 6f, y + 12.2f, cellBoldR)
                    y += 18f
                    canvas.drawLine(tLeft, y, tRight, y, borderStroke)
                }
                canvas.drawRect(tLeft, y, tRight, y + 20f, tealBgFill)
                canvas.drawLine(tLeft, y, tRight, y, strongTealLine)
                canvas.drawText("TOTAL OVERHEAD / EXTRA COST", cName + 4f, y + 13.5f, cellBold)
                canvas.drawText("$cur ${formatIndianNumber(exTotal, dec, !ps.amountWithDecimal, grp)}", cAmt - 6f, y + 13.5f, cellBoldR)
                y += 20f
                canvas.drawLine(tLeft, y, tRight, y, strongTealLine)
                y += 14f
            }

            val sumLeft = tRight - 250f
            val noteMaxW = (sumLeft - tLeft) - 14f
            val hasMismatch = kotlin.math.abs(prod.totalCost - computedTotal) > 0.05 && (mats.isNotEmpty() || extras.isNotEmpty())
            val noteLines = if (cleanNote.isNotBlank()) wrapTextToWidth("Batch Remarks: $cleanNote", bodyP, noteMaxW, maxLines = 4) else emptyList()
            val estBoxH = (if (hasMismatch) 3 else 2) * 15f + 36f
            val estNoteH = if (noteLines.isNotEmpty()) noteLines.size * 11.5f + 16f else 0f
            val summaryBlockH = max(estBoxH, estNoteH) + 22f + 70f
            if (y + summaryBlockH > maxContentY) startContPage(withRmHeader = false)

            val sumRows = mutableListOf(
                "Raw Materials Cost" to "$cur ${formatIndianNumber(rmTotal, dec, !ps.amountWithDecimal, grp)}",
                "Overheads / Extras" to "$cur ${formatIndianNumber(exTotal, dec, !ps.amountWithDecimal, grp)}"
            )
            if (hasMismatch) {
                sumRows.add("Computed Subtotal" to "$cur ${formatIndianNumber(computedTotal, dec, !ps.amountWithDecimal, grp)}")
            }
            val sumBoxTop = y
            var sy = y + 14f
            val boxH = sumRows.size * 15f + 36f
            canvas.drawRoundRect(RectF(sumLeft, sumBoxTop, tRight, sumBoxTop + boxH), 5f, 5f, boxBgFill)
            canvas.drawRoundRect(RectF(sumLeft, sumBoxTop, tRight, sumBoxTop + boxH), 5f, 5f, borderStroke)
            sumRows.forEach { (k, v) ->
                canvas.drawText(k, sumLeft + 10f, sy, bodyP)
                canvas.drawText(v, tRight - 10f, sy, cellR)
                sy += 15f
            }
            canvas.drawLine(sumLeft, sy - 6f, tRight, sy - 6f, strongTealLine)
            canvas.drawText("TOTAL BATCH COST", sumLeft + 10f, sy + 7f, cellBold)
            canvas.drawText("$cur ${formatIndianNumber(prod.totalCost, dec, !ps.amountWithDecimal, grp)}", tRight - 10f, sy + 7f, cellBoldR)
            canvas.drawText("Unit Cost / $unitLbl", sumLeft + 10f, sy + 21f, lblP)
            canvas.drawText("$cur ${formatIndianNumber(prod.unitCost, 2, false, grp)}", tRight - 10f, sy + 21f, Paint(cellBoldR).apply { color = tealColor })

            if (noteLines.isNotEmpty()) {
                var ny = sumBoxTop + 14f
                noteLines.forEach { ln ->
                    canvas.drawText(ln, tLeft + 4f, ny, bodyP)
                    ny += 11.5f
                }
            }
            y = sumBoxTop + max(boxH, estNoteH) + 22f

            val sigTop = max(y, footerY - 92f)
            canvas.drawLine(tLeft, sigTop + 50f, tLeft + 150f, sigTop + 50f, borderStroke)
            canvas.drawText("Prepared By / Production Incharge", tLeft, sigTop + 62f, footP)

            val rCenter = tRight - 82f
            val forLabel = "For ${(firm?.name?.takeIf { it.isNotBlank() } ?: "Authorized Sign").uppercase(Locale.US)}"
            canvas.drawText(wrapTextToWidth(forLabel, cellBold, 165f, maxLines = 1).firstOrNull().orEmpty(), rCenter, sigTop + 8f, Paint(cellBold).apply { textAlign = Paint.Align.CENTER })
            val curSign = signBmp
            if (effSign && curSign != null) {
                drawBitmapFit(canvas, curSign, rCenter - 50f, sigTop + 12f, 100f, 34f, centerH = true, centerV = true)
            }
            canvas.drawLine(tRight - 165f, sigTop + 50f, tRight, sigTop + 50f, borderStroke)
            if (ps.printSignatureText) {
                canvas.drawText(ps.customSignatureText.ifBlank { "Authorized Signatory" }, rCenter, sigTop + 62f, Paint(footP).apply { textAlign = Paint.Align.CENTER })
            }

            drawFooter(pageNo)
            pdf.finishPage(page)

            val baos = ByteArrayOutputStream()
            pdf.writeTo(baos)
            pdf.close()

            val fileName = "${sanitizeFileSlug("ProdSlip_${prod.fgName}_$batchCode", prod.date)}.pdf"
            saveBytesToDownloadsOrShare(
                context = context,
                fileName = fileName,
                mimeType = "application/pdf",
                bytes = baos.toByteArray(),
                saveToDownloads = saveToDownloads,
                shareTitle = "Save / Share Production Slip PDF"
            )
        } catch (e: Exception) {
            showToastSafe(context, "Production Slip PDF error: ${e.message}", Toast.LENGTH_LONG)
        } finally {
            logoBmp?.takeIf { !it.isRecycled }?.recycle()
            signBmp?.takeIf { !it.isRecycled }?.recycle()
            try { pdfDocRef?.close() } catch (_: Exception) {}
        }
    }
}
