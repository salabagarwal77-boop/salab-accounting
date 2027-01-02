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
import com.salab.accounting.data.AccountingEngine.BillTaxBreakdown
import com.salab.accounting.data.AccountingEngine.GodownXferLink
import com.salab.accounting.data.AccountingEngine.SplitPayment
import com.salab.accounting.features.billingpack.ExtraChargesCodec
import com.salab.accounting.features.fieldops.JobWorkLinesCodec

internal fun AccountingEngine.safeParseBillLinesImpl(itemsJson: String): List<BillLine> {
    if (itemsJson.isBlank() || itemsJson == "[]") return emptyList()
    return try {
        gson.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
    } catch (_: Exception) { emptyList() }
}

// ---------- NORMALIZATION & SINGLE-SOURCE MATH ----------

internal fun AccountingEngine.normalizeTxnImpl(txn: TxnEntity): TxnEntity {
    val safeTotal = txn.total.coerceAtLeast(0.0)
    return when {
        txn.type in SINGLE_PAYMENT_TYPES -> txn.copy(
            total = safeTotal,
            paidAmt = safeTotal,
            balDue = 0.0
        )
        txn.type in NON_POSTING_TYPES -> txn.copy(
            total = safeTotal,
            balDue = (safeTotal - txn.paidAmt).coerceAtLeast(0.0)
        )
        txn.type in setOf("Stock Adjust", "Godown Transfer") -> txn.copy(
            paidAmt = 0.0,
            balDue = 0.0
        )
        else -> txn.copy(
            total = safeTotal,
            paidAmt = txn.paidAmt.coerceAtLeast(0.0),
            balDue = (safeTotal - txn.paidAmt).coerceAtLeast(0.0)
        )
    }
}

/**
 * Exact net party balance delta (+ Receivable / - Payable).
 * Uses (total - paidAmt) so advances & partial/full refunds on Returns never double-count!
 */
internal fun AccountingEngine.partyBalanceDeltaImpl(txn: TxnEntity): Double {
    val netUnpaid = txn.total - txn.paidAmt
    val payDisc = if (txn.type == "Payment-In" || txn.type == "Payment-Out") parseTxnMeta(txn.note, "").paymentDiscount.coerceAtLeast(0.0) else 0.0
    return when (txn.type) {
        "Sale", "Delivery Challan" -> netUnpaid
        "Purchase" -> -netUnpaid
        "Sale Return" -> -netUnpaid
        "Purchase Return" -> netUnpaid
        "Payment-In" -> -(txn.total + payDisc)
        "Payment-Out" -> (txn.total + payDisc)
        "Opening Adj" -> parseOpeningAdjDelta(txn.note) ?: 0.0
        else -> 0.0
    }
}

internal fun AccountingEngine.partyDebitCreditOfImpl(t: TxnEntity, partyId: Long, partyName: String): Pair<Double, Double> {
    return when (t.type) {
        "Sale", "Delivery Challan" -> t.total to t.paidAmt
        "Purchase" -> t.paidAmt to t.total
        "Payment-In" -> 0.0 to (t.total + parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0))
        "Payment-Out" -> (t.total + parseTxnMeta(t.note, "").paymentDiscount.coerceAtLeast(0.0)) to 0.0
        "Sale Return" -> t.paidAmt to t.total // Cr = Credit Note, Dr = Refund paid to party
        "Purchase Return" -> t.total to t.paidAmt // Dr = Debit Note, Cr = Refund received from supplier
        "Opening Adj" -> {
            val d = parseOpeningAdjDelta(t.note) ?: 0.0
            if (d >= 0.0) d to 0.0 else 0.0 to abs(d)
        }
        "Transfer" -> {
            val link = parsePartyXferLink(t.note)
            when {
                link != null && link.fromPartyId == partyId -> 0.0 to t.total
                link != null && link.toPartyId == partyId -> t.total to 0.0
                t.partyName.contains(" → ") -> {
                    val parts = t.partyName.split(" → ")
                    when {
                        parts.size == 2 && parts[0].trim().equals(partyName.trim(), true) -> 0.0 to t.total
                        parts.size == 2 && parts[1].trim().equals(partyName.trim(), true) -> t.total to 0.0
                        else -> 0.0 to 0.0
                    }
                }
                else -> 0.0 to 0.0
            }
        }
        else -> 0.0 to 0.0
    }
}

internal fun AccountingEngine.txnTouchesPartyImpl(t: TxnEntity, party: PartyEntity): Boolean {
    if (t.partyId == party.id && t.type != "Expense" && t.type != "Cash Adjust" && t.type != "Bank Adjust" && t.type != "Bank Transfer" && t.type != "Mfg Overhead") {
        return true
    }
    if (t.type == "Transfer") {
        val link = parsePartyXferLink(t.note)
        if (link != null && (link.fromPartyId == party.id || link.toPartyId == party.id)) return true
        val parts = t.partyName.split(" → ")
        if (parts.size == 2 && (parts[0].trim().equals(party.name.trim(), true) || parts[1].trim().equals(party.name.trim(), true))) return true
    }
    return false
}

private fun AccountingEngine.effectiveSplitForTxn(t: TxnEntity): SplitPayment? {
    val sp = parseSplitPayment(t.note) ?: return null
    val cap = if (t.type in SINGLE_PAYMENT_TYPES) t.total.coerceAtLeast(0.0) else t.paidAmt.coerceAtLeast(0.0)
    val sum = sp.cashAmt + sp.bankAmt
    if (sum <= cap + 0.005) return sp
    val clampedBank = round2(sp.bankAmt.coerceIn(0.0, cap))
    val clampedCash = round2((cap - clampedBank).coerceAtLeast(0.0))
    return sp.copy(cashAmt = clampedCash, bankAmt = clampedBank)
}

internal fun AccountingEngine.cashImpactOfImpl(t: TxnEntity): Double {
    val sp = if (t.payMode == "Split") effectiveSplitForTxn(t) else null
    return when (t.type) {
        "Cash Adjust" -> if (isNegativeAdjust(t)) -t.total else t.total
        "Bank Transfer" -> {
            val link = parseBankTransferLink(t)
            if (link != null) {
                when {
                    link.first.equals("Cash", true) -> -t.total
                    link.second.equals("Cash", true) -> t.total
                    else -> 0.0
                }
            } else 0.0
        }
        "Sale", "Delivery Challan" -> when (t.payMode) {
            "Cash" -> t.paidAmt
            "Split" -> sp?.cashAmt ?: 0.0
            else -> 0.0
        }
        "Payment-In", "Other Income", "Loan Receipt", "Asset Sale" -> when (t.payMode) {
            "Cash" -> t.total
            "Split" -> sp?.cashAmt ?: 0.0
            else -> 0.0
        }
        "Purchase" -> when (t.payMode) {
            "Cash" -> -t.paidAmt
            "Split" -> -(sp?.cashAmt ?: 0.0)
            else -> 0.0
        }
        "Payment-Out", "Expense", "Loan EMI", "Asset Purchase", "Mfg Overhead" -> when (t.payMode) {
            "Cash" -> -t.total
            "Split" -> -(sp?.cashAmt ?: 0.0)
            else -> 0.0
        }
        "Sale Return" -> when (t.payMode) {
            "Cash" -> -t.paidAmt
            "Split" -> -(sp?.cashAmt ?: 0.0)
            else -> 0.0
        }
        "Purchase Return" -> when (t.payMode) {
            "Cash" -> t.paidAmt
            "Split" -> sp?.cashAmt ?: 0.0
            else -> 0.0
        }
        else -> 0.0
    }
}

