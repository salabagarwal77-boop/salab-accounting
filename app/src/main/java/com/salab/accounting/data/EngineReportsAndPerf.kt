package com.salab.accounting.data

import java.util.Locale
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.SizeVariant
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.variantsToJson
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.round
import com.salab.accounting.data.AccountingEngine.PnLSummary
import com.salab.accounting.data.AccountingEngine.TrialBalanceSummary
import com.salab.accounting.data.AccountingEngine.FirmAuditReport
import com.salab.accounting.data.AccountingEngine.PartyPerformanceRow
import com.salab.accounting.data.AccountingEngine.ItemPerformanceRow

internal fun AccountingEngine.loansBalanceAsOnImpl(loans: List<LoanEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double {
    if (asOnDate.isBlank()) return loans.sumOf { it.balance }
    return loans.sumOf { ln ->
        if (ln.date.isNotBlank() && ln.date > asOnDate) return@sumOf 0.0
        var bal = ln.balance
        allTxns.filter { it.date > asOnDate && parseLoanId(it.note) == ln.id }.forEach { t ->
            when {
                t.type == "Loan Receipt" -> bal -= t.total
                isLoanEmiTxn(t) -> bal += parseLoanEmiSplit(t).principal
            }
        }
        bal.coerceAtLeast(0.0)
    }
}

internal fun AccountingEngine.assetsValueAsOnImpl(assets: List<AssetEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double {
    if (asOnDate.isBlank()) return assets.sumOf { it.value }
    val activeIds = assets.map { it.id }.toHashSet()
    var total = assets.filter { it.date.isBlank() || it.date <= asOnDate }.sumOf { it.value }
    // Add back assets sold strictly AFTER asOnDate (so they were still held on asOnDate)
    allTxns.filter { it.type == "Asset Sale" && it.date > asOnDate }.forEach { t ->
        val link = parseAssetLink(t.note) ?: return@forEach
        if (link.assetId != 0L && link.assetId !in activeIds) {
            val snap = parseAssetSnap(t.note)
            val acquiredDt = snap?.date.orEmpty()
            if (acquiredDt.isBlank() || acquiredDt <= asOnDate) {
                val bv = if (link.bookValue > 0.0) link.bookValue else (snap?.value ?: 0.0)
                total += bv.coerceAtLeast(0.0)
            }
        }
    }
    return total
}

/**
 * Exact Trading & Profit & Loss Summary (GST-exclusive taxable basis, proper COGS, Loan Interest only!).
 */
internal fun AccountingEngine.computePnLSummaryImpl(
    fromDate: String,
    toDate: String,
    items: List<ItemEntity>,
    allTxns: List<TxnEntity>,
    allProds: List<ProductionEntity>
): PnLSummary {
    fun inRange(dt: String): Boolean {
        if (fromDate.isNotBlank() && dt.isNotBlank() && dt < fromDate) return false
        if (toDate.isNotBlank() && dt.isNotBlank() && dt > toDate) return false
        return true
    }
    val ranged = allTxns.filter { inRange(it.date) }
    val rangedProds = allProds.filter { inRange(it.date) }

    var grossSaleTxbl = 0.0
    var saleRetTxbl = 0.0
    var netSaleFreight = 0.0
    var grossPurchTxbl = 0.0
    var purchRetTxbl = 0.0
    var netPurchFreight = 0.0
    var roundOffNet = 0.0
    var opExp = 0.0
    var otherInc = 0.0
    var payDiscAllowed = 0.0
    var payDiscReceived = 0.0
    var loanInt = 0.0
    var legacyEmi = 0.0
    var assetGainLoss = 0.0

    ranged.forEach { t ->
        when (t.type) {
            "Sale" -> {
                val b = effectiveBillTaxBreakdown(t)
                grossSaleTxbl += b.netTaxable
                netSaleFreight += b.extraCharge
                roundOffNet += b.roundOff
            }
            "Sale Return" -> {
                val b = effectiveBillTaxBreakdown(t)
                saleRetTxbl += b.netTaxable
                netSaleFreight -= b.extraCharge
                roundOffNet -= b.roundOff
            }
            "Purchase" -> {
                val b = effectiveBillTaxBreakdown(t)
                grossPurchTxbl += b.netTaxable
                netPurchFreight += b.extraCharge
                roundOffNet -= b.roundOff
            }
            "Purchase Return" -> {
                val b = effectiveBillTaxBreakdown(t)
                purchRetTxbl += b.netTaxable
                netPurchFreight -= b.extraCharge
                roundOffNet += b.roundOff
            }
            "Expense" -> {
                if (t.partyName.startsWith("Cash Adjust") || t.partyName.startsWith("Bank Adjust")) {
                    // Ignore legacy cash/bank adjust stored as Expense
                } else if (isLegacyLoanEmiExpense(t)) {
                    legacyEmi += t.total
                } else {
                    opExp += t.total
                }
            }
            "Loan EMI" -> {
                val sp = parseLoanEmiSplit(t)
                loanInt += sp.interest
            }
            "Other Income" -> otherInc += t.total
            "Payment-In" -> payDiscAllowed += parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)
            "Payment-Out" -> payDiscReceived += parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)
            "Asset Sale" -> {
                val link = parseAssetLink(t.note)
                if (link != null && link.bookValue > 0.0) {
                    assetGainLoss += (t.total - link.bookValue)
                }
            }
        }
    }

    val mfgOverhead = rangedProds.sumOf { parseProdOverhead(it) }
    val opStockVal = computeStockValuationAsOn(
        asOnDate = fromDate,
        inclusive = false,
        items = items,
        allTxns = allTxns,
        allProds = allProds,
        excludeDeliveryChallans = true
    )
    val clStockVal = computeStockValuationAsOn(
        asOnDate = toDate,
        inclusive = true,
        items = items,
        allTxns = allTxns,
        allProds = allProds,
        excludeDeliveryChallans = true
    )

    val netSaleTxbl = grossSaleTxbl - saleRetTxbl
    val netPurchTxbl = grossPurchTxbl - purchRetTxbl
    val cogs = opStockVal + netPurchTxbl + netPurchFreight + mfgOverhead - clStockVal
    val grossProfit = (netSaleTxbl + netSaleFreight) - cogs
    val netProfit = grossProfit + roundOffNet + assetGainLoss + otherInc + payDiscReceived - opExp - payDiscAllowed - loanInt

    return PnLSummary(
        grossSalesTaxable = grossSaleTxbl,
        saleReturnsTaxable = saleRetTxbl,
        netSalesTaxable = netSaleTxbl,
        netSaleFreight = netSaleFreight,
        openingStockVal = opStockVal,
        grossPurchTaxable = grossPurchTxbl,
        purchReturnsTaxable = purchRetTxbl,
        netPurchTaxable = netPurchTxbl,
        netPurchFreight = netPurchFreight,
        mfgOverhead = mfgOverhead,
        closingStockVal = clStockVal,
        cogs = cogs,
        grossProfit = grossProfit,
        roundOffNet = roundOffNet,
        operatingExpenses = opExp,
        loanInterestExpense = loanInt,
        assetGainLoss = assetGainLoss,
        netProfit = netProfit,
        legacyEmiPrincipalExcluded = legacyEmi,
        otherIncome = otherInc,
        paymentDiscountAllowed = payDiscAllowed,
        paymentDiscountReceived = payDiscReceived
    )
}

