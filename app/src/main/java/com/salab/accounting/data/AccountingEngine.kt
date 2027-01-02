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

/**
 * Single Source of Truth for double-entry accounting rules, atomic DB writes,
 * rollbacks, cross-module links (Cheques / Loans / Assets / Godowns / BOM / Stock Adjust),
 * effective GST taxable breakdowns, Trading P&L, Trial Balance & reconciliation audits.
 *
 * ZERO Room schema changes (uses structured tags inside TxnEntity.note / ProductionEntity.note).
 */
object AccountingEngine {

    internal val gson = Gson()
    private val idCounter = AtomicLong(0L)

    /**
     * Thread-safe monotonic ID generator preventing same-millisecond REPLACE collisions.
     */
    fun nextId(): Long {
        val now = System.currentTimeMillis()
        while (true) {
            val prev = idCounter.get()
            val next = if (now > prev) now else prev + 1L
            if (idCounter.compareAndSet(prev, next)) return next
        }
    }

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    /**
     * Compact 4-decimal quantity formatter shared across Manufacturing UI & Production Slips.
     * Guarded against NaN / Infinity and normalizes -0.0 to "0".
     */
    fun formatQtyCompact4(v: Double): String {
        if (!v.isFinite()) return "0"
        val clean = round(v * 10000.0) / 10000.0
        val norm = if (abs(clean) < 1e-9) 0.0 else clean
        return if (norm % 1.0 == 0.0) "%.0f".format(Locale.US, norm)
        else "%.4f".format(Locale.US, norm).trimEnd('0').trimEnd('.')
    }

