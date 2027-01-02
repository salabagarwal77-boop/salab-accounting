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
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.features.attachments.TxnAttachmentStore
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.RecurringBillTemplate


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

private fun NativeExportUtils.buildXlsxWorksheetXml(firm: FirmEntity, data: ReportDataset): String {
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

internal fun NativeExportUtils.buildMultiSheetXlsxBytesImpl(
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

internal fun NativeExportUtils.exportMultiSheetXlsxReportImpl(
    context: Context,
    firm: FirmEntity,
    sheets: List<Pair<String, ReportDataset>>,
    fileNameTitle: String,
    dateRangeLabel: String,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.exportXlsxReportImpl(
    context: Context,
    firm: FirmEntity,
    data: ReportDataset,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.exportReportCsvImpl(
    context: Context,
    firm: FirmEntity,
    data: ReportDataset,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.exportReportJsonImpl(
    context: Context,
    firm: FirmEntity,
    data: ReportDataset,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.shareReportTextSummaryImpl(context: Context, firm: FirmEntity, data: ReportDataset) {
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

internal fun NativeExportUtils.exportCsvReportImpl(
    context: Context,
    fileName: String,
    header: List<String>,
    rows: List<List<String>>,
    saveToDownloads: Boolean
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

/**
 * Multi-firm backup exporter.
 * destination: "phone" (Downloads/SalabAccounting), "email" (mail chooser), "share" (generic share), or "auto" (silent local save)
 */
private data class MultiFirmBackupBundle(
    val json: String,
    val partyCount: Int,
    val itemCount: Int,
    val txnCount: Int,
    val bankCount: Int
)

private suspend fun NativeExportUtils.buildMultiFirmBackupBundle(
    context: Context,
    dao: AppDao,
    selectedFirms: List<FirmEntity>
): MultiFirmBackupBundle? {
    if (selectedFirms.isEmpty()) return null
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
        val batchesAll = mutableListOf<ItemBatchEntity>()
        val serialsAll = mutableListOf<ItemSerialEntity>()
        val yieldLogsAll = mutableListOf<MfgYieldLogEntity>()
        val jobWorkAll = mutableListOf<JobWorkChallanEntity>()
        val routeAssignAll = mutableListOf<RouteAssignmentEntity>()
        val beatOrdersAll = mutableListOf<BeatOrderEntity>()
        val projectSitesAll = mutableListOf<ProjectSiteEntity>()
        val projectEntriesAll = mutableListOf<ProjectEntryEntity>()
        val rentalLedgersAll = mutableListOf<RentalLedgerEntity>()
        val firmMedia = linkedMapOf<String, Map<String, String>>()
        val partyMetaMap = linkedMapOf<String, PartyExtraMeta>()
        val itemMetaMap = linkedMapOf<String, ItemExtraMeta>()
        val recurringByFirm = linkedMapOf<String, List<RecurringBillTemplate>>()
        val attachmentB64Map = linkedMapOf<String, String>()

        selectedFirms.forEach { f ->
            val fParties = dao.getPartiesForFirm(f.id)
            val fItems = dao.getItemsForFirm(f.id)
            partiesAll.addAll(fParties)
            itemsAll.addAll(fItems)
            fParties.forEach { p -> partyMetaMap[p.id.toString()] = AppPrefs.getPartyMeta(context, p.id) }
            fItems.forEach { itm -> itemMetaMap[itm.id.toString()] = AppPrefs.getItemMeta(context, itm.id) }
            val fTxns = dao.getTxnsForFirm(f.id)
            txnsAll.addAll(fTxns)
            recurringByFirm[f.id.toString()] = BillingPackPrefs.getTemplatesForFirm(context, f.id)
            fTxns.forEach { t ->
                TxnAttachmentCodec.parseAttachmentNames(t.note).forEach { fname ->
                    if (!attachmentB64Map.containsKey(fname)) {
                        TxnAttachmentStore.encodeFileBase64(context, fname)?.let { b64 ->
                            attachmentB64Map[fname] = b64
                        }
                    }
                }
            }
            bomsAll.addAll(dao.getBomsForFirm(f.id))
            val fBanks = dao.getBanksForFirm(f.id)
            banksAll.addAll(fBanks)
            prodsAll.addAll(dao.getProductionsForFirm(f.id))
            chequesAll.addAll(dao.getChequesForFirm(f.id))
            loansAll.addAll(dao.getLoansForFirm(f.id))
            assetsAll.addAll(dao.getAssetsForFirm(f.id))
            godownsAll.addAll(dao.getGodownsForFirm(f.id))
            batchesAll.addAll(dao.getItemBatchesForFirm(f.id))
            serialsAll.addAll(dao.getItemSerialsForFirm(f.id))
            yieldLogsAll.addAll(dao.getMfgYieldLogsForFirm(f.id))
            jobWorkAll.addAll(dao.getJobWorkChallansForFirm(f.id))
            routeAssignAll.addAll(dao.getRouteAssignmentsForFirm(f.id))
            beatOrdersAll.addAll(dao.getBeatOrdersForFirm(f.id))
            projectSitesAll.addAll(dao.getProjectSitesForFirm(f.id))
            projectEntriesAll.addAll(dao.getProjectEntriesForFirm(f.id))
            rentalLedgersAll.addAll(dao.getRentalLedgersForFirm(f.id))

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
            "version" to 24,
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
            "itemBatches" to batchesAll,
            "itemSerials" to serialsAll,
            "mfgYieldLogs" to yieldLogsAll,
            "jobWorkChallans" to jobWorkAll,
            "routeAssignments" to routeAssignAll,
            "beatOrders" to beatOrdersAll,
            "projectSites" to projectSitesAll,
            "projectEntries" to projectEntriesAll,
            "rentalLedgers" to rentalLedgersAll,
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
            "itemMeta" to itemMetaMap,
            "recurringTemplates" to recurringByFirm,
            "txnAttachments" to attachmentB64Map,
            "modulePrefs" to buildSafeModulePrefsSnapshot(context)
        )
    val json = sharedPrettyGson.toJson(payload)
    return MultiFirmBackupBundle(
        json = json,
        partyCount = partiesAll.size,
        itemCount = itemsAll.size,
        txnCount = txnsAll.size,
        bankCount = banksAll.size
    )
}

internal suspend fun NativeExportUtils.buildMultiFirmBackupJsonImpl(
    context: Context,
    dao: AppDao,
    selectedFirms: List<FirmEntity>
): String? = try {
    buildMultiFirmBackupBundle(context, dao, selectedFirms)?.json
} catch (_: Exception) {
    null
}

internal suspend fun NativeExportUtils.exportMultiFirmBackupImpl(
    context: Context,
    dao: AppDao,
    selectedFirms: List<FirmEntity>,
    destination: String,
    autoSilent: Boolean
): Boolean {
    return try {
        val bundle = buildMultiFirmBackupBundle(context, dao, selectedFirms) ?: return false
        val bytes = bundle.json.toByteArray(Charsets.UTF_8)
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
                    "Attached offline JSON backup for: $subjectNames\nParties: ${bundle.partyCount} | Items: ${bundle.itemCount} | Bills: ${bundle.txnCount} | Banks: ${bundle.bankCount}\n\nNote: Restore backup always creates a separate new firm so existing active firms stay safe."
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

internal fun NativeExportUtils.sanitizeFyFileNameImpl(firmName: String, fyLabel: String): String {
    val fSlug = firmName.trim().replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(32).ifBlank { "Firm" }
    val ySlug = fyLabel.trim().replace(Regex("[^a-zA-Z0-9-]+"), "_").trim('_').take(16).ifBlank { "FY" }
    return "${fSlug}_${ySlug}.json"
}

/**
 * Builds & verifies a firm-specific Financial Year JSON backup (including logo, signature & printing bank).
 * Always saves to internal filesDir/fy_archives AND Downloads/SalabAccounting on Android 10+.
 * Never deletes or modifies Room data.
 */
internal suspend fun NativeExportUtils.exportFirmFyBackupImpl(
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
        val batchesAll = dao.getItemBatchesForFirm(firm.id)
        val serialsAll = dao.getItemSerialsForFirm(firm.id)
        val yieldLogsAll = dao.getMfgYieldLogsForFirm(firm.id)
        val jobWorkAll = dao.getJobWorkChallansForFirm(firm.id)
        val routeAssignAll = dao.getRouteAssignmentsForFirm(firm.id)
        val beatOrdersAll = dao.getBeatOrdersForFirm(firm.id)
        val projectSitesAll = dao.getProjectSitesForFirm(firm.id)
        val projectEntriesAll = dao.getProjectEntriesForFirm(firm.id)
        val rentalLedgersAll = dao.getRentalLedgersForFirm(firm.id)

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
            "version" to 24,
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
            "itemBatches" to batchesAll,
            "itemSerials" to serialsAll,
            "mfgYieldLogs" to yieldLogsAll,
            "jobWorkChallans" to jobWorkAll,
            "routeAssignments" to routeAssignAll,
            "beatOrders" to beatOrdersAll,
            "projectSites" to projectSitesAll,
            "projectEntries" to projectEntriesAll,
            "rentalLedgers" to rentalLedgersAll,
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

internal fun NativeExportUtils.listRollingAutoBackupsImpl(context: Context): List<File> {
    val dir = File(context.filesDir, "auto_backups")
    if (!dir.exists()) return emptyList()
    return dir.listFiles { f ->
        f.isFile && f.name.startsWith("Salab_AutoBackup_") && f.name != "Salab_AutoBackup_Latest.json" && f.name.endsWith(".json")
    }?.sortedByDescending { it.name }?.take(7) ?: emptyList()
}

internal fun NativeExportUtils.shareRollingBackupFileImpl(context: Context, file: File) {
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

internal fun NativeExportUtils.shareSavedFyBackupImpl(context: Context, savedFile: File, firmName: String, fyLabel: String) {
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

internal fun NativeExportUtils.exportJsonBackupImpl(
    context: Context,
    firms: List<FirmEntity>,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>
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

private val SAFE_MODULE_PREF_FILES = listOf(
    "salab_feature_hub_prefs",
    "salab_quick_pos_prefs",
    "salab_field_ops_prefs",
    "salab_tracking_prefs",
    "salab_projects_rental_prefs",
    "salab_gst_portal_prefs",
    "salab_whatsapp_prefs",
    "salab_upi_qr_prefs",
    "salab_bt_thermal_prefs",
    "salab_attachment_prefs",
    "salab_reorder_prefs",
    "salab_import_prefs",
    "salab_global_search_prefs",
    "salab_staff_mode_prefs",
    "salab_billing_pack_prefs",
    "salab_drive_backup_prefs"
)

private val EXCLUDED_MODULE_PREF_KEYS = mapOf(
    "salab_billing_pack_prefs" to setOf("recurring_templates_json"),
    "salab_drive_backup_prefs" to setOf("saf_folder_uri", "saf_folder_label", "saf_last_sync_ts")
)

private fun buildSafeModulePrefsSnapshot(context: Context): Map<String, Map<String, Map<String, Any>>> {
    val out = linkedMapOf<String, Map<String, Map<String, Any>>>()
    SAFE_MODULE_PREF_FILES.forEach { prefName ->
        val skipKeys = EXCLUDED_MODULE_PREF_KEYS[prefName].orEmpty()
        val entries = linkedMapOf<String, Map<String, Any>>()
        context.getSharedPreferences(prefName, Context.MODE_PRIVATE).all.forEach { (k, v) ->
            if (k in skipKeys || v == null) return@forEach
            val typed = when (v) {
                is Boolean -> mapOf("t" to "B", "v" to v)
                is Int -> mapOf("t" to "I", "v" to v)
                is Long -> mapOf("t" to "L", "v" to v)
                is Float -> if (v.isFinite()) mapOf("t" to "F", "v" to v) else null
                is String -> mapOf("t" to "S", "v" to v)
                else -> null
            }
            if (typed != null) entries[k] = typed
        }
        if (entries.isNotEmpty()) out[prefName] = entries
    }
    return out
}
