package com.salab.accounting.data

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.BillLine
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToLong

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
            "version" to 11,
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
            "godowns" to godowns
        )
        val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
        val file = File(context.cacheDir, "Salab_Accounting_Backup_Phase11.json")
        file.writeText(json, Charsets.UTF_8)
        AppPrefs.markBackupNow(context)
        shareFile(context, file, "application/json", "Save / Share JSON Backup")
    }

    fun exportCsvReport(context: Context, fileName: String, header: List<String>, rows: List<List<String>>) {
        val sb = StringBuilder()
        sb.appendLine(header.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
        rows.forEach { r ->
            sb.appendLine(r.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(context.cacheDir, safeName)
        file.writeText(sb.toString(), Charsets.UTF_8)
        shareFile(context, file, "text/csv", "Save / Share CSV")
    }

    fun generateInvoicePdf(context: Context, firm: FirmEntity, txn: TxnEntity, includeBankAndSign: Boolean = true, shipAddr: String = "", template: String = "Classic") {
        val pdf = PdfDocument()
        val accentHex = when (template) { "Tally" -> "#1E293B"; "Compact" -> "#0F766E"; else -> "#1565C0" }
        val headerBgHex = when (template) { "Tally" -> "#E2E8F0"; "Compact" -> "#CCFBF1"; else -> "#E3F2FD" }
        val titlePaint = Paint().apply { color = Color.parseColor(accentHex); textSize = if (template == "Compact") 15f else 18f; isFakeBoldText = true }
        val boldPaint = Paint().apply { color = Color.BLACK; textSize = 11f; isFakeBoldText = true }
        val textPaint = Paint().apply { color = Color.DKGRAY; textSize = 10f }
        val smallPaint = Paint().apply { color = Color.GRAY; textSize = 9f }
        val linePaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }

        val lines: List<BillLine> = try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            GsonBuilder().create().fromJson(txn.itemsJson, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }

        val perPage = 22
        val chunks = lines.chunked(perPage).ifEmpty { listOf(emptyList()) }

        chunks.forEachIndexed { pageIdx, pageLines ->
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageIdx + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas: Canvas = page.canvas

            var y = 38f
            canvas.drawText(firm.name.uppercase(), 32f, y, titlePaint)
            val headerTag = if (txn.type == "Sale") "TAX INVOICE" else txn.type.uppercase()
            val pageTag = if (chunks.size > 1) "$headerTag (P${pageIdx + 1}/${chunks.size})" else headerTag
            canvas.drawText(pageTag, 415f, y, boldPaint)
            y += 16f
            if (firm.addr.isNotBlank()) { canvas.drawText(firm.addr.take(78), 32f, y, textPaint); y += 13f }
            if (firm.gstin.isNotBlank() || firm.phone.isNotBlank()) {
                canvas.drawText("GSTIN: ${firm.gstin.ifBlank { "-" }}  |  Ph: ${firm.phone.ifBlank { "-" }}  |  State: ${firm.state}", 32f, y, textPaint)
                y += 13f
            }
            canvas.drawLine(32f, y, 563f, y, linePaint)
            y += 16f

            canvas.drawText("Bill To: ${txn.partyName}", 32f, y, boldPaint)
            canvas.drawText("Bill No: ${txn.no}   Date: ${txn.date}", 355f, y, textPaint)
            y += 13f
            if (shipAddr.isNotBlank()) {
                canvas.drawText("Ship To: ${shipAddr.take(78)}", 32f, y, smallPaint)
                y += 13f
            }
            if (txn.dueDate.isNotBlank() || txn.transport.isNotBlank()) {
                val meta = buildString {
                    if (txn.dueDate.isNotBlank()) append("Due: ${txn.dueDate}   ")
                    if (txn.transport.isNotBlank()) append("Transport/LR: ${txn.transport}")
                }
                canvas.drawText(meta.take(82), 32f, y, smallPaint)
                y += 13f
            }
            y += 5f

            canvas.drawRect(32f, y - 11f, 563f, y + 7f, Paint().apply { color = Color.parseColor(headerBgHex) })
            canvas.drawText("Item", 38f, y + 2f, boldPaint)
            canvas.drawText("HSN", 218f, y + 2f, boldPaint)
            canvas.drawText("Qty", 272f, y + 2f, boldPaint)
            canvas.drawText("Rate", 335f, y + 2f, boldPaint)
            canvas.drawText("Disc", 395f, y + 2f, boldPaint)
            canvas.drawText("GST%", 442f, y + 2f, boldPaint)
            canvas.drawText("Total", 495f, y + 2f, boldPaint)
            y += 20f

            pageLines.forEach { l ->
                canvas.drawText(l.name.take(28), 38f, y, textPaint)
                canvas.drawText(l.hsn.ifBlank { "-" }.take(8), 218f, y, smallPaint)
                canvas.drawText("${l.qty} ${l.unit}", 272f, y, textPaint)
                canvas.drawText("%.2f".format(l.rate), 335f, y, textPaint)
                canvas.drawText(if (l.discountPct > 0) "%.0f%%".format(l.discountPct) else "-", 395f, y, textPaint)
                canvas.drawText("%.0f%%".format(l.gst), 442f, y, textPaint)
                canvas.drawText("%.2f".format(l.total), 495f, y, textPaint)
                y += 16f
            }

            if (pageIdx == chunks.lastIndex) {
                val totalTaxable = lines.sumOf { it.taxable }
                val totalTax = lines.sumOf { it.tax }

                y += 6f
                canvas.drawLine(32f, y, 563f, y, linePaint)
                y += 16f

                canvas.drawText("Payment Mode: ${txn.payMode}", 32f, y, textPaint)
                canvas.drawText("Taxable Value: Rs. %.2f".format(totalTaxable), 375f, y, textPaint)
                y += 14f

                if (txn.isInterState) {
                    canvas.drawText("IGST: Rs. %.2f".format(totalTax), 375f, y, textPaint)
                    y += 14f
                } else {
                    canvas.drawText("CGST: Rs. %.2f  |  SGST: Rs. %.2f".format(totalTax / 2.0, totalTax / 2.0), 345f, y, textPaint)
                    y += 14f
                }

                if (txn.extraCharge != 0.0) {
                    canvas.drawText("Packing / Freight: Rs. %.2f".format(txn.extraCharge), 375f, y, textPaint)
                    y += 14f
                }
                if (txn.roundOff != 0.0) {
                    canvas.drawText("Round Off: Rs. %.2f".format(txn.roundOff), 375f, y, textPaint)
                    y += 14f
                }

                canvas.drawText("Grand Total: Rs. %.2f".format(txn.total), 375f, y + 2f, boldPaint)
                y += 16f
                canvas.drawText("Paid: Rs. %.2f   |   Due: Rs. %.2f".format(txn.paidAmt, txn.balDue), 375f, y, textPaint)
                y += 16f

                // Amount in Words
                canvas.drawText("Amount in Words: ${amountToIndianWords(txn.total)}".take(88), 32f, y, boldPaint)
                y += 16f

                // HSN-Wise Tax Breakup Summary Table (compact, up to 5 HSN groups)
                val hsnGroups = lines.groupBy { it.hsn.ifBlank { "NA" } to it.gst }.entries.take(5)
                if (hsnGroups.isNotEmpty() && y < 680f) {
                    canvas.drawRect(32f, y - 9f, 563f, y + 6f, Paint().apply { color = Color.parseColor("#F1F5F9") })
                    canvas.drawText("HSN", 38f, y + 2f, smallPaint)
                    canvas.drawText("Taxable", 145f, y + 2f, smallPaint)
                    canvas.drawText("GST%", 245f, y + 2f, smallPaint)
                    if (txn.isInterState) {
                        canvas.drawText("IGST", 320f, y + 2f, smallPaint)
                    } else {
                        canvas.drawText("CGST", 310f, y + 2f, smallPaint)
                        canvas.drawText("SGST", 390f, y + 2f, smallPaint)
                    }
                    canvas.drawText("Total Tax", 485f, y + 2f, smallPaint)
                    y += 15f
                    hsnGroups.forEach { (key, grp) ->
                        val grpTaxable = grp.sumOf { it.taxable }
                        val grpTax = grp.sumOf { it.tax }
                        canvas.drawText(key.first, 38f, y, smallPaint)
                        canvas.drawText("%.2f".format(grpTaxable), 145f, y, smallPaint)
                        canvas.drawText("%.0f%%".format(key.second), 245f, y, smallPaint)
                        if (txn.isInterState) {
                            canvas.drawText("%.2f".format(grpTax), 320f, y, smallPaint)
                        } else {
                            canvas.drawText("%.2f".format(grpTax / 2.0), 310f, y, smallPaint)
                            canvas.drawText("%.2f".format(grpTax / 2.0), 390f, y, smallPaint)
                        }
                        canvas.drawText("%.2f".format(grpTax), 485f, y, smallPaint)
                        y += 13f
                    }
                }

                if (txn.note.isNotBlank() && y < 735f) {
                    canvas.drawText("Note: ${txn.note.take(75)}", 32f, y + 6f, smallPaint)
                }

                if (includeBankAndSign) {
                    if (firm.bank.isNotBlank() || firm.ac.isNotBlank()) {
                        canvas.drawText("Bank: ${firm.bank}  |  A/C: ${firm.ac}  |  IFSC: ${firm.ifsc}", 32f, 765f, smallPaint)
                    }
                    canvas.drawText("Authorized Signatory", 440f, 800f, boldPaint)
                }
            }
            canvas.drawText("Generated by Salab Accounting", 32f, 800f, smallPaint)
            pdf.finishPage(page)
        }

        val file = File(context.cacheDir, "${txn.type}_${txn.no.ifBlank { "Bill" }}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
    }

    fun generateThermalReceiptPdf(context: Context, firm: FirmEntity, txn: TxnEntity) {
        val lines: List<BillLine> = try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            GsonBuilder().create().fromJson(txn.itemsJson, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }

        val width = 226
        val height = (250 + lines.size * 26).coerceAtLeast(320)
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val centerBold = Paint().apply { color = Color.BLACK; textSize = 11f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        val centerSmall = Paint().apply { color = Color.DKGRAY; textSize = 8.5f; textAlign = Paint.Align.CENTER }
        val leftBold = Paint().apply { color = Color.BLACK; textSize = 9f; isFakeBoldText = true }
        val leftText = Paint().apply { color = Color.DKGRAY; textSize = 8.5f }
        val rightText = Paint().apply { color = Color.BLACK; textSize = 8.5f; textAlign = Paint.Align.RIGHT }
        val linePaint = Paint().apply { color = Color.DKGRAY; strokeWidth = 0.8f }

        var y = 20f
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
        canvas.drawLine(8f, y, width - 8f, y, linePaint)
        y += 12f

        canvas.drawText("Item", 10f, y, leftBold)
        canvas.drawText("Amt", width - 10f, y, rightText)
        y += 11f

        lines.forEach { l ->
            canvas.drawText(l.name.take(26), 10f, y, leftText)
            canvas.drawText("%.2f".format(l.total), width - 10f, y, rightText)
            y += 10f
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
        y += 16f
        canvas.drawText("Thank You! Visit Again", width / 2f, y, centerSmall)

        pdf.finishPage(page)
        val file = File(context.cacheDir, "Thermal_${txn.type}_${txn.no.ifBlank { "Bill" }}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Share Thermal 80mm Receipt")
    }

    fun generateRateCardPdf(context: Context, firm: FirmEntity, items: List<ItemEntity>, isWholesale: Boolean) {
        val pdf = PdfDocument()
        val accentHex = when (template) { "Tally" -> "#1E293B"; "Compact" -> "#0F766E"; else -> "#1565C0" }
        val headerBgHex = when (template) { "Tally" -> "#E2E8F0"; "Compact" -> "#CCFBF1"; else -> "#E3F2FD" }
        val titlePaint = Paint().apply { color = Color.parseColor(accentHex); textSize = if (template == "Compact") 15f else 18f; isFakeBoldText = true }
        val boldPaint = Paint().apply { color = Color.BLACK; textSize = 12f; isFakeBoldText = true }
        val textPaint = Paint().apply { color = Color.DKGRAY; textSize = 11f }

        val perPage = 36
        val chunks = items.chunked(perPage).ifEmpty { listOf(emptyList()) }

        chunks.forEachIndexed { pageIdx, pageItems ->
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageIdx + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas: Canvas = page.canvas

            var y = 42f
            canvas.drawText("${firm.name.uppercase()} — RATE CARD (P${pageIdx + 1})", 32f, y, titlePaint)
            y += 18f
            canvas.drawText(if (isWholesale) "Wholesale Price List (GST Inclusive)" else "Retail Price List", 32f, y, textPaint)
            y += 22f

            canvas.drawRect(32f, y - 12f, 563f, y + 8f, Paint().apply { color = Color.parseColor("#E3F2FD") })
            canvas.drawText("Item Name", 38f, y + 2f, boldPaint)
            canvas.drawText("HSN", 290f, y + 2f, boldPaint)
            canvas.drawText("Unit", 370f, y + 2f, boldPaint)
            canvas.drawText("GST%", 430f, y + 2f, boldPaint)
            canvas.drawText("Rate (Rs.)", 495f, y + 2f, boldPaint)
            y += 22f

            pageItems.forEach { it ->
                val r = if (isWholesale && it.wholeRate > 0) it.wholeRate else it.saleRate
                canvas.drawText(it.name.take(36), 38f, y, textPaint)
                canvas.drawText(it.hsn.ifBlank { "-" }, 290f, y, textPaint)
                canvas.drawText(it.unit, 370f, y, textPaint)
                canvas.drawText("%.0f%%".format(it.gst), 430f, y, textPaint)
                canvas.drawText("%.2f".format(r), 495f, y, boldPaint)
                y += 18f
            }
            pdf.finishPage(page)
        }

        val file = File(context.cacheDir, "Salab_Rate_Card.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Rate Card PDF")
    }

    fun generatePartyLedgerPdf(context: Context, firm: FirmEntity, party: PartyEntity, txns: List<TxnEntity>) {
        val pdf = PdfDocument()
        val accentHex = when (template) { "Tally" -> "#1E293B"; "Compact" -> "#0F766E"; else -> "#1565C0" }
        val headerBgHex = when (template) { "Tally" -> "#E2E8F0"; "Compact" -> "#CCFBF1"; else -> "#E3F2FD" }
        val titlePaint = Paint().apply { color = Color.parseColor(accentHex); textSize = if (template == "Compact") 15f else 18f; isFakeBoldText = true }
        val boldPaint = Paint().apply { color = Color.BLACK; textSize = 12f; isFakeBoldText = true }
        val textPaint = Paint().apply { color = Color.DKGRAY; textSize = 11f }
        val linePaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }

        val perPage = 32
        val chunks = txns.chunked(perPage).ifEmpty { listOf(emptyList()) }

        chunks.forEachIndexed { pageIdx, pageTxns ->
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageIdx + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas: Canvas = page.canvas

            var y = 42f
            canvas.drawText("${firm.name.uppercase()} — PARTY LEDGER (P${pageIdx + 1})", 32f, y, titlePaint)
            y += 18f
            canvas.drawText("Party: ${party.name}  |  Ph: ${party.phone.ifBlank { "-" }}  |  GSTIN: ${party.gstin.ifBlank { "-" }}", 32f, y, textPaint)
            y += 16f
            val balLabel = if (party.bal >= 0) "Closing Receivable: Rs. %.2f".format(party.bal) else "Closing Payable: Rs. %.2f".format(kotlin.math.abs(party.bal))
            canvas.drawText(balLabel, 32f, y, boldPaint)
            y += 18f
            canvas.drawLine(32f, y, 563f, y, linePaint)
            y += 18f

            canvas.drawRect(32f, y - 12f, 563f, y + 8f, Paint().apply { color = Color.parseColor("#E3F2FD") })
            canvas.drawText("Date", 38f, y + 2f, boldPaint)
            canvas.drawText("Type / No", 120f, y + 2f, boldPaint)
            canvas.drawText("Mode", 280f, y + 2f, boldPaint)
            canvas.drawText("Total", 380f, y + 2f, boldPaint)
            canvas.drawText("Paid", 450f, y + 2f, boldPaint)
            canvas.drawText("Due", 515f, y + 2f, boldPaint)
            y += 22f

            pageTxns.forEach { t ->
                canvas.drawText(t.date, 38f, y, textPaint)
                canvas.drawText("${t.type} ${if (t.no.isNotBlank()) "#${t.no}" else ""}".take(22), 120f, y, textPaint)
                canvas.drawText(t.payMode.take(12), 280f, y, textPaint)
                canvas.drawText("%.2f".format(t.total), 380f, y, textPaint)
                canvas.drawText("%.2f".format(t.paidAmt), 450f, y, textPaint)
                canvas.drawText("%.2f".format(t.balDue), 515f, y, boldPaint)
                y += 18f
            }
            pdf.finishPage(page)
        }

        val safeParty = party.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(context.cacheDir, "Ledger_${safeParty}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Party Ledger PDF")
    }
}