internal fun AccountingEngine.bankImpactOfImpl(t: TxnEntity, bankName: String): Double {
    if (bankName.isBlank()) return 0.0
    val sp = if (t.payMode == "Split") effectiveSplitForTxn(t) else null
    fun bankMatch(expectedName: String): Boolean = expectedName.equals(bankName, true)
    return when (t.type) {
        "Bank Adjust" -> {
            if (!bankMatch(t.bankName)) 0.0
            else if (isNegativeAdjust(t)) -t.total else t.total
        }
        "Bank Transfer" -> {
            val link = parseBankTransferLink(t)
            if (link != null) {
                var net = 0.0
                if (link.second.equals(bankName, true)) net += t.total
                if (link.first.equals(bankName, true)) net -= t.total
                net
            } else 0.0
        }
        "Sale", "Delivery Challan" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> t.paidAmt
            sp != null && bankMatch(sp.bankName) -> sp.bankAmt
            else -> 0.0
        }
        "Payment-In", "Other Income", "Loan Receipt", "Asset Sale" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> t.total
            sp != null && bankMatch(sp.bankName) -> sp.bankAmt
            else -> 0.0
        }
        "Purchase" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> -t.paidAmt
            sp != null && bankMatch(sp.bankName) -> -sp.bankAmt
            else -> 0.0
        }
        "Payment-Out", "Expense", "Loan EMI", "Asset Purchase", "Mfg Overhead" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> -t.total
            sp != null && bankMatch(sp.bankName) -> -sp.bankAmt
            else -> 0.0
        }
        "Sale Return" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> -t.paidAmt
            sp != null && bankMatch(sp.bankName) -> -sp.bankAmt
            else -> 0.0
        }
        "Purchase Return" -> when {
            t.payMode == "Bank / UPI" && bankMatch(t.bankName) -> t.paidAmt
            sp != null && bankMatch(sp.bankName) -> sp.bankAmt
            else -> 0.0
        }
        else -> 0.0
    }
}

internal fun AccountingEngine.isUnassignedBankTxnImpl(t: TxnEntity, knownBankNamesLower: Set<String>): Boolean {
    val typeOk = t.type in setOf(
        "Sale", "Delivery Challan", "Payment-In", "Purchase", "Payment-Out",
        "Expense", "Other Income", "Sale Return", "Purchase Return",
        "Loan Receipt", "Loan EMI", "Asset Purchase", "Asset Sale", "Bank Adjust", "Mfg Overhead"
    )
    if (!typeOk) return false
    return when (t.payMode) {
        "Bank / UPI" -> {
            if (t.bankName.isBlank()) true
            else knownBankNamesLower.isNotEmpty() && t.bankName.trim().lowercase() !in knownBankNamesLower
        }
        "Split" -> {
            val sp = parseSplitPayment(t.note) ?: return false
            if (sp.bankAmt <= 0.005) false
            else if (sp.bankName.isBlank()) true
            else knownBankNamesLower.isNotEmpty() && sp.bankName.trim().lowercase() !in knownBankNamesLower
        }
        else -> false
    }
}

internal fun AccountingEngine.unassignedBankImpactOfImpl(t: TxnEntity, knownBankNamesLower: Set<String>): Double {
    if (!isUnassignedBankTxn(t, knownBankNamesLower)) return 0.0
    val sp = if (t.payMode == "Split") effectiveSplitForTxn(t) else null
    return when (t.type) {
        "Bank Adjust" -> if (isNegativeAdjust(t)) -t.total else t.total
        "Sale", "Delivery Challan" -> sp?.bankAmt ?: t.paidAmt
        "Payment-In", "Other Income", "Loan Receipt", "Asset Sale" -> sp?.bankAmt ?: t.total
        "Purchase" -> -(sp?.bankAmt ?: t.paidAmt)
        "Payment-Out", "Expense", "Loan EMI", "Asset Purchase", "Mfg Overhead" -> -(sp?.bankAmt ?: t.total)
        "Sale Return" -> -(sp?.bankAmt ?: t.paidAmt)
        "Purchase Return" -> sp?.bankAmt ?: t.paidAmt
        else -> 0.0
    }
}

/**
 * Exact invoice-level GST breakdown accounting for line discounts + bill-level discount.
 * Invariant: netTaxable + netTax + extraCharge + roundOff == grandTotal.
 */
internal fun AccountingEngine.effectiveBillTaxBreakdownImpl(txn: TxnEntity): BillTaxBreakdown {
    val lines = safeParseBillLines(txn.itemsJson)
    val meta = parseTxnMeta(txn.note, "")
    if (lines.isEmpty()) {
        val base = round2((txn.total - txn.extraCharge - txn.roundOff).coerceAtLeast(0.0))
        return BillTaxBreakdown(
            grossLinesTaxable = base,
            grossLinesTax = 0.0,
            grossLinesTotal = base,
            billDiscAmt = 0.0,
            discFactor = 1.0,
            netTaxable = base,
            netTax = 0.0,
            igst = 0.0,
            cgst = 0.0,
            sgst = 0.0,
            extraCharge = txn.extraCharge,
            roundOff = txn.roundOff,
            grandTotal = txn.total
        )
    }
    val grossTaxable = round2(lines.sumOf { it.taxable })
    val grossTax = round2(lines.sumOf { it.tax })
    val grossTotal = round2(lines.sumOf { it.total })
    val bDisc = round2(meta.billDiscAmt.coerceIn(0.0, grossTotal))
    val afterDisc = round2((grossTotal - bDisc).coerceAtLeast(0.0))
    val factor = if (grossTotal > 0.0) (afterDisc / grossTotal).coerceIn(0.0, 1.0) else 1.0
    val netTaxable = round2(grossTaxable * factor)
    val billTaxExtra = if (meta.billTaxPct > 0.0) round2(netTaxable * (meta.billTaxPct / 100.0)) else 0.0
    val tcsAmt = round2(meta.tcsAmt.coerceAtLeast(0.0))
    val tdsAmt = round2(meta.tdsAmt.coerceAtLeast(0.0))
    val baseLineTax = round2((grossTax * factor) + billTaxExtra)
    var effExtraCharge = round2(txn.extraCharge)
    var extraChargeTax = 0.0
    val parsedCharges = ExtraChargesCodec.parseCharges(txn.note)
    if (parsedCharges.isNotEmpty()) {
        val chgBase = ExtraChargesCodec.totalBase(parsedCharges)
        val chgTax = ExtraChargesCodec.totalTax(parsedCharges)
        val chgWithTax = ExtraChargesCodec.totalWithTax(parsedCharges)
        if (chgTax > 0.005) {
            when {
                abs(txn.extraCharge - chgWithTax) <= 0.05 -> {
                    effExtraCharge = chgBase
                    extraChargeTax = chgTax
                }
                abs(txn.extraCharge - chgBase) <= 0.05 -> {
                    val expectedWithTax = round2((netTaxable + baseLineTax + chgBase + chgTax + txn.roundOff + tcsAmt - tdsAmt).coerceAtLeast(0.0))
                    val expectedWithoutTax = round2((netTaxable + baseLineTax + chgBase + txn.roundOff + tcsAmt - tdsAmt).coerceAtLeast(0.0))
                    if (abs(expectedWithTax - txn.total) <= 0.05 && abs(expectedWithTax - txn.total) < abs(expectedWithoutTax - txn.total)) {
                        extraChargeTax = chgTax
                    }
                }
            }
        }
    }
    val netTax = round2(baseLineTax + extraChargeTax)
    val (cgstAmt, sgstAmt) = if (!txn.isInterState) splitCgstSgst(netTax) else (0.0 to 0.0)
    val igstAmt = if (txn.isInterState) netTax else 0.0
    return BillTaxBreakdown(
        grossLinesTaxable = grossTaxable,
        grossLinesTax = grossTax,
        grossLinesTotal = grossTotal,
        billDiscAmt = bDisc,
        discFactor = factor,
        netTaxable = netTaxable,
        netTax = netTax,
        igst = igstAmt,
        cgst = cgstAmt,
        sgst = sgstAmt,
        extraCharge = effExtraCharge,
        roundOff = round2(txn.roundOff),
        grandTotal = round2(txn.total),
        billTaxExtra = billTaxExtra,
        tcsAmt = tcsAmt,
        tdsAmt = tdsAmt
    )
}

/**
 * Prevents duplicate bill numbers when middle vouchers are deleted!
 */