/**
 * Strict Double-Entry Trial Balance (taxable revenue/purchases, separate GST, NO closing-stock double-count!).
 */
internal fun AccountingEngine.computeTrialBalanceImpl(
    fromDate: String,
    toDate: String,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    banks: List<BankEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    allTxns: List<TxnEntity>,
    allProds: List<ProductionEntity>
): TrialBalanceSummary {
    fun inRange(dt: String): Boolean {
        if (fromDate.isNotBlank() && dt.isNotBlank() && dt < fromDate) return false
        if (toDate.isNotBlank() && dt.isNotBlank() && dt > toDate) return false
        return true
    }
    val ranged = allTxns.filter { inRange(it.date) }
    val rangedProds = allProds.filter { inRange(it.date) }
    val asOnTxns = allTxns.filter { toDate.isBlank() || it.date <= toDate }

    // Balances as on toDate
    val recv = parties.sumOf { p ->
        val afterNet = allTxns.filter { toDate.isNotBlank() && it.date > toDate && txnTouchesParty(it, p) }
            .sumOf { t -> val (dr, cr) = partyDebitCreditOf(t, p.id, p.name); dr - cr }
        val b = p.bal - afterNet
        if (b > 0) b else 0.0
    }
    val pay = parties.sumOf { p ->
        val afterNet = allTxns.filter { toDate.isNotBlank() && it.date > toDate && txnTouchesParty(it, p) }
            .sumOf { t -> val (dr, cr) = partyDebitCreditOf(t, p.id, p.name); dr - cr }
        val b = p.bal - afterNet
        if (b < 0) abs(b) else 0.0
    }

    val cashBal = asOnTxns.sumOf { cashImpactOf(it) }
    val bankBal = banks.sumOf { b -> b.opening + asOnTxns.sumOf { bankImpactOf(it, b.name) } }
    val bankNamesLower = banks.map { it.name.trim().lowercase() }.toSet()
    val unassignedBank = asOnTxns.sumOf { unassignedBankImpactOf(it, bankNamesLower) }
    val fixedAssetsVal = assetsValueAsOn(assets, allTxns, toDate)
    val loansBal = loansBalanceAsOn(loans, allTxns, toDate)
    val opStockVal = computeStockValuationAsOn(fromDate, inclusive = false, items = items, allTxns = allTxns, allProds = allProds)
    val clStockVal = computeStockValuationAsOn(toDate, inclusive = true, items = items, allTxns = allTxns, allProds = allProds)

    var salesTxbl = 0.0; var saleRetTxbl = 0.0; var saleFreight = 0.0
    var purchTxbl = 0.0; var purchRetTxbl = 0.0; var purchFreight = 0.0
    var outGst = 0.0; var inGst = 0.0; var roundOffNet = 0.0
    var tcsPay = 0.0; var tcsRecv = 0.0; var tdsPay = 0.0; var tdsRecv = 0.0
    var payDiscAllowed = 0.0; var payDiscReceived = 0.0
    var opExp = 0.0; var otherInc = 0.0; var loanInt = 0.0; var unbilledDc = 0.0
    var assetGainLoss = 0.0

    ranged.forEach { t ->
        when (t.type) {
            "Sale" -> {
                val b = effectiveBillTaxBreakdown(t)
                salesTxbl += b.netTaxable; saleFreight += b.extraCharge; outGst += b.netTax; roundOffNet += b.roundOff
                tcsPay += b.tcsAmt; tdsRecv += b.tdsAmt
            }
            "Sale Return" -> {
                val b = effectiveBillTaxBreakdown(t)
                saleRetTxbl += b.netTaxable; saleFreight -= b.extraCharge; outGst -= b.netTax; roundOffNet -= b.roundOff
                tcsPay -= b.tcsAmt; tdsRecv -= b.tdsAmt
            }
            "Purchase" -> {
                val b = effectiveBillTaxBreakdown(t)
                purchTxbl += b.netTaxable; purchFreight += b.extraCharge; inGst += b.netTax; roundOffNet -= b.roundOff
                tdsPay += b.tdsAmt; tcsRecv += b.tcsAmt
            }
            "Purchase Return" -> {
                val b = effectiveBillTaxBreakdown(t)
                purchRetTxbl += b.netTaxable; purchFreight -= b.extraCharge; inGst -= b.netTax; roundOffNet += b.roundOff
                tdsPay -= b.tdsAmt; tcsRecv -= b.tcsAmt
            }
            "Delivery Challan" -> unbilledDc += t.total
            "Payment-In" -> payDiscAllowed += parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)
            "Payment-Out" -> payDiscReceived += parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)
            "Expense" -> {
                if (!t.partyName.startsWith("Cash Adjust") && !t.partyName.startsWith("Bank Adjust") && !isLegacyLoanEmiExpense(t)) {
                    opExp += t.total
                }
            }
            "Other Income" -> otherInc += t.total
            "Loan EMI" -> loanInt += parseLoanEmiSplit(t).interest
            "Asset Sale" -> {
                val l = parseAssetLink(t.note)
                if (l != null && l.bookValue > 0.0) assetGainLoss += (t.total - l.bookValue)
            }
        }
    }
    val mfgOh = rangedProds.sumOf { parseProdOverhead(it) }
    val unpaidMfgOh = round2(
        rangedProds.sumOf { p ->
            val totOh = parseProdOverhead(p)
            val snapExtras = parseProdExtrasSnapshot(p)
            val paidOh = if (snapExtras.isNotEmpty()) {
                buildMfgOverheadPostings(snapExtras, parseProdPayMode(p), parseProdBankName(p)).sumOf { it.amount }
            } else if (parseProdPayMode(p) in setOf("Cash", "Bank / UPI")) {
                totOh
            } else {
                0.0
            }
            (totOh - paidOh).coerceAtLeast(0.0)
        }
    )

    val entries = mutableListOf<Triple<String, Double, Double>>()
    entries.add(Triple("Sundry Debtors", recv, 0.0))
    entries.add(Triple("Sundry Creditors", 0.0, pay))
    entries.add(Triple("Cash In-Hand", cashBal.coerceAtLeast(0.0), (-cashBal).coerceAtLeast(0.0)))
    entries.add(Triple("Bank Accounts (${banks.size})", bankBal.coerceAtLeast(0.0), (-bankBal).coerceAtLeast(0.0)))
    if (abs(unassignedBank) > 0.01) {
        entries.add(Triple("Unassigned Bank / UPI", unassignedBank.coerceAtLeast(0.0), (-unassignedBank).coerceAtLeast(0.0)))
    }
    entries.add(Triple("Fixed Assets", fixedAssetsVal, 0.0))
    entries.add(Triple("Loans Payable", 0.0, loansBal))
    entries.add(Triple("Opening Stock", opStockVal.coerceAtLeast(0.0), (-opStockVal).coerceAtLeast(0.0)))
    entries.add(Triple("Sales (Taxable)", 0.0, salesTxbl))
    if (saleRetTxbl > 0.0) entries.add(Triple("Sale Returns (Taxable)", saleRetTxbl, 0.0))
    if (abs(saleFreight) > 0.01) entries.add(Triple("Freight/Pack Income", (-saleFreight).coerceAtLeast(0.0), saleFreight.coerceAtLeast(0.0)))
    entries.add(Triple("Purchases (Taxable)", purchTxbl, 0.0))
    if (purchRetTxbl > 0.0) entries.add(Triple("Purchase Returns (Taxable)", 0.0, purchRetTxbl))
    if (abs(purchFreight) > 0.01) entries.add(Triple("Freight/Pack Direct Cost", purchFreight.coerceAtLeast(0.0), (-purchFreight).coerceAtLeast(0.0)))
    if (mfgOh > 0.0) entries.add(Triple("BOM Mfg Overhead", mfgOh, 0.0))
    if (unpaidMfgOh > 0.01) entries.add(Triple("Accrued Mfg Overhead (Unpaid)", 0.0, unpaidMfgOh))
    if (unbilledDc > 0.0) entries.add(Triple("Unbilled Delivery Challans", 0.0, unbilledDc))
    entries.add(Triple("Operating Expenses", opExp, 0.0))
    if (loanInt > 0.0) entries.add(Triple("Loan Interest Expense", loanInt, 0.0))
    if (abs(roundOffNet) > 0.01) entries.add(Triple("Round Off (Net)", (-roundOffNet).coerceAtLeast(0.0), roundOffNet.coerceAtLeast(0.0)))
    if (otherInc > 0.01) entries.add(Triple("Other Income", 0.0, otherInc))
    if (abs(assetGainLoss) > 0.01) entries.add(Triple("Asset Sale Gain/(Loss)", (-assetGainLoss).coerceAtLeast(0.0), assetGainLoss.coerceAtLeast(0.0)))
    if (payDiscAllowed > 0.01) entries.add(Triple("Discount Allowed (Payments)", payDiscAllowed, 0.0))
    if (payDiscReceived > 0.01) entries.add(Triple("Discount Received (Payments)", 0.0, payDiscReceived))
    entries.add(Triple("Output GST (Net of CN)", (-outGst).coerceAtLeast(0.0), outGst.coerceAtLeast(0.0)))
    entries.add(Triple("Input GST / ITC (Net of DN)", inGst.coerceAtLeast(0.0), (-inGst).coerceAtLeast(0.0)))
    if (abs(tcsPay) > 0.01) entries.add(Triple("TCS Payable", (-tcsPay).coerceAtLeast(0.0), tcsPay.coerceAtLeast(0.0)))
    if (abs(tcsRecv) > 0.01) entries.add(Triple("TCS Receivable", tcsRecv.coerceAtLeast(0.0), (-tcsRecv).coerceAtLeast(0.0)))
    if (abs(tdsPay) > 0.01) entries.add(Triple("TDS Payable", (-tdsPay).coerceAtLeast(0.0), tdsPay.coerceAtLeast(0.0)))
    if (abs(tdsRecv) > 0.01) entries.add(Triple("TDS Receivable", tdsRecv.coerceAtLeast(0.0), (-tdsRecv).coerceAtLeast(0.0)))

    val rawDr = entries.sumOf { it.second }
    val rawCr = entries.sumOf { it.third }
    val diff = rawDr - rawCr
    if (abs(diff) > 0.01) {
        if (diff > 0) entries.add(Triple("Opening Capital / Balance Diff", 0.0, diff))
        else entries.add(Triple("Opening Drawings / Balance Diff", -diff, 0.0))
    }
    return TrialBalanceSummary(
        entries = entries,
        totalDebit = entries.sumOf { it.second },
        totalCredit = entries.sumOf { it.third },
        rawDiff = diff,
        closingStockMemo = clStockVal
    )
}

