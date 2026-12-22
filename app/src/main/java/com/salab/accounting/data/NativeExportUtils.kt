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
import com.salab.accounting.ui.BillLine
import java.io.File
import java.io.FileOutputStream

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

    fun exportJsonBackup(
        context: Context,
        firms: List<FirmEntity>,
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        boms: List<BomEntity>,
        banks: List<BankEntity>,
        productions: List<ProductionEntity>
    ) {
        val payload = mapOf(
            "app" to "Salab Accounting: GST & BOM",
            "version" to 5,
            "firms" to firms,
            "parties" to parties,
            "items" to items,
            "txns" to txns,
            "boms" to boms,
            "banks" to banks,
            "productions" to productions
        )
        val json = GsonBuilder().setPrettyPrinting().create().toJson(payload)
        val file = File(context.cacheDir, "Salab_Accounting_Backup.json")
        file.writeText(json, Charsets.UTF_8)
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
        
    fun generateInvoicePdf(context: Context, firm: FirmEntity, txn: TxnEntity) {
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // Standard A4 in points
        val page = pdf.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val titlePaint = Paint().apply { color = Color.parseColor("#1565C0"); textSize = 18f; isFakeBoldText = true }
        val boldPaint = Paint().apply { color = Color.BLACK; textSize = 12f; isFakeBoldText = true }
        val textPaint = Paint().apply { color = Color.DKGRAY; textSize = 11f }
        val linePaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }

        var y = 42f
        canvas.drawText(firm.name.uppercase(), 32f, y, titlePaint)
        canvas.drawText(if (txn.type == "Sale") "TAX INVOICE" else txn.type.uppercase(), 455f, y, boldPaint)
        y += 18f
        if (firm.addr.isNotBlank()) { canvas.drawText(firm.addr, 32f, y, textPaint); y += 14f }
        if (firm.gstin.isNotBlank()) { canvas.drawText("GSTIN: ${firm.gstin}  |  Ph: ${firm.phone}", 32f, y, textPaint); y += 14f }
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 18f

        canvas.drawText("Bill To: ${txn.partyName}", 32f, y, boldPaint)
        canvas.drawText("Bill No: ${txn.no}   Date: ${txn.date}", 360f, y, textPaint)
        y += 22f

        // Table Header
        canvas.drawRect(32f, y - 12f, 563f, y + 8f, Paint().apply { color = Color.parseColor("#E3F2FD") })
        canvas.drawText("Item", 38f, y + 2f, boldPaint)
        canvas.drawText("Qty", 300f, y + 2f, boldPaint)
        canvas.drawText("Rate", 370f, y + 2f, boldPaint)
        canvas.drawText("GST%", 440f, y + 2f, boldPaint)
        canvas.drawText("Total", 500f, y + 2f, boldPaint)
        y += 22f

        val lines: List<BillLine> = try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            GsonBuilder().create().fromJson(txn.itemsJson, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }

        lines.forEach { l ->
            canvas.drawText(l.name.take(35), 38f, y, textPaint)
            canvas.drawText("${l.qty} ${l.unit}", 300f, y, textPaint)
            canvas.drawText("%.2f".format(l.rate), 370f, y, textPaint)
            canvas.drawText("%.0f%%".format(l.gst), 440f, y, textPaint)
            canvas.drawText("%.2f".format(l.total), 500f, y, textPaint)
            y += 18f
        }

        y += 10f
        canvas.drawLine(32f, y, 563f, y, linePaint)
        y += 20f
        canvas.drawText("Payment Mode: ${txn.payMode}", 32f, y, textPaint)
        canvas.drawText("Grand Total: Rs. %.2f".format(txn.total), 390f, y, boldPaint)
        y += 16f
        canvas.drawText("Paid: Rs. %.2f   |   Due: Rs. %.2f".format(txn.paidAmt, txn.balDue), 390f, y, textPaint)

        y = 790f
        canvas.drawText("Authorized Signatory", 440f, y, boldPaint)
        canvas.drawText("Generated by Salab Accounting", 32f, y, textPaint)

        pdf.finishPage(page)
        val file = File(context.cacheDir, "${txn.type}_${txn.no.ifBlank { "Bill" }}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Invoice PDF")
    }

    fun generateRateCardPdf(context: Context, firm: FirmEntity, items: List<ItemEntity>, isWholesale: Boolean) {
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val titlePaint = Paint().apply { color = Color.parseColor("#1565C0"); textSize = 18f; isFakeBoldText = true }
        val boldPaint = Paint().apply { color = Color.BLACK; textSize = 12f; isFakeBoldText = true }
        val textPaint = Paint().apply { color = Color.DKGRAY; textSize = 11f }

        var y = 42f
        canvas.drawText("${firm.name.uppercase()} — RATE CARD", 32f, y, titlePaint)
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

        items.take(36).forEach { it ->
            val r = if (isWholesale && it.wholeRate > 0) it.wholeRate else it.saleRate
            canvas.drawText(it.name.take(36), 38f, y, textPaint)
            canvas.drawText(it.hsn.ifBlank { "-" }, 290f, y, textPaint)
            canvas.drawText(it.unit, 370f, y, textPaint)
            canvas.drawText("%.0f%%".format(it.gst), 430f, y, textPaint)
            canvas.drawText("%.2f".format(r), 495f, y, boldPaint)
            y += 18f
        }

        pdf.finishPage(page)
        val file = File(context.cacheDir, "Salab_Rate_Card.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share Rate Card PDF")
    }
}
