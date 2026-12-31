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
import com.salab.accounting.features.upi.UpiQrPdfRenderer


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

private fun NativeExportUtils.formatStateWithCodeTraditional(rawState: String): String {
    val (sName, sCode) = extractStateNameAndCode(rawState)
    return when {
        sName.isNotBlank() && sCode.isNotBlank() -> "$sName ($sCode)"
        sName.isNotBlank() -> sName
        else -> "N/A"
    }
}

internal fun NativeExportUtils.generateTraditionalRoyalInvoicePdf(
    context: Context,
    firm: FirmEntity,
    txn: TxnEntity,
    includeBankAndSign: Boolean,
    shipAddr: String,
    printingBank: BankEntity?,
    party: PartyEntity?,
    fitSinglePage: Boolean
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

    val tradUpiQr = if (effBankSign) {
        UpiQrPdfRenderer.buildInvoiceQrPayload(
            context = context,
            firmUpi = firm.upi,
            firmName = firm.name,
            txnType = txn.type,
            txnNo = txn.no,
            txnTotal = txn.total,
            balDue = txn.balDue,
            forceSkip = hideAmt
        )
    } else null
    // Pre-wrap Traditional bank lines (omit UPI when blank — no ugly "N/A"!)
    val tQrReserve = if (tradUpiQr != null) 58f * fs else 0f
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
    val bankBoxH = if (effBankSign) maxOf(if (tradUpiQr != null) 70f * fs else 62f * fs, 22f * fs + tBankWrapped.size * (11.4f * fs) + 8f * fs) else 0f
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

            // Real scannable offline UPI QR code scaled cleanly with fs
            if (tradUpiQr != null) {
                val qrSize = 48f * fs
                val qx = leftColRight - qrSize - 8f * fs
                val qy = ly + ((bankBoxH - (qrSize + 9f * fs)) / 2f).coerceAtLeast(5f * fs)
                UpiQrPdfRenderer.drawQrOnCanvas(canvas, tradUpiQr.matrix, qx, qy, qrSize, quietZoneModules = 2)
                canvas.drawRect(qx, qy, qx + qrSize, qy + qrSize, outerGoldStroke)
                val qrCapP = Paint(mutedPaint).apply { textAlign = Paint.Align.CENTER; textSize = 6.0f * fs; typeface = pdfBoldTf; color = inkBlack }
                canvas.drawText("Scan & Pay", qx + qrSize / 2f, qy + qrSize + 7.5f * fs, qrCapP)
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