internal fun AccountingEngine.partyBalanceAsOnImpl(party: PartyEntity, asOnDate: String, allTxns: List<TxnEntity>): Double {
    if (asOnDate.isBlank()) return party.bal
    val afterNet = allTxns.filter { it.date > asOnDate && txnTouchesParty(it, party) }
        .sumOf { t -> val (dr, cr) = partyDebitCreditOf(t, party.id, party.name); dr - cr }
    return party.bal - afterNet
}

internal fun AccountingEngine.computePartyLoyaltyPointsImpl(partyId: Long, openingPts: Double, pointsPer100: Double, allTxns: List<TxnEntity>): Double {
    if (pointsPer100 <= 0.0) return openingPts
    val earned = allTxns.filter { it.partyId == partyId }.sumOf { t ->
        when (t.type) {
            "Sale" -> (t.total / 100.0) * pointsPer100
            "Sale Return" -> -(t.total / 100.0) * pointsPer100
            else -> 0.0
        }
    }
    return (openingPts + earned).coerceAtLeast(0.0)
}

// ---------- FULL FIRM RECONCILIATION & AUTO-FIX ----------

internal fun AccountingEngine.auditFirmImpl(
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    prods: List<ProductionEntity>,
    activeFyStartDate: String = ""
): FirmAuditReport {
    val bankNamesLower = banks.map { it.name.trim().lowercase() }.toSet()
    val negStockList = items.filter { it.stock < -0.001 }
    val negStock = negStockList.size
    val varMisList = items.mapNotNull { itm ->
        val vs = parseVariants(itm.variantsJson)
        if (vs.isEmpty()) null
        else {
            val sum = vs.sumOf { it.stock }
            if (abs(sum - itm.stock) > 0.01) Triple(itm, itm.stock, sum) else null
        }
    }
    val varMis = varMisList.size
    val negVarList = items.mapNotNull { itm ->
        val negVs = parseVariants(itm.variantsJson).filter { it.stock < -0.001 }.map { "${it.name}: ${round2(it.stock)}" }
        if (negVs.isNotEmpty()) itm to negVs else null
    }
    val unassignedOnlyTxns = txns.filter { isUnassignedBankTxn(it, bankNamesLower) }
    val unassignedNet = txns.sumOf { unassignedBankImpactOf(it, bankNamesLower) }
    val orphanedBanks = txns.count { t ->
        when (t.payMode) {
            "Bank / UPI" -> t.bankName.isNotBlank() && t.bankName.trim().lowercase() !in bankNamesLower
            "Split" -> {
                val sp = parseSplitPayment(t.note)
                sp != null && sp.bankAmt > 0.005 && sp.bankName.isNotBlank() && sp.bankName.trim().lowercase() !in bankNamesLower
            }
            else -> false
        }
    }
    val unassignedTxns = unassignedOnlyTxns
    val badPayRows = txns.count { t ->
        t.type in SINGLE_PAYMENT_TYPES && (abs(t.paidAmt - t.total) > 0.01 || abs(t.balDue) > 0.01)
    }
    val cleanFyStart = activeFyStartDate.trim()
    val dupInv = txns.filter {
        it.type in INVOICE_TYPES &&
            it.no.isNotBlank() &&
            (cleanFyStart.isBlank() || it.date.isBlank() || it.date >= cleanFyStart)
    }
        .groupBy { it.type to it.no.trim().lowercase(Locale.US) }
        .count { it.value.size > 1 }
    val gstRoundOffDrift = txns.count { t ->
        if (t.type !in setOf("Sale", "Purchase", "Sale Return", "Purchase Return")) false
        else if (safeParseBillLines(t.itemsJson).isEmpty()) false
        else {
            val b = effectiveBillTaxBreakdown(t)
            val expected = (b.netTaxable + b.netTax + b.extraCharge + b.roundOff + b.tcsAmt - b.tdsAmt).coerceAtLeast(0.0)
            abs(expected - t.total) > 0.05
        }
    }

    val tb = computeTrialBalance("", "", parties, items, banks, loans, assets, txns, prods)
    val pnl = computePnLSummary("", "", items, txns, prods)
    val recv = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val pay = parties.filter { it.bal < 0 }.sumOf { abs(it.bal) }
    val cashBal = txns.sumOf { cashImpactOf(it) }
    val banksBal = banks.sumOf { b -> b.opening + txns.sumOf { bankImpactOf(it, b.name) } } + unassignedNet
    val stockVal = tb.closingStockMemo
    val outGst = txns.filter { it.type == "Sale" || it.type == "Sale Return" }
        .sumOf { (if (it.type == "Sale Return") -1.0 else 1.0) * effectiveBillTaxBreakdown(it).netTax }
    val inGst = txns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
        .sumOf { (if (it.type == "Purchase Return") -1.0 else 1.0) * effectiveBillTaxBreakdown(it).netTax }
    var tcsPay = 0.0; var tcsRecv = 0.0; var tdsPay = 0.0; var tdsRecv = 0.0
    txns.forEach { t ->
        when (t.type) {
            "Sale" -> { val b = effectiveBillTaxBreakdown(t); tcsPay += b.tcsAmt; tdsRecv += b.tdsAmt }
            "Sale Return" -> { val b = effectiveBillTaxBreakdown(t); tcsPay -= b.tcsAmt; tdsRecv -= b.tdsAmt }
            "Purchase" -> { val b = effectiveBillTaxBreakdown(t); tdsPay += b.tdsAmt; tcsRecv += b.tcsAmt }
            "Purchase Return" -> { val b = effectiveBillTaxBreakdown(t); tdsPay -= b.tdsAmt; tcsRecv -= b.tcsAmt }
        }
    }
    val netGstLiab = (outGst - inGst).coerceAtLeast(0.0)
    val itcAsset = (inGst - outGst).coerceAtLeast(0.0)
    val totalAssets = recv + stockVal + cashBal + banksBal + assets.sumOf { it.value } + itcAsset + tcsRecv.coerceAtLeast(0.0) + tdsRecv.coerceAtLeast(0.0)
    val totalLiab = pay + loans.sumOf { it.balance } + netGstLiab + tcsPay.coerceAtLeast(0.0) + tdsPay.coerceAtLeast(0.0)

    return FirmAuditReport(
        trialDiffAbs = abs(tb.rawDiff),
        negativeStockCount = negStock,
        variantMismatchCount = varMis,
        unassignedBankCount = unassignedTxns.size,
        unassignedBankNet = unassignedNet,
        orphanedBankCount = orphanedBanks,
        badPaymentRowCount = badPayRows,
        duplicateInvNoCount = dupInv,
        netProfit = pnl.netProfit,
        totalAssets = totalAssets,
        totalLiab = totalLiab,
        equity = totalAssets - totalLiab,
        tcsPayable = tcsPay.coerceAtLeast(0.0),
        tcsReceivable = tcsRecv.coerceAtLeast(0.0),
        tdsPayable = tdsPay.coerceAtLeast(0.0),
        tdsReceivable = tdsRecv.coerceAtLeast(0.0),
        paymentDiscountNet = pnl.paymentDiscountReceived - pnl.paymentDiscountAllowed,
        gstRoundOffMismatchCount = gstRoundOffDrift,
        negativeStockItems = negStockList,
        variantMismatchItems = varMisList,
        negativeVariantItems = negVarList
    )
}