    fun parseFiniteDoubleOrNull(raw: String): Double? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "." || clean == "-" || clean == "+") return null
        return clean.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /**
     * Safe scaling factor when pushing a production batch back to its saved BOM (`alsoUpdateBom`).
     * Never divides by 0 or multiplies quantities by 0 if a legacy BOM has `outQty <= 0`.
     */
    fun computeSafeBomSyncFactor(savedBomOutQty: Double, batchQtyProduced: Double): Pair<Double, Double> {
        val cleanBatch = if (batchQtyProduced.isFinite() && batchQtyProduced > 0.0) batchQtyProduced else return 1.0 to 1.0
        return if (savedBomOutQty.isFinite() && savedBomOutQty > 0.0) {
            savedBomOutQty to (savedBomOutQty / cleanBatch)
        } else {
            cleanBatch to 1.0
        }
    }

    /**
     * Exact scale factor between current batch quantity and base BOM output quantity.
     * Avoids clamping small ratios (e.g. 0.001 / 10 = 0.0001) to 0.001.
     */
    fun computeBatchDisplayFactor(qtyProduced: Double, baseOutQty: Double): Double {
        if (!qtyProduced.isFinite() || qtyProduced <= 0.0) return 1.0
        if (!baseOutQty.isFinite() || baseOutQty <= 0.0) return 1.0
        val factor = qtyProduced / baseOutQty
        return if (factor.isFinite() && factor > 0.0) factor else 1.0
    }

    fun normalizeScaledBatchValue(batchValue: Double, displayFactor: Double): Double {
        if (!batchValue.isFinite()) return 0.0
        if (!displayFactor.isFinite() || displayFactor <= 0.0) return batchValue
        val out = batchValue / displayFactor
        return if (out.isFinite()) out else batchValue
    }

    /**
     * Converts raw-material qty/rate between secondary unit (e.g. Grm) and base unit (e.g. Kg).
     * Convention matches ItemEntity: 1 base unit = convFactor secondary units.
     */
    fun convertRmSecondaryToBase(
        qtyInput: Double,
        rateInput: Double,
        convFactor: Double,
        usingSecondaryUnit: Boolean
    ): Pair<Double, Double> {
        if (!usingSecondaryUnit || !convFactor.isFinite() || convFactor <= 0.0) {
            return qtyInput to rateInput
        }
        return (qtyInput / convFactor) to (rateInput * convFactor)
    }


    const val PIN_PBKDF2_ITERATIONS = 100_000

    data class PinLockoutState(
        val failedAttempts: Int,
        val lockoutUntilMs: Long
    )


    fun formatGstPct(pct: Double): String {
        val clean = round2(pct)
        return if (clean % 1.0 == 0.0) "${clean.toInt()}%"
        else "${"%.2f".format(java.util.Locale.US, clean).trimEnd('0').trimEnd('.')}%"
    }

    val GST_STATES_LIST: List<String> = listOf(
        "01-Jammu & Kashmir", "02-Himachal Pradesh", "03-Punjab", "04-Chandigarh",
        "05-Uttarakhand", "06-Haryana", "07-Delhi", "08-Rajasthan",
        "09-Uttar Pradesh", "10-Bihar", "11-Sikkim", "12-Arunachal Pradesh",
        "13-Nagaland", "14-Manipur", "15-Mizoram", "16-Tripura",
        "17-Meghalaya", "18-Assam", "19-West Bengal", "20-Jharkhand",
        "21-Odisha", "22-Chhattisgarh", "23-Madhya Pradesh", "24-Gujarat",
        "26-Dadra & Nagar Haveli", "27-Maharashtra", "29-Karnataka", "30-Goa",
        "31-Lakshadweep", "32-Kerala", "33-Tamil Nadu", "34-Puducherry",
        "35-Andaman & Nicobar", "36-Telangana", "37-Andhra Pradesh", "38-Ladakh",
        "96-Foreign Country", "97-Other Territory"
    )

    fun gstStateCodeOf(raw: String): String {
        val s = raw.trim()
        if (s.length < 2) return ""
        val first2 = s.take(2)
        if (first2.all { it.isDigit() }) return first2
        val byName = GST_STATES_LIST.firstOrNull {
            it.substringAfter("-", it).equals(s, ignoreCase = true)
        }
        return byName?.take(2).orEmpty()
    }

    private val GSTIN_REGEX = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")
    private val VALID_GST_STATE_CODES: Set<String> = GST_STATES_LIST.map { it.take(2) }.toSet()

    fun normalizeGstin(raw: String): String =
        raw.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }

    fun isValidGstin(raw: String): Boolean {
        val g = normalizeGstin(raw)
        return g.length == 15 && GSTIN_REGEX.matches(g) && g.take(2) in VALID_GST_STATE_CODES
    }

    fun isValidGstPct(gst: Double): Boolean = gst.isFinite() && gst in 0.0..100.0

    fun findDuplicateVariantNames(names: List<String>): List<String> {
        val seen = linkedMapOf<String, String>()
        val dups = linkedMapOf<String, String>()
        names.forEach { raw ->
            val clean = raw.trim()
            if (clean.isNotEmpty()) {
                val key = clean.lowercase(Locale.US)
                val firstSeen = seen[key]
                if (firstSeen == null) seen[key] = clean
                else if (!dups.containsKey(key)) dups[key] = firstSeen
            }
        }
        return dups.values.toList()
    }

    /**
     * Sign-symmetric remainder rounding for intra-state GST split:
     * +1.01 -> (+0.51, +0.50); -1.01 -> (-0.51, -0.50) so Sale & Return cancel exactly.
     */
    fun splitCgstSgst(totalTax: Double): Pair<Double, Double> {
        val totalPaise = round(totalTax * 100.0).toLong()
        if (totalPaise == 0L) return 0.0 to 0.0
        val sign = if (totalPaise < 0L) -1L else 1L
        val absPaise = abs(totalPaise)
        val cPaise = (absPaise + 1L) / 2L
        val sPaise = absPaise - cPaise
        return ((sign * cPaise) / 100.0) to ((sign * sPaise) / 100.0)
    }

    fun resolveGstStateFromGstin(gstin: String): String? {
        val code = normalizeGstin(gstin).take(2)
        if (code.length != 2 || !code.all { it.isDigit() }) return null
        return GST_STATES_LIST.firstOrNull { it.startsWith("$code-") }
    }

    fun normalizeGstState(rawState: String, fallback: String = "09-Uttar Pradesh"): String {
        val clean = rawState.trim()
        val fb = fallback.trim().ifBlank { "09-Uttar Pradesh" }
        val normalizedFb = GST_STATES_LIST.firstOrNull {
            it.equals(fb, true) || it.substringAfter("-", it).equals(fb, true)
        } ?: GST_STATES_LIST.firstOrNull { fb.length >= 2 && fb.take(2).all { c -> c.isDigit() } && it.startsWith("${fb.take(2)}-") } ?: fb
        if (clean.isBlank()) return normalizedFb
        GST_STATES_LIST.firstOrNull { it.equals(clean, true) }?.let { return it }
        GST_STATES_LIST.firstOrNull { it.substringAfter("-", it).equals(clean, true) }?.let { return it }
        val code = gstStateCodeOf(clean)
        if (code.length == 2) {
            GST_STATES_LIST.firstOrNull { it.startsWith("$code-") }?.let { return it }
        }
        return clean
    }

    fun isInterStateGst(
        firmState: String,
        firmGstin: String,
        supplyState: String,
        partyGstin: String = ""
    ): Boolean {
        val firmCode = gstStateCodeOf(firmState).ifBlank { gstStateCodeOf(firmGstin) }
        val supplyCode = gstStateCodeOf(supplyState)
            .ifBlank { gstStateCodeOf(partyGstin) }
            .ifBlank { firmCode }
        return firmCode.length == 2 && supplyCode.length == 2 && firmCode != supplyCode
    }
    internal val billLineListType = object : TypeToken<List<BillLine>>() {}.type
    internal val godownMapType = object : TypeToken<MutableMap<String, Double>>() {}.type
    internal val prodUsedListType = object : TypeToken<List<ProdUsedItem>>() {}.type
    internal val bomMatListType = object : TypeToken<List<com.salab.accounting.ui.BomMaterial>>() {}.type
    internal val bomExtraListType = object : TypeToken<List<com.salab.accounting.ui.BomExtraCost>>() {}.type

    // Voucher classification sets
    val NON_POSTING_TYPES = setOf("Quotation", "Proforma Invoice", "Sale Order", "Purchase Order")
    val INVOICE_TYPES = setOf(
        "Sale", "Purchase", "Sale Return", "Purchase Return",
        "Delivery Challan", "Quotation", "Proforma Invoice", "Sale Order", "Purchase Order"
    )
    val SINGLE_PAYMENT_TYPES = setOf(
        "Payment-In", "Payment-Out", "Expense", "Other Income",
        "Cash Adjust", "Bank Adjust", "Bank Transfer", "Transfer",
        "Loan Receipt", "Loan EMI", "Asset Purchase", "Asset Sale", "Mfg Overhead", "Opening Adj"
    )
    val NON_EXPENSE_MONEY_TYPES = setOf(
        "Cash Adjust", "Bank Adjust", "Bank Transfer", "Transfer",
        "Godown Transfer", "Stock Adjust", "Other Income",
        "Loan Receipt", "Asset Purchase", "Asset Sale", "Mfg Overhead", "Opening Adj"
    )

    // ---------- DATA MODELS ----------

    data class BillTaxBreakdown(
        val grossLinesTaxable: Double,
        val grossLinesTax: Double,
        val grossLinesTotal: Double,
        val billDiscAmt: Double,
        val discFactor: Double,
        val netTaxable: Double,
        val netTax: Double,
        val igst: Double,
        val cgst: Double,
        val sgst: Double,
        val extraCharge: Double,
        val roundOff: Double,
        val grandTotal: Double,
        val billTaxExtra: Double = 0.0,
        val tcsAmt: Double = 0.0,
        val tdsAmt: Double = 0.0
    )

    data class VoucherSeqConflict(
        val message: String,
        val otherNo: String,
        val otherDate: String,
        val suggestedNo: String? = null
    )

    data class LoanEmiSplit(
        val loanId: Long = 0L,
        val principal: Double = 0.0,
        val interest: Double = 0.0
    )

    data class AssetTxnLink(
        val assetId: Long = 0L,
        val op: String = "", // PURCH, SALE
        val bookValue: Double = 0.0
    )

    data class GodownXferLink(
        val itemId: Long,
        val fromGodown: String,
        val toGodown: String,
        val qty: Double
    )

    data class StockAdjLink(
        val itemId: Long,
        val variantName: String,
        val signedDelta: Double
    )

    data class PartyXferLink(
        val fromPartyId: Long,
        val toPartyId: Long
    )

    data class SplitPayment(
        val cashAmt: Double,
        val bankAmt: Double,
        val bankName: String = ""
    )

    data class ProdUsedItem(
        val itemId: Long,
        val qty: Double,
        val isFg: Boolean = false,
        val variantName: String = "",
        val prevPurchRate: Double = 0.0,
        val appliedRate: Double = 0.0,
        val godownName: String? = null
    )

    data class PnLSummary(
        val grossSalesTaxable: Double,
        val saleReturnsTaxable: Double,
        val netSalesTaxable: Double,
        val netSaleFreight: Double,
        val openingStockVal: Double,
        val grossPurchTaxable: Double,
        val purchReturnsTaxable: Double,
        val netPurchTaxable: Double,
        val netPurchFreight: Double,
        val mfgOverhead: Double,
        val closingStockVal: Double,
        val cogs: Double,
        val grossProfit: Double,
        val roundOffNet: Double,
        val operatingExpenses: Double,
        val loanInterestExpense: Double,
        val assetGainLoss: Double,
        val netProfit: Double,
        val legacyEmiPrincipalExcluded: Double = 0.0,
        val otherIncome: Double = 0.0,
        val paymentDiscountAllowed: Double = 0.0,
        val paymentDiscountReceived: Double = 0.0
    )

    data class TrialBalanceSummary(
        val entries: List<Triple<String, Double, Double>>,
        val totalDebit: Double,
        val totalCredit: Double,
        val rawDiff: Double, // Dr - Cr before balancing row
        val closingStockMemo: Double
    )

    data class FirmAuditReport(
        val trialDiffAbs: Double,
        val negativeStockCount: Int,
        val variantMismatchCount: Int,
        val unassignedBankCount: Int,
        val unassignedBankNet: Double,
        val orphanedBankCount: Int,
        val badPaymentRowCount: Int,
        val duplicateInvNoCount: Int,
        val netProfit: Double,
        val totalAssets: Double,
        val totalLiab: Double,
        val equity: Double,
        val tcsPayable: Double = 0.0,
        val tcsReceivable: Double = 0.0,
        val tdsPayable: Double = 0.0,
        val tdsReceivable: Double = 0.0,
        val paymentDiscountNet: Double = 0.0,
        val gstRoundOffMismatchCount: Int = 0,
        val negativeStockItems: List<ItemEntity> = emptyList(),
        val variantMismatchItems: List<Triple<ItemEntity, Double, Double>> = emptyList(),
        val negativeVariantItems: List<Pair<ItemEntity, List<String>>> = emptyList()
    )

    data class BankRefCounts(
        val directAdjustTransferCount: Int = 0,
        val otherTxnCount: Int = 0,
        val chequeCount: Int = 0,
        val bomCount: Int = 0,
        val productionCount: Int = 0
    ) {
        val totalOtherRefs: Int get() = otherTxnCount + chequeCount + bomCount + productionCount
        val totalAllRefs: Int get() = directAdjustTransferCount + totalOtherRefs
    }


    data class LiveRmRate(
        val latestRate: Double,
        val weightedAvgRate: Double,
        val cumulativeAvgRate: Double = weightedAvgRate,
        val onHandQty: Double = 0.0,
        val onHandValue: Double = 0.0,
        val hasCostHistory: Boolean = false
    )

    // ---------- BILL-BY-BILL PAYMENT TRACKING & 30/60/90 AGEING ----------
    data class BillAllocation(val txnId: Long, val amount: Double)

    data class PendingBillRow(
        val txn: TxnEntity,
        val originalDue: Double,
        val allocatedPaid: Double,
        val remainingDue: Double,
        val ageDays: Long
    )

    data class MfgOverheadPosting(
        val payMode: String,
        val bankName: String,
        val amount: Double,
        val items: List<com.salab.accounting.ui.BomExtraCost>
    )

    internal val COST_AFFECTING_TXN_TYPES = setOf(
        "Purchase", "Purchase Return", "Sale", "Sale Return", "Delivery Challan", "Stock Adjust"
    )

    internal fun extractCostItemIdsFromTxn(t: TxnEntity): Set<Long> = when (t.type) {
        "Stock Adjust" -> parseStockAdjLink(t.note)?.itemId?.takeIf { it > 0L }?.let { setOf(it) } ?: emptySet()
        in COST_AFFECTING_TXN_TYPES -> safeParseBillLines(t.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
        else -> emptySet()
    }

    // ---------- PHASE 107: PARTY & ITEM PERFORMANCE ANALYTICS (PURE-JVM) ----------

    data class PartyPerformanceRow(
        val partyId: Long,
        val partyName: String,
        val groupName: String,
        val billCount: Int,
        val returnCount: Int,
        val grossSaleTaxable: Double,
        val returnTaxable: Double,
        val netSaleTaxable: Double,
        val netSaleTotal: Double,
        val purchaseTaxable: Double,
        val estProfit: Double,
        val profitMarginPct: Double,
        val returnRatePct: Double,
        val periodCollected: Double,
        val currentBalance: Double,
        val avgBillValue: Double,
        val lastTxnDate: String,
        val daysSinceLastSale: Long,
        val topItemName: String,
        val saleSharePct: Double,
        val maxOverdueDays: Long,
        val hasMissingCost: Boolean,
        val performanceScore: Int,
        val badge: String
    )

    data class ItemPerformanceRow(
        val itemId: Long,
        val itemName: String,
        val unit: String,
        val hsn: String,
        val soldQty: Double,
        val freeQty: Double,
        val grossSaleTaxable: Double,
        val returnTaxable: Double,
        val netSaleTaxable: Double,
        val estCost: Double,
        val estProfit: Double,
        val marginPct: Double,
        val avgSellingRate: Double,
        val invoiceCount: Int,
        val uniqueBuyerCount: Int,
        val returnRatePct: Double,
        val currentStock: Double,
        val stockValue: Double,
        val minStock: Double,
        val lastSoldDate: String,
        val daysSinceLastSale: Long,
        val topVariantName: String,
        val topBuyerName: String,
        val saleSharePct: Double,
        val hasMissingCost: Boolean,
        val velocityPer30d: Double,
        val estDaysStockLeft: Double?,
        val performanceScore: Int,
        val badge: String
    )

    // ---------- DELEGATING PUBLIC API WRAPPERS (IMPLEMENTATIONS IN SPLIT FILES) ----------

    fun isValidFourDigitPin(pin: String): Boolean = this.isValidFourDigitPinImpl(pin)

    fun isV2HashedPinToken(token: String): Boolean = this.isV2HashedPinTokenImpl(token)

    fun isV3HashedPinToken(token: String): Boolean = this.isV3HashedPinTokenImpl(token)

    fun isHashedPinToken(token: String): Boolean = this.isHashedPinTokenImpl(token)

    fun needsPinHashUpgrade(token: String): Boolean = this.needsPinHashUpgradeImpl(token)

    fun constantTimeEquals(a: String, b: String): Boolean = this.constantTimeEqualsImpl(a, b)

    fun hashPinV2Legacy(pin: String, saltHexOverride: String? = null): String = this.hashPinV2LegacyImpl(pin, saltHexOverride)

    fun hashPin(pin: String, saltHexOverride: String? = null, iterations: Int = PIN_PBKDF2_ITERATIONS): String = this.hashPinImpl(pin, saltHexOverride, iterations)

    fun verifyPinToken(enteredPin: String, storedToken: String): Boolean = this.verifyPinTokenImpl(enteredPin, storedToken)

    fun nextPinLockoutState(currentFailedAttempts: Int, matched: Boolean, nowMs: Long): PinLockoutState = this.nextPinLockoutStateImpl(currentFailedAttempts, matched, nowMs)

    fun remainingPinLockoutSeconds(nowMs: Long, lockoutUntilMs: Long): Long = this.remainingPinLockoutSecondsImpl(nowMs, lockoutUntilMs)

    fun countBankReferences(
        bankName: String,
        txns: List<TxnEntity>,
        cheques: List<ChequeEntity> = emptyList(),
        boms: List<BomEntity> = emptyList(),
        productions: List<ProductionEntity> = emptyList()
    ): BankRefCounts = this.countBankReferencesImpl(bankName, txns, cheques, boms, productions)

    fun findLinkedChequeTxns(txns: List<TxnEntity>, chequeId: Long): List<TxnEntity> = this.findLinkedChequeTxnsImpl(txns, chequeId)

    fun findLinkedLoanTxns(txns: List<TxnEntity>, loanId: Long): List<TxnEntity> = this.findLinkedLoanTxnsImpl(txns, loanId)

    fun findLinkedAssetPurchaseTxns(txns: List<TxnEntity>, assetId: Long): List<TxnEntity> = this.findLinkedAssetPurchaseTxnsImpl(txns, assetId)

    fun b64Enc(raw: String): String = this.b64EncImpl(raw)

    fun b64Dec(enc: String): String = this.b64DecImpl(enc)

    fun encodeTag(existingNote: String, key: String, value: String): String = this.encodeTagImpl(existingNote, key, value)

    fun stripInternalTags(note: String): String = this.stripInternalTagsImpl(note)

    fun encodeBillAllocTag(allocs: Map<Long, Double>): String = this.encodeBillAllocTagImpl(allocs)

    fun parseBillAllocTag(note: String): List<BillAllocation> = this.parseBillAllocTagImpl(note)

    fun daysBetweenIso(fromIso: String, toIso: String): Long = this.daysBetweenIsoImpl(fromIso, toIso)

    fun computePendingBills(partyId: Long, isReceivable: Boolean, txns: List<TxnEntity>, asOnIso: String): List<PendingBillRow> = this.computePendingBillsImpl(partyId, isReceivable, txns, asOnIso)

    fun parseChequeId(note: String): Long = this.parseChequeIdImpl(note)

    fun parseLoanId(note: String): Long = this.parseLoanIdImpl(note)

    fun parseLoanEmiSplit(t: TxnEntity): LoanEmiSplit = this.parseLoanEmiSplitImpl(t)

    fun isLegacyLoanEmiExpense(t: TxnEntity): Boolean = this.isLegacyLoanEmiExpenseImpl(t)

    fun isLoanEmiTxn(t: TxnEntity): Boolean = this.isLoanEmiTxnImpl(t)

    fun matchesLoanStatementTxn(t: TxnEntity, loan: LoanEntity): Boolean = this.matchesLoanStatementTxnImpl(t, loan)

    fun parseAssetLink(note: String): AssetTxnLink? = this.parseAssetLinkImpl(note)

    fun encodeGodownXferTag(itemId: Long, fromG: String, toG: String, qty: Double): String = this.encodeGodownXferTagImpl(itemId, fromG, toG, qty)

    fun parseGodownXferLink(note: String): GodownXferLink? = this.parseGodownXferLinkImpl(note)

    fun encodeStockAdjTag(itemId: Long, variantName: String, signedDelta: Double): String = this.encodeStockAdjTagImpl(itemId, variantName, signedDelta)

    fun parseStockAdjLink(note: String): StockAdjLink? = this.parseStockAdjLinkImpl(note)

    fun encodeOpeningAdjTag(signedDelta: Double): String = this.encodeOpeningAdjTagImpl(signedDelta)

    fun parseOpeningAdjDelta(note: String): Double? = this.parseOpeningAdjDeltaImpl(note)

    fun syncOpeningAdjTag(note: String, newAbsTotal: Double): String = this.syncOpeningAdjTagImpl(note, newAbsTotal)

    fun remapBillAllocTag(rawNote: String, txnIdMap: Map<Long, Long>): String = this.remapBillAllocTagImpl(rawNote, txnIdMap)

    fun remapTxnNoteTags(
        rawNote: String,
        partyIdMap: Map<Long, Long>,
        itemIdMap: Map<Long, Long>,
        chequeIdMap: Map<Long, Long>,
        loanIdMap: Map<Long, Long>,
        assetIdMap: Map<Long, Long>,
        prodIdMap: Map<Long, Long>,
        txnIdMap: Map<Long, Long> = emptyMap()
    ): String = this.remapTxnNoteTagsImpl(rawNote, partyIdMap, itemIdMap, chequeIdMap, loanIdMap, assetIdMap, prodIdMap, txnIdMap)

    fun remapProdNoteTags(rawNote: String, itemIdMap: Map<Long, Long>): String = this.remapProdNoteTagsImpl(rawNote, itemIdMap)

    fun encodeAdjustDirTag(note: String, isAdd: Boolean): String = this.encodeAdjustDirTagImpl(note, isAdd)

    fun isNegativeAdjust(t: TxnEntity): Boolean = this.isNegativeAdjustImpl(t)

    fun encodeBankTransferTag(fromLabel: String, toLabel: String): String = this.encodeBankTransferTagImpl(fromLabel, toLabel)

    fun parseBankTransferLink(t: TxnEntity): Pair<String, String>? = this.parseBankTransferLinkImpl(t)

    fun encodeSplitPayTag(cashAmt: Double, bankAmt: Double, bankName: String): String = this.encodeSplitPayTagImpl(cashAmt, bankAmt, bankName)

    fun parseSplitPayment(note: String): SplitPayment? = this.parseSplitPaymentImpl(note)

    fun formatPayModeDisplay(txn: TxnEntity, currencySymbol: String = "₹", includeBankName: Boolean = true): String = this.formatPayModeDisplayImpl(txn, currencySymbol, includeBankName)

    fun encodeAssetSnapTag(asset: AssetEntity): String = this.encodeAssetSnapTagImpl(asset)

    fun parseAssetSnap(note: String, fallbackFirmId: Long = 0L): AssetEntity? = this.parseAssetSnapImpl(note, fallbackFirmId)

    fun fyStartDateFromLabel(fyLabel: String): String = this.fyStartDateFromLabelImpl(fyLabel)

    fun parseConvertedToRef(note: String): String? = this.parseConvertedToRefImpl(note)

    fun parseConvertedFromRef(note: String): String? = this.parseConvertedFromRefImpl(note)

    fun encodePartyGstinTag(note: String, gstin: String): String = this.encodePartyGstinTagImpl(note, gstin)

    fun parsePartyGstinTag(note: String): String = this.parsePartyGstinTagImpl(note)

    fun resolvePartyGstinForTxn(
        t: TxnEntity,
        partyById: Map<Long, PartyEntity>,
        partyByNameLower: Map<String, PartyEntity> = emptyMap()
    ): String = this.resolvePartyGstinForTxnImpl(t, partyById, partyByNameLower)

    fun encodePartyXferTag(fromId: Long, toId: Long): String = this.encodePartyXferTagImpl(fromId, toId)

    fun parsePartyXferLink(note: String): PartyXferLink? = this.parsePartyXferLinkImpl(note)

    fun parseProdUsedList(note: String): List<ProdUsedItem> = this.parseProdUsedListImpl(note)

    fun encodeProdUsedNote(baseNote: String, used: List<ProdUsedItem>, extraOverhead: Double): String = this.encodeProdUsedNoteImpl(baseNote, used, extraOverhead)

    fun parseProdId(note: String): Long = this.parseProdIdImpl(note)

    fun parseProdVariant(p: ProductionEntity): String = this.parseProdVariantImpl(p)

    fun parseProdPayMode(p: ProductionEntity): String = this.parseProdPayModeImpl(p)

    fun parseProdBankName(p: ProductionEntity): String = this.parseProdBankNameImpl(p)

    fun parseProdMatsSnapshot(p: ProductionEntity): List<com.salab.accounting.ui.BomMaterial> = this.parseProdMatsSnapshotImpl(p)

    fun parseProdExtrasSnapshot(p: ProductionEntity): List<com.salab.accounting.ui.BomExtraCost> = this.parseProdExtrasSnapshotImpl(p)

    fun encodeProdFullNote(
        baseNote: String,
        used: List<ProdUsedItem>,
        extraOverhead: Double,
        variantName: String,
        payMode: String,
        bankName: String,
        matsUsedForBatch: List<com.salab.accounting.ui.BomMaterial>,
        extrasForBatch: List<com.salab.accounting.ui.BomExtraCost>
    ): String = this.encodeProdFullNoteImpl(baseNote, used, extraOverhead, variantName, payMode, bankName, matsUsedForBatch, extrasForBatch)

    fun parseProdOverhead(p: ProductionEntity): Double = this.parseProdOverheadImpl(p)

    fun resolveExtraPayMode(ex: com.salab.accounting.ui.BomExtraCost, fallbackMode: String): String = this.resolveExtraPayModeImpl(ex, fallbackMode)

    fun resolveExtraBankName(ex: com.salab.accounting.ui.BomExtraCost, fallbackBank: String, fallbackMode: String): String = this.resolveExtraBankNameImpl(ex, fallbackBank, fallbackMode)

    fun summarizeExtraPayMode(
        extras: List<com.salab.accounting.ui.BomExtraCost>,
        fallbackMode: String,
        fallbackBank: String
    ): Pair<String, String> = this.summarizeExtraPayModeImpl(extras, fallbackMode, fallbackBank)

    fun buildMfgOverheadPostings(
        extras: List<com.salab.accounting.ui.BomExtraCost>,
        fallbackMode: String,
        fallbackBank: String
    ): List<MfgOverheadPosting> = this.buildMfgOverheadPostingsImpl(extras, fallbackMode, fallbackBank)

    fun formatProdOverheadBreakup(prod: ProductionEntity, currencySymbol: String = "₹"): String = this.formatProdOverheadBreakupImpl(prod, currencySymbol)

    fun deleteTxnNoteSafe(note: String): String = this.deleteTxnNoteSafeImpl(note)

    fun computeRawMaterialCostRates(
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        productions: List<ProductionEntity> = emptyList(),
        openingRates: Map<Long, Double> = emptyMap(),
        boms: List<BomEntity> = emptyList()
    ): Map<Long, LiveRmRate> = this.computeRawMaterialCostRatesImpl(items, txns, productions, openingRates, boms)

    fun resolveLiveRmRate(itemId: Long, fallbackRate: Double, mode: String, rateMap: Map<Long, LiveRmRate>): Double = this.resolveLiveRmRateImpl(itemId, fallbackRate, mode, rateMap)

    fun computeItemBomMfgCost(
        item: ItemEntity,
        boms: List<BomEntity>,
        variantName: String = "",
        liveRmRates: Map<Long, LiveRmRate> = emptyMap()
    ): Double = this.computeItemBomMfgCostImpl(item, boms, variantName, liveRmRates)

    fun itemCostRate(itm: ItemEntity?): Double = this.itemCostRateImpl(itm)

    fun signedStockMovement(t: TxnEntity, itemId: Long, excludeDeliveryChallans: Boolean = false): Double = this.signedStockMovementImpl(t, itemId, excludeDeliveryChallans)

    fun computeStockValuationAsOn(
        asOnDate: String,
        inclusive: Boolean,
        items: List<ItemEntity>,
        allTxns: List<TxnEntity>,
        allProds: List<ProductionEntity>,
        openingRates: Map<Long, Double> = emptyMap(),
        excludeDeliveryChallans: Boolean = false,
        useHistoricalCost: Boolean = true
    ): Double = this.computeStockValuationAsOnImpl(asOnDate, inclusive, items, allTxns, allProds, openingRates, excludeDeliveryChallans, useHistoricalCost)

    fun applyVariantStockDeltaHelper(fresh: ItemEntity, variantName: String, delta: Double): Pair<ItemEntity, String> = this.applyVariantStockDeltaHelperImpl(fresh, variantName, delta)

    fun parseGodownMap(json: String): LinkedHashMap<String, Double> = this.parseGodownMapImpl(json)

    fun resolveGodownKey(map: Map<String, Double>, target: String): String = this.resolveGodownKeyImpl(map, target)

    fun encodeGodownTag(note: String, godownName: String): String = this.encodeGodownTagImpl(note, godownName)

    fun parseGodownName(note: String): String = this.parseGodownNameImpl(note)

    fun parseProdGodownName(note: String): String = this.parseProdGodownNameImpl(note)

    fun applyGodownStockDeltaJson(
        currentJson: String,
        preDeltaStock: Double,
        targetGodown: String,
        delta: Double,
        defaultGodown: String = targetGodown
    ): String = this.applyGodownStockDeltaJsonImpl(currentJson, preDeltaStock, targetGodown, delta, defaultGodown)

    fun computeAvailableGodownStock(godownStocksJson: String, totalStock: Double, targetGodown: String, defaultGodown: String): Double = this.computeAvailableGodownStockImpl(godownStocksJson, totalStock, targetGodown, defaultGodown)

    fun findGodownActiveStockItems(items: List<ItemEntity>, godownName: String): List<Pair<ItemEntity, Double>> = this.findGodownActiveStockItemsImpl(items, godownName)

    fun resolveFreeQtyVariant(freeVariantName: String?, activeVariantKeys: Collection<String>): String = this.resolveFreeQtyVariantImpl(freeVariantName, activeVariantKeys)

    suspend fun syncAllItemsAndBomsMovingAvg(db: AppDatabase, firmId: Long, openingRates: Map<Long, Double> = emptyMap()): Int = this.syncAllItemsAndBomsMovingAvgImpl(db, firmId, openingRates)

    suspend fun saveSizeMatrixWithAudit(
        db: AppDatabase,
        firmId: Long,
        originalItem: ItemEntity,
        newVariants: List<SizeVariant>,
        date: String,
        godownName: String = ""
    ) = this.saveSizeMatrixWithAuditImpl(db, firmId, originalItem, newVariants, date, godownName)

    suspend fun createGodownTransfer(
        db: AppDatabase,
        firmId: Long,
        item: ItemEntity,
        fromGodown: String,
        toGodown: String,
        qty: Double,
        date: String
    ) = this.createGodownTransferImpl(db, firmId, item, fromGodown, toGodown, qty, date)

    fun findDuplicateBoms(boms: List<BomEntity>): List<BomEntity> = this.findDuplicateBomsImpl(boms)

    suspend fun saveBomUnique(db: AppDatabase, rawBom: BomEntity): Pair<BomEntity, Int> = this.saveBomUniqueImpl(db, rawBom)

    suspend fun deduplicateBomsForFirm(db: AppDatabase, firmId: Long): Int = this.deduplicateBomsForFirmImpl(db, firmId)

    suspend fun applyBomProduction(
        db: AppDatabase,
        firmId: Long,
        bom: BomEntity,
        qtyToProduce: Double,
        mats: List<com.salab.accounting.ui.BomMaterial>,
        extraOverheadBatch: Double,
        date: String,
        variantNameOverride: String? = null,
        extraCosts: List<com.salab.accounting.ui.BomExtraCost> = emptyList(),
        alreadyScaledForBatch: Boolean = false,
        payMode: String = "Cost Only",
        bankName: String = "",
        productionIdOverride: Long? = null,
        userNote: String = "",
        openingRates: Map<Long, Double> = emptyMap(),
        godownName: String = ""
    ) = this.applyBomProductionImpl(db, firmId, bom, qtyToProduce, mats, extraOverheadBatch, date, variantNameOverride, extraCosts, alreadyScaledForBatch, payMode, bankName, productionIdOverride, userNote, openingRates, godownName)

    suspend fun rollbackAndDeleteProduction(db: AppDatabase, prod: ProductionEntity, openingRates: Map<Long, Double> = emptyMap()) = this.rollbackAndDeleteProductionImpl(db, prod, openingRates)

    suspend fun restoreProductionBatch(
        db: AppDatabase,
        prod: ProductionEntity,
        linkedOverheadTxns: List<TxnEntity> = emptyList(),
        openingRates: Map<Long, Double> = emptyMap()
    ): Boolean = this.restoreProductionBatchImpl(db, prod, linkedOverheadTxns, openingRates)

    suspend fun replaceProductionBatch(
        db: AppDatabase,
        oldProd: ProductionEntity,
        firmId: Long,
        bom: BomEntity,
        qtyToProduce: Double,
        matsBatch: List<com.salab.accounting.ui.BomMaterial>,
        extrasBatch: List<com.salab.accounting.ui.BomExtraCost>,
        date: String,
        variantName: String,
        payMode: String,
        bankName: String,
        userNote: String = "",
        openingRates: Map<Long, Double> = emptyMap(),
        godownName: String = ""
    ) = this.replaceProductionBatchImpl(db, oldProd, firmId, bom, qtyToProduce, matsBatch, extrasBatch, date, variantName, payMode, bankName, userNote, openingRates, godownName)

    suspend fun saveItemWithVariantAudit(
        db: AppDatabase,
        firmId: Long,
        originalItem: ItemEntity?,
        updatedItem: ItemEntity,
        date: String,
        renamedVariantMap: Map<String, String> = emptyMap(),
        godownName: String = ""
    ) = this.saveItemWithVariantAuditImpl(db, firmId, originalItem, updatedItem, date, renamedVariantMap, godownName)

    fun safeParseBillLines(itemsJson: String): List<BillLine> = this.safeParseBillLinesImpl(itemsJson)

    fun normalizeTxn(txn: TxnEntity): TxnEntity = this.normalizeTxnImpl(txn)

    fun partyBalanceDelta(txn: TxnEntity): Double = this.partyBalanceDeltaImpl(txn)

    fun partyDebitCreditOf(t: TxnEntity, partyId: Long, partyName: String): Pair<Double, Double> = this.partyDebitCreditOfImpl(t, partyId, partyName)

    fun txnTouchesParty(t: TxnEntity, party: PartyEntity): Boolean = this.txnTouchesPartyImpl(t, party)

    fun cashImpactOf(t: TxnEntity): Double = this.cashImpactOfImpl(t)

    fun bankImpactOf(t: TxnEntity, bankName: String): Double = this.bankImpactOfImpl(t, bankName)

    fun isUnassignedBankTxn(t: TxnEntity, knownBankNamesLower: Set<String> = emptySet()): Boolean = this.isUnassignedBankTxnImpl(t, knownBankNamesLower)

    fun unassignedBankImpactOf(t: TxnEntity, knownBankNamesLower: Set<String> = emptySet()): Double = this.unassignedBankImpactOfImpl(t, knownBankNamesLower)

    fun effectiveBillTaxBreakdown(txn: TxnEntity): BillTaxBreakdown = this.effectiveBillTaxBreakdownImpl(txn)

    fun isSupplierVoucherType(type: String): Boolean =
        type in setOf("Purchase", "Purchase Return", "Purchase Order")

    fun extractVoucherSeqNumber(billNo: String, prefix: String = ""): Int? =
        this.extractVoucherSeqNumberImpl(billNo, prefix)

    fun findDuplicateInvoice(
        txns: List<TxnEntity>,
        type: String,
        billNo: String,
        partyId: Long = 0L,
        partyName: String = "",
        excludeTxnId: Long? = null
    ): TxnEntity? = this.findDuplicateInvoiceImpl(txns, type, billNo, partyId, partyName, excludeTxnId)

    fun checkSaleSequenceConflict(
        txns: List<TxnEntity>,
        type: String,
        billNo: String,
        billDate: String,
        prefix: String = "",
        fyStartDate: String = "",
        excludeTxnId: Long? = null
    ): VoucherSeqConflict? = this.checkSaleSequenceConflictImpl(txns, type, billNo, billDate, prefix, fyStartDate, excludeTxnId)

    fun nextVoucherNumber(
        txns: List<TxnEntity>,
        type: String,
        invStart: Int = 1,
        prefix: String = "",
        fyStartDate: String = ""
    ): String = this.nextVoucherNumberImpl(txns, type, invStart, prefix, fyStartDate)

    suspend fun saveNewTransaction(db: AppDatabase, rawTxn: TxnEntity, openingRates: Map<Long, Double> = emptyMap()): TxnEntity = this.saveNewTransactionImpl(db, rawTxn, openingRates)

    suspend fun replaceTransaction(
        db: AppDatabase,
        oldTxn: TxnEntity,
        newRawTxn: TxnEntity,
        openingRates: Map<Long, Double> = emptyMap()
    ): TxnEntity = this.replaceTransactionImpl(db, oldTxn, newRawTxn, openingRates)

    suspend fun deleteTransaction(db: AppDatabase, txn: TxnEntity, openingRates: Map<Long, Double> = emptyMap()) = this.deleteTransactionImpl(db, txn, openingRates)

    suspend fun convertTransaction(
        db: AppDatabase,
        firm: FirmEntity,
        target: TxnEntity,
        destType: String,
        newDate: String,
        customPrefix: String = "",
        openingRates: Map<Long, Double> = emptyMap(),
        keepOriginalDoc: Boolean = true,
        fyStartDate: String = ""
    ): TxnEntity = this.convertTransactionImpl(db, firm, target, destType, newDate, customPrefix, openingRates, keepOriginalDoc, fyStartDate)

    suspend fun applyManualStockAdjust(
        db: AppDatabase,
        firmId: Long,
        item: ItemEntity,
        variantName: String,
        signedDelta: Double,
        date: String,
        reason: String,
        godownName: String = ""
    ) = this.applyManualStockAdjustImpl(db, firmId, item, variantName, signedDelta, date, reason, godownName)

    suspend fun applyOpeningPartyAdjust(
        db: AppDatabase,
        firmId: Long,
        party: PartyEntity,
        signedDelta: Double,
        date: String,
        reason: String
    ): TxnEntity = this.applyOpeningPartyAdjustImpl(db, firmId, party, signedDelta, date, reason)

    suspend fun settleChequeCleared(db: AppDatabase, cheque: ChequeEntity, partyId: Long, bankName: String, clearDate: String) = this.settleChequeClearedImpl(db, cheque, partyId, bankName, clearDate)

    suspend fun reverseChequeStatus(db: AppDatabase, cheque: ChequeEntity, newStatus: String) = this.reverseChequeStatusImpl(db, cheque, newStatus)

    suspend fun deleteChequeWithRollback(db: AppDatabase, cheque: ChequeEntity): List<TxnEntity> = this.deleteChequeWithRollbackImpl(db, cheque)

    suspend fun createLoanWithOptionalReceipt(
        db: AppDatabase,
        loan: LoanEntity,
        creditToMoney: Boolean,
        payMode: String,
        bankName: String
    ) = this.createLoanWithOptionalReceiptImpl(db, loan, creditToMoney, payMode, bankName)

    suspend fun payLoanEmiSplit(
        db: AppDatabase,
        loan: LoanEntity,
        principalAmt: Double,
        interestAmt: Double,
        payMode: String,
        bankName: String,
        date: String,
        noteText: String
    ) = this.payLoanEmiSplitImpl(db, loan, principalAmt, interestAmt, payMode, bankName, date, noteText)

    suspend fun deleteLoanWithOptionalRollback(db: AppDatabase, loan: LoanEntity, rollbackLinkedTxns: Boolean): List<TxnEntity> = this.deleteLoanWithOptionalRollbackImpl(db, loan, rollbackLinkedTxns)

    suspend fun saveAssetWithOptionalPurchase(
        db: AppDatabase,
        asset: AssetEntity,
        recordPurchasePayment: Boolean,
        payMode: String,
        bankName: String
    ) = this.saveAssetWithOptionalPurchaseImpl(db, asset, recordPurchasePayment, payMode, bankName)

    suspend fun sellAsset(
        db: AppDatabase,
        asset: AssetEntity,
        saleAmount: Double,
        payMode: String,
        bankName: String,
        date: String
    ) = this.sellAssetImpl(db, asset, saleAmount, payMode, bankName, date)

    suspend fun deleteAssetWithOptionalRollback(db: AppDatabase, asset: AssetEntity, rollbackPurchase: Boolean): List<TxnEntity> = this.deleteAssetWithOptionalRollbackImpl(db, asset, rollbackPurchase)

    suspend fun savePartyWithRenameSync(db: AppDatabase, party: PartyEntity, oldName: String?) = this.savePartyWithRenameSyncImpl(db, party, oldName)

    suspend fun saveBankWithRenameSync(db: AppDatabase, bank: BankEntity, oldName: String?) = this.saveBankWithRenameSyncImpl(db, bank, oldName)

    suspend fun saveItemWithRenameSync(db: AppDatabase, item: ItemEntity, oldName: String?) = this.saveItemWithRenameSyncImpl(db, item, oldName)

    fun loansBalanceAsOn(loans: List<LoanEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double = this.loansBalanceAsOnImpl(loans, allTxns, asOnDate)

    fun assetsValueAsOn(assets: List<AssetEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double = this.assetsValueAsOnImpl(assets, allTxns, asOnDate)

    fun computePnLSummary(
        fromDate: String,
        toDate: String,
        items: List<ItemEntity>,
        allTxns: List<TxnEntity>,
        allProds: List<ProductionEntity>
    ): PnLSummary = this.computePnLSummaryImpl(fromDate, toDate, items, allTxns, allProds)

    fun computeTrialBalance(
        fromDate: String,
        toDate: String,
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        banks: List<BankEntity>,
        loans: List<LoanEntity>,
        assets: List<AssetEntity>,
        allTxns: List<TxnEntity>,
        allProds: List<ProductionEntity>
    ): TrialBalanceSummary = this.computeTrialBalanceImpl(fromDate, toDate, parties, items, banks, loans, assets, allTxns, allProds)

    fun partyBalanceAsOn(party: PartyEntity, asOnDate: String, allTxns: List<TxnEntity>): Double = this.partyBalanceAsOnImpl(party, asOnDate, allTxns)

    fun computePartyLoyaltyPoints(partyId: Long, openingPts: Double, pointsPer100: Double, allTxns: List<TxnEntity>): Double = this.computePartyLoyaltyPointsImpl(partyId, openingPts, pointsPer100, allTxns)

    fun auditFirm(
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        banks: List<BankEntity>,
        loans: List<LoanEntity>,
        assets: List<AssetEntity>,
        prods: List<ProductionEntity>,
        activeFyStartDate: String = ""
    ): FirmAuditReport = this.auditFirmImpl(parties, items, txns, banks, loans, assets, prods, activeFyStartDate)

    suspend fun autoFixSafeIssues(db: AppDatabase, firmId: Long, defaultBankName: String?): Int = this.autoFixSafeIssuesImpl(db, firmId, defaultBankName)

    fun computePartyPerformance(
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        fromDate: String = "",
        toDate: String = "",
        asOnIso: String = ""
    ): List<PartyPerformanceRow> = this.computePartyPerformanceImpl(parties, items, txns, fromDate, toDate, asOnIso)

    fun computeItemPerformance(
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        fromDate: String = "",
        toDate: String = "",
        asOnIso: String = "",
        includeZeroSale: Boolean = true
    ): List<ItemPerformanceRow> = this.computeItemPerformanceImpl(items, txns, fromDate, toDate, asOnIso, includeZeroSale)
}