private val TRAILING_DIGITS_RE = Regex("^(.*?)(\\d+)\\s*$")

internal fun AccountingEngine.extractVoucherSeqNumberImpl(billNo: String, prefix: String): Int? {
    val noTrim = billNo.trim()
    if (noTrim.isEmpty()) return null
    val cleanPrefix = prefix.trim()
    return if (cleanPrefix.isNotBlank()) {
        if (noTrim.startsWith(cleanPrefix, ignoreCase = true)) {
            noTrim.substring(cleanPrefix.length).trim()
                .takeIf { it.isNotEmpty() }
                ?.let { Regex("(\\d+)\\s*$").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        } else null
    } else {
        Regex("(\\d+)\\s*$").find(noTrim)?.groupValues?.get(1)?.toIntOrNull()
    }
}

private fun splitVoucherStemAndNum(billNo: String): Pair<String, Int>? {
    val m = TRAILING_DIGITS_RE.find(billNo.trim()) ?: return null
    val stem = m.groupValues[1].trim().lowercase()
    val num = m.groupValues[2].toIntOrNull() ?: return null
    return stem to num
}

internal fun AccountingEngine.findDuplicateInvoiceImpl(
    txns: List<TxnEntity>,
    type: String,
    billNo: String,
    partyId: Long,
    partyName: String,
    excludeTxnId: Long?
): TxnEntity? {
    val cleanNo = billNo.trim()
    if (cleanNo.isEmpty()) return null
    val isSupplierDoc = isSupplierVoucherType(type)
    val cleanPartyName = partyName.trim()
    if (isSupplierDoc && partyId == 0L && cleanPartyName.isEmpty()) return null

    return txns.firstOrNull { t ->
        if (excludeTxnId != null && t.id == excludeTxnId) return@firstOrNull false
        if (t.type != type) return@firstOrNull false
        if (!t.no.trim().equals(cleanNo, ignoreCase = true)) return@firstOrNull false
        if (!isSupplierDoc) {
            true
        } else if (partyId != 0L) {
            t.partyId == partyId ||
                (t.partyId == 0L && cleanPartyName.isNotEmpty() && t.partyName.trim().equals(cleanPartyName, ignoreCase = true))
        } else {
            cleanPartyName.isNotEmpty() && t.partyName.trim().equals(cleanPartyName, ignoreCase = true)
        }
    }
}

/**
 * Checks chronological sequence order strictly for Sale invoices in the same FY & series stem.
 * Purchase / Purchase Return / Purchase Order are intentionally exempt because each supplier
 * uses its own independent invoice numbering sequence.
 */
internal fun AccountingEngine.checkSaleSequenceConflictImpl(
    txns: List<TxnEntity>,
    type: String,
    billNo: String,
    billDate: String,
    prefix: String,
    fyStartDate: String,
    excludeTxnId: Long?
): AccountingEngine.VoucherSeqConflict? {
    if (type != "Sale") return null
    val cleanDate = billDate.trim()
    val cleanNo = billNo.trim()
    if (cleanDate.length != 10 || cleanNo.isEmpty()) return null
    if (fyStartDate.isNotBlank() && cleanDate < fyStartDate) return null

    val curPair = splitVoucherStemAndNum(cleanNo) ?: return null
    val curStem = curPair.first
    val curNum = curPair.second
    val cleanPrefix = prefix.trim()

    val sameSeries = txns.mapNotNull { t ->
        if (excludeTxnId != null && t.id == excludeTxnId) return@mapNotNull null
        if (t.type != "Sale") return@mapNotNull null
        val tDate = t.date.trim()
        if (tDate.length != 10) return@mapNotNull null
        if (fyStartDate.isNotBlank() && tDate < fyStartDate) return@mapNotNull null
        val tPair = splitVoucherStemAndNum(t.no) ?: return@mapNotNull null
        if (tPair.first != curStem) return@mapNotNull null
        Triple(t, tDate, tPair.second)
    }
    if (sameSeries.isEmpty()) return null

    // Back-dated bill holding a HIGHER number than a later-dated Sale bill (e.g. #132 on 26-Dec vs #130 on 31-Dec)
    val laterWithLowerNum = sameSeries
        .filter { (_, tDate, tNum) -> tDate > cleanDate && tNum < curNum }
        .maxWithOrNull(compareBy<Triple<TxnEntity, String, Int>> { it.second }.thenBy { it.third })
    if (laterWithLowerNum != null) {
        val other = laterWithLowerNum.first
        return AccountingEngine.VoucherSeqConflict(
            message = "Date order mismatch: ${other.date} par pehle se Sale #${other.no} saved hai, aur $cleanDate ke liye #$cleanNo usse bada number hai. GST Sale series date ke hisaab se rakhne ke liye date ya alag series/number check karein.",
            otherNo = other.no,
            otherDate = other.date,
            suggestedNo = null
        )
    }

    // Forward-dated bill holding a LOWER number than an earlier-dated Sale bill
    val earlierWithHigherNum = sameSeries
        .filter { (_, tDate, tNum) -> tDate < cleanDate && tNum > curNum }
        .maxByOrNull { it.third }
    if (earlierWithHigherNum != null) {
        val other = earlierWithHigherNum.first
        val maxNum = sameSeries.maxOfOrNull { it.third } ?: curNum
        val nextSeq = (maxNum + 1).toString()
        val sugNo = if (curStem.isNotEmpty()) {
            val origStem = TRAILING_DIGITS_RE.find(cleanNo)?.groupValues?.get(1).orEmpty()
            "$origStem$nextSeq"
        } else if (cleanPrefix.isNotBlank()) {
            "$cleanPrefix$nextSeq"
        } else {
            nextSeq
        }
        return AccountingEngine.VoucherSeqConflict(
            message = "Date order mismatch: ${other.date} par pehle se Sale #${other.no} saved hai, aur $cleanDate ke liye #$cleanNo usse chhota number hai. Sahi agla number #$sugNo hoga.",
            otherNo = other.no,
            otherDate = other.date,
            suggestedNo = sugNo
        )
    }
    return null
}

internal fun AccountingEngine.nextVoucherNumberImpl(txns: List<TxnEntity>, type: String, invStart: Int, prefix: String, fyStartDate: String): String {
    val cleanPrefix = prefix.trim()
    val scoped = txns.filter { t ->
        t.type == type &&
            (fyStartDate.isBlank() || t.date.isBlank() || t.date >= fyStartDate)
    }
    val candidates = scoped.mapNotNull { t -> extractVoucherSeqNumberImpl(t.no, cleanPrefix) }
    val maxNum = candidates.maxOrNull() ?: 0
    return maxOf(maxNum + 1, invStart.coerceAtLeast(1)).toString()
}

internal suspend fun AccountingEngine.applyStockDelta(
    dao: AppDao,
    itemId: Long,
    variantName: String,
    delta: Double,
    godownName: String = "",
    defaultGodown: String = godownName
): String {
    if (itemId == 0L || delta == 0.0) return variantName.trim()
    val fresh = dao.getItemById(itemId) ?: return variantName.trim()
    val preDeltaStock = fresh.stock
    val (updated, appliedVar) = applyVariantStockDeltaHelper(fresh, variantName, delta)
    val finalItem = if (godownName.isNotBlank()) {
        val updGdnJson = applyGodownStockDeltaJson(
            currentJson = updated.godownStocksJson,
            preDeltaStock = preDeltaStock,
            targetGodown = godownName,
            delta = delta,
            defaultGodown = defaultGodown
        )
        updated.copy(godownStocksJson = updGdnJson)
    } else updated
    dao.insertItem(finalItem)
    return appliedVar
}

private suspend fun AccountingEngine.applyGodownTransferMap(dao: AppDao, link: GodownXferLink, reverse: Boolean) {
    val itm = dao.getItemById(link.itemId) ?: return
    val gMap = parseGodownMap(itm.godownStocksJson)
    val rawSrc = if (reverse) link.toGodown else link.fromGodown
    val rawDst = if (reverse) link.fromGodown else link.toGodown
    val srcKey = resolveGodownKey(gMap, rawSrc)
    val dstKey = resolveGodownKey(gMap, rawDst)
    val srcCurr = gMap[srcKey] ?: if (!reverse && gMap.isEmpty()) itm.stock else 0.0
    gMap[srcKey] = round2(srcCurr - link.qty)
    gMap[dstKey] = round2((gMap[dstKey] ?: 0.0) + link.qty)
    dao.insertItem(itm.copy(godownStocksJson = gson.toJson(gMap)))
}

internal suspend fun AccountingEngine.applyEffects(dao: AppDao, txn: TxnEntity, reverse: Boolean) {
    val sign = if (reverse) -1.0 else 1.0
    if (txn.type in NON_POSTING_TYPES) return

    // 1. Party Balance
    if (txn.type == "Transfer") {
        val link = parsePartyXferLink(txn.note)
        if (link != null) {
            dao.getPartyById(link.fromPartyId)?.let { fp ->
                dao.insertParty(fp.copy(bal = fp.bal - sign * txn.total, lastDate = if (!reverse) txn.date else fp.lastDate))
            }
            dao.getPartyById(link.toPartyId)?.let { tp ->
                dao.insertParty(tp.copy(bal = tp.bal + sign * txn.total, lastDate = if (!reverse) txn.date else tp.lastDate))
            }
        } else {
            // Legacy Phase 16 Transfer fallback by name
            val parts = txn.partyName.split(" → ")
            if (parts.size == 2) {
                val allP = dao.getPartiesForFirm(txn.firmId)
                allP.find { it.name.trim().equals(parts[0].trim(), true) }?.let { fp ->
                    dao.insertParty(fp.copy(bal = fp.bal - sign * txn.total))
                }
                allP.find { it.name.trim().equals(parts[1].trim(), true) }?.let { tp ->
                    dao.insertParty(tp.copy(bal = tp.bal + sign * txn.total))
                }
            }
        }
    } else if (txn.partyId != 0L && txn.type !in setOf("Expense", "Other Income", "Cash Adjust", "Bank Adjust", "Bank Transfer", "Loan Receipt", "Loan EMI", "Asset Purchase", "Asset Sale", "Godown Transfer", "Stock Adjust", "Mfg Overhead")) {
        val pDelta = partyBalanceDelta(txn)
        if (pDelta != 0.0) {
            dao.getPartyById(txn.partyId)?.let { freshParty ->
                dao.insertParty(
                    freshParty.copy(
                        bal = freshParty.bal + sign * pDelta,
                        lastDate = if (!reverse && txn.date.isNotBlank()) txn.date else freshParty.lastDate
                    )
                )
            }
        }
    }

    // 2. Inventory / Stock (Bills) + Godown Sync + Multi-variant freeQty
    val txnGodown = parseGodownName(txn.note)
    val defaultGodown = if (txnGodown.isNotBlank()) {
        dao.getGodownsForFirm(txn.firmId).firstOrNull()?.name.orEmpty().ifBlank { txnGodown }
    } else ""
    val stockDir = when (txn.type) {
        "Sale", "Delivery Challan", "Purchase Return" -> -1.0
        "Purchase", "Sale Return" -> 1.0
        else -> 0.0
    }
    if (stockDir != 0.0) {
        safeParseBillLines(txn.itemsJson).forEach { l ->
            val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
            val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
            val freeBase = l.freeQty.coerceAtLeast(0.0) * unitFactor
            val activeVMap = l.variantQtys?.filterValues { it > 0.0 }
            if (!activeVMap.isNullOrEmpty() && l.qty > 0.0) {
                activeVMap.forEach { (vName, vQty) ->
                    applyStockDelta(dao, l.itemId, vName, sign * stockDir * (vQty * unitFactor), txnGodown, defaultGodown)
                }
                if (freeBase > 0.0) {
                    val freeVar = resolveFreeQtyVariant(l.freeVariantName, activeVMap.keys)
                    applyStockDelta(dao, l.itemId, freeVar, sign * stockDir * freeBase, txnGodown, defaultGodown)
                }
            } else {
                val paidVar = l.variantName
                val freeVar = l.freeVariantName?.trim().orEmpty()
                if (freeBase > 0.0 && freeVar.isNotEmpty() && !freeVar.equals(paidVar.trim(), ignoreCase = true)) {
                    applyStockDelta(dao, l.itemId, paidVar, sign * stockDir * qBase, txnGodown, defaultGodown)
                    applyStockDelta(dao, l.itemId, freeVar, sign * stockDir * freeBase, txnGodown, defaultGodown)
                } else {
                    applyStockDelta(dao, l.itemId, paidVar, sign * stockDir * (qBase + freeBase), txnGodown, defaultGodown)
                }
            }
        }
    }

    // 3. Stock Adjust audit row (+ Godown Sync)
    if (txn.type == "Stock Adjust") {
        parseStockAdjLink(txn.note)?.let { adj ->
            applyStockDelta(dao, adj.itemId, adj.variantName, sign * adj.signedDelta, txnGodown, defaultGodown)
        }
    }

    // 4. Godown Transfer row
    if (txn.type == "Godown Transfer") {
        parseGodownXferLink(txn.note)?.let { gLink ->
            applyGodownTransferMap(dao, gLink, reverse)
        }
    }

    // 5. Loan Receipt / Loan EMI link
    if (txn.type == "Loan Receipt") {
        val lid = parseLoanId(txn.note)
        if (lid != 0L) {
            dao.getLoanById(lid)?.let { ln ->
                dao.insertLoan(ln.copy(balance = (ln.balance + sign * txn.total).coerceAtLeast(0.0)))
            }
        }
    } else if (isLoanEmiTxn(txn)) {
        val sp = parseLoanEmiSplit(txn)
        if (sp.loanId != 0L && sp.principal > 0.0) {
            dao.getLoanById(sp.loanId)?.let { ln ->
                dao.insertLoan(ln.copy(balance = (ln.balance - sign * sp.principal).coerceAtLeast(0.0)))
            }
        }
    }

    // 6. Fixed Asset Purchase / Sale rollback symmetry
    if (txn.type == "Asset Sale") {
        val link = parseAssetLink(txn.note)
        if (link != null && link.assetId != 0L) {
            if (reverse) {
                if (dao.getAssetById(link.assetId) == null) {
                    val snap = parseAssetSnap(txn.note, fallbackFirmId = txn.firmId)
                    val restored = snap ?: AssetEntity(
                        id = link.assetId,
                        firmId = txn.firmId,
                        name = txn.partyName.removePrefix("Sold Asset:").trim().ifBlank { "Fixed Asset" },
                        category = "Equipment",
                        value = if (link.bookValue > 0.0) link.bookValue else txn.total,
                        date = txn.date
                    )
                    dao.insertAsset(restored)
                }
            } else {
                dao.getAssetById(link.assetId)?.let { dao.deleteAsset(it) }
            }
        }
    } else if (txn.type == "Asset Purchase") {
        val link = parseAssetLink(txn.note)
        if (link != null && link.assetId != 0L) {
            if (reverse) {
                dao.getAssetById(link.assetId)?.let { dao.deleteAsset(it) }
            } else {
                if (dao.getAssetById(link.assetId) == null) {
                    val snap = parseAssetSnap(txn.note, fallbackFirmId = txn.firmId)
                    val restored = snap ?: AssetEntity(
                        id = link.assetId,
                        firmId = txn.firmId,
                        name = txn.partyName.removePrefix("Fixed Asset:").trim().ifBlank { "Fixed Asset" },
                        category = "Equipment",
                        value = if (link.bookValue > 0.0) link.bookValue else txn.total,
                        date = txn.date
                    )
                    dao.insertAsset(restored)
                }
            }
        }
    }

    // 7. Cheque Cleared -> Reversing deletes/reverts cheque back to Pending!
    if (reverse) {
        val cid = parseChequeId(txn.note)
        if (cid != 0L) {
            dao.getChequeById(cid)?.let { chq ->
                if (chq.status.equals("Cleared", true)) {
                    dao.insertCheque(chq.copy(status = "Pending"))
                }
            }
        }
    }
}

private val STOCK_VOUCHER_TYPES = setOf("Sale", "Purchase", "Sale Return", "Purchase Return", "Delivery Challan")

internal suspend fun AccountingEngine.saveNewTransactionImpl(db: AppDatabase, rawTxn: TxnEntity, openingRates: Map<Long, Double>): TxnEntity {
    val dao = db.dao()
    var norm = normalizeTxn(rawTxn)
    db.withTransaction {
        val existing = if (norm.id != 0L) dao.getTxnById(norm.id) else null
        if (existing != null) {
            return@withTransaction
        }
        if (norm.type in STOCK_VOUCHER_TYPES && parseGodownName(norm.note).isBlank()) {
            val defGdn = dao.getGodownsForFirm(norm.firmId).firstOrNull()?.name.orEmpty()
            if (defGdn.isNotBlank()) {
                norm = norm.copy(note = encodeGodownTag(norm.note, defGdn))
            }
        }
        if (norm.type in INVOICE_TYPES && norm.partyId != 0L && parsePartyGstinTag(norm.note).isBlank()) {
            dao.getPartyById(norm.partyId)?.gstin?.let { g ->
                if (g.isNotBlank()) norm = norm.copy(note = encodePartyGstinTag(norm.note, g))
            }
        }
        dao.insertTxn(norm)
        applyEffects(dao, norm, reverse = false)
        if (norm.type in COST_AFFECTING_TXN_TYPES) {
            syncItemsMovingAvgCost(dao, norm.firmId, extractCostItemIdsFromTxn(norm), openingRates)
        }
    }
    return norm
}

internal suspend fun AccountingEngine.replaceTransactionImpl(db: AppDatabase, oldTxn: TxnEntity, newRawTxn: TxnEntity, openingRates: Map<Long, Double>): TxnEntity {
    val dao = db.dao()
    var normNew = normalizeTxn(newRawTxn)
    db.withTransaction {
        val latestOld = dao.getTxnById(oldTxn.id) ?: oldTxn
        if (normNew.type in INVOICE_TYPES) {
            val liveParty = if (normNew.partyId != 0L) dao.getPartyById(normNew.partyId) else null
            if (liveParty != null) {
                normNew = normNew.copy(note = encodePartyGstinTag(normNew.note, liveParty.gstin))
            } else {
                val preservedGstin = parsePartyGstinTag(normNew.note).ifBlank { parsePartyGstinTag(latestOld.note) }
                if (preservedGstin.isNotBlank()) {
                    normNew = normNew.copy(note = encodePartyGstinTag(normNew.note, preservedGstin))
                }
            }
        }
        // Preserve linked cheque status when simply editing payment details (not deleting)
        val oldChqId = parseChequeId(latestOld.note)
        applyEffects(dao, latestOld, reverse = true)
        if (latestOld.id != normNew.id) dao.deleteTxn(latestOld)
        dao.insertTxn(normNew)
        applyEffects(dao, normNew, reverse = false)
        if (oldChqId != 0L && parseChequeId(normNew.note) == oldChqId) {
            dao.getChequeById(oldChqId)?.let { chq ->
                when (normNew.payMode) {
                    "Bank / UPI" -> {
                        dao.insertCheque(
                            chq.copy(
                                status = "Cleared",
                                amount = normNew.total,
                                bankName = normNew.bankName.ifBlank { chq.bankName }
                            )
                        )
                    }
                    "Split" -> {
                        val sp = parseSplitPayment(normNew.note)
                        if (sp != null && sp.bankAmt > 0.005) {
                            dao.insertCheque(
                                chq.copy(
                                    status = "Cleared",
                                    amount = normNew.total,
                                    bankName = sp.bankName.ifBlank { chq.bankName }
                                )
                            )
                        }
                        // Else leave Pending (no bank component) while preserving original bankName
                    }
                    else -> {
                        // Switched away from Bank settlement (e.g. Cash): applyEffects(reverse) already reverted to Pending; preserve original bankName!
                    }
                }
            }
        }
        if (latestOld.type in COST_AFFECTING_TXN_TYPES || normNew.type in COST_AFFECTING_TXN_TYPES) {
            val affected = extractCostItemIdsFromTxn(latestOld) + extractCostItemIdsFromTxn(normNew)
            syncItemsMovingAvgCost(dao, normNew.firmId, affected, openingRates)
        }
    }
    return normNew
}

internal suspend fun AccountingEngine.deleteTransactionImpl(db: AppDatabase, txn: TxnEntity, openingRates: Map<Long, Double>) {
    val dao = db.dao()
    db.withTransaction {
        val latest = dao.getTxnById(txn.id) ?: txn
        applyEffects(dao, latest, reverse = true)
        dao.deleteTxn(latest)
        if (latest.type in COST_AFFECTING_TXN_TYPES) {
            syncItemsMovingAvgCost(dao, latest.firmId, extractCostItemIdsFromTxn(latest), openingRates)
        }
    }
}

/**
 * Converts Quotation / Sale Order / Delivery Challan -> Sale, or Purchase Order -> Purchase.
 * Avoids double-applying stock/party for Delivery Challan!
 */

internal suspend fun AccountingEngine.convertTransactionImpl(
    db: AppDatabase,
    firm: FirmEntity,
    target: TxnEntity,
    destType: String,
    newDate: String,
    customPrefix: String,
    openingRates: Map<Long, Double>,
    keepOriginalDoc: Boolean,
    fyStartDate: String
): TxnEntity {
    val dao = db.dao()
    val existingTxns = dao.getTxnsForFirm(firm.id)
    val effPrefix = customPrefix.trim().ifBlank { if (destType == "Sale") firm.invPrefix else "" }
    val freshNoNum = nextVoucherNumber(existingTxns, destType, firm.invStart, prefix = effPrefix, fyStartDate = fyStartDate)
    val finalNo = if (effPrefix.isNotBlank()) "$effPrefix$freshNoNum" else freshNoNum
    val meta = parseTxnMeta(target.note, "")
    val preserveSource = keepOriginalDoc && target.type in NON_POSTING_TYPES
    val srcCleanUserNote = stripInternalTags(meta.userNote)
    val baseNote = com.salab.accounting.ui.encodeTxnNote(
        meta.copy(userNote = (srcCleanUserNote + " (From ${target.type} #${target.no})").trim())
    )
    val withConvTag = encodeTag(baseNote, "CONV_FROM", "${target.id}:${target.type}:${target.no.trim()}")
    val srcGstin = parsePartyGstinTag(target.note)
    val cleanNote = if (srcGstin.isNotBlank()) encodePartyGstinTag(withConvTag, srcGstin) else withConvTag
    val converted = normalizeTxn(
        target.copy(
            id = if (preserveSource) nextId() else target.id,
            type = destType,
            no = finalNo,
            date = newDate.ifBlank { target.date },
            note = cleanNote
        )
    )
    var savedConverted = converted
    db.withTransaction {
        val latestOld = dao.getTxnById(target.id) ?: target
        if (latestOld.type in NON_POSTING_TYPES && savedConverted.type in STOCK_VOUCHER_TYPES && parseGodownName(savedConverted.note).isBlank()) {
            val defGdn = dao.getGodownsForFirm(firm.id).firstOrNull()?.name.orEmpty()
            if (defGdn.isNotBlank()) {
                savedConverted = savedConverted.copy(note = encodeGodownTag(savedConverted.note, defGdn))
            }
        }
        if (preserveSource) {
            val taggedSource = latestOld.copy(
                note = encodeTag(latestOld.note, "CONV_TO", "$destType#$finalNo")
            )
            dao.insertTxn(taggedSource)
        } else {
            applyEffects(dao, latestOld, reverse = true) // Reverses DC cleanly before re-applying as Sale!
        }
        dao.insertTxn(savedConverted)
        applyEffects(dao, savedConverted, reverse = false)
        if (latestOld.type in COST_AFFECTING_TXN_TYPES || savedConverted.type in COST_AFFECTING_TXN_TYPES) {
            val affected = extractCostItemIdsFromTxn(latestOld) + extractCostItemIdsFromTxn(savedConverted)
            syncItemsMovingAvgCost(dao, firm.id, affected, openingRates)
        }
    }
    return savedConverted
}

// ---------- MANUAL STOCK ADJUSTMENT & SIZE MATRIX (WITH AUDIT ENTRY) ----------

internal suspend fun AccountingEngine.applyManualStockAdjustImpl(
    db: AppDatabase,
    firmId: Long,
    item: ItemEntity,
    variantName: String,
    signedDelta: Double,
    date: String,
    reason: String,
    godownName: String
) {
    if (signedDelta == 0.0) return
    val dao = db.dao()
    db.withTransaction {
        val effGdn = godownName.trim().ifBlank { dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty() }
        val baseNote = (reason.ifBlank { "Manual Stock Adjust" } + " " + encodeStockAdjTag(item.id, variantName, signedDelta)).trim()
        val noteClean = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
        val adjTxn = TxnEntity(
            id = nextId(),
            firmId = firmId,
            type = "Stock Adjust",
            no = "ADJ",
            date = date,
            partyId = 0L,
            partyName = "${item.name}${if (variantName.isNotBlank()) " ($variantName)" else ""} (${if (signedDelta > 0) "+" else ""}$signedDelta)",
            total = abs(signedDelta) * itemCostRate(item),
            paidAmt = 0.0,
            balDue = 0.0,
            payMode = "Stock",
            note = noteClean
        )
        dao.insertTxn(adjTxn)
        applyEffects(dao, adjTxn, reverse = false)
    }
}

internal suspend fun AccountingEngine.applyOpeningPartyAdjustImpl(
    db: AppDatabase,
    firmId: Long,
    party: PartyEntity,
    signedDelta: Double,
    date: String,
    reason: String
): TxnEntity {
    val dao = db.dao()
    val noteClean = ("Opening Adj: ${reason.trim()}" + " " + encodeOpeningAdjTag(signedDelta)).trim()
    val adjTxn = normalizeTxn(
        TxnEntity(
            id = nextId(),
            firmId = firmId,
            type = "Opening Adj",
            no = "OP-ADJ",
            date = date,
            partyId = party.id,
            partyName = party.name,
            total = abs(signedDelta),
            paidAmt = abs(signedDelta),
            balDue = 0.0,
            payMode = "Opening",
            note = noteClean
        )
    )
    db.withTransaction {
        dao.insertTxn(adjTxn)
        applyEffects(dao, adjTxn, reverse = false)
    }
    return adjTxn
}

// ---------- CHEQUE CLEAR / BOUNCE / DELETE (ADJUSTS BANK & PARTY!) ----------

internal suspend fun AccountingEngine.settleChequeClearedImpl(db: AppDatabase, cheque: ChequeEntity, partyId: Long, bankName: String, clearDate: String) {
    val dao = db.dao()
    val txnType = if (cheque.type.equals("Issued", true)) "Payment-Out" else "Payment-In"
    db.withTransaction {
        // Avoid double-creating if already cleared
        val existingLinked = dao.getTxnsForFirm(cheque.firmId).find { parseChequeId(it.note) == cheque.id }
        if (existingLinked != null) {
            dao.insertCheque(cheque.copy(status = "Cleared", bankName = bankName))
            return@withTransaction
        }
        val resolvedPartyId = if (partyId != 0L) partyId else {
            dao.getPartiesForFirm(cheque.firmId).find { it.name.trim().equals(cheque.partyName.trim(), true) }?.id ?: 0L
        }
        val linkedTxn = normalizeTxn(
            TxnEntity(
                id = nextId(),
                firmId = cheque.firmId,
                type = txnType,
                no = "CHQ-${cheque.chequeNo.ifBlank { cheque.id.toString().takeLast(4) }}",
                date = clearDate,
                partyId = resolvedPartyId,
                partyName = cheque.partyName,
                total = cheque.amount,
                paidAmt = cheque.amount,
                balDue = 0.0,
                payMode = "Bank / UPI",
                bankName = bankName,
                note = "Cheque #${cheque.chequeNo} Cleared [CHQ_ID:${cheque.id}]"
            )
        )
        dao.insertCheque(cheque.copy(status = "Cleared", bankName = bankName))
        dao.insertTxn(linkedTxn)
        applyEffects(dao, linkedTxn, reverse = false)
    }
}

internal suspend fun AccountingEngine.reverseChequeStatusImpl(db: AppDatabase, cheque: ChequeEntity, newStatus: String) {
    val dao = db.dao()
    db.withTransaction {
        val linked = findLinkedChequeTxns(dao.getTxnsForFirm(cheque.firmId), cheque.id)
        linked.forEach { t ->
            applyEffects(dao, t, reverse = true)
            dao.deleteTxn(t)
        }
        dao.insertCheque(cheque.copy(status = newStatus))
    }
}

internal suspend fun AccountingEngine.deleteChequeWithRollbackImpl(db: AppDatabase, cheque: ChequeEntity): List<TxnEntity> {
    val dao = db.dao()
    val deletedTxns = mutableListOf<TxnEntity>()
    db.withTransaction {
        val linked = findLinkedChequeTxns(dao.getTxnsForFirm(cheque.firmId), cheque.id)
        linked.forEach { t ->
            applyEffects(dao, t, reverse = true)
            dao.deleteTxn(t)
            deletedTxns.add(t)
        }
        dao.deleteCheque(cheque)
    }
    return deletedTxns
}

// ---------- LOANS (RECEIPT + PRINCIPAL/INTEREST SPLIT EMI + ROLLBACK!) ----------

internal suspend fun AccountingEngine.createLoanWithOptionalReceiptImpl(
    db: AppDatabase,
    loan: LoanEntity,
    creditToMoney: Boolean,
    payMode: String,
    bankName: String
) {
    val dao = db.dao()
    db.withTransaction {
        val initialBal = if (creditToMoney) 0.0 else loan.balance
        dao.insertLoan(loan.copy(balance = initialBal))
        if (creditToMoney && loan.principal > 0.0) {
            val receiptTxn = normalizeTxn(
                TxnEntity(
                    id = nextId(),
                    firmId = loan.firmId,
                    type = "Loan Receipt",
                    no = "LN",
                    date = loan.date,
                    partyName = "Loan: ${loan.title} (${loan.lender.ifBlank { "Lender" }})",
                    total = loan.principal,
                    paidAmt = loan.principal,
                    balDue = 0.0,
                    payMode = payMode,
                    bankName = if (payMode == "Bank / UPI") bankName else "",
                    note = "Loan disbursed [LOAN_ID:${loan.id}]"
                )
            )
            dao.insertTxn(receiptTxn)
            applyEffects(dao, receiptTxn, reverse = false) // Adds principal to loan.balance!
        }
    }
}

internal suspend fun AccountingEngine.payLoanEmiSplitImpl(
    db: AppDatabase,
    loan: LoanEntity,
    principalAmt: Double,
    interestAmt: Double,
    payMode: String,
    bankName: String,
    date: String,
    noteText: String
) {
    val dao = db.dao()
    val total = principalAmt + interestAmt
    if (total <= 0.0) return
    val emiTxn = normalizeTxn(
        TxnEntity(
            id = nextId(),
            firmId = loan.firmId,
            type = "Loan EMI",
            no = "EMI",
            date = date,
            partyName = "Loan EMI: ${loan.title}",
            total = total,
            paidAmt = total,
            balDue = 0.0,
            payMode = payMode,
            bankName = if (payMode == "Bank / UPI") bankName else "",
            note = "${noteText.trim().ifBlank { "EMI (Prin ₹${"%.0f".format(Locale.US, principalAmt)} + Int ₹${"%.0f".format(Locale.US, interestAmt)})" }} [LOAN_ID:${loan.id}] [LOAN_PRIN:${"%.2f".format(Locale.US, principalAmt)}] [LOAN_INT:${"%.2f".format(Locale.US, interestAmt)}]".trim()
        )
    )
    db.withTransaction {
        dao.insertTxn(emiTxn)
        applyEffects(dao, emiTxn, reverse = false)
    }
}

internal suspend fun AccountingEngine.deleteLoanWithOptionalRollbackImpl(db: AppDatabase, loan: LoanEntity, rollbackLinkedTxns: Boolean): List<TxnEntity> {
    val dao = db.dao()
    val deletedTxns = mutableListOf<TxnEntity>()
    db.withTransaction {
        if (rollbackLinkedTxns) {
            findLinkedLoanTxns(dao.getTxnsForFirm(loan.firmId), loan.id).forEach { t ->
                dao.deleteTxn(t)
                deletedTxns.add(t)
            }
        }
        dao.deleteLoan(loan)
    }
    return deletedTxns
}

// ---------- FIXED ASSETS (OPENING VS PURCHASED NOW VS SOLD!) ----------

internal suspend fun AccountingEngine.saveAssetWithOptionalPurchaseImpl(
    db: AppDatabase,
    asset: AssetEntity,
    recordPurchasePayment: Boolean,
    payMode: String,
    bankName: String
) {
    val dao = db.dao()
    db.withTransaction {
        dao.insertAsset(asset)
        if (recordPurchasePayment && asset.value > 0.0) {
            val pTxn = normalizeTxn(
                TxnEntity(
                    id = nextId(),
                    firmId = asset.firmId,
                    type = "Asset Purchase",
                    no = "FA",
                    date = asset.date,
                    partyName = "Fixed Asset: ${asset.name}",
                    total = asset.value,
                    paidAmt = asset.value,
                    balDue = 0.0,
                    payMode = payMode,
                    bankName = if (payMode == "Bank / UPI") bankName else "",
                    note = "Asset Purchased [ASSET_ID:${asset.id}] [ASSET_OP:PURCH] [ASSET_BV:${"%.2f".format(java.util.Locale.US, asset.value)}] ${encodeAssetSnapTag(asset)}"
                )
            )
            dao.insertTxn(pTxn)
        }
    }
}

internal suspend fun AccountingEngine.sellAssetImpl(
    db: AppDatabase,
    asset: AssetEntity,
    saleAmount: Double,
    payMode: String,
    bankName: String,
    date: String
) {
    val dao = db.dao()
    val sTxn = normalizeTxn(
        TxnEntity(
            id = nextId(),
            firmId = asset.firmId,
            type = "Asset Sale",
            no = "FA-S",
            date = date,
            partyName = "Sold Asset: ${asset.name}",
            total = saleAmount,
            paidAmt = saleAmount,
            balDue = 0.0,
            payMode = payMode,
            bankName = if (payMode == "Bank / UPI") bankName else "",
            note = "Asset Sold (Book ₹${"%.0f".format(Locale.US, asset.value)}) [ASSET_ID:${asset.id}] [ASSET_OP:SALE] [ASSET_BV:${"%.2f".format(Locale.US, asset.value)}] ${encodeAssetSnapTag(asset)}"
        )
    )
    db.withTransaction {
        dao.insertTxn(sTxn)
        dao.deleteAsset(asset)
    }
}

internal suspend fun AccountingEngine.deleteAssetWithOptionalRollbackImpl(db: AppDatabase, asset: AssetEntity, rollbackPurchase: Boolean): List<TxnEntity> {
    val dao = db.dao()
    val deletedTxns = mutableListOf<TxnEntity>()
    db.withTransaction {
        if (rollbackPurchase) {
            findLinkedAssetPurchaseTxns(dao.getTxnsForFirm(asset.firmId), asset.id).forEach { t ->
                dao.deleteTxn(t)
                deletedTxns.add(t)
            }
        }
        dao.deleteAsset(asset)
    }
    return deletedTxns
}

// ---------- CROSS-TABLE RENAME SYNC (PARTY / BANK / ITEM) ----------

internal suspend fun AccountingEngine.savePartyWithRenameSyncImpl(db: AppDatabase, party: PartyEntity, oldName: String?) {
    val dao = db.dao()
    db.withTransaction {
        dao.insertParty(party)
        if (!oldName.isNullOrBlank() && !oldName.equals(party.name, false)) {
            dao.getTxnsForFirm(party.firmId).forEach { t ->
                var upd = t
                var changed = false
                if (t.partyId == party.id && t.type != "Transfer" && t.partyName != party.name) {
                    upd = upd.copy(partyName = party.name); changed = true
                }
                if (t.type == "Transfer") {
                    val xLink = parsePartyXferLink(t.note)
                    if (xLink != null && (xLink.fromPartyId == party.id || xLink.toPartyId == party.id)) {
                        val fromNm = if (xLink.fromPartyId == party.id) party.name
                        else dao.getPartyById(xLink.fromPartyId)?.name.orEmpty().ifBlank { oldName }
                        val toNm = if (xLink.toPartyId == party.id) party.name
                        else dao.getPartyById(xLink.toPartyId)?.name.orEmpty().ifBlank { oldName }
                        val nextLabel = "$fromNm → $toNm"
                        if (t.partyName != nextLabel) {
                            upd = upd.copy(partyName = nextLabel); changed = true
                        }
                    } else if (xLink == null && t.partyName.contains(" → ")) {
                        val parts = t.partyName.split(" → ")
                        if (parts.size == 2) {
                            val p0 = if (parts[0].trim().equals(oldName.trim(), true)) party.name else parts[0].trim()
                            val p1 = if (parts[1].trim().equals(oldName.trim(), true)) party.name else parts[1].trim()
                            if (p0 != parts[0].trim() || p1 != parts[1].trim()) {
                                upd = upd.copy(partyName = "$p0 → $p1"); changed = true
                            }
                        }
                    }
                }
                if (changed) dao.insertTxn(upd)
            }
            val oldTrim = oldName.trim()
            dao.getChequesForFirm(party.firmId).forEach { c ->
                if (c.partyName.trim().equals(oldTrim, true)) {
                    dao.insertCheque(c.copy(partyName = party.name))
                }
            }
            dao.getJobWorkChallansForFirm(party.firmId).forEach { ch ->
                if ((ch.karigarId == party.id || ch.karigarName.trim().equals(oldTrim, true)) && ch.karigarName != party.name) {
                    dao.insertJobWorkChallan(ch.copy(karigarId = party.id, karigarName = party.name))
                }
            }
            dao.getRouteAssignmentsForFirm(party.firmId).forEach { ra ->
                if ((ra.partyId == party.id || ra.partyName.trim().equals(oldTrim, true)) && ra.partyName != party.name) {
                    dao.insertRouteAssignment(ra.copy(partyId = party.id, partyName = party.name))
                }
            }
            dao.getBeatOrdersForFirm(party.firmId).forEach { bo ->
                if ((bo.partyId == party.id || bo.partyName.trim().equals(oldTrim, true)) && bo.partyName != party.name) {
                    dao.insertBeatOrder(bo.copy(partyId = party.id, partyName = party.name))
                }
            }
            dao.getRentalLedgersForFirm(party.firmId).forEach { rl ->
                if ((rl.partyId == party.id || rl.partyName.trim().equals(oldTrim, true)) && rl.partyName != party.name) {
                    dao.insertRentalLedger(rl.copy(partyId = party.id, partyName = party.name))
                }
            }
            dao.getProjectSitesForFirm(party.firmId).forEach { ps ->
                if (ps.clientName.trim().equals(oldTrim, true) && ps.clientName != party.name) {
                    dao.insertProjectSite(ps.copy(clientName = party.name))
                }
            }
            dao.getProjectEntriesForFirm(party.firmId).forEach { pe ->
                if (pe.partyName.trim().equals(oldTrim, true) && pe.partyName != party.name) {
                    dao.insertProjectEntry(pe.copy(partyName = party.name))
                }
            }
            dao.getItemBatchesForFirm(party.firmId).forEach { b ->
                if (b.supplierName.trim().equals(oldTrim, true) && b.supplierName != party.name) {
                    dao.insertItemBatch(b.copy(supplierName = party.name))
                }
            }
            dao.getItemSerialsForFirm(party.firmId).forEach { sr ->
                if (sr.partyName.trim().equals(oldTrim, true) && sr.partyName != party.name) {
                    dao.insertItemSerial(sr.copy(partyName = party.name))
                }
            }
        }
    }
}

internal suspend fun AccountingEngine.saveBankWithRenameSyncImpl(db: AppDatabase, bank: BankEntity, oldName: String?) {
    val dao = db.dao()
    db.withTransaction {
        dao.insertBank(bank)
        if (!oldName.isNullOrBlank() && !oldName.equals(bank.name, false)) {
            dao.getTxnsForFirm(bank.firmId).forEach { t ->
                var upd = t
                var changed = false
                if (t.bankName.equals(oldName, true)) { upd = upd.copy(bankName = bank.name); changed = true }
                if (t.type == "Bank Transfer") {
                    parseBankTransferLink(t)?.let { (fromLbl, toLbl) ->
                        val p0 = if (fromLbl.equals(oldName.trim(), true)) bank.name else fromLbl
                        val p1 = if (toLbl.equals(oldName.trim(), true)) bank.name else toLbl
                        if (p0 != fromLbl || p1 != toLbl) {
                            val nextNote = encodeTag(upd.note, "BXFER", "${b64Enc(p0)}:${b64Enc(p1)}")
                            upd = upd.copy(partyName = "$p0 → $p1", note = nextNote)
                            changed = true
                        }
                    }
                }
                if (t.payMode == "Split") {
                    parseSplitPayment(upd.note)?.let { sp ->
                        if (sp.bankName.trim().equals(oldName.trim(), true)) {
                            upd = upd.copy(note = encodeTag(upd.note, "SPLIT_PAY", "${"%.2f".format(Locale.US, sp.cashAmt)}:${"%.2f".format(Locale.US, sp.bankAmt)}:${b64Enc(bank.name.trim())}"))
                            changed = true
                        }
                    }
                }
                if (changed) dao.insertTxn(upd)
            }
            dao.getChequesForFirm(bank.firmId).forEach { c ->
                if (c.bankName.equals(oldName, true)) dao.insertCheque(c.copy(bankName = bank.name))
            }
            val oldTrim = oldName.trim()
            dao.getBomsForFirm(bank.firmId).forEach { b ->
                val extras = com.salab.accounting.ui.parseBomExtras(b.extraListJson)
                var changed = false
                val updExtras = extras.map { ex ->
                    if (ex.bankName?.trim().equals(oldTrim, ignoreCase = true)) {
                        changed = true
                        ex.copy(bankName = bank.name)
                    } else ex
                }
                if (changed) dao.insertBom(b.copy(extraListJson = gson.toJson(updExtras)))
            }
            dao.getProductionsForFirm(bank.firmId).forEach { p ->
                var updNote = p.note
                var changed = false
                val curBankTag = readTag(updNote, "BANK")
                if (curBankTag != null && b64Dec(curBankTag).trim().equals(oldTrim, ignoreCase = true)) {
                    updNote = encodeTag(updNote, "BANK", b64Enc(bank.name))
                    changed = true
                }
                val snapExtras = parseProdExtrasSnapshot(p)
                if (snapExtras.isNotEmpty()) {
                    var exChanged = false
                    val updExtras = snapExtras.map { ex ->
                        if (ex.bankName?.trim().equals(oldTrim, ignoreCase = true)) {
                            exChanged = true
                            ex.copy(bankName = bank.name)
                        } else ex
                    }
                    if (exChanged) {
                        updNote = encodeTag(updNote, "EX", b64Enc(gson.toJson(updExtras)))
                        changed = true
                    }
                }
                if (changed) dao.insertProduction(p.copy(note = updNote))
            }
        }
    }
}

internal suspend fun AccountingEngine.saveItemWithRenameSyncImpl(db: AppDatabase, item: ItemEntity, oldName: String?) {
    val dao = db.dao()
    db.withTransaction {
        dao.insertItem(item)
        if (!oldName.isNullOrBlank() && oldName != item.name) {
            dao.getBomsForFirm(item.firmId).forEach { b ->
                var updBom = b
                var changed = false
                if (b.fgId == item.id && b.fgName != item.name) {
                    updBom = updBom.copy(fgName = item.name)
                    changed = true
                }
                val mats = com.salab.accounting.ui.parseBomMaterials(b.materialsJson)
                if (mats.isNotEmpty()) {
                    var matsChanged = false
                    val updMats = mats.map { m ->
                        if (m.itemId == item.id && m.name != item.name) {
                            matsChanged = true
                            m.copy(name = item.name)
                        } else m
                    }
                    if (matsChanged) {
                        updBom = updBom.copy(materialsJson = gson.toJson(updMats))
                        changed = true
                    }
                }
                if (changed) dao.insertBom(updBom)
            }
            dao.getProductionsForFirm(item.firmId).forEach { p ->
                var updProd = p
                var changed = false
                if (p.fgId == item.id && p.fgName != item.name) {
                    updProd = updProd.copy(fgName = item.name)
                    changed = true
                }
                val snapMats = parseProdMatsSnapshot(p)
                if (snapMats.isNotEmpty()) {
                    var matsChanged = false
                    val updMats = snapMats.map { m ->
                        if (m.itemId == item.id && m.name != item.name) {
                            matsChanged = true
                            m.copy(name = item.name)
                        } else m
                    }
                    if (matsChanged) {
                        updProd = updProd.copy(note = encodeTag(updProd.note, "MATS", b64Enc(gson.toJson(updMats))))
                        changed = true
                    }
                }
                if (changed) dao.insertProduction(updProd)
            }
            dao.getItemBatchesForFirm(item.firmId).forEach { b ->
                if (b.itemId == item.id && b.itemName != item.name) {
                    dao.insertItemBatch(b.copy(itemName = item.name))
                }
            }
            dao.getItemSerialsForFirm(item.firmId).forEach { sr ->
                if (sr.itemId == item.id && sr.itemName != item.name) {
                    dao.insertItemSerial(sr.copy(itemName = item.name))
                }
            }
            dao.getMfgYieldLogsForFirm(item.firmId).forEach { yl ->
                if (yl.fgId == item.id && yl.fgName != item.name) {
                    dao.insertMfgYieldLog(yl.copy(fgName = item.name))
                }
            }
            dao.getRentalLedgersForFirm(item.firmId).forEach { rl ->
                if (rl.itemId == item.id && rl.itemName != item.name) {
                    dao.insertRentalLedger(rl.copy(itemName = item.name))
                }
            }
            dao.getJobWorkChallansForFirm(item.firmId).forEach { ch ->
                val parsed = JobWorkLinesCodec.parseLines(ch.note)
                var changed = false
                var updNote = ch.note
                var updName = ch.itemName
                if (parsed.isNotEmpty()) {
                    var lineChanged = false
                    val updLines = parsed.map { ln ->
                        if (ln.itemId == item.id && ln.itemName != item.name) {
                            lineChanged = true
                            ln.copy(itemName = item.name)
                        } else ln
                    }
                    if (lineChanged) {
                        updNote = JobWorkLinesCodec.encodeNoteWithLines(JobWorkLinesCodec.stripLinesTag(ch.note), updLines)
                        val first = updLines.first()
                        updName = if (updLines.size == 1) {
                            JobWorkLinesCodec.formatLineDisplayName(first.itemName, first.variantName)
                        } else {
                            "${first.itemName} (+${updLines.size - 1} more)"
                        }
                        changed = true
                    }
                } else if (ch.itemId == item.id && ch.itemName != item.name) {
                    updName = item.name
                    changed = true
                }
                if (changed) {
                    dao.insertJobWorkChallan(ch.copy(itemName = updName, note = updNote))
                }
            }
        }
    }
}