internal suspend fun AccountingEngine.autoFixSafeIssuesImpl(db: AppDatabase, firmId: Long, defaultBankName: String?): Int {
    val dao = db.dao()
    var fixes = 0
    db.withTransaction {
        val items = dao.getItemsForFirm(firmId)
        val txns = dao.getTxnsForFirm(firmId)
        val banks = dao.getBanksForFirm(firmId)
        val bankNamesLower = banks.map { it.name.trim().lowercase() }.toSet()

        // 1. Sync size variant totals
        items.forEach { itm ->
            val vs = parseVariants(itm.variantsJson)
            val sum = vs.sumOf { it.stock }
            if (vs.isNotEmpty() && abs(sum - itm.stock) > 0.01) {
                dao.insertItem(itm.copy(stock = sum))
                fixes += 1
            }
        }
        // 2. Normalize payment/expense rows & assign unassigned/orphaned bank txns if default bank provided
        txns.forEach { t ->
            var upd = t
            var changed = false
            if (t.type in SINGLE_PAYMENT_TYPES && (abs(t.paidAmt - t.total) > 0.01 || abs(t.balDue) > 0.01)) {
                upd = upd.copy(paidAmt = t.total, balDue = 0.0); changed = true
            }
            if (!defaultBankName.isNullOrBlank() && upd.payMode == "Bank / UPI") {
                val orphaned = upd.bankName.isNotBlank() && upd.bankName.trim().lowercase() !in bankNamesLower
                if (isUnassignedBankTxn(upd) || orphaned) {
                    upd = upd.copy(bankName = defaultBankName); changed = true
                }
            } else if (!defaultBankName.isNullOrBlank() && upd.payMode == "Split") {
                val sp = parseSplitPayment(upd.note)
                if (sp != null && sp.bankAmt > 0.005) {
                    val orphaned = sp.bankName.isNotBlank() && sp.bankName.trim().lowercase() !in bankNamesLower
                    if (sp.bankName.isBlank() || orphaned) {
                        upd = upd.copy(
                            bankName = defaultBankName,
                            note = encodeTag(upd.note, "SPLIT_PAY", "${"%.2f".format(Locale.US, sp.cashAmt)}:${"%.2f".format(Locale.US, sp.bankAmt)}:${b64Enc(defaultBankName.trim())}")
                        )
                        changed = true
                    }
                }
            }
            if (changed) {
                dao.insertTxn(upd)
                fixes += 1
            }
        }
    }
    return fixes
}

