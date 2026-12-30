package com.salab.accounting.features.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

data class InvoiceUpiQrPayload(
    val uri: String,
    val amount: Double?,
    val matrix: QrMatrix
)

object UpiQrPrefs {
    private const val PREF_NAME = "salab_upi_qr_prefs"
    private const val KEY_ENABLED = "upi_qr_invoice_enabled"
    private const val KEY_USE_BAL_DUE = "upi_qr_use_bal_due"
    private const val KEY_SHOW_ON_PAID = "upi_qr_show_on_paid"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun useBalanceDueForQr(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_BAL_DUE, true)

    fun setUseBalanceDueForQr(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_BAL_DUE, enabled).apply()
    }

    fun showOnPaidBills(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_ON_PAID, false)

    fun setShowOnPaidBills(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_ON_PAID, enabled).apply()
    }
}

object UpiQrPdfRenderer {

    private val ELIGIBLE_VOUCHER_TYPES = setOf(
        "Sale", "Proforma Invoice", "Quotation", "Sale Order"
    )

    fun resolveInvoiceQrAmount(
        txnType: String,
        txnTotal: Double,
        balDue: Double,
        useBalanceDue: Boolean,
        showOnPaidBills: Boolean
    ): Double? {
        if (txnType !in ELIGIBLE_VOUCHER_TYPES) return null
        if (!txnTotal.isFinite() || txnTotal <= 0.005) return null
        val isQuoteOrProforma = txnType == "Proforma Invoice" || txnType == "Quotation" || txnType == "Sale Order"
        if (isQuoteOrProforma) return txnTotal
        if (useBalanceDue) {
            if (balDue.isFinite() && balDue > 0.005) return balDue
            return if (showOnPaidBills) txnTotal else null
        }
        return txnTotal
    }

    fun buildInvoiceQrPayload(
        context: Context,
        firmUpi: String,
        firmName: String,
        txnType: String,
        txnNo: String,
        txnTotal: Double,
        balDue: Double,
        forceSkip: Boolean = false
    ): InvoiceUpiQrPayload? {
        if (forceSkip) return null
        if (!UpiQrPrefs.isEnabled(context)) return null
        if (!UpiQrGenerator.isValidUpiId(firmUpi)) return null
        val amt = resolveInvoiceQrAmount(
            txnType = txnType,
            txnTotal = txnTotal,
            balDue = balDue,
            useBalanceDue = UpiQrPrefs.useBalanceDueForQr(context),
            showOnPaidBills = UpiQrPrefs.showOnPaidBills(context)
        ) ?: return null
        val refNote = buildString {
            append(txnType.take(8))
            if (txnNo.isNotBlank()) {
                append(' ')
                append(txnNo.trim())
            }
        }
        val uri = UpiQrGenerator.buildUpiUri(
            upiId = firmUpi,
            payeeName = firmName,
            amount = amt,
            note = refNote
        )
        if (uri.isBlank()) return null
        return try {
            val mat = UpiQrGenerator.encodeQrMatrix(uri, QrEccLevel.M)
            InvoiceUpiQrPayload(uri = uri, amount = amt, matrix = mat)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Draws razor-sharp vector QR rectangles directly onto a PDF Canvas with proper quiet zone.
     */
    fun drawQrOnCanvas(
        canvas: Canvas,
        matrix: QrMatrix,
        left: Float,
        top: Float,
        size: Float,
        quietZoneModules: Int = 2,
        darkColor: Int = Color.BLACK,
        lightColor: Int = Color.WHITE
    ) {
        if (size <= 0f) return
        val totalModules = matrix.size + quietZoneModules * 2
        val cell = size / totalModules.toFloat()
        val bgPaint = Paint().apply { color = lightColor; style = Paint.Style.FILL }
        val fgPaint = Paint().apply { color = darkColor; style = Paint.Style.FILL }
        canvas.drawRect(left, top, left + size, top + size, bgPaint)
        // Small overlap prevents hairline anti-alias gaps on some PDF viewers
        val eps = (cell * 0.04f).coerceAtLeast(0.05f)
        for (r in 0 until matrix.size) {
            val y0 = top + (r + quietZoneModules) * cell
            for (c in 0 until matrix.size) {
                if (matrix.isDark(r, c)) {
                    val x0 = left + (c + quietZoneModules) * cell
                    canvas.drawRect(RectF(x0, y0, x0 + cell + eps, y0 + cell + eps), fgPaint)
                }
            }
        }
    }

    fun renderQrBitmap(
        matrix: QrMatrix,
        modulePx: Int = 8,
        quietZoneModules: Int = 4,
        darkColor: Int = Color.BLACK,
        lightColor: Int = Color.WHITE
    ): Bitmap {
        val total = (matrix.size + quietZoneModules * 2) * modulePx
        val pixels = IntArray(total * total) { lightColor }
        for (r in 0 until matrix.size) {
            for (c in 0 until matrix.size) {
                if (matrix.isDark(r, c)) {
                    val yStart = (r + quietZoneModules) * modulePx
                    val xStart = (c + quietZoneModules) * modulePx
                    for (dy in 0 until modulePx) {
                        val rowOff = (yStart + dy) * total + xStart
                        for (dx in 0 until modulePx) {
                            pixels[rowOff + dx] = darkColor
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, total, total, Bitmap.Config.ARGB_8888)
    }
}
