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
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.parseTransportDetails
import com.salab.accounting.ui.parseTxnMeta
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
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
    val footnote: String = ""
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

    private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveBytesToDownloadsOrShare(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        saveToDownloads: Boolean,
        shareTitle: String
    ) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(90)
        if (saveToDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SalabAccounting")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    Toast.makeText(context, "Saved: Downloads/SalabAccounting/$safeName", Toast.LENGTH_LONG).show()
                    return
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Download fallback to share: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
        val file = File(context.cacheDir, safeName)
        FileOutputStream(file).use { it.write(bytes) }
        shareFile(context, file, mimeType, shareTitle)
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
        return cleaned.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    // ---------- REAL OPENXML .XLSX EXPORTER (NO EXTERNAL LIBS) ----------

    fun exportXlsxReport(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) {
        try {
            val colCount = max(data.headers.size, 1)
            val maxLens = IntArray(colCount) { idx ->
                val hLen = data.headers.getOrNull(idx)?.length ?: 10
                val tLen = data.totalsRow.getOrNull(idx)?.length ?: 0
                var m = max(hLen, tLen)
                data.rows.take(200).forEach { r ->
                    val rl = r.getOrNull(idx)?.length ?: 0
                    if (rl > m) m = rl
                }
                (m + 4).coerceIn(11, 42)
            }

            val sheet = StringBuilder()
            sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            sheet.append("""<sheetViews><sheetView workbookViewId="0">""")
            val headerRowIndex = if (data.kpis.isNotEmpty()) 7 else 4
            sheet.append("""<pane ySplit="$headerRowIndex" topLeftCell="A${headerRowIndex + 1}" activePane="bottomLeft" state="frozen"/>""")
            sheet.append("""</sheetView></sheetViews>""")
            sheet.append("<cols>")
            maxLens.forEachIndexed { idx, w ->
                sheet.append("""<col min="${idx + 1}" max="${idx + 1}" width="$w" customWidth="1"/>""")
            }
            sheet.append("</cols><sheetData>")

            var rNum = 1
            fun addTextRow(values: List<String>, styleIdx: Int, height: Int = 20) {
                sheet.append("""<row r="$rNum" ht="$height" customHeight="1">""")
                values.forEachIndexed { cIdx, v ->
                    val ref = "${colIndexToExcelRef(cIdx)}$rNum"
                    sheet.append("""<c r="$ref" t="inlineStr" s="$styleIdx"><is><t>${escapeXml(v)}</t></is></c>""")
                }
                sheet.append("</row>")
                rNum += 1
            }

            fun addDataRow(values: List<String>, isZebra: Boolean, isTotal: Boolean) {
                sheet.append("""<row r="$rNum">""")
                values.forEachIndexed { cIdx, v ->
                    val ref = "${colIndexToExcelRef(cIdx)}$rNum"
                    val isNumCol = cIdx in data.numericCols || isTotal
                    val numVal = if (isNumCol) parseCleanNumberOrNull(v) else null
                    val sIdx = when {
                        isTotal && numVal != null -> 6
                        isTotal -> 7
                        numVal != null -> 5
                        isZebra -> 4
                        else -> 0
                    }
                    if (numVal != null) {
                        sheet.append("""<c r="$ref" t="n" s="$sIdx"><v>$numVal</v></c>""")
                    } else {
                        sheet.append("""<c r="$ref" t="inlineStr" s="$sIdx"><is><t>${escapeXml(v)}</t></is></c>""")
                    }
                }
                sheet.append("</row>")
                rNum += 1
            }

            val metaLine = buildString {
                if (firm.gstin.isNotBlank()) append("GSTIN: ${firm.gstin}  |  ")
                append("Period: ${data.dateRangeLabel}")
                if (data.filterSummary.isNotBlank()) append("  |  ${data.filterSummary}")
            }
            addTextRow(listOf("${firm.name.uppercase()} — ${data.title}"), 1, 24)
            addTextRow(listOf(metaLine), 2, 18)
            if (data.kpis.isNotEmpty()) {
                rNum += 1 // spacer row
                val kpiLabels = data.kpis.map { it.label }
                val kpiVals = data.kpis.map { it.value }
                addTextRow(kpiLabels, 7, 18)
                addDataRow(kpiVals, isZebra = false, isTotal = true)
            }
            rNum += 1 // spacer row before table header
            addTextRow(data.headers, 3, 22)

            data.rows.forEachIndexed { idx, row ->
                addDataRow(row, isZebra = (idx % 2 == 1), isTotal = false)
            }
            if (data.totalsRow.isNotEmpty()) {
                addDataRow(data.totalsRow, isZebra = false, isTotal = true)
            }
            if (data.footnote.isNotBlank()) {
                rNum += 1
                addTextRow(listOf("Note: ${data.footnote}"), 2, 18)
            }

            sheet.append("</sheetData></worksheet>")

            val safeSheetName = data.title.replace(Regex("[\\\\/*?:\\[\\]]"), " ").trim().take(28).ifBlank { "Report" }
            val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

            val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

            val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="${escapeXml(safeSheetName)}" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

            val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

            val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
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
                put("xl/styles.xml", styles)
                put("xl/worksheets/sheet1.xml", sheet.toString())
            }
            val fileName = "${sanitizeFileSlug(data.title, data.dateRangeLabel)}.xlsx"
            saveBytesToDownloadsOrShare(
                context = context,
                fileName = fileName,
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                bytes = baos.toByteArray(),
                saveToDownloads = saveToDownloads,
                shareTitle = "Save / Share Excel (.xlsx)"
            )
        } catch (e: Exception) {
            Toast.makeText(context, "Excel export error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- UNIVERSAL REPORT CSV (UTF-8 BOM FOR EXCEL) ----------

    fun exportReportCsv(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        saveToDownloads: Boolean = false
    ) {
        val sb = StringBuilder("\uFEFF")
        fun esc(s: String) = "\"${s.replace("\"", "\"\"")}\""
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
        val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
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
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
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

    fun generateMultiPageReportPdf(
        context: Context,
        firm: FirmEntity,
        data: ReportDataset,
        orientation: String = "Auto",
        saveToDownloads: Boolean = false
    ) {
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

            val firmTitlePaint = Paint().apply { color = Color.WHITE; textSize = if (useLandscape) 14f else 15f; isFakeBoldText = true; isAntiAlias = true }
            val firmSubPaint = Paint().apply { color = Color.parseColor("#E3F2FD"); textSize = 8.5f; isAntiAlias = true }
            val repTitlePaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = 12.5f; isFakeBoldText = true; isAntiAlias = true }
            val metaPaint = Paint().apply { color = Color.parseColor("#475569"); textSize = 8.2f; isAntiAlias = true }
            val kpiLabelPaint = Paint().apply { color = Color.parseColor("#475569"); textSize = 7.5f; isAntiAlias = true }
            val kpiValPaint = Paint().apply { textSize = 10.5f; isFakeBoldText = true; isAntiAlias = true }
            val tblHeaderPaint = Paint().apply { color = Color.WHITE; textSize = if (data.headers.size >= 8) 7.4f else 8.2f; isFakeBoldText = true; isAntiAlias = true }
            val cellPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = if (data.headers.size >= 8) 7.2f else 8.0f; isAntiAlias = true }
            val totalTextPaint = Paint().apply { color = Color.parseColor("#0F172A"); textSize = if (data.headers.size >= 8) 7.4f else 8.2f; isFakeBoldText = true; isAntiAlias = true }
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

            // Pre-paginate all rows so Page X of Y is 100% accurate
            val pages = mutableListOf<MutableList<WrappedRow>>()
            var curPage = mutableListOf<WrappedRow>()
            var curY = firstPageHeaderBottom

            wrappedRows.forEach { wr ->
                if (curPage.isNotEmpty() && curY + wr.height > maxContentY) {
                    pages.add(curPage)
                    curPage = mutableListOf()
                    curY = nextPageHeaderBottom
                }
                curPage.add(wr)
                curY += wr.height
            }

            // Add Totals row on same page if room, else dedicated continuation page
            if (wrappedTotal != null) {
                if (curPage.isNotEmpty() && curY + wrappedTotal.height + (if (data.footnote.isNotBlank()) 22f else 0f) > maxContentY) {
                    pages.add(curPage)
                    curPage = mutableListOf()
                    curY = nextPageHeaderBottom
                }
                curPage.add(wrappedTotal)
                curY += wrappedTotal.height
            }
            if (curPage.isNotEmpty() || pages.isEmpty()) pages.add(curPage)

            val totalPages = pages.size
            val generatedAt = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).format(Date())
            val pdf = PdfDocument()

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

            pages.forEachIndexed { pIdx, pRows ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pIdx + 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas
                var y = margin

                if (pIdx == 0) {
                    // Branded Top Banner (+ Firm Logo if uploaded)
                    canvas.drawRoundRect(RectF(margin, y, margin + contentW, y + 40f), 6f, 6f, accentPaint)
                    val repLogo = FirmMediaStore.loadBitmap(context, firm.id, "logo")
                    val txtStartX = if (repLogo != null) {
                        drawBitmapFit(canvas, repLogo, margin + 6f, y + 4f, 32f, 32f, centerH = true, centerV = true)
                        repLogo.recycle()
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

                // Table Header Bar (repeated on every page!)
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
            Toast.makeText(context, "PDF export error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- EXISTING BACKUP & INVOICE / LEDGER / RATE CARD HELPERS (PRESERVED) ----------

    fun amountToIndianWords(amount: Double): String {
        val rupees = amount.roundToLong().coerceAtLeast(0L)
        if (rupees == 0L) return "Rupees Zero Only"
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
        var n = rupees
        val crore = (n / 10000000L).toInt()
        if (crore > 0) { sb.append("${twoDigits(crore)} Crore "); n %= 10000000L }
        val lakh = (n / 100000L).toInt()
        if (lakh > 0) { sb.append("${twoDigits(lakh)} Lakh "); n %= 100000L }
        val thousand = (n / 1000L).toInt()
        if (thousand > 0) { sb.append("${twoDigits(thousand)} Thousand "); n %= 1000L }
        val hundred = (n / 100L).toInt()
        if (hundred > 0) { sb.append("${ones[hundred]} Hundred "); n %= 100L }
        if (n > 0) { sb.append(twoDigits(n.toInt())).append(" ") }
        return "Rupees ${sb.toString().trim()} Only"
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

            selectedFirms.forEach { f ->
                partiesAll.addAll(dao.getPartiesForFirm(f.id))
                itemsAll.addAll(dao.getItemsForFirm(f.id))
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
                "version" to 17,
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
                "firmMedia" to firmMedia
            )
            val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
            val bytes = json.toByteArray(Charsets.UTF_8)
            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val fileName = if (selectedFirms.size == 1) {
                val slug = selectedFirms.first().name.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(26).ifBlank { "Firm" }
                "Salab_${slug}_$ts.json"
            } else {
                "Salab_AllFirms_${selectedFirms.size}_$ts.json"
            }

            AppPrefs.markBackupNow(context)

            if (autoSilent) {
                val dir = File(context.filesDir, "auto_backups").apply { if (!exists()) mkdirs() }
                File(dir, "Salab_AutoBackup_Latest.json").writeBytes(bytes)
                // Also drop a copy in Downloads/SalabAccounting on Android 10+
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, "Salab_AutoBackup_$ts.json")
                            put(MediaStore.Downloads.MIME_TYPE, "application/json")
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SalabAccounting")
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        val resolver = context.contentResolver
                        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        if (uri != null) {
                            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                            values.clear()
                            values.put(MediaStore.Downloads.IS_PENDING, 0)
                            resolver.update(uri, values, null, null)
                        }
                    } catch (_: Exception) {}
                }
                true
            } else if (destination == "email") {
                val file = File(context.cacheDir, fileName)
                FileOutputStream(file).use { it.write(bytes) }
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
                true
            } else {
                saveBytesToDownloadsOrShare(
                    context = context,
                    fileName = fileName,
                    mimeType = "application/json",
                    bytes = bytes,
                    saveToDownloads = (destination == "phone"),
                    shareTitle = "Save / Share Backup JSON"
                )
                true
            }
        } catch (e: Exception) {
            if (!autoSilent) {
                Toast.makeText(context, "Backup error: ${e.message}", Toast.LENGTH_LONG).show()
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
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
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
                "version" to 17,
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
                "firmMedia" to firmMedia
            )
            val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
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
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SalabAccounting")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { it.write(bytes) }
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        displayPath = "Downloads/SalabAccounting/$fileName"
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
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_LONG).show()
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
            "version" to 17,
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
            }
        )
        val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
        val file = File(context.cacheDir, "Salab_Accounting_Backup_Phase17.json")
        file.writeText(json, Charsets.UTF_8)
        AppPrefs.markBackupNow(context)
        shareFile(context, file, "application/json", "Save / Share JSON Backup")
    }

    fun exportCsvReport(context: Context, fileName: String, header: List<String>, rows: List<List<String>>) {
        val sb = StringBuilder("\uFEFF")
        sb.appendLine(header.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
        rows.forEach { r ->
            sb.appendLine(r.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(context.cacheDir, safeName)
        file.writeText(sb.toString(), Charsets.UTF_8)
        shareFile(context, file, "text/csv", "Save / Share CSV")
    }

    fun generateInvoicePdf(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        includeBankAndSign: Boolean = true,
        shipAddr: String = "",
        template: String = "Classic",
        printingBank: BankEntity? = null,
        fitSinglePage: Boolean = true
    ) {
        val pdf = PdfDocument()
        val accentHex = when (template) { "Tally" -> "#1E293B"; "Compact" -> "#0F766E"; else -> "#1565C0" }
        val headerBgHex = when (template) { "Tally" -> "#E2E8F0"; "Compact" -> "#CCFBF1"; else -> "#E3F2FD" }
        val accentColor = Color.parseColor(accentHex)
        val headerBgColor = Color.parseColor(headerBgHex)
        val softGrayBg = Color.parseColor("#F1F5F9")

        val meta = parseTxnMeta(txn.note, if (txn.isInterState) "" else firm.state)
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            GsonBuilder().create().fromJson(txn.itemsJson, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }

        val copyLabels = meta.copies.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("Original") }
            .map { c ->
                when {
                    c.equals("Original", true) -> "ORIGINAL FOR RECIPIENT"
                    c.equals("Duplicate", true) -> "DUPLICATE FOR TRANSPORTER"
                    c.equals("Triplicate", true) -> "TRIPLICATE FOR SUPPLIER"
                    else -> c.uppercase()
                }
            }

        val pageW = 595f
        val pageH = 842f
        val leftX = 26f
        val rightX = 569f
        val contentW = rightX - leftX // 543f

        // Razor-sharp aligned column coordinates across 543pt A4 content width
        val colItemLeft = leftX + 4f        // 30
        val colItemMaxW = 198f              // ends at 228
        val colHsnLeft = 232f               // width ~48
        val colQtyRight = 340f              // width ~58 (right aligned)
        val colRateRight = 402f             // width ~58
        val colDiscRight = 444f             // width ~38
        val colGstRight = 486f              // width ~38
        val colTotalRight = rightX - 4f     // 565, width ~74

        val logoBmp = FirmMediaStore.loadBitmap(context, firm.id, "logo")
        val signBmp = if (includeBankAndSign) FirmMediaStore.loadBitmap(context, firm.id, "sign") else null

        val shipLineText = if (shipAddr.isNotBlank() || meta.stateOfSupply.isNotBlank()) {
            buildString {
                if (shipAddr.isNotBlank()) append("Ship To: ${shipAddr.replace("\n", " ").trim()}  ")
                if (meta.stateOfSupply.isNotBlank()) append("State of Supply: ${meta.stateOfSupply}")
            }.trim()
        } else ""

        val logisticsText = buildList {
            if (meta.ewayBillNo.isNotBlank()) add("E-Way: ${meta.ewayBillNo}")
            if (trans.transportName.isNotBlank()) add("Trans: ${trans.transportName}")
            if (trans.vehicle.isNotBlank()) add("Veh: ${trans.vehicle}")
            if (trans.transportName.isNotBlank() || trans.vehicle.isNotBlank() || trans.deliveryLocation.isNotBlank()) {
                if (trans.nag.isNotBlank()) add("NAG: ${trans.nag}")
            }
            if (trans.deliveryLocation.isNotBlank()) add("Del: ${trans.deliveryLocation}")
            if (txn.dueDate.isNotBlank()) add("Due: ${txn.dueDate}")
        }.joinToString("  |  ")

        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val totalTaxable = taxBd.netTaxable
        val totalTax = taxBd.netTax
        val discFactor = taxBd.discFactor
        val hsnGroups = lines.groupBy { it.hsn.ifBlank { "NA" } to it.gst }.entries.take(10)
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
            val baseTitle = if (template == "Compact") 14.5f else 17f
            val baseBody = if (template == "Compact") 8.6f else 9.2f
            val s = scale.coerceIn(0.45f, 1.0f)
            return InvMetrics(
                s = s,
                topY = 14f + 16f * s,
                footerY = pageH - (10f + 10f * s),
                titleP = Paint().apply { color = accentColor; textSize = baseTitle * s; isFakeBoldText = true; isAntiAlias = true },
                boldP = Paint().apply { color = Color.BLACK; textSize = (baseBody + 0.6f) * s; isFakeBoldText = true; isAntiAlias = true },
                boldRightP = Paint().apply { color = Color.BLACK; textSize = (baseBody + 0.6f) * s; isFakeBoldText = true; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                textP = Paint().apply { color = Color.DKGRAY; textSize = baseBody * s; isAntiAlias = true },
                textRightP = Paint().apply { color = Color.DKGRAY; textSize = baseBody * s; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                descP = Paint().apply { color = Color.parseColor("#1565C0"); textSize = 8.0f * s; isAntiAlias = true },
                smallP = Paint().apply { color = Color.GRAY; textSize = 7.9f * s; isAntiAlias = true },
                smallRightP = Paint().apply { color = Color.GRAY; textSize = 7.9f * s; isAntiAlias = true; textAlign = Paint.Align.RIGHT },
                lineP = Paint().apply { color = Color.LTGRAY; strokeWidth = (0.8f * s).coerceAtLeast(0.45f) },
                headerBgP = Paint().apply { color = headerBgColor },
                softBgP = Paint().apply { color = softGrayBg },
                tblBorderP = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = (0.5f * s).coerceAtLeast(0.35f) },
                logoBoxW = 46f * s,
                logoBoxH = 40f * s,
                signBoxW = 108f * s,
                signBoxH = 38f * s,
                itemLineH = 11.2f * s,
                descLineH = 9.6f * s,
                metaLineH = 9.4f * s,
                rowGap = 4.2f * s,
                tblHdrH = 17.5f * s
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
                val descLines = if (cleanDesc.isNotBlank()) wrapTextToWidth(cleanDesc, m.descP, colItemMaxW - 6f, maxLines = 2) else emptyList()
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
            h += 12.5f * m.s // Bill To / Bill No line
            if (shipLineText.isNotBlank()) h += 10.5f * m.s
            if (logisticsText.isNotBlank()) h += 10.5f * m.s
            h += 5f * m.s // space before table header
            h += m.tblHdrH
            h += 4f * m.s // breathing gap before first item
            return h
        }

        fun measureSummaryAndFooterHeight(m: InvMetrics): Float {
            var h = 6f * m.s // divider gap
            h += 12f * m.s // taxable
            h += 12f * m.s // IGST or CGST+SGST
            if (meta.billDiscAmt > 0.0) h += 11.5f * m.s
            if (txn.extraCharge != 0.0) h += 11.5f * m.s
            if (txn.roundOff != 0.0) h += 11.5f * m.s
            h += 13.5f * m.s // Grand Total
            h += 12f * m.s // Paid / Due
            h += 13f * m.s // Amount in words
            if (hsnGroups.isNotEmpty()) {
                h += 14f * m.s + hsnGroups.size * (10.5f * m.s) + 4f * m.s
            }
            if (meta.userNote.isNotBlank()) h += 12f * m.s
            if (includeBankAndSign) {
                val leftBankH = (if (hasBankLine) 11.5f * m.s else 0f) + (if (hasUpiLine) 11f * m.s else 0f)
                val rightSignH = (if (signBmp != null) m.signBoxH + 2f * m.s else 18f * m.s) + 12f * m.s
                h += 8f * m.s + max(leftBankH, rightSignH)
            }
            h += 16f * m.s // bottom footer clearance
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
            canvas.drawText(copyLabel, rightX, y + 9f * m.s, m.smallRightP)
            y += 13f * m.s
            if (firm.addr.isNotBlank()) {
                val addrLine = wrapTextToWidth(firm.addr.replace("\n", " "), m.textP, titleMaxW + 10f, maxLines = 1).firstOrNull() ?: ""
                canvas.drawText(addrLine, textX, y, m.textP)
                y += 10.8f * m.s
            }
            if (firm.gstin.isNotBlank() || firm.phone.isNotBlank()) {
                val metaFirm = "GSTIN: ${firm.gstin.ifBlank { "-" }}  |  Ph: ${firm.phone.ifBlank { "-" }}  |  State: ${firm.state}"
                canvas.drawText(wrapTextToWidth(metaFirm, m.textP, rightX - textX - 4f, maxLines = 1).firstOrNull() ?: metaFirm, textX, y, m.textP)
                y += 10.8f * m.s
            }
            val logoBottom = blockStartTop + m.logoBoxH + 2f * m.s
            if (logoBmp != null && y < logoBottom) y = logoBottom

            y += 2f * m.s
            canvas.drawLine(leftX, y, rightX, y, m.lineP)
            y += 11f * m.s

            canvas.drawText("Bill To: ${txn.partyName.take(44)}", leftX, y, m.boldP)
            canvas.drawText("Bill No: ${txn.no.ifBlank { "-" }}   Date: ${txn.date}", rightX, y, m.textRightP)
            y += 10.5f * m.s
            if (shipLineText.isNotBlank()) {
                canvas.drawText(wrapTextToWidth(shipLineText, m.smallP, contentW, maxLines = 1).firstOrNull() ?: "", leftX, y, m.smallP)
                y += 10f * m.s
            }
            if (logisticsText.isNotBlank()) {
                canvas.drawText(wrapTextToWidth(logisticsText, m.smallP, contentW, maxLines = 1).firstOrNull() ?: "", leftX, y, m.smallP)
                y += 10f * m.s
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
            var y = startY + 2f * m.s
            canvas.drawLine(leftX, y, rightX, y, m.lineP)
            y += 11.5f * m.s

            canvas.drawText("Payment Mode: ${txn.payMode}", leftX, y, m.textP)
            canvas.drawText("${if (discFactor < 0.9999) "Net Taxable (Post Disc)" else "Taxable Value"}: Rs. %.2f".format(totalTaxable), rightX, y, m.textRightP)
            y += 11.2f * m.s

            if (txn.isInterState) {
                canvas.drawText("IGST: Rs. %.2f".format(totalTax), rightX, y, m.textRightP)
            } else {
                canvas.drawText("CGST: Rs. %.2f  |  SGST: Rs. %.2f".format(totalTax / 2.0, totalTax / 2.0), rightX, y, m.textRightP)
            }
            y += 11.2f * m.s

            if (meta.billDiscAmt > 0.0) {
                canvas.drawText("Bill Discount (%.1f%%): -Rs. %.2f".format(meta.billDiscPct, meta.billDiscAmt), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (txn.extraCharge != 0.0) {
                canvas.drawText("Packing / Freight: Rs. %.2f".format(txn.extraCharge), rightX, y, m.textRightP)
                y += 11f * m.s
            }
            if (txn.roundOff != 0.0) {
                canvas.drawText("Round Off: Rs. %.2f".format(txn.roundOff), rightX, y, m.textRightP)
                y += 11f * m.s
            }

            canvas.drawText("Grand Total: Rs. %.2f".format(txn.total), rightX, y + 1f * m.s, m.boldRightP)
            y += 12.5f * m.s
            canvas.drawText("Paid: Rs. %.2f   |   Due: Rs. %.2f".format(txn.paidAmt, txn.balDue), rightX, y, m.textRightP)
            y += 12f * m.s

            val wordsLine = "Amount in Words: ${amountToIndianWords(txn.total)}"
            canvas.drawText(wrapTextToWidth(wordsLine, m.boldP, contentW, maxLines = 1).firstOrNull() ?: wordsLine, leftX, y, m.boldP)
            y += 11f * m.s

            if (hsnGroups.isNotEmpty()) {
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
                hsnGroups.forEach { (key, grp) ->
                    val grpTaxable = grp.sumOf { it.taxable } * discFactor
                    val grpTax = grp.sumOf { it.tax } * discFactor
                    canvas.drawText(key.first.take(12), leftX + 4f, y, m.smallP)
                    canvas.drawText("%.2f".format(grpTaxable), 200f, y, m.smallRightP)
                    canvas.drawText("%.0f%%".format(key.second), 268f, y, m.smallRightP)
                    if (txn.isInterState) {
                        canvas.drawText("%.2f".format(grpTax), 390f, y, m.smallRightP)
                    } else {
                        canvas.drawText("%.2f".format(grpTax / 2.0), 345f, y, m.smallRightP)
                        canvas.drawText("%.2f".format(grpTax / 2.0), 435f, y, m.smallRightP)
                    }
                    canvas.drawText("%.2f".format(grpTax), rightX - 4f, y, m.smallRightP)
                    y += 10.2f * m.s
                }
                y += 3f * m.s
            }

            if (meta.userNote.isNotBlank()) {
                canvas.drawText(wrapTextToWidth("Note: ${meta.userNote}", m.smallP, contentW, maxLines = 1).firstOrNull() ?: "", leftX, y + 3f * m.s, m.smallP)
                y += 11f * m.s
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
            val leftFoot = if (useSinglePageMode && m.s < 0.99f) "Generated by Salab Accounting  •  Auto-Fit A4 (${(m.s * 100).toInt()}%)" else "Generated by Salab Accounting"
            canvas.drawText(leftFoot, leftX, m.footerY, m.smallP)
            canvas.drawText(copyPageLabel, rightX, m.footerY, m.smallRightP)
        }

        copyLabels.forEach { copyLabel ->
            val headerTag = if (txn.type == "Sale") "TAX INVOICE" else txn.type.uppercase()
            var copyPageIdx = 1
            pageNum += 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pageNum).create())
            var canvas = page.canvas
            var y = drawHeader(canvas, copyLabel, if (useSinglePageMode) headerTag else "$headerTag (P$copyPageIdx)")

            prepLines.forEach { pl ->
                if (!useSinglePageMode && y + pl.height > m.footerY - 22f * m.s) {
                    canvas.drawText("Continued on next page...", rightX, m.footerY, m.smallRightP)
                    canvas.drawText("Generated by Salab Accounting", leftX, m.footerY, m.smallP)
                    pdf.finishPage(page)
                    copyPageIdx += 1
                    pageNum += 1
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pageNum).create())
                    canvas = page.canvas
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
                canvas.drawText(if (l.discountPct > 0) "%.0f%%".format(l.discountPct) else "-", colDiscRight, rowY, m.textRightP)
                canvas.drawText("%.0f%%".format(l.gst), colGstRight, rowY, m.textRightP)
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
                canvas.drawText("Generated by Salab Accounting", leftX, m.footerY, m.smallP)
                pdf.finishPage(page)
                copyPageIdx += 1
                pageNum += 1
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, copyLabel, "$headerTag (P$copyPageIdx)")
            }

            val pageLbl = if (useSinglePageMode) "Page 1 of 1" else "Page $copyPageIdx"
            drawTotalsAndFooter(canvas, y, pageLbl)
            pdf.finishPage(page)
        }

        logoBmp?.recycle()
        signBmp?.recycle()
        val file = File(context.cacheDir, "${txn.type}_${txn.no.ifBlank { "Bill" }}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
    }

    fun generateThermalReceiptPdf(context: Context, firm: FirmEntity, txn: TxnEntity, printingBank: BankEntity? = null) {
        val meta = parseTxnMeta(txn.note, "")
        val trans = parseTransportDetails(txn.transport)
        val lines: List<BillLine> = try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            GsonBuilder().create().fromJson(txn.itemsJson, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }

        val thLogo = FirmMediaStore.loadBitmap(context, firm.id, "logo")
        val thSign = FirmMediaStore.loadBitmap(context, firm.id, "sign")
        val extraLineCount = lines.count { it.description.isNotBlank() } + lines.count { it.batchNo.isNotBlank() || it.mfgDate.isNotBlank() }
        val width = 226
        val extraMediaH = (if (thLogo != null) 42 else 0) + (if (thSign != null) 38 else 0) + (if (printingBank != null || firm.bank.isNotBlank()) 14 else 0)
        val height = (275 + extraMediaH + lines.size * 26 + extraLineCount * 11).coerceAtLeast(320)
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val centerBold = Paint().apply { color = Color.BLACK; textSize = 11f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        val centerSmall = Paint().apply { color = Color.DKGRAY; textSize = 8.5f; textAlign = Paint.Align.CENTER }
        val leftBold = Paint().apply { color = Color.BLACK; textSize = 9f; isFakeBoldText = true }
        val leftText = Paint().apply { color = Color.DKGRAY; textSize = 8.5f }
        val descText = Paint().apply { color = Color.parseColor("#1565C0"); textSize = 7.8f }
        val rightText = Paint().apply { color = Color.BLACK; textSize = 8.5f; textAlign = Paint.Align.RIGHT }
        val linePaint = Paint().apply { color = Color.DKGRAY; strokeWidth = 0.8f }

        var y = 16f
        if (thLogo != null) {
            drawBitmapFit(canvas, thLogo, (width - 42f) / 2f, y, 42f, 36f, centerH = true, centerV = true)
            y += 42f
        } else {
            y = 20f
        }
        canvas.drawText(firm.name.uppercase().take(28), width / 2f, y, centerBold)
        y += 12f
        if (firm.gstin.isNotBlank()) {
            canvas.drawText("GSTIN: ${firm.gstin}", width / 2f, y, centerSmall)
            y += 11f
        }
        if (firm.phone.isNotBlank()) {
            canvas.drawText("Ph: ${firm.phone}", width / 2f, y, centerSmall)
            y += 11f
        }
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f

        canvas.drawText("${txn.type} #${txn.no}", 10f, y, leftBold)
        canvas.drawText(txn.date, width - 10f, y, rightText)
        y += 12f
        canvas.drawText("Party: ${txn.partyName.take(26)}", 10f, y, leftText)
        y += 10f
        if (trans.transportName.isNotBlank() || trans.nag.isNotBlank()) {
            canvas.drawText("Trans: ${trans.transportName.take(14)} NAG:${trans.nag}", 10f, y, leftText)
            y += 10f
        }
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f

        canvas.drawText("Item", 10f, y, leftBold)
        canvas.drawText("Amt", width - 10f, y, rightText)
        y += 11f

        lines.forEach { l ->
            canvas.drawText(l.name.take(26), 10f, y, leftText)
            canvas.drawText("%.2f".format(l.total), width - 10f, y, rightText)
            y += 10f
            if (l.description.isNotBlank()) {
                canvas.drawText(l.description.replace("\n", " ").take(34), 12f, y, descText)
                y += 10f
            }
            if (l.batchNo.isNotBlank() || l.mfgDate.isNotBlank()) {
                canvas.drawText("Batch:${l.batchNo} Mfg:${l.mfgDate}".take(34), 12f, y, leftText)
                y += 10f
            }
            val sub = "${l.qty} ${l.unit} x %.2f (GST %.0f%%)".format(l.rate, l.gst)
            canvas.drawText(sub, 10f, y, leftText)
            y += 12f
        }

        val totalTax = lines.sumOf { it.tax }
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f
        if (txn.isInterState) {
            canvas.drawText("IGST", 10f, y, leftText)
            canvas.drawText("%.2f".format(totalTax), width - 10f, y, rightText)
            y += 11f
        } else {
            canvas.drawText("CGST + SGST", 10f, y, leftText)
            canvas.drawText("%.2f".format(totalTax), width - 10f, y, rightText)
            y += 11f
        }
        if (meta.billDiscAmt > 0.0) {
            canvas.drawText("Bill Disc", 10f, y, leftText)
            canvas.drawText("-%.2f".format(meta.billDiscAmt), width - 10f, y, rightText)
            y += 11f
        }
        if (txn.extraCharge != 0.0) {
            canvas.drawText("Freight/Pack", 10f, y, leftText)
            canvas.drawText("%.2f".format(txn.extraCharge), width - 10f, y, rightText)
            y += 11f
        }
        if (txn.roundOff != 0.0) {
            canvas.drawText("Round Off", 10f, y, leftText)
            canvas.drawText("%.2f".format(txn.roundOff), width - 10f, y, rightText)
            y += 11f
        }

        canvas.drawText("TOTAL", 10f, y + 2f, leftBold)
        canvas.drawText("Rs. %.2f".format(txn.total), width - 10f, y + 2f, rightText)
        y += 14f
        canvas.drawText("Paid: %.2f | Due: %.2f".format(txn.paidAmt, txn.balDue), 10f, y, leftText)
        if (meta.userNote.isNotBlank()) {
            y += 12f
            canvas.drawText(meta.userNote.take(32), 10f, y, leftText)
        }
        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        if (bName.isNotBlank() || bAc.isNotBlank()) {
            y += 12f
            canvas.drawText("$bName | A/C:${bAc.ifBlank { "-" }}".take(36), width / 2f, y, centerSmall)
        }
        if (thSign != null) {
            y += 8f
            drawBitmapFit(canvas, thSign, (width - 80f) / 2f, y, 80f, 26f, centerH = true, centerV = true)
            y += 30f
            canvas.drawText("Authorized Signatory", width / 2f, y, centerSmall)
        }
        y += 16f
        canvas.drawText("Thank You! Visit Again", width / 2f, y, centerSmall)

        thLogo?.recycle()
        thSign?.recycle()
        pdf.finishPage(page)
        val file = File(context.cacheDir, "Thermal_${txn.type}_${txn.no.ifBlank { "Bill" }}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Share Thermal 80mm Receipt")
    }

    fun generateRateCardPdf(context: Context, firm: FirmEntity, items: List<ItemEntity>, isWholesale: Boolean) {
        val data = ReportDataset(
            reportId = "rate_card",
            title = if (isWholesale) "Wholesale Rate Card" else "Retail Rate Card",
            category = "Item/Stock",
            dateRangeLabel = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date()),
            filterSummary = if (isWholesale) "Wholesale Price List (GST Inclusive)" else "Retail Price List",
            kpis = listOf(ReportKpi("Total Items", "${items.size}")),
            headers = listOf("Item Name", "HSN", "Unit", "GST%", "Rate (Rs.)"),
            rows = items.map { itm ->
                val r = if (isWholesale && itm.wholeRate > 0) itm.wholeRate else itm.saleRate
                listOf(itm.name, itm.hsn.ifBlank { "-" }, itm.unit, "%.0f%%".format(itm.gst), "%.2f".format(r))
            },
            colWeights = listOf(2.8f, 1.0f, 0.8f, 0.8f, 1.1f),
            numericCols = setOf(4)
        )
        generateMultiPageReportPdf(context, firm, data, orientation = "Portrait")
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
                else if (cleanNote.isNotBlank() && t.type in setOf("Sale Return", "Purchase Return")) append(" • ${cleanNote.take(18)}")
            }.trim()
            rows.add(listOf(
                t.date,
                desc,
                t.payMode,
                if (dr > 0) "%.2f".format(dr) else "-",
                if (cr > 0) "%.2f".format(cr) else "-",
                "%.2f".format(runBal)
            ))
        }
        val balLabel = if (party.bal >= 0) "Receivable" else "Payable"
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
            numericCols = setOf(3, 4, 5)
        )
        generateMultiPageReportPdf(context, firm, data, orientation = "Portrait")
    }
}