private fun isDateInPerfRange(dt: String, fromDate: String, toDate: String): Boolean {
    val clean = dt.trim().take(10)
    if (fromDate.isNotBlank() && clean.isNotBlank() && clean < fromDate.trim().take(10)) return false
    if (toDate.isNotBlank() && clean.isNotBlank() && clean > toDate.trim().take(10)) return false
    return true
}

private fun stripTrailingVariantFromName(rawName: String): String {
    val trimmed = rawName.trim()
    val m = Regex("^(.+?)\\s*\\([^()]+\\)$").find(trimmed)
    return m?.groupValues?.get(1)?.trim().orEmpty().ifBlank { trimmed }
}

private fun AccountingEngine.perfSpanDays(fromDate: String, toDate: String, allSaleDates: List<String>, asOnIso: String): Long {
    val cleanTo = toDate.trim().take(10)
    val cleanAsOn = asOnIso.trim().take(10)
    val effEnd = when {
        cleanTo.isNotBlank() && cleanAsOn.isNotBlank() && cleanTo > cleanAsOn -> cleanAsOn
        cleanTo.isNotBlank() -> cleanTo
        else -> cleanAsOn
    }
    val effStart = when {
        fromDate.isNotBlank() -> fromDate.trim().take(10)
        allSaleDates.isNotEmpty() -> allSaleDates.minOrNull().orEmpty().take(10)
        else -> effEnd
    }
    return (daysBetweenIso(effStart, effEnd) + 1L).coerceAtLeast(1L)
}

