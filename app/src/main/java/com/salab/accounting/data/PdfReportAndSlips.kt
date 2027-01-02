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


// ---------- MULTI-PAGE A4 PDF GENERATOR (AUTO PORTRAIT/LANDSCAPE + REPEATING HEADERS + EXACT PAGE X OF Y) ----------

internal fun NativeExportUtils.wrapTextToWidth(text: String, paint: Paint, maxWidth: Float, maxLines: Int = 3): List<String> {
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

private fun NativeExportUtils.drawPdfSummaryTable(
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

internal fun NativeExportUtils.generateMultiPageReportPdfImpl(
    context: Context,
    firm: FirmEntity,
    data: ReportDataset,
    orientation: String,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.generatePartyLedgerPdfImpl(context: Context, firm: FirmEntity, party: PartyEntity, txns: List<TxnEntity>) {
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
        if (openingBal > 0) "%.2f".format(Locale.US, openingBal) else "-",
        if (openingBal < 0) "%.2f".format(Locale.US, -openingBal) else "-",
        "%.2f".format(Locale.US, runBal)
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
            if (dr > 0) "%.2f".format(Locale.US, dr) else "-",
            if (cr > 0) "%.2f".format(Locale.US, cr) else "-",
            "%.2f".format(Locale.US, runBal)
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
            ReportKpi("Total Debit", "Rs. %.2f".format(Locale.US, totalDr), "#1565C0"),
            ReportKpi("Total Credit", "Rs. %.2f".format(Locale.US, totalCr), "#15803D"),
            ReportKpi("Closing ($balLabel)", "Rs. %.2f".format(Locale.US, kotlin.math.abs(runBal)), if (runBal >= 0) "#15803D" else "#EA580C")
        ),
        headers = listOf("Date", "Type / No", "Mode", "Debit", "Credit", "Balance"),
        rows = rows,
        totalsRow = listOf("Closing", "${sorted.size} entries", "", "%.2f".format(Locale.US, totalDr), "%.2f".format(Locale.US, totalCr), "%.2f".format(Locale.US, runBal)),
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

internal fun NativeExportUtils.sharePaymentReceiptTextImpl(
    context: Context,
    firm: FirmEntity,
    txn: TxnEntity,
    party: PartyEntity?,
    allTxns: List<TxnEntity>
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

internal fun NativeExportUtils.generatePaymentReceiptPdfImpl(
    context: Context,
    firm: FirmEntity,
    txn: TxnEntity,
    party: PartyEntity?,
    allTxns: List<TxnEntity>,
    includeBankAndSign: Boolean,
    printingBank: BankEntity?,
    saveToDownloads: Boolean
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

internal fun NativeExportUtils.shareProductionSlipTextImpl(
    context: Context,
    firm: FirmEntity?,
    prod: ProductionEntity,
    fgItem: ItemEntity?,
    bom: BomEntity?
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

internal fun NativeExportUtils.generateProductionSlipPdfImpl(
    context: Context,
    firm: FirmEntity?,
    prod: ProductionEntity,
    fgItem: ItemEntity?,
    bom: BomEntity?,
    includeSign: Boolean,
    saveToDownloads: Boolean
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
