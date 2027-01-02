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


// ---------- FORMAT 1: BOXED GST TAX INVOICE (OM ENTERPRISES / VYAPAR-STYLE BORDERED FORMAT) ----------

internal fun NativeExportUtils.generateBoxedTaxInvoicePdf(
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
    val leftX = 28f
    val rightX = 567f
    val contentW = rightX - leftX // 539f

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

    // Pure white background with crisp thin monochrome borders (sharp on B&W laser/inkjet & screen)
    val borderDark = Color.parseColor("#6B7280")
    val borderLight = Color.parseColor("#9CA3AF")
    val shadeBg = Color.WHITE
    val borderP = Paint().apply { color = borderDark; strokeWidth = 0.8f; style = Paint.Style.STROKE }
    val gridThinP = Paint().apply { color = borderLight; strokeWidth = 0.5f; style = Paint.Style.STROKE }
    val shadeFillP = Paint().apply { color = shadeBg }

    val autoFitFs = when {
        !fitSinglePage -> 1.0f
        lines.size <= 5 -> 1.0f
        lines.size <= 8 -> 0.96f
        lines.size <= 14 -> 0.88f
        lines.size <= 22 -> 0.78f
        lines.size <= 30 -> 0.70f
        else -> 0.66f
    }
    val fs = (txtScale * autoFitFs).coerceIn(0.66f, 1.08f)
    val inkCharcoal = Color.parseColor("#1A1A1A")
    val inkSub = Color.parseColor("#374151")
    val titleCenterP = Paint().apply { color = Color.BLACK; textSize = 14.0f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
    val copyRightP = Paint().apply { color = inkSub; textSize = 8.2f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
    val firmNameP = Paint().apply { color = Color.BLACK; textSize = companyNameSizeFor(15.2f, ps.companyNameTextSize) * autoFitFs.coerceIn(0.76f, 1.04f); typeface = pdfBoldTf; isAntiAlias = true }
    val partyNameP = Paint().apply { color = Color.BLACK; textSize = 11.4f * fs; typeface = pdfBoldTf; isAntiAlias = true }
    val metaLblP = Paint().apply { color = inkSub; textSize = 7.6f * fs; isAntiAlias = true }
    val metaValP = Paint().apply { color = Color.BLACK; textSize = 8.4f * fs; isAntiAlias = true }
    val bodyP = Paint().apply { color = inkCharcoal; textSize = 8.5f * fs; isAntiAlias = true }
    val bodyBoldP = Paint().apply { color = Color.BLACK; textSize = 8.9f * fs; typeface = pdfBoldTf; isAntiAlias = true }
    val grandTotValP = Paint().apply { color = Color.BLACK; textSize = 10.2f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
    val descP = Paint().apply { color = inkCharcoal; textSize = 8.0f * fs; isAntiAlias = true }
    val tblHdrP = Paint().apply { color = Color.BLACK; textSize = 8.4f * fs; typeface = pdfBoldTf; isAntiAlias = true }
    val tblHdrC = Paint().apply { color = Color.BLACK; textSize = 8.4f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.CENTER; isAntiAlias = true }
    val tblHdrR = Paint().apply { color = Color.BLACK; textSize = 8.4f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
    val cellC = Paint().apply { color = Color.BLACK; textSize = 8.5f * fs; isAntiAlias = true; textAlign = Paint.Align.CENTER }
    val cellR = Paint().apply { color = Color.BLACK; textSize = 8.5f * fs; isAntiAlias = true; textAlign = Paint.Align.RIGHT }
    val cellBoldR = Paint().apply { color = Color.BLACK; textSize = 8.9f * fs; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
    val footP = Paint().apply { color = inkSub; textSize = 7.8f * fs; isAntiAlias = true }

    // Column X bounds across contentW = 539f (Quantity = 56f so header never wraps)
    val xNo = leftX                        // 28, w=24
    val xItem = xNo + 24f                  // 52, w=189
    val xHsn = xItem + 189f                // 241, w=48
    val xQty = xHsn + 48f                  // 289, w=56
    val xUnit = xQty + 56f                 // 345, w=38
    val xGst = xUnit + 38f                 // 383, w=42
    val xRate = xGst + 42f                 // 425, w=66
    val xAmt = xRate + 66f                 // 491, w=76 -> ends at 567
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
        if (meta.billDiscAmt > 0.0) amtRowList.add("Discount (${"%.1f".format(Locale.US, meta.billDiscPct)}%)" to "-$cur ${formatIndianNumber(meta.billDiscAmt, dec, !ps.amountWithDecimal, grp)}")
        if (taxBd.billTaxExtra > 0.009) amtRowList.add("Bill Tax (${"%.1f".format(Locale.US, meta.billTaxPct)}%)" to "$cur ${formatIndianNumber(taxBd.billTaxExtra, dec, !ps.amountWithDecimal, grp)}")
        if (txn.extraCharge != 0.0) amtRowList.add(meta.extraChargeLabel.ifBlank { ts.additionalChargeLabel.ifBlank { "Packing / Freight" } } to "$cur ${formatIndianNumber(txn.extraCharge, dec, !ps.amountWithDecimal, grp)}")
        if (meta.tcsAmt > 0.0) amtRowList.add("TCS (${"%.2f".format(Locale.US, meta.tcsPct)}%)" to "$cur ${formatIndianNumber(meta.tcsAmt, dec, !ps.amountWithDecimal, grp)}")
        if (meta.tdsAmt > 0.0) amtRowList.add("TDS (${"%.2f".format(Locale.US, meta.tdsPct)}%)" to "-$cur ${formatIndianNumber(meta.tdsAmt, dec, !ps.amountWithDecimal, grp)}")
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

    // Pre-compute scannable offline UPI Dynamic QR & wrap Bank Details without overlapping QR!
    val boxedUpiQr = if (effBankSign) {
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
    val bQrSize = if (boxedUpiQr != null) 54f * fs else 0f
    val bQrReserve = if (boxedUpiQr != null) bQrSize + 10f * fs else 0f
    val bBankAvailW = ((midSplitX - leftX) - 12f - bQrReserve).coerceAtLeast(110f)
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
    val bankSignH = maxOf(bankLeftNeededH, if (boxedUpiQr != null) (bQrSize + 24f * fs) else 0f, if (effBankSign) 86f * fs else 64f * fs)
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
            if (boxedUpiQr != null) {
                val qx = midSplitX - bQrSize - 6f
                val qy = y + 8f * fs
                UpiQrPdfRenderer.drawQrOnCanvas(canvas, boxedUpiQr.matrix, qx, qy, bQrSize, quietZoneModules = 2)
                canvas.drawRect(qx, qy, qx + bQrSize, qy + bQrSize, gridThinP)
                val qrCapP = Paint(footP).apply { textAlign = Paint.Align.CENTER; textSize = 6.2f * fs; typeface = pdfBoldTf; color = Color.BLACK }
                canvas.drawText("Scan & Pay", qx + bQrSize / 2f, qy + bQrSize + 8.5f * fs, qrCapP)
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