internal fun AccountingEngine.computePartyPerformanceImpl(
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    fromDate: String,
    toDate: String,
    asOnIso: String
): List<PartyPerformanceRow> {
    val itemsById = items.associateBy { it.id }
    val itemsByName = items.associateBy { it.name.trim().lowercase(Locale.US) }
    val partyById = parties.associateBy { it.id }
    val partyByName = parties.associateBy { it.name.trim().lowercase(Locale.US) }

    val effectiveAsOn = asOnIso.trim().take(10).ifBlank {
        toDate.trim().take(10).ifBlank {
            txns.mapNotNull { it.date.trim().take(10).takeIf { d -> d.length == 10 } }.maxOrNull().orEmpty()
        }
    }

    class Acc(
        var partyId: Long,
        var partyName: String,
        var groupName: String,
        var currentBalance: Double,
        var billCount: Int = 0,
        var returnCount: Int = 0,
        var grossSaleTaxable: Double = 0.0,
        var returnTaxable: Double = 0.0,
        var grossSaleTotal: Double = 0.0,
        var returnTotal: Double = 0.0,
        var purchaseTaxable: Double = 0.0,
        var estProfit: Double = 0.0,
        var periodCollected: Double = 0.0,
        var lastSaleDate: String = "",
        var lastAnyDate: String = "",
        var hasMissingCost: Boolean = false,
        val itemSales: MutableMap<String, Double> = linkedMapOf()
    )

    val accMap = linkedMapOf<String, Acc>()
    parties.forEach { p ->
        val key = "ID:${p.id}"
        accMap[key] = Acc(
            partyId = p.id,
            partyName = p.name,
            groupName = p.groupName.ifBlank { "General" },
            currentBalance = p.bal
        )
    }

    fun resolveAcc(t: TxnEntity): Acc? {
        if (t.partyId != 0L && partyById.containsKey(t.partyId)) {
            return accMap["ID:${t.partyId}"]
        }
        val nm = t.partyName.trim()
        if (nm.isEmpty()) return null
        val matched = partyByName[nm.lowercase(Locale.US)]
        if (matched != null) return accMap["ID:${matched.id}"]
        val legacyKey = "NM:${nm.lowercase(Locale.US)}"
        return accMap.getOrPut(legacyKey) {
            Acc(partyId = 0L, partyName = nm, groupName = "General", currentBalance = 0.0)
        }
    }

    val relevantTypes = setOf("Sale", "Sale Return", "Purchase", "Purchase Return", "Payment-In")
    txns.forEach { t ->
        if (t.type !in relevantTypes) return@forEach
        if (!isDateInPerfRange(t.date, fromDate, toDate)) return@forEach
        val acc = resolveAcc(t) ?: return@forEach
        val dt = t.date.trim().take(10)
        if (dt.isNotBlank() && dt > acc.lastAnyDate) acc.lastAnyDate = dt

        when (t.type) {
            "Sale", "Sale Return" -> {
                val isRet = t.type == "Sale Return"
                val sign = if (isRet) -1.0 else 1.0
                val bd = effectiveBillTaxBreakdown(t)
                if (!isRet) {
                    acc.billCount += 1
                    acc.grossSaleTaxable += bd.netTaxable
                    acc.grossSaleTotal += t.total
                    acc.periodCollected += t.paidAmt.coerceAtLeast(0.0)
                    if (dt.isNotBlank() && dt > acc.lastSaleDate) acc.lastSaleDate = dt
                } else {
                    acc.returnCount += 1
                    acc.returnTaxable += bd.netTaxable
                    acc.returnTotal += t.total
                    acc.periodCollected -= t.paidAmt.coerceAtLeast(0.0)
                }
                val lines = safeParseBillLines(t.itemsJson)
                lines.forEach { l ->
                    val itm = itemsById[l.itemId]
                        ?: itemsByName[l.name.trim().lowercase(Locale.US)]
                        ?: itemsByName[stripTrailingVariantFromName(l.name).lowercase(Locale.US)]
                    val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                    val uFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                    val unitCost = itm?.purchRate ?: 0.0
                    if (!isRet && unitCost <= 0.0) acc.hasMissingCost = true
                    val lineNetSale = sign * (l.taxable * bd.discFactor)
                    val lineCost = sign * unitCost * (qBase + l.freeQty.coerceAtLeast(0.0) * uFactor)
                    acc.estProfit += (lineNetSale - lineCost)
                    val baseItemNm = itm?.name?.takeIf { it.isNotBlank() } ?: stripTrailingVariantFromName(l.name)
                    if (baseItemNm.isNotBlank()) {
                        acc.itemSales[baseItemNm] = (acc.itemSales[baseItemNm] ?: 0.0) + lineNetSale
                    }
                }
            }
            "Purchase" -> {
                acc.purchaseTaxable += effectiveBillTaxBreakdown(t).netTaxable
            }
            "Purchase Return" -> {
                acc.purchaseTaxable -= effectiveBillTaxBreakdown(t).netTaxable
            }
            "Payment-In" -> {
                val pDisc = parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)
                acc.periodCollected += (t.total + pDisc).coerceAtLeast(0.0)
            }
        }
    }

    val totalPosNetSale = accMap.values.sumOf { (it.grossSaleTaxable - it.returnTaxable).coerceAtLeast(0.0) }
    val maxNetSale = accMap.values.maxOfOrNull { (it.grossSaleTaxable - it.returnTaxable).coerceAtLeast(0.0) } ?: 0.0
    val maxProfit = accMap.values.maxOfOrNull { it.estProfit.coerceAtLeast(0.0) } ?: 0.0
    val maxBills = accMap.values.maxOfOrNull { it.billCount } ?: 0
    val useProfitWeight = maxProfit > 0.01

    val rows = accMap.values.map { a ->
        val netSale = round2(a.grossSaleTaxable - a.returnTaxable)
        val netTotal = round2(a.grossSaleTotal - a.returnTotal)
        val netPurch = round2(a.purchaseTaxable)
        val estProf = round2(a.estProfit)
        val marginPct = if (netSale > 0.01) round2(estProf / netSale * 100.0) else 0.0
        val retRate = if (a.grossSaleTaxable > 0.01) round2(a.returnTaxable / a.grossSaleTaxable * 100.0) else 0.0
        val avgBill = if (a.billCount > 0) round2(netSale / a.billCount) else 0.0
        val sharePct = if (totalPosNetSale > 0.01 && netSale > 0.0) round2(netSale / totalPosNetSale * 100.0) else 0.0
        val lastRefDate = a.lastSaleDate.ifBlank { a.lastAnyDate }
        val daysSinceSale = if (a.lastSaleDate.isNotBlank() && effectiveAsOn.length == 10) {
            daysBetweenIso(a.lastSaleDate, effectiveAsOn)
        } else -1L
        val overdueDays = if (a.partyId > 0L && a.currentBalance > 0.005 && effectiveAsOn.length == 10) {
            computePendingBills(a.partyId, isReceivable = true, txns = txns, asOnIso = effectiveAsOn)
                .maxOfOrNull { it.ageDays } ?: 0L
        } else 0L
        val topItem = a.itemSales.entries.filter { it.value > 0.005 }.maxByOrNull { it.value }?.key.orEmpty()

        val isBuyerActive = a.billCount > 0 || a.returnCount > 0 || netSale > 0.005
        val score: Int = if (!isBuyerActive) {
            0
        } else {
            val revNorm = if (maxNetSale > 0.01) (netSale.coerceAtLeast(0.0) / maxNetSale).coerceIn(0.0, 1.0) else 0.0
            val profNorm = if (useProfitWeight) (estProf.coerceAtLeast(0.0) / maxProfit).coerceIn(0.0, 1.0) else 0.0
            val freqNorm = if (maxBills > 0) (a.billCount.toDouble() / maxBills.toDouble()).coerceIn(0.0, 1.0) else 0.0
            val retPenalty = (retRate * 0.4).coerceIn(0.0, 8.0)
            val overduePenalty = when {
                overdueDays > 90L -> 7.0
                overdueDays > 60L -> 4.0
                overdueDays > 30L -> 2.0
                else -> 0.0
            }
            val healthPts = (15.0 - retPenalty - overduePenalty).coerceIn(0.0, 15.0)
            val weighted = if (useProfitWeight) {
                revNorm * 40.0 + profNorm * 25.0 + freqNorm * 20.0 + healthPts
            } else {
                revNorm * 58.0 + freqNorm * 27.0 + healthPts
            }
            kotlin.math.round(weighted).toInt().coerceIn(0, 100)
        }

        val badge = when {
            !isBuyerActive && netPurch > 0.01 -> "Supplier"
            !isBuyerActive -> "Inactive"
            retRate >= 15.0 -> "High Return"
            overdueDays > 60L -> "Slow Pay"
            score >= 75 -> "Top VIP"
            marginPct >= 20.0 && useProfitWeight && netSale > 0.0 -> "High Margin"
            a.billCount >= 2 || score >= 45 -> "Regular"
            else -> "Occasional"
        }

        PartyPerformanceRow(
            partyId = a.partyId,
            partyName = a.partyName,
            groupName = a.groupName,
            billCount = a.billCount,
            returnCount = a.returnCount,
            grossSaleTaxable = round2(a.grossSaleTaxable),
            returnTaxable = round2(a.returnTaxable),
            netSaleTaxable = netSale,
            netSaleTotal = netTotal,
            purchaseTaxable = netPurch,
            estProfit = estProf,
            profitMarginPct = marginPct,
            returnRatePct = retRate,
            periodCollected = round2(a.periodCollected.coerceAtLeast(0.0)),
            currentBalance = round2(a.currentBalance),
            avgBillValue = avgBill,
            lastTxnDate = lastRefDate,
            daysSinceLastSale = daysSinceSale,
            topItemName = topItem,
            saleSharePct = sharePct,
            maxOverdueDays = overdueDays,
            hasMissingCost = a.hasMissingCost,
            performanceScore = score,
            badge = badge
        )
    }

    return rows.sortedWith(
        compareByDescending<PartyPerformanceRow> { it.performanceScore }
            .thenByDescending { it.netSaleTaxable }
            .thenByDescending { it.purchaseTaxable }
            .thenBy { it.partyName.lowercase(Locale.US) }
    )
}

