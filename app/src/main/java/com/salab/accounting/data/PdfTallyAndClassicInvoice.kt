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


// ---------- FORMAT 2: TALLY GRID TAX INVOICE (AYUSH TRADING COMPANY CLASSIC LAYOUT) ----------

internal fun NativeExportUtils.generateTallyGridInvoicePdf(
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
    if (!isComp && taxCfg.gstEnabled && taxBd.billTaxExtra > 0.009) extraTblRows.add("Bill Tax (${"%.1f".format(Locale.US, meta.billTaxPct)}%)" to taxBd.billTaxExtra)
    if (kotlin.math.abs(txn.extraCharge) > 0.009) extraTblRows.add(meta.extraChargeLabel.ifBlank { "Packing / Freight" } to txn.extraCharge)
    if (meta.tcsAmt > 0.009) extraTblRows.add("TCS (${"%.2f".format(Locale.US, meta.tcsPct)}%)" to meta.tcsAmt)
    if (meta.tdsAmt > 0.009) extraTblRows.add("TDS (${"%.2f".format(Locale.US, meta.tdsPct)}%)" to -meta.tdsAmt)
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
    val tallyUpiQr = if (includeBankAndSign) {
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
    val tallyQrSize = if (tallyUpiQr != null) 48f else 0f
    val tallyQrReserve = if (tallyUpiQr != null) tallyQrSize + 12f else 0f
    val tallyLeftW = ((declSplitX - leftX) - 14f - tallyQrReserve).coerceAtLeast(140f)
    val declText = if (effectiveTerms.isNotBlank()) effectiveTerms.replace("\n", " ") else "We declare that this invoice shows the actual price of the goods described and that all particulars are true and correct."
    val declLines = wrapTextToWidth(declText, smallP, tallyLeftW, maxLines = 3)
    val hasTallyHandover = ps.printReceivedBy || ps.printDeliveredBy || ps.printAcknowledgement
    val tallyCleanNote = AccountingEngine.stripInternalTags(meta.userNote)
    val tallyBottomBankLines = if (includeBankAndSign && (bName.isNotBlank() || bAc.isNotBlank())) {
        wrapTextToWidth("Bank: $bName | A/C: ${bAc.ifBlank { "-" }} | IFSC: ${bIfsc.ifBlank { "-" }}", smallP, tallyLeftW, maxLines = 2)
    } else if (tallyCleanNote.isNotBlank()) {
        wrapTextToWidth("Note: $tallyCleanNote", smallP, tallyLeftW, maxLines = 2)
    } else emptyList()
    val declSignH = maxOf(
        82f,
        tallyQrSize + 20f,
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
            canvas.drawText(wrapTextToWidth(tallyExtra, smallP, tallyLeftW, maxLines = 1).firstOrNull().orEmpty(), leftX + 5f, dy, smallP)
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
        if (tallyUpiQr != null) {
            val qx = declSplitX - tallyQrSize - 6f
            val qy = y + 6f
            UpiQrPdfRenderer.drawQrOnCanvas(canvas, tallyUpiQr.matrix, qx, qy, tallyQrSize, quietZoneModules = 2)
            canvas.drawRect(qx, qy, qx + tallyQrSize, qy + tallyQrSize, thinP)
            val qrCapP = Paint(smallBoldP).apply { textAlign = Paint.Align.CENTER; textSize = 5.8f }
            canvas.drawText("Scan & Pay", qx + tallyQrSize / 2f, qy + tallyQrSize + 7.5f, qrCapP)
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

internal fun NativeExportUtils.generateClassicInvoicePdf(
    context: Context,
    firm: FirmEntity,
    txn: TxnEntity,
    includeBankAndSign: Boolean,
    shipAddr: String,
    template: String,
    printingBank: BankEntity?,
    fitSinglePage: Boolean,
    party: PartyEntity?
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
    val classicUpiQr = if (includeBankAndSign) {
        UpiQrPdfRenderer.buildInvoiceQrPayload(
            context = context,
            firmUpi = firm.upi,
            firmName = firm.name,
            txnType = txn.type,
            txnNo = txn.no,
            txnTotal = txn.total,
            balDue = txn.balDue,
            forceSkip = txn.type == "Delivery Challan" && !AppPrefs.getGeneralSettings(context).printAmountOnChallan
        )
    } else null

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
        canvas.drawText("${if (discFactor < 0.9999) "Net Taxable (Post Disc)" else "Taxable Value"}: Rs. %.2f".format(Locale.US, totalTaxable), rightX, y, m.textRightP)
        y += 11.2f * m.s

        val classicLineGst = (totalTax - taxBd.billTaxExtra).coerceAtLeast(0.0)
        if (!isComp && taxCfg.gstEnabled) {
            if (txn.isInterState) {
                canvas.drawText("IGST: Rs. %.2f".format(Locale.US, classicLineGst), rightX, y, m.textRightP)
            } else {
                val (clCgst, clSgst) = AccountingEngine.splitCgstSgst(classicLineGst)
                canvas.drawText("CGST: Rs. %.2f  |  SGST: Rs. %.2f".format(Locale.US, clCgst, clSgst), rightX, y, m.textRightP)
            }
            y += 11.2f * m.s
        }
        if (meta.billDiscAmt > 0.0) {
            canvas.drawText("Bill Discount (%.1f%%): -Rs. %.2f".format(Locale.US, meta.billDiscPct, meta.billDiscAmt), rightX, y, m.textRightP)
            y += 11f * m.s
        }
        if (!isComp && taxCfg.gstEnabled && taxBd.billTaxExtra > 0.009) {
            canvas.drawText("Bill Tax (%.1f%%): Rs. %.2f".format(Locale.US, meta.billTaxPct, taxBd.billTaxExtra), rightX, y, m.textRightP)
            y += 11f * m.s
        }
        if (txn.extraCharge != 0.0) {
            canvas.drawText("${meta.extraChargeLabel.ifBlank { "Packing / Freight" }}: Rs. %.2f".format(Locale.US, txn.extraCharge), rightX, y, m.textRightP)
            y += 11f * m.s
        }
        if (meta.tcsAmt > 0.009) {
            canvas.drawText("TCS (%.2f%%): Rs. %.2f".format(Locale.US, meta.tcsPct, meta.tcsAmt), rightX, y, m.textRightP)
            y += 11f * m.s
        }
        if (meta.tdsAmt > 0.009) {
            canvas.drawText("TDS (%.2f%%): -Rs. %.2f".format(Locale.US, meta.tdsPct, meta.tdsAmt), rightX, y, m.textRightP)
            y += 11f * m.s
        }
        if (txn.roundOff != 0.0) {
            canvas.drawText("Round Off: Rs. %.2f".format(Locale.US, txn.roundOff), rightX, y, m.textRightP)
            y += 11f * m.s
        }

        canvas.drawText("Grand Total: Rs. %.2f".format(Locale.US, txn.total), rightX, y + 1f * m.s, m.boldRightP)
        y += 12.5f * m.s
        val payLineParts = buildList {
            if (ps.showReceivedAmount) add("Paid: Rs. %.2f".format(Locale.US, txn.paidAmt))
            if (ps.showBalanceAmount) add("Due: Rs. %.2f".format(Locale.US, txn.balDue))
            if (ps.showPartyCurrentBalance && party != null) add("Cur Bal: Rs. %.2f %s".format(Locale.US, kotlin.math.abs(party.bal), if (party.bal >= 0) "Dr" else "Cr"))
        }.joinToString("   |   ")
        val cSaved = lines.sumOf { it.discountAmt } + meta.billDiscAmt
        val drawSaved = ps.showYouSaved && cSaved > 0.01
        if (payLineParts.isNotBlank()) canvas.drawText(payLineParts, rightX, y, m.textRightP)
        if (drawSaved) canvas.drawText("You Saved: Rs. %.2f".format(Locale.US, cSaved), leftX, y, m.boldP)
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
                canvas.drawText(if (hRow.taxable != null) "%.2f".format(Locale.US, hRow.taxable) else "-", 200f, y, m.smallRightP)
                canvas.drawText(if (hRow.ratePct != null) AccountingEngine.formatGstPct(hRow.ratePct) else "-", 268f, y, m.smallRightP)
                if (txn.isInterState) {
                    canvas.drawText("%.2f".format(Locale.US, grpTax), 390f, y, m.smallRightP)
                } else {
                    val (grpCgst, grpSgst) = AccountingEngine.splitCgstSgst(grpTax)
                    canvas.drawText("%.2f".format(Locale.US, grpCgst), 345f, y, m.smallRightP)
                    canvas.drawText("%.2f".format(Locale.US, grpSgst), 435f, y, m.smallRightP)
                }
                canvas.drawText("%.2f".format(Locale.US, grpTax), rightX - 4f, y, m.smallRightP)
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
        val cQrSize = if (classicUpiQr != null) 46f * m.s else 0f
        val baseSignH = (if (signBmp != null) m.signBoxH + 2f * m.s else 18f * m.s) + 12f * m.s
        val signAreaHeight = maxOf(baseSignH, if (classicUpiQr != null) (cQrSize + 12f * m.s) else 0f)
        val minSignTop = y + 4f * m.s
        val pinnedSignTop = (m.footerY - 14f * m.s) - signAreaHeight
        val signTop = if (pinnedSignTop > minSignTop) pinnedSignTop else minSignTop

        if (includeBankAndSign) {
            val cQrOffsetX = if (classicUpiQr != null) (cQrSize + 10f * m.s) else 0f
            if (classicUpiQr != null) {
                UpiQrPdfRenderer.drawQrOnCanvas(canvas, classicUpiQr.matrix, leftX, signTop + 1f * m.s, cQrSize, quietZoneModules = 2)
                canvas.drawRect(leftX, signTop + 1f * m.s, leftX + cQrSize, signTop + 1f * m.s + cQrSize, m.tblBorderP)
                val qrCapP = Paint(m.smallP).apply { textAlign = Paint.Align.CENTER; textSize = 5.8f * m.s }
                canvas.drawText("Scan & Pay", leftX + cQrSize / 2f, signTop + cQrSize + 8f * m.s, qrCapP)
            }
            var bankY = signTop + signAreaHeight - 24f * m.s
            if (hasBankLine) {
                val bText = "Bank: $bName  |  A/C: ${bAc.ifBlank { "-" }}  |  IFSC: ${bIfsc.ifBlank { "-" }}"
                canvas.drawText(wrapTextToWidth(bText, m.smallP, contentW - 140f - cQrOffsetX, maxLines = 1).firstOrNull() ?: bText, leftX + cQrOffsetX, bankY, m.smallP)
                bankY += 10.5f * m.s
            }
            if (hasUpiLine) {
                canvas.drawText("UPI: ${firm.upi}".take(48), leftX + cQrOffsetX, bankY, m.smallP)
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
            canvas.drawText("%.2f".format(Locale.US, l.rate), colRateRight, rowY, m.textRightP)
            canvas.drawText(if (l.discountPct > 0) AccountingEngine.formatGstPct(l.discountPct) else "-", colDiscRight, rowY, m.textRightP)
            canvas.drawText(AccountingEngine.formatGstPct(l.gst), colGstRight, rowY, m.textRightP)
            canvas.drawText("%.2f".format(Locale.US, l.total), colTotalRight, rowY, m.textRightP)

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

internal fun NativeExportUtils.generateThermalReceiptPdfImpl(context: Context, firm: FirmEntity, txn: TxnEntity, printingBank: BankEntity?, party: PartyEntity?) {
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
    val thUpiQr = if (ps.thermalPrintBank) {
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
    val extraMediaH = (if (thLogo != null) 42 else 0) + (if (thSign != null) 38 else 0) + (if (thUpiQr != null) 98 else 0)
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
            canvas.drawText("%.2f".format(Locale.US, thLineGst), width - 10f, y, rightText)
            y += 11f
        } else {
            canvas.drawText("CGST + SGST", 10f, y, leftText)
            canvas.drawText("%.2f".format(Locale.US, thLineGst), width - 10f, y, rightText)
            y += 11f
        }
    }
    if (!hideAmt && meta.billDiscAmt > 0.0) {
        canvas.drawText("Bill Disc", 10f, y, leftText)
        canvas.drawText("-%.2f".format(Locale.US, meta.billDiscAmt), width - 10f, y, rightText)
        y += 11f
    }
    if (!hideAmt && taxCfg.gstEnabled && !isComp && thTaxBd.billTaxExtra > 0.009) {
        canvas.drawText("Bill Tax (${AccountingEngine.formatGstPct(meta.billTaxPct)})", 10f, y, leftText)
        canvas.drawText("%.2f".format(Locale.US, thTaxBd.billTaxExtra), width - 10f, y, rightText)
        y += 11f
    }
    if (!hideAmt && txn.extraCharge != 0.0) {
        canvas.drawText(meta.extraChargeLabel.ifBlank { "Freight/Pack" }.take(16), 10f, y, leftText)
        canvas.drawText("%.2f".format(Locale.US, txn.extraCharge), width - 10f, y, rightText)
        y += 11f
    }
    if (!hideAmt && meta.tcsAmt > 0.009) {
        canvas.drawText("TCS (${"%.2f".format(Locale.US, meta.tcsPct)}%)", 10f, y, leftText)
        canvas.drawText("%.2f".format(Locale.US, meta.tcsAmt), width - 10f, y, rightText)
        y += 11f
    }
    if (!hideAmt && meta.tdsAmt > 0.009) {
        canvas.drawText("TDS (${"%.2f".format(Locale.US, meta.tdsPct)}%)", 10f, y, leftText)
        canvas.drawText("-%.2f".format(Locale.US, meta.tdsAmt), width - 10f, y, rightText)
        y += 11f
    }
    if (!hideAmt && txn.roundOff != 0.0) {
        canvas.drawText("Round Off", 10f, y, leftText)
        canvas.drawText("%.2f".format(Locale.US, txn.roundOff), width - 10f, y, rightText)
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
    if (thUpiQr != null) {
        val thQrSz = if (width < 200) 64f else 72f
        val qx = (width - thQrSz) / 2f
        y += 8f
        UpiQrPdfRenderer.drawQrOnCanvas(canvas, thUpiQr.matrix, qx, y, thQrSz, quietZoneModules = 2)
        y += thQrSz + 9f
        canvas.drawText("Scan & Pay (${firm.upi.take(24)})", width / 2f, y, centerSmall)
        y += 4f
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