internal fun AccountingEngine.computeItemPerformanceImpl(
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    fromDate: String,
    toDate: String,
    asOnIso: String,
    includeZeroSale: Boolean
): List<ItemPerformanceRow> {
    val itemsById = items.associateBy { it.id }
    val itemsByName = items.associateBy { it.name.trim().lowercase(Locale.US) }

    val effectiveAsOn = asOnIso.trim().take(10).ifBlank {
        toDate.trim().take(10).ifBlank {
            txns.mapNotNull { it.date.trim().take(10).takeIf { d -> d.length == 10 } }.maxOrNull().orEmpty()
        }
    }

    class Acc(
        var itemId: Long,
        var itemName: String,
        var unit: String,
        var hsn: String,
        var purchRate: Double,
        var currentStock: Double,
        var stockValue: Double,
        var minStock: Double,
        var soldBaseQty: Double = 0.0,
        var freeBaseQty: Double = 0.0,
        var grossSaleTaxable: Double = 0.0,
        var returnTaxable: Double = 0.0,
        var estCost: Double = 0.0,
        var lastSoldDate: String = "",
        val saleTxnIds: MutableSet<Long> = linkedSetOf(),
        val buyerSales: MutableMap<String, Double> = linkedMapOf(),
        val variantQtys: MutableMap<String, Double> = linkedMapOf()
    )

    val accMap = linkedMapOf<String, Acc>()
    items.forEach { itm ->
        val key = "ID:${itm.id}"
        accMap[key] = Acc(
            itemId = itm.id,
            itemName = itm.name,
            unit = itm.unit.ifBlank { "Unit" },
            hsn = itm.hsn,
            purchRate = itm.purchRate,
            currentStock = itm.stock,
            stockValue = round2(itm.stock.coerceAtLeast(0.0) * itemCostRate(itm)),
            minStock = itm.minStock
        )
    }

    val activeSaleDates = mutableListOf<String>()
    txns.forEach { t ->
        if (t.type != "Sale" && t.type != "Sale Return") return@forEach
        if (!isDateInPerfRange(t.date, fromDate, toDate)) return@forEach
        val isRet = t.type == "Sale Return"
        val sign = if (isRet) -1.0 else 1.0
        val bd = effectiveBillTaxBreakdown(t)
        val dt = t.date.trim().take(10)
        if (!isRet && dt.length == 10) activeSaleDates.add(dt)
        val buyerNm = t.partyName.trim().ifBlank { "Cash Customer" }

        safeParseBillLines(t.itemsJson).forEach { l ->
            val matched = itemsById[l.itemId]
                ?: itemsByName[l.name.trim().lowercase(Locale.US)]
                ?: itemsByName[stripTrailingVariantFromName(l.name).lowercase(Locale.US)]
            val acc = if (matched != null) {
                accMap["ID:${matched.id}"] ?: return@forEach
            } else {
                val baseNm = stripTrailingVariantFromName(l.name).ifBlank { "Item" }
                val legKey = "NM:${baseNm.lowercase(Locale.US)}"
                accMap.getOrPut(legKey) {
                    Acc(
                        itemId = 0L,
                        itemName = baseNm,
                        unit = l.unit.ifBlank { "Unit" },
                        hsn = l.hsn,
                        purchRate = 0.0,
                        currentStock = 0.0,
                        stockValue = 0.0,
                        minStock = 0.0
                    )
                }
            }
            val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
            val uFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
            val freeBase = l.freeQty.coerceAtLeast(0.0) * uFactor
            val lineNetSale = sign * (l.taxable * bd.discFactor)
            val lineCost = sign * acc.purchRate * (qBase + freeBase)

            acc.soldBaseQty += sign * qBase
            acc.freeBaseQty += sign * freeBase
            if (!isRet) {
                acc.grossSaleTaxable += l.taxable * bd.discFactor
                acc.saleTxnIds.add(t.id)
                if (dt.isNotBlank() && dt > acc.lastSoldDate) acc.lastSoldDate = dt
            } else {
                acc.returnTaxable += l.taxable * bd.discFactor
            }
            acc.estCost += lineCost
            acc.buyerSales[buyerNm] = (acc.buyerSales[buyerNm] ?: 0.0) + lineNetSale

            val vMap = l.variantQtys
            if (!vMap.isNullOrEmpty()) {
                vMap.forEach { (vName, vQ) ->
                    val cv = vName.trim()
                    if (cv.isNotEmpty()) {
                        acc.variantQtys[cv] = (acc.variantQtys[cv] ?: 0.0) + sign * (vQ * uFactor)
                    }
                }
            } else if (!l.variantName.isNullOrBlank()) {
                val cv = l.variantName.trim()
                acc.variantQtys[cv] = (acc.variantQtys[cv] ?: 0.0) + sign * qBase
            }
        }
    }

    val spanDays = perfSpanDays(fromDate, toDate, activeSaleDates, effectiveAsOn)
    val totalPosSale = accMap.values.sumOf { (it.grossSaleTaxable - it.returnTaxable).coerceAtLeast(0.0) }
    val maxSale = accMap.values.maxOfOrNull { (it.grossSaleTaxable - it.returnTaxable).coerceAtLeast(0.0) } ?: 0.0
    val maxProfit = accMap.values.maxOfOrNull { ((it.grossSaleTaxable - it.returnTaxable) - it.estCost).coerceAtLeast(0.0) } ?: 0.0
    val maxQty = accMap.values.maxOfOrNull { it.soldBaseQty.coerceAtLeast(0.0) } ?: 0.0
    val maxBuyers = accMap.values.maxOfOrNull { it.buyerSales.count { e -> e.value > 0.005 } } ?: 0
    val useProfitWeight = maxProfit > 0.01

    val rows = accMap.values.mapNotNull { a ->
        val netSale = round2(a.grossSaleTaxable - a.returnTaxable)
        val estCost = round2(a.estCost)
        val estProf = round2(netSale - estCost)
        val isSold = a.saleTxnIds.isNotEmpty() || kotlin.math.abs(a.soldBaseQty) > 0.0001 || kotlin.math.abs(netSale) > 0.005
        if (!includeZeroSale && !isSold) return@mapNotNull null

        val marginPct = if (netSale > 0.01) round2(estProf / netSale * 100.0) else 0.0
        val avgRate = if (a.soldBaseQty > 0.0001) round2(netSale / a.soldBaseQty) else 0.0
        val retRate = if (a.grossSaleTaxable > 0.01) round2(a.returnTaxable / a.grossSaleTaxable * 100.0) else 0.0
        val buyersCount = a.buyerSales.count { it.value > 0.005 }
        val topBuyer = a.buyerSales.entries.filter { it.value > 0.005 }.maxByOrNull { it.value }?.key.orEmpty()
        val topVar = a.variantQtys.entries.filter { it.value > 0.0001 }.maxByOrNull { it.value }?.key.orEmpty()
        val sharePct = if (totalPosSale > 0.01 && netSale > 0.0) round2(netSale / totalPosSale * 100.0) else 0.0
        val daysSinceSale = if (a.lastSoldDate.isNotBlank() && effectiveAsOn.length == 10) {
            daysBetweenIso(a.lastSoldDate, effectiveAsOn)
        } else -1L
        val dailyVel = if (a.soldBaseQty > 0.0) a.soldBaseQty / spanDays.toDouble() else 0.0
        val vel30 = round2(dailyVel * 30.0)
        val daysLeft = if (a.currentStock > 0.0 && dailyVel > 0.0001) round2(a.currentStock / dailyVel) else null
        val missingCost = a.purchRate <= 0.0

        val score: Int = if (!isSold) {
            0
        } else {
            val revNorm = if (maxSale > 0.01) (netSale.coerceAtLeast(0.0) / maxSale).coerceIn(0.0, 1.0) else 0.0
            val profNorm = if (useProfitWeight) (estProf.coerceAtLeast(0.0) / maxProfit).coerceIn(0.0, 1.0) else 0.0
            val qtyNorm = if (maxQty > 0.0001) (a.soldBaseQty.coerceAtLeast(0.0) / maxQty).coerceIn(0.0, 1.0) else 0.0
            val buyerNorm = if (maxBuyers > 0) (buyersCount.toDouble() / maxBuyers.toDouble()).coerceIn(0.0, 1.0) else 0.0
            val demandNorm = qtyNorm * 0.6 + buyerNorm * 0.4
            val healthPts = (15.0 - retRate * 0.6).coerceIn(0.0, 15.0)
            val weighted = if (useProfitWeight) {
                revNorm * 35.0 + profNorm * 30.0 + demandNorm * 20.0 + healthPts
            } else {
                revNorm * 52.0 + demandNorm * 33.0 + healthPts
            }
            kotlin.math.round(weighted).toInt().coerceIn(0, 100)
        }

        val isLowStock = a.currentStock <= 0.0 || (a.minStock > 0.0 && a.currentStock <= a.minStock)
        val badge = when {
            !isSold && a.currentStock > 0.0 -> "Dead Stock"
            !isSold -> "No Sales"
            retRate >= 15.0 -> "High Return"
            score >= 75 -> "Best Seller"
            isLowStock -> "Low Stock"
            marginPct >= 25.0 && useProfitWeight && netSale > 0.0 -> "High Margin"
            vel30 >= 5.0 || score >= 45 -> "Fast Moving"
            else -> "Slow Moving"
        }

        ItemPerformanceRow(
            itemId = a.itemId,
            itemName = a.itemName,
            unit = a.unit,
            hsn = a.hsn,
            soldQty = round2(a.soldBaseQty),
            freeQty = round2(a.freeBaseQty),
            grossSaleTaxable = round2(a.grossSaleTaxable),
            returnTaxable = round2(a.returnTaxable),
            netSaleTaxable = netSale,
            estCost = estCost,
            estProfit = estProf,
            marginPct = marginPct,
            avgSellingRate = avgRate,
            invoiceCount = a.saleTxnIds.size,
            uniqueBuyerCount = buyersCount,
            returnRatePct = retRate,
            currentStock = round2(a.currentStock),
            stockValue = a.stockValue,
            minStock = round2(a.minStock),
            lastSoldDate = a.lastSoldDate,
            daysSinceLastSale = daysSinceSale,
            topVariantName = topVar,
            topBuyerName = topBuyer,
            saleSharePct = sharePct,
            hasMissingCost = missingCost,
            velocityPer30d = vel30,
            estDaysStockLeft = daysLeft,
            performanceScore = score,
            badge = badge
        )
    }

    return rows.sortedWith(
        compareByDescending<ItemPerformanceRow> { it.performanceScore }
            .thenByDescending { it.netSaleTaxable }
            .thenByDescending { it.soldQty }
            .thenBy { it.itemName.lowercase(Locale.US) }
    )
}
