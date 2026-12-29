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

    private val gson = Gson()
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

    // ---------- APP PIN SECURITY (PURE JVM SALTED PBKDF2-HMAC-SHA1 v3$ + v2$ COMPAT + ESCALATING LOCKOUT) ----------

    private const val PIN_HASH_PREFIX_V2 = "v2$"
    private const val PIN_HASH_PREFIX_V3 = "v3$"
    const val PIN_PBKDF2_ITERATIONS = 100_000
    private const val PIN_PBKDF2_MIN_ITERATIONS = 10_000
    private const val PIN_PBKDF2_MAX_ITERATIONS = 1_000_000
    private const val PIN_PBKDF2_KEY_BITS = 256
    private val secureRng = SecureRandom()

    data class PinLockoutState(
        val failedAttempts: Int,
        val lockoutUntilMs: Long
    )

    fun isValidFourDigitPin(pin: String): Boolean =
        pin.length == 4 && pin.all { it in '0'..'9' }

    private fun isLowerHex(s: String): Boolean =
        s.isNotEmpty() && s.all { it.isDigit() || it in 'a'..'f' }

    fun isV2HashedPinToken(token: String): Boolean {
        val parts = token.split("$")
        return parts.size == 3 &&
            token.startsWith(PIN_HASH_PREFIX_V2) &&
            parts[1].length >= 16 &&
            parts[2].length == 64 &&
            isLowerHex(parts[1]) &&
            isLowerHex(parts[2])
    }

    fun isV3HashedPinToken(token: String): Boolean {
        val parts = token.split("$")
        if (parts.size != 4 || !token.startsWith(PIN_HASH_PREFIX_V3)) return false
        val iters = parts[1].toIntOrNull() ?: return false
        return iters in PIN_PBKDF2_MIN_ITERATIONS..PIN_PBKDF2_MAX_ITERATIONS &&
            parts[2].length >= 32 &&
            parts[2].length % 2 == 0 &&
            parts[3].length == 64 &&
            isLowerHex(parts[2]) &&
            isLowerHex(parts[3])
    }

    fun isHashedPinToken(token: String): Boolean =
        isV3HashedPinToken(token) || isV2HashedPinToken(token)

    fun needsPinHashUpgrade(token: String): Boolean {
        if (token.isBlank()) return false
        if (!isV3HashedPinToken(token)) return true
        val iters = token.split("$").getOrNull(1)?.toIntOrNull() ?: return true
        return iters < PIN_PBKDF2_ITERATIONS
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        val ab = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(ab, bb)
    }

    private fun bytesToHexLower(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.lowercase(Locale.US)
        require(clean.length % 2 == 0 && isLowerHex(clean)) { "Invalid hex salt" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = clean[i * 2].digitToInt(16)
            val lo = clean[i * 2 + 1].digitToInt(16)
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun sha256PinHex(saltHex: String, pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(saltHex.toByteArray(Charsets.UTF_8))
        md.update(":".toByteArray(Charsets.UTF_8))
        md.update(pin.toByteArray(Charsets.UTF_8))
        return bytesToHexLower(md.digest())
    }

    private fun pbkdf2PinHex(saltHex: String, pin: String, iterations: Int): String {
        val saltBytes = hexToBytes(saltHex)
        val spec = PBEKeySpec(pin.toCharArray(), saltBytes, iterations, PIN_PBKDF2_KEY_BITS)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            bytesToHexLower(skf.generateSecret(spec).encoded)
        } finally {
            spec.clearPassword()
        }
    }

    fun hashPinV2Legacy(pin: String, saltHexOverride: String? = null): String {
        require(isValidFourDigitPin(pin)) { "PIN must be 4 digits" }
        val saltHex = if (!saltHexOverride.isNullOrBlank()) {
            saltHexOverride.lowercase(Locale.US)
        } else {
            val salt = ByteArray(16)
            secureRng.nextBytes(salt)
            bytesToHexLower(salt)
        }
        return PIN_HASH_PREFIX_V2 + saltHex + "$" + sha256PinHex(saltHex, pin)
    }

    fun hashPin(pin: String, saltHexOverride: String? = null, iterations: Int = PIN_PBKDF2_ITERATIONS): String {
        require(isValidFourDigitPin(pin)) { "PIN must be 4 digits" }
        require(iterations in PIN_PBKDF2_MIN_ITERATIONS..PIN_PBKDF2_MAX_ITERATIONS) { "Invalid PBKDF2 iterations" }
        val saltHex = if (!saltHexOverride.isNullOrBlank()) {
            saltHexOverride.lowercase(Locale.US)
        } else {
            val salt = ByteArray(16)
            secureRng.nextBytes(salt)
            bytesToHexLower(salt)
        }
        return PIN_HASH_PREFIX_V3 + iterations + "$" + saltHex + "$" + pbkdf2PinHex(saltHex, pin, iterations)
    }

    fun verifyPinToken(enteredPin: String, storedToken: String): Boolean {
        if (enteredPin.isEmpty() || storedToken.isBlank()) return false
        return when {
            isV3HashedPinToken(storedToken) -> {
                if (!isValidFourDigitPin(enteredPin)) return false
                val parts = storedToken.split("$")
                val iters = parts[1].toIntOrNull() ?: return false
                val saltHex = parts[2]
                val expectedHex = parts[3]
                try {
                    constantTimeEquals(pbkdf2PinHex(saltHex, enteredPin, iters), expectedHex)
                } catch (_: Exception) {
                    false
                }
            }
            isV2HashedPinToken(storedToken) -> {
                if (!isValidFourDigitPin(enteredPin)) return false
                val parts = storedToken.split("$")
                val saltHex = parts[1]
                val expectedHex = parts[2]
                constantTimeEquals(sha256PinHex(saltHex, enteredPin), expectedHex)
            }
            else -> {
                // Legacy plaintext fallback (migrated on first read by AppPrefs.getPin)
                constantTimeEquals(enteredPin, storedToken)
            }
        }
    }

    fun nextPinLockoutState(currentFailedAttempts: Int, matched: Boolean, nowMs: Long): PinLockoutState {
        if (matched) return PinLockoutState(failedAttempts = 0, lockoutUntilMs = 0L)
        val nextAttempts = currentFailedAttempts.coerceAtLeast(0) + 1
        val lockMs = when {
            nextAttempts >= 15 -> 300_000L // 5 min cap
            nextAttempts >= 10 -> 120_000L // 2 min
            nextAttempts >= 5 -> 30_000L   // 30 sec
            else -> 0L
        }
        return PinLockoutState(
            failedAttempts = nextAttempts,
            lockoutUntilMs = if (lockMs > 0L) nowMs + lockMs else 0L
        )
    }

    fun remainingPinLockoutSeconds(nowMs: Long, lockoutUntilMs: Long): Long {
        if (lockoutUntilMs <= nowMs) return 0L
        return ((lockoutUntilMs - nowMs) + 999L) / 1000L
    }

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
    private val billLineListType = object : TypeToken<List<BillLine>>() {}.type
    private val godownMapType = object : TypeToken<MutableMap<String, Double>>() {}.type
    private val prodUsedListType = object : TypeToken<List<ProdUsedItem>>() {}.type
    private val bomMatListType = object : TypeToken<List<com.salab.accounting.ui.BomMaterial>>() {}.type
    private val bomExtraListType = object : TypeToken<List<com.salab.accounting.ui.BomExtraCost>>() {}.type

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

    /**
     * Counts all references to a bank account across transactions, cheques, BOM formulas,
     * and production snapshots so Delete Bank can warn users accurately before deleting.
     */
    fun countBankReferences(
        bankName: String,
        txns: List<TxnEntity>,
        cheques: List<ChequeEntity> = emptyList(),
        boms: List<BomEntity> = emptyList(),
        productions: List<ProductionEntity> = emptyList()
    ): BankRefCounts {
        val target = bankName.trim()
        if (target.isEmpty()) return BankRefCounts()
        var direct = 0
        var other = 0
        txns.forEach { t ->
            when {
                t.type == "Bank Adjust" && t.bankName.trim().equals(target, ignoreCase = true) -> direct++
                t.type == "Bank Transfer" && parseBankTransferLink(t)?.let { (f, to) ->
                    f.trim().equals(target, ignoreCase = true) || to.trim().equals(target, ignoreCase = true)
                } == true -> direct++
                t.payMode == "Bank / UPI" && t.bankName.trim().equals(target, ignoreCase = true) -> other++
                t.payMode == "Split" -> {
                    val sp = parseSplitPayment(t.note)
                    if (sp != null && sp.bankAmt > 0.005 && sp.bankName.trim().equals(target, ignoreCase = true)) {
                        other++
                    }
                }
            }
        }
        val chqCnt = cheques.count { it.bankName.trim().equals(target, ignoreCase = true) }
        val bomCnt = boms.count { b ->
            com.salab.accounting.ui.parseBomExtras(b.extraListJson).any { ex ->
                ex.bankName?.trim().equals(target, ignoreCase = true)
            }
        }
        val prodCnt = productions.count { p ->
            parseProdBankName(p).trim().equals(target, ignoreCase = true) ||
                parseProdExtrasSnapshot(p).any { ex -> ex.bankName?.trim().equals(target, ignoreCase = true) }
        }
        return BankRefCounts(
            directAdjustTransferCount = direct,
            otherTxnCount = other,
            chequeCount = chqCnt,
            bomCount = bomCnt,
            productionCount = prodCnt
        )
    }

    fun findLinkedChequeTxns(txns: List<TxnEntity>, chequeId: Long): List<TxnEntity> =
        if (chequeId == 0L) emptyList() else txns.filter { parseChequeId(it.note) == chequeId }

    fun findLinkedLoanTxns(txns: List<TxnEntity>, loanId: Long): List<TxnEntity> =
        if (loanId == 0L) emptyList() else txns.filter { parseLoanId(it.note) == loanId }

    fun findLinkedAssetPurchaseTxns(txns: List<TxnEntity>, assetId: Long): List<TxnEntity> =
        if (assetId == 0L) emptyList() else txns.filter {
            val l = parseAssetLink(it.note)
            l != null && l.assetId == assetId && l.op == "PURCH"
        }

    // ---------- SAFE BASE64 TAG HELPERS ----------

    private const val B64_URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private fun pureUrlB64Encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_URL_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(B64_URL_ALPHABET[(triple ushr 12) and 0x3F])
            sb.append(if (has1) B64_URL_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (has2) B64_URL_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun b64CharVal(c: Char): Int = when (c) {
        in 'A'..'Z' -> c.code - 'A'.code
        in 'a'..'z' -> c.code - 'a'.code + 26
        in '0'..'9' -> c.code - '0'.code + 52
        '-', '+' -> 62
        '_', '/' -> 63
        else -> -1
    }

    private fun pureUrlB64Decode(enc: String): ByteArray {
        val clean = enc.filterNot { it == '\r' || it == '\n' || it == ' ' || it == '\t' }
        if (clean.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val c0 = clean[i]
            if (c0 == '=') break
            val v0 = b64CharVal(c0)
            if (v0 < 0 || i + 1 >= clean.length) throw IllegalArgumentException("Invalid base64")
            val c1 = clean[i + 1]
            val v1 = b64CharVal(c1)
            if (v1 < 0) throw IllegalArgumentException("Invalid base64")
            val has2 = i + 2 < clean.length && clean[i + 2] != '='
            val has3 = i + 3 < clean.length && clean[i + 3] != '='
            val v2 = if (has2) b64CharVal(clean[i + 2]) else 0
            val v3 = if (has3) b64CharVal(clean[i + 3]) else 0
            if (v2 < 0 || v3 < 0) throw IllegalArgumentException("Invalid base64")
            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (has2) out.add(((triple ushr 8) and 0xFF).toByte())
            if (has3) out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    fun b64Enc(raw: String): String =
        pureUrlB64Encode(raw.toByteArray(Charsets.UTF_8))

    fun b64Dec(enc: String): String = try {
        String(pureUrlB64Decode(enc), Charsets.UTF_8)
    } catch (_: Exception) { enc }

    fun encodeTag(existingNote: String, key: String, value: String): String {
        val cleaned = existingNote.replace(Regex("\\[$key:[^\\]]*]"), "").trim()
        return "$cleaned [$key:$value]".trim()
    }

    fun stripInternalTags(note: String): String = note
        .replace(Regex("\\[(CHQ_ID|LOAN_ID|LOAN_PRIN|LOAN_INT|ASSET_ID|ASSET_OP|ASSET_BV|ASSET_SNAP|GDN|GDN_XFER|STK_ADJ|OP_ADJ|XFER|DIR|BXFER|SPLIT_PAY|CONV_FROM|CONV_TO|PGSTIN|USED|MFG_OH|PROD_ID|VAR|PAY|BANK|MATS|EX|BNAME|PONO|PODT|TIME|RCM|AF1|AF2|ECL|PDISC|TXNTX|TCS|TDS|BILL_ALLOC):[^\\]]*]"), "")
        .replace(Regex("\\s{2,}"), " ")
        .trim()

    private fun readTag(note: String, key: String): String? =
        Regex("\\[$key:([^\\]]*)]").find(note)?.groupValues?.get(1)?.trim()


    // ---------- MOVING WEIGHTED AVERAGE COSTING (IND AS 2 / AS 2, TALLY/BUSY STYLE) ----------
    data class LiveRmRate(
        val latestRate: Double,
        val weightedAvgRate: Double,
        val cumulativeAvgRate: Double = weightedAvgRate,
        val onHandQty: Double = 0.0,
        val onHandValue: Double = 0.0,
        val hasCostHistory: Boolean = false
    )

    private data class StockCostEvent(
        val date: String,
        val priority: Int, // 1 = Purchase inward, 2 = Production FG / Sale Return inward, 3 = Issues/Returns/Adj
        val seqId: Long,
        val kind: String,  // PURCH, PROD_FG, SALE_RET, PURCH_RET, PROD_RM, SALE, STK_ADJ
        val qty: Double,   // magnitude for all except STK_ADJ (signed)
        val totalValue: Double = 0.0,
        val unitRateHint: Double = 0.0
    )

    fun computeRawMaterialCostRates(
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        productions: List<ProductionEntity> = emptyList(),
        openingRates: Map<Long, Double> = emptyMap(),
        boms: List<BomEntity> = emptyList()
    ): Map<Long, LiveRmRate> {
        if (items.isEmpty()) return emptyMap()
        val itemIdsSet = items.map { it.id }.toHashSet()
        val bomById = if (boms.isNotEmpty()) boms.associateBy { it.id } else emptyMap()
        val eventsByItem = mutableMapOf<Long, MutableList<StockCostEvent>>()
        val netDeltaByItem = mutableMapOf<Long, Double>()
        val latestPurchaseRate = mutableMapOf<Long, Double>()
        val latestPurchaseKey = mutableMapOf<Long, Pair<String, Long>>()
        val cumQtyMap = mutableMapOf<Long, Double>()
        val cumValMap = mutableMapOf<Long, Double>()
        val hasCostHistorySet = mutableSetOf<Long>()

        fun addEv(itemId: Long, ev: StockCostEvent, signedQtyDelta: Double) {
            if (itemId !in itemIdsSet) return
            eventsByItem.getOrPut(itemId) { mutableListOf() }.add(ev)
            netDeltaByItem[itemId] = (netDeltaByItem[itemId] ?: 0.0) + signedQtyDelta
        }

        txns.forEach { t ->
            val dt = t.date.trim().take(10)
            when (t.type) {
                "Purchase" -> {
                    val bd = effectiveBillTaxBreakdown(t)
                    safeParseBillLines(t.itemsJson).forEach { l ->
                        if (l.itemId !in itemIdsSet) return@forEach
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val freeBase = l.freeQty.coerceAtLeast(0.0) * unitFactor
                        val inQty = qBase + freeBase
                        if (inQty <= 0.0001) return@forEach
                        val effTaxable = if (l.taxable > 0.0) l.taxable * bd.discFactor else (l.rate * qBase * bd.discFactor)
                        val unitRate = if (inQty > 0.0001) round2(effTaxable / inQty) else 0.0
                        if (unitRate > 0.0) {
                            val prevKey = latestPurchaseKey[l.itemId]
                            if (prevKey == null || dt > prevKey.first || (dt == prevKey.first && t.id >= prevKey.second)) {
                                latestPurchaseKey[l.itemId] = dt to t.id
                                latestPurchaseRate[l.itemId] = unitRate
                            }
                            cumQtyMap[l.itemId] = (cumQtyMap[l.itemId] ?: 0.0) + inQty
                            cumValMap[l.itemId] = (cumValMap[l.itemId] ?: 0.0) + effTaxable
                            hasCostHistorySet.add(l.itemId)
                        }
                        addEv(
                            l.itemId,
                            StockCostEvent(dt, 1, t.id, "PURCH", inQty, effTaxable.coerceAtLeast(0.0), unitRate),
                            inQty
                        )
                    }
                }
                "Purchase Return" -> {
                    val bd = effectiveBillTaxBreakdown(t)
                    safeParseBillLines(t.itemsJson).forEach { l ->
                        if (l.itemId !in itemIdsSet) return@forEach
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val outQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                        if (outQty <= 0.0001) return@forEach
                        val effTaxable = if (l.taxable > 0.0) l.taxable * bd.discFactor else (l.rate * qBase * bd.discFactor)
                        addEv(
                            l.itemId,
                            StockCostEvent(dt, 3, t.id, "PURCH_RET", outQty, effTaxable.coerceAtLeast(0.0)),
                            -outQty
                        )
                    }
                }
                "Sale Return" -> {
                    safeParseBillLines(t.itemsJson).forEach { l ->
                        if (l.itemId !in itemIdsSet) return@forEach
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val inQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                        if (inQty <= 0.0001) return@forEach
                        addEv(
                            l.itemId,
                            StockCostEvent(dt, 2, t.id, "SALE_RET", inQty),
                            inQty
                        )
                    }
                }
                "Sale", "Delivery Challan" -> {
                    safeParseBillLines(t.itemsJson).forEach { l ->
                        if (l.itemId !in itemIdsSet) return@forEach
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val outQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                        if (outQty <= 0.0001) return@forEach
                        addEv(
                            l.itemId,
                            StockCostEvent(dt, 3, t.id, "SALE", outQty),
                            -outQty
                        )
                    }
                }
                "Stock Adjust" -> {
                    parseStockAdjLink(t.note)?.let { adj ->
                        if (adj.itemId in itemIdsSet && kotlin.math.abs(adj.signedDelta) > 0.0001) {
                            addEv(
                                adj.itemId,
                                StockCostEvent(dt, 3, t.id, "STK_ADJ", adj.signedDelta),
                                adj.signedDelta
                            )
                        }
                    }
                }
            }
        }

        productions.forEach { p ->
            val dt = p.date.trim().take(10)
            if (p.fgId in itemIdsSet && p.qtyProduced > 0.0001) {
                if (p.totalCost > 0.0) hasCostHistorySet.add(p.fgId)
                addEv(
                    p.fgId,
                    StockCostEvent(dt, 2, p.id, "PROD_FG", p.qtyProduced, p.totalCost.coerceAtLeast(0.0)),
                    p.qtyProduced
                )
            }
            val usedRms = parseProdUsedList(p.note).filter { !it.isFg && it.itemId in itemIdsSet && it.qty > 0.0001 }
            if (usedRms.isNotEmpty()) {
                usedRms.forEach { rm ->
                    addEv(rm.itemId, StockCostEvent(dt, 3, p.id, "PROD_RM", rm.qty), -rm.qty)
                }
            } else {
                val legacyBom = bomById[p.bomId]
                if (legacyBom != null && legacyBom.outQty > 0.0 && p.qtyProduced > 0.0) {
                    val factor = p.qtyProduced / legacyBom.outQty
                    com.salab.accounting.ui.parseBomMaterials(legacyBom.materialsJson)
                        .filter { it.itemId in itemIdsSet && it.qty > 0.0 }
                        .forEach { m ->
                            val q = m.qty * factor
                            addEv(m.itemId, StockCostEvent(dt, 3, p.id, "PROD_RM", q), -q)
                        }
                }
            }
        }

        val out = mutableMapOf<Long, LiveRmRate>()
        items.forEach { itm ->
            val fallback = itm.purchRate.coerceAtLeast(0.0)
            val evs = eventsByItem[itm.id]?.sortedWith(
                compareBy<StockCostEvent> { it.date }
                    .thenBy { it.priority }
                    .thenBy { it.seqId }
            ) ?: emptyList()

            val netMove = netDeltaByItem[itm.id] ?: 0.0
            val openingQty = (itm.stock - netMove).takeIf { it > 0.0001 } ?: 0.0
            val opRate = openingRates[itm.id]?.takeIf { it > 0.0 } ?: fallback

            var poolQty = openingQty
            var poolVal = openingQty * opRate
            var lastAvg = if (opRate > 0.0) opRate else fallback

            evs.forEach { ev ->
                when (ev.kind) {
                    "PURCH" -> {
                        if (ev.totalValue > 0.0) {
                            poolQty += ev.qty
                            poolVal += ev.totalValue
                            if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                        } else if (ev.qty > 0.0) {
                            poolQty += ev.qty
                            poolVal += ev.qty * lastAvg
                        }
                    }
                    "PROD_FG" -> {
                        if (ev.totalValue > 0.0) {
                            poolQty += ev.qty
                            poolVal += ev.totalValue
                            if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                        } else {
                            poolQty += ev.qty
                            poolVal += ev.qty * lastAvg
                        }
                    }
                    "SALE_RET" -> {
                        val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                        poolQty += ev.qty
                        poolVal += ev.qty * r
                        if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                    }
                    "PURCH_RET" -> {
                        if (poolQty - ev.qty <= 0.0001) {
                            poolQty = 0.0
                            poolVal = 0.0
                        } else if (ev.totalValue > 0.0 && ev.totalValue < poolVal - 0.01) {
                            poolQty -= ev.qty
                            poolVal -= ev.totalValue
                            lastAvg = poolVal / poolQty
                        } else {
                            val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                            poolQty -= ev.qty
                            poolVal = (poolVal - ev.qty * r).coerceAtLeast(0.0)
                            lastAvg = r
                        }
                    }
                    "SALE", "PROD_RM" -> {
                        if (poolQty - ev.qty <= 0.0001) {
                            poolQty = 0.0
                            poolVal = 0.0
                        } else {
                            val r = poolVal / poolQty
                            poolQty -= ev.qty
                            poolVal = (poolVal - ev.qty * r).coerceAtLeast(0.0)
                            lastAvg = r
                        }
                    }
                    "STK_ADJ" -> {
                        if (ev.qty > 0.0) {
                            val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                            poolQty += ev.qty
                            poolVal += ev.qty * r
                            if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                        } else {
                            val outQ = -ev.qty
                            if (poolQty - outQ <= 0.0001) {
                                poolQty = 0.0
                                poolVal = 0.0
                            } else {
                                val r = poolVal / poolQty
                                poolQty -= outQ
                                poolVal = (poolVal - outQ * r).coerceAtLeast(0.0)
                                lastAvg = r
                            }
                        }
                    }
                }
            }

            val latest = latestPurchaseRate[itm.id] ?: (if (lastAvg > 0.0) round2(lastAvg) else fallback)
            val movingAvg = when {
                poolQty > 0.0001 -> round2(poolVal / poolQty)
                lastAvg > 0.0 -> round2(lastAvg)
                else -> latest
            }
            val cQ = cumQtyMap[itm.id] ?: 0.0
            val cV = cumValMap[itm.id] ?: 0.0
            val cumAvg = if (cQ > 0.0001) round2(cV / cQ) else movingAvg
            out[itm.id] = LiveRmRate(
                latestRate = latest,
                weightedAvgRate = movingAvg,
                cumulativeAvgRate = cumAvg,
                onHandQty = round2(poolQty.coerceAtLeast(0.0)),
                onHandValue = round2(poolVal.coerceAtLeast(0.0)),
                hasCostHistory = itm.id in hasCostHistorySet
            )
        }
        return out
    }

    fun resolveLiveRmRate(
        itemId: Long,
        fallbackRate: Double,
        mode: String,
        rateMap: Map<Long, LiveRmRate>
    ): Double {
        val r = rateMap[itemId] ?: return fallbackRate
        val picked = if (mode.equals("WEIGHTED_AVG", true)) r.weightedAvgRate else r.latestRate
        return if (picked > 0.0) picked else fallbackRate
    }

    // ---------- BILL-BY-BILL PAYMENT TRACKING & 30/60/90 AGEING ----------
    data class BillAllocation(val txnId: Long, val amount: Double)

    data class PendingBillRow(
        val txn: TxnEntity,
        val originalDue: Double,
        val allocatedPaid: Double,
        val remainingDue: Double,
        val ageDays: Long
    )

    fun encodeBillAllocTag(allocs: Map<Long, Double>): String {
        val parts = allocs.entries
            .filter { it.key > 0L && it.value > 0.005 }
            .map { "${it.key}=${"%.2f".format(Locale.US, round2(it.value))}" }
        return if (parts.isEmpty()) "" else "[BILL_ALLOC:${parts.joinToString(",")}]"
    }

    fun parseBillAllocTag(note: String): List<BillAllocation> {
        val raw = readTag(note, "BILL_ALLOC") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { entry ->
            val kv = entry.trim().split("=")
            if (kv.size != 2) return@mapNotNull null
            val tid = kv[0].trim().toLongOrNull() ?: return@mapNotNull null
            val amt = parseFiniteDoubleOrNull(kv[1]) ?: return@mapNotNull null
            if (tid > 0L && amt > 0.0) BillAllocation(tid, round2(amt)) else null
        }
    }

    fun daysBetweenIso(fromIso: String, toIso: String): Long {
        return try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val d1 = sdf.parse(fromIso.take(10)) ?: return 0L
            val d2 = sdf.parse(toIso.take(10)) ?: return 0L
            ((d2.time - d1.time) / 86_400_000L).coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun computePendingBills(
        partyId: Long,
        isReceivable: Boolean,
        txns: List<TxnEntity>,
        asOnIso: String
    ): List<PendingBillRow> {
        val billType = if (isReceivable) "Sale" else "Purchase"
        val payType = if (isReceivable) "Payment-In" else "Payment-Out"
        val retType = if (isReceivable) "Sale Return" else "Purchase Return"
        val partyTxns = txns.filter { it.partyId == partyId }

        val bills = partyTxns
            .filter { it.type == billType && it.balDue > 0.005 }
            .sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
        if (bills.isEmpty()) return emptyList()

        val remainingById = linkedMapOf<Long, Double>()
        val paidById = linkedMapOf<Long, Double>()
        bills.forEach { b ->
            remainingById[b.id] = round2(b.balDue)
            paidById[b.id] = 0.0
        }

        // 1. Apply explicit [BILL_ALLOC:...] allocations from Payment txns
        var unallocatedCredit = 0.0
        partyTxns.filter { it.type == payType }.forEach { p ->
            val pDisc = readTag(p.note, "PDISC")?.let { parseFiniteDoubleOrNull(it) }?.coerceAtLeast(0.0) ?: 0.0
            val payTotal = round2(p.total + pDisc)
            val allocs = parseBillAllocTag(p.note)
            if (allocs.isNotEmpty()) {
                var used = 0.0
                allocs.forEach { a ->
                    val rem = remainingById[a.txnId] ?: 0.0
                    if (rem > 0.005) {
                        val take = minOf(rem, a.amount)
                        remainingById[a.txnId] = round2(rem - take)
                        paidById[a.txnId] = round2((paidById[a.txnId] ?: 0.0) + take)
                        used += take
                    }
                }
                val leftover = round2(payTotal - used)
                if (leftover > 0.005) unallocatedCredit = round2(unallocatedCredit + leftover)
            } else {
                unallocatedCredit = round2(unallocatedCredit + payTotal)
            }
        }

        // Include credit from Returns (balDue portion) in FIFO pool
        partyTxns.filter { it.type == retType && it.balDue > 0.005 }.forEach { r ->
            unallocatedCredit = round2(unallocatedCredit + r.balDue)
        }

        // 2. Apply unallocated payments/returns FIFO (oldest bill first)
        if (unallocatedCredit > 0.005) {
            for (b in bills) {
                if (unallocatedCredit <= 0.005) break
                val rem = remainingById[b.id] ?: 0.0
                if (rem > 0.005) {
                    val take = minOf(rem, unallocatedCredit)
                    remainingById[b.id] = round2(rem - take)
                    paidById[b.id] = round2((paidById[b.id] ?: 0.0) + take)
                    unallocatedCredit = round2(unallocatedCredit - take)
                }
            }
        }

        return bills.mapNotNull { b ->
            val rem = round2(remainingById[b.id] ?: 0.0)
            if (rem <= 0.005) null
            else PendingBillRow(
                txn = b,
                originalDue = round2(b.balDue),
                allocatedPaid = round2(paidById[b.id] ?: 0.0),
                remainingDue = rem,
                ageDays = daysBetweenIso(b.date, asOnIso)
            )
        }
    }

    fun parseChequeId(note: String): Long = readTag(note, "CHQ_ID")?.toLongOrNull() ?: 0L
    fun parseLoanId(note: String): Long = readTag(note, "LOAN_ID")?.toLongOrNull() ?: 0L

    fun parseLoanEmiSplit(t: TxnEntity): LoanEmiSplit {
        val lid = parseLoanId(t.note)
        val prin = readTag(t.note, "LOAN_PRIN")?.let { parseFiniteDoubleOrNull(it) }
        val intr = readTag(t.note, "LOAN_INT")?.let { parseFiniteDoubleOrNull(it) }
        if (prin != null || intr != null) {
            return LoanEmiSplit(lid, prin ?: 0.0, intr ?: 0.0)
        }
        // Legacy Phase 16 Expense row titled "Loan EMI: ..." has no split tag -> treat as principal so P&L isn't double-counted
        return LoanEmiSplit(lid, t.total, 0.0)
    }

    fun isLegacyLoanEmiExpense(t: TxnEntity): Boolean =
        t.type == "Expense" && t.partyName.startsWith("Loan EMI:", ignoreCase = true)

    fun isLoanEmiTxn(t: TxnEntity): Boolean =
        t.type == "Loan EMI" || isLegacyLoanEmiExpense(t)

    fun matchesLoanStatementTxn(t: TxnEntity, loan: LoanEntity): Boolean {
        if (t.type != "Loan EMI" && t.type != "Loan Receipt" && !isLegacyLoanEmiExpense(t)) return false
        val lid = parseLoanId(t.note)
        return if (lid > 0L) lid == loan.id else (loan.title.isNotBlank() && t.partyName.contains(loan.title, ignoreCase = true))
    }

    fun parseAssetLink(note: String): AssetTxnLink? {
        val aid = readTag(note, "ASSET_ID")?.toLongOrNull() ?: return null
        val op = readTag(note, "ASSET_OP") ?: ""
        val bv = readTag(note, "ASSET_BV")?.let { parseFiniteDoubleOrNull(it) } ?: 0.0
        return AssetTxnLink(aid, op, bv)
    }

    fun encodeGodownXferTag(itemId: Long, fromG: String, toG: String, qty: Double): String =
        "[GDN_XFER:$itemId:${b64Enc(fromG)}:${b64Enc(toG)}:$qty]"

    fun parseGodownXferLink(note: String): GodownXferLink? {
        val raw = readTag(note, "GDN_XFER") ?: return null
        val p = raw.split(":")
        if (p.size != 4) return null
        val iid = p[0].toLongOrNull() ?: return null
        val q = parseFiniteDoubleOrNull(p[3]) ?: return null
        return GodownXferLink(iid, b64Dec(p[1]), b64Dec(p[2]), q)
    }

    fun encodeStockAdjTag(itemId: Long, variantName: String, signedDelta: Double): String =
        "[STK_ADJ:$itemId:${b64Enc(variantName)}:$signedDelta]"

    fun parseStockAdjLink(note: String): StockAdjLink? {
        val raw = readTag(note, "STK_ADJ") ?: return null
        val p = raw.split(":")
        if (p.size != 3) return null
        val iid = p[0].toLongOrNull() ?: return null
        val d = parseFiniteDoubleOrNull(p[2]) ?: return null
        return StockAdjLink(iid, b64Dec(p[1]), d)
    }

    fun encodeOpeningAdjTag(signedDelta: Double): String = "[OP_ADJ:$signedDelta]"

    fun parseOpeningAdjDelta(note: String): Double? = readTag(note, "OP_ADJ")?.let { parseFiniteDoubleOrNull(it) }

    fun syncOpeningAdjTag(note: String, newAbsTotal: Double): String {
        val oldSigned = parseOpeningAdjDelta(note) ?: 0.0
        val newSigned = if (oldSigned < 0.0) -abs(newAbsTotal) else abs(newAbsTotal)
        return encodeTag(note, "OP_ADJ", newSigned.toString())
    }

    /**
     * Remaps all internal entity-ID tags embedded in TxnEntity.note during backup restore / FY archive clone.
     */
    fun remapBillAllocTag(rawNote: String, txnIdMap: Map<Long, Long>): String {
        if (!rawNote.contains("[BILL_ALLOC:") || txnIdMap.isEmpty()) return rawNote
        val allocs = parseBillAllocTag(rawNote)
        val cleaned = rawNote
            .replace(Regex("\\[BILL_ALLOC:[^\\]]*]"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        if (allocs.isEmpty()) return cleaned
        val mapped = linkedMapOf<Long, Double>()
        allocs.forEach { a ->
            val newId = txnIdMap[a.txnId] ?: return@forEach
            if (newId > 0L && a.amount > 0.005) {
                mapped[newId] = round2((mapped[newId] ?: 0.0) + a.amount)
            }
        }
        val tag = encodeBillAllocTag(mapped)
        return if (tag.isBlank()) cleaned else listOf(cleaned, tag).filter { it.isNotBlank() }.joinToString(" ")
    }

    fun remapTxnNoteTags(
        rawNote: String,
        partyIdMap: Map<Long, Long>,
        itemIdMap: Map<Long, Long>,
        chequeIdMap: Map<Long, Long>,
        loanIdMap: Map<Long, Long>,
        assetIdMap: Map<Long, Long>,
        prodIdMap: Map<Long, Long>,
        txnIdMap: Map<Long, Long> = emptyMap()
    ): String {
        if (!rawNote.contains("[")) return rawNote
        var n = rawNote
        readTag(n, "CHQ_ID")?.toLongOrNull()?.let { oldId ->
            chequeIdMap[oldId]?.let { n = encodeTag(n, "CHQ_ID", it.toString()) }
        }
        readTag(n, "LOAN_ID")?.toLongOrNull()?.let { oldId ->
            loanIdMap[oldId]?.let { n = encodeTag(n, "LOAN_ID", it.toString()) }
        }
        readTag(n, "ASSET_ID")?.toLongOrNull()?.let { oldId ->
            assetIdMap[oldId]?.let { n = encodeTag(n, "ASSET_ID", it.toString()) }
        }
        parseAssetSnap(n)?.let { snap ->
            val remappedId = assetIdMap[snap.id]
            if (remappedId != null) {
                n = encodeTag(n, "ASSET_SNAP", b64Enc(gson.toJson(snap.copy(id = remappedId))))
            }
        }
        readTag(n, "PROD_ID")?.toLongOrNull()?.let { oldId ->
            prodIdMap[oldId]?.let { n = encodeTag(n, "PROD_ID", it.toString()) }
        }
        parsePartyXferLink(n)?.let { x ->
            val nf = partyIdMap[x.fromPartyId] ?: x.fromPartyId
            val nt = partyIdMap[x.toPartyId] ?: x.toPartyId
            n = encodeTag(n, "XFER", "$nf:$nt")
        }
        parseStockAdjLink(n)?.let { sa ->
            val ni = itemIdMap[sa.itemId] ?: sa.itemId
            n = encodeTag(n, "STK_ADJ", "$ni:${b64Enc(sa.variantName)}:${sa.signedDelta}")
        }
        parseGodownXferLink(n)?.let { gx ->
            val ni = itemIdMap[gx.itemId] ?: gx.itemId
            n = encodeTag(n, "GDN_XFER", "$ni:${b64Enc(gx.fromGodown)}:${b64Enc(gx.toGodown)}:${gx.qty}")
        }
        if (txnIdMap.isNotEmpty()) {
            n = remapBillAllocTag(n, txnIdMap)
        }
        return n
    }

    /**
     * Remaps item IDs inside ProductionEntity.note ([USED] and [MATS] base64 JSON snapshots).
     */
    fun remapProdNoteTags(rawNote: String, itemIdMap: Map<Long, Long>): String {
        if (!rawNote.contains("[")) return rawNote
        var n = rawNote
        readTag(n, "USED")?.let { raw ->
            try {
                val list = gson.fromJson<List<ProdUsedItem>>(b64Dec(raw), prodUsedListType) ?: emptyList()
                val remapped = list.map { u -> u.copy(itemId = itemIdMap[u.itemId] ?: u.itemId) }
                n = encodeTag(n, "USED", b64Enc(gson.toJson(remapped)))
            } catch (_: Exception) {}
        }
        readTag(n, "MATS")?.let { raw ->
            try {
                val list = gson.fromJson<List<com.salab.accounting.ui.BomMaterial>>(b64Dec(raw), bomMatListType) ?: emptyList()
                val remapped = list.map { m -> m.copy(itemId = itemIdMap[m.itemId] ?: m.itemId) }
                n = encodeTag(n, "MATS", b64Enc(gson.toJson(remapped)))
            } catch (_: Exception) {}
        }
        return n
    }

    fun encodeAdjustDirTag(note: String, isAdd: Boolean): String =
        encodeTag(note, "DIR", if (isAdd) "+" else "-")

    fun isNegativeAdjust(t: TxnEntity): Boolean = when (readTag(t.note, "DIR")) {
        "-" -> true
        "+" -> false
        else -> t.partyName.contains("(-)") || t.note.startsWith("[-]")
    }

    fun encodeBankTransferTag(fromLabel: String, toLabel: String): String =
        "[BXFER:${b64Enc(fromLabel.trim())}:${b64Enc(toLabel.trim())}]"

    fun parseBankTransferLink(t: TxnEntity): Pair<String, String>? {
        val raw = readTag(t.note, "BXFER")
        if (raw != null) {
            val parts = raw.split(":")
            if (parts.size == 2) {
                return b64Dec(parts[0]).trim() to b64Dec(parts[1]).trim()
            }
        }
        val legacy = t.partyName.split(" → ")
        return if (legacy.size == 2) legacy[0].trim() to legacy[1].trim() else null
    }

    fun encodeSplitPayTag(cashAmt: Double, bankAmt: Double, bankName: String): String =
        "[SPLIT_PAY:${"%.2f".format(Locale.US, round2(cashAmt.coerceAtLeast(0.0)))}:${"%.2f".format(Locale.US, round2(bankAmt.coerceAtLeast(0.0)))}:${b64Enc(bankName.trim())}]"

    fun parseSplitPayment(note: String): SplitPayment? {
        val raw = readTag(note, "SPLIT_PAY") ?: return null
        val parts = raw.split(":")
        if (parts.size < 2) return null
        val cAmt = parseFiniteDoubleOrNull(parts[0]) ?: return null
        val bAmt = parseFiniteDoubleOrNull(parts[1]) ?: return null
        val bName = if (parts.size >= 3 && parts[2].isNotBlank()) b64Dec(parts[2]).trim() else ""
        return SplitPayment(round2(cAmt.coerceAtLeast(0.0)), round2(bAmt.coerceAtLeast(0.0)), bName)
    }

    private fun fmtCompactAmt(v: Double): String {
        val c = round2(v)
        return if (c % 1.0 == 0.0) "%.0f".format(Locale.US, c) else "%.2f".format(Locale.US, c)
    }

    /**
     * Human-readable payment mode label for PDFs, receipts, thermal slips & WhatsApp summaries.
     * Expands Split payments into Cash + Bank/UPI breakup when [SPLIT_PAY] metadata is present.
     */
    fun formatPayModeDisplay(
        txn: TxnEntity,
        currencySymbol: String = "₹",
        includeBankName: Boolean = true
    ): String {
        val mode = txn.payMode.trim().ifBlank { "Cash" }
        return when (mode) {
            "Split" -> {
                val sp = parseSplitPayment(txn.note)
                if (sp != null && (sp.cashAmt > 0.005 || sp.bankAmt > 0.005)) {
                    val parts = mutableListOf<String>()
                    if (sp.cashAmt > 0.005) parts.add("Cash $currencySymbol${fmtCompactAmt(sp.cashAmt)}")
                    if (sp.bankAmt > 0.005) {
                        val bSuffix = if (includeBankName && sp.bankName.isNotBlank()) " ${sp.bankName}" else ""
                        parts.add("Bank $currencySymbol${fmtCompactAmt(sp.bankAmt)}$bSuffix")
                    }
                    "Split (${parts.joinToString(" + ")})"
                } else {
                    "Split"
                }
            }
            "Bank / UPI" -> {
                if (includeBankName && txn.bankName.isNotBlank()) "Bank / UPI (${txn.bankName.trim()})"
                else "Bank / UPI"
            }
            else -> mode
        }
    }

    fun encodeAssetSnapTag(asset: AssetEntity): String =
        "[ASSET_SNAP:${b64Enc(gson.toJson(asset))}]"

    fun parseAssetSnap(note: String, fallbackFirmId: Long = 0L): AssetEntity? {
        val raw = readTag(note, "ASSET_SNAP") ?: return null
        return try {
            val parsed = gson.fromJson(b64Dec(raw), AssetEntity::class.java) ?: return null
            if (fallbackFirmId != 0L) parsed.copy(firmId = fallbackFirmId) else parsed
        } catch (_: Exception) {
            null
        }
    }

    fun fyStartDateFromLabel(fyLabel: String): String {
        val m = Regex("(\\d{2,4})\\s*[-/]\\s*(\\d{2,4})").find(fyLabel) ?: return ""
        val y1 = m.groupValues[1].toIntOrNull() ?: return ""
        val fullYr = if (y1 < 100) 2000 + y1 else y1
        return "$fullYr-04-01"
    }

    fun parseConvertedToRef(note: String): String? = readTag(note, "CONV_TO")
    fun parseConvertedFromRef(note: String): String? = readTag(note, "CONV_FROM")

    fun encodePartyGstinTag(note: String, gstin: String): String {
        val clean = normalizeGstin(gstin)
        return if (clean.isBlank()) {
            note.replace(Regex("\\[PGSTIN:[^\\]]*]"), "").replace(Regex("\\s{2,}"), " ").trim()
        } else {
            encodeTag(note, "PGSTIN", clean)
        }
    }

    fun parsePartyGstinTag(note: String): String =
        readTag(note, "PGSTIN")?.let { normalizeGstin(it) }.orEmpty()

    /**
     * Resolves a voucher's party GSTIN with deleted-party continuity:
     * 1) Live party matched by ID (reflects typo fixes / newly added GSTIN)
     * 2) Frozen [PGSTIN:...] snapshot stored on the voucher (survives party deletion)
     * 3) Legacy name match fallback when partyId is absent or missing without snapshot
     */
    fun resolvePartyGstinForTxn(
        t: TxnEntity,
        partyById: Map<Long, PartyEntity>,
        partyByNameLower: Map<String, PartyEntity> = emptyMap()
    ): String {
        val liveById = partyById[t.partyId]
        if (liveById != null) {
            val g = normalizeGstin(liveById.gstin)
            if (g.isNotBlank()) return g
        }
        val snap = parsePartyGstinTag(t.note)
        if (snap.isNotBlank()) return snap
        if (t.partyName.isNotBlank()) {
            val byName = partyByNameLower[t.partyName.trim().lowercase(Locale.US)]
            if (byName != null) {
                val gn = normalizeGstin(byName.gstin)
                if (gn.isNotBlank()) return gn
            }
        }
        return ""
    }

    fun encodePartyXferTag(fromId: Long, toId: Long): String = "[XFER:$fromId:$toId]"

    fun parsePartyXferLink(note: String): PartyXferLink? {
        val raw = readTag(note, "XFER") ?: return null
        val p = raw.split(":")
        if (p.size != 2) return null
        val f = p[0].toLongOrNull() ?: return null
        val t = p[1].toLongOrNull() ?: return null
        return PartyXferLink(f, t)
    }

    fun parseProdUsedList(note: String): List<ProdUsedItem> {
        val raw = readTag(note, "USED") ?: return emptyList()
        return try {
            gson.fromJson<List<ProdUsedItem>>(b64Dec(raw), prodUsedListType) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun encodeProdUsedNote(baseNote: String, used: List<ProdUsedItem>, extraOverhead: Double): String {
        val usedEnc = b64Enc(gson.toJson(used))
        var n = baseNote.trim()
        n = encodeTag(n, "USED", usedEnc)
        if (extraOverhead > 0.0) n = encodeTag(n, "MFG_OH", "%.2f".format(java.util.Locale.US, extraOverhead))
        return n
    }

    fun parseProdId(note: String): Long = readTag(note, "PROD_ID")?.toLongOrNull() ?: 0L

    fun parseProdVariant(p: ProductionEntity): String {
        readTag(p.note, "VAR")?.let { return b64Dec(it) }
        return parseProdUsedList(p.note).firstOrNull { it.isFg }?.variantName ?: ""
    }

    fun parseProdPayMode(p: ProductionEntity): String = readTag(p.note, "PAY") ?: "Cost Only"

    fun parseProdBankName(p: ProductionEntity): String =
        readTag(p.note, "BANK")?.let { b64Dec(it) } ?: ""

    fun parseProdMatsSnapshot(p: ProductionEntity): List<com.salab.accounting.ui.BomMaterial> {
        val raw = readTag(p.note, "MATS") ?: return emptyList()
        return try {
            gson.fromJson<List<com.salab.accounting.ui.BomMaterial>>(b64Dec(raw), bomMatListType) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun parseProdExtrasSnapshot(p: ProductionEntity): List<com.salab.accounting.ui.BomExtraCost> {
        val raw = readTag(p.note, "EX") ?: return emptyList()
        return try {
            gson.fromJson<List<com.salab.accounting.ui.BomExtraCost>>(b64Dec(raw), bomExtraListType) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    fun encodeProdFullNote(
        baseNote: String,
        used: List<ProdUsedItem>,
        extraOverhead: Double,
        variantName: String,
        payMode: String,
        bankName: String,
        matsUsedForBatch: List<com.salab.accounting.ui.BomMaterial>,
        extrasForBatch: List<com.salab.accounting.ui.BomExtraCost>
    ): String {
        var n = encodeProdUsedNote(baseNote, used, extraOverhead)
        if (variantName.isNotBlank()) n = encodeTag(n, "VAR", b64Enc(variantName))
        if (payMode.isNotBlank() && payMode != "Cost Only") n = encodeTag(n, "PAY", payMode)
        if (bankName.isNotBlank()) n = encodeTag(n, "BANK", b64Enc(bankName))
        if (matsUsedForBatch.isNotEmpty()) n = encodeTag(n, "MATS", b64Enc(gson.toJson(matsUsedForBatch)))
        if (extrasForBatch.isNotEmpty()) n = encodeTag(n, "EX", b64Enc(gson.toJson(extrasForBatch)))
        return n
    }

    fun parseProdOverhead(p: ProductionEntity): Double {
        return readTag(p.note, "MFG_OH")?.let { parseFiniteDoubleOrNull(it) } ?: 0.0
    }

    data class MfgOverheadPosting(
        val payMode: String,
        val bankName: String,
        val amount: Double,
        val items: List<com.salab.accounting.ui.BomExtraCost>
    )

    fun resolveExtraPayMode(ex: com.salab.accounting.ui.BomExtraCost, fallbackMode: String): String =
        when (ex.payMode?.trim()) {
            "Cash" -> "Cash"
            "Bank / UPI" -> "Bank / UPI"
            "Cost Only" -> "Cost Only"
            else -> when (fallbackMode.trim()) {
                "Cash" -> "Cash"
                "Bank / UPI" -> "Bank / UPI"
                else -> "Cost Only"
            }
        }

    fun resolveExtraBankName(
        ex: com.salab.accounting.ui.BomExtraCost,
        fallbackBank: String,
        fallbackMode: String
    ): String {
        if (resolveExtraPayMode(ex, fallbackMode) != "Bank / UPI") return ""
        val explicit = ex.bankName?.trim().orEmpty()
        return explicit.ifBlank { fallbackBank.trim() }
    }

    fun summarizeExtraPayMode(
        extras: List<com.salab.accounting.ui.BomExtraCost>,
        fallbackMode: String,
        fallbackBank: String
    ): Pair<String, String> {
        val active = extras.filter { it.amount > 0.009 }
        val cleanFallback = when (fallbackMode.trim()) {
            "Cash" -> "Cash"
            "Bank / UPI" -> "Bank / UPI"
            else -> "Cost Only"
        }
        val cleanFallbackBank = if (cleanFallback == "Bank / UPI") fallbackBank.trim() else ""
        if (active.isEmpty()) return cleanFallback to cleanFallbackBank
        val modes = active.map { resolveExtraPayMode(it, cleanFallback) }.distinct()
        if (modes.size > 1) return "Split" to ""
        val singleMode = modes.first()
        if (singleMode != "Bank / UPI") return singleMode to ""
        val banks = active.map { resolveExtraBankName(it, cleanFallbackBank, cleanFallback) }.distinct()
        return if (banks.size == 1) "Bank / UPI" to banks.first() else "Split" to ""
    }

    fun buildMfgOverheadPostings(
        extras: List<com.salab.accounting.ui.BomExtraCost>,
        fallbackMode: String,
        fallbackBank: String
    ): List<MfgOverheadPosting> {
        val cleanFallback = when (fallbackMode.trim()) {
            "Cash" -> "Cash"
            "Bank / UPI" -> "Bank / UPI"
            else -> "Cost Only"
        }
        val cleanFallbackBank = if (cleanFallback == "Bank / UPI") fallbackBank.trim() else ""
        val grouped = linkedMapOf<Pair<String, String>, MutableList<com.salab.accounting.ui.BomExtraCost>>()
        extras.filter { it.amount > 0.009 }.forEach { ex ->
            val m = resolveExtraPayMode(ex, cleanFallback)
            if (m == "Cash" || m == "Bank / UPI") {
                val b = resolveExtraBankName(ex, cleanFallbackBank, cleanFallback)
                grouped.getOrPut(m to b) { mutableListOf() }.add(ex)
            }
        }
        return grouped.entries.mapNotNull { (key, list) ->
            val amt = round2(list.sumOf { it.amount })
            if (amt > 0.009) MfgOverheadPosting(key.first, key.second, amt, list) else null
        }
    }

    /**
     * Formats production overhead payment mode/account breakup for History cards & slips.
     * Expands "Split" entries using the stored [EX:] snapshot (Cash + per-Bank + Cost Only).
     */
    fun formatProdOverheadBreakup(prod: ProductionEntity, currencySymbol: String = "₹"): String {
        val payM = parseProdPayMode(prod)
        val payBank = parseProdBankName(prod)
        if (payM == "Cost Only") return ""
        if (payM == "Split") {
            val extras = parseProdExtrasSnapshot(prod)
            if (extras.isEmpty()) return "Split"
            val postings = buildMfgOverheadPostings(extras, "Cost Only", payBank)
            val parts = mutableListOf<String>()
            postings.forEach { post ->
                if (post.payMode == "Cash") {
                    parts.add("Cash $currencySymbol${fmtCompactAmt(post.amount)}")
                } else {
                    val bLbl = if (post.bankName.isNotBlank()) " ${post.bankName}" else ""
                    parts.add("Bank$bLbl $currencySymbol${fmtCompactAmt(post.amount)}")
                }
            }
            val costOnlySum = extras
                .filter { it.amount > 0.009 && resolveExtraPayMode(it, "Cost Only") == "Cost Only" }
                .sumOf { it.amount }
            if (costOnlySum > 0.009) {
                parts.add("Unpaid $currencySymbol${fmtCompactAmt(costOnlySum)}")
            }
            return if (parts.isNotEmpty()) "Split (${parts.joinToString(" + ")})" else "Split"
        }
        return if (payM == "Bank / UPI" && payBank.isNotBlank()) "Bank: $payBank" else payM
    }

    fun computeItemBomMfgCost(
        item: ItemEntity,
        boms: List<BomEntity>,
        variantName: String = "",
        liveRmRates: Map<Long, LiveRmRate> = emptyMap()
    ): Double {
        val itemBoms = boms.filter { it.fgId == item.id }
        val chosen = if (variantName.isNotBlank()) {
            itemBoms.find { it.variantName.equals(variantName, true) }
                ?: itemBoms.find { it.variantName.isBlank() }
        } else {
            itemBoms.find { it.variantName.isBlank() } ?: itemBoms.firstOrNull()
        }
        if (chosen != null && chosen.outQty > 0.0) {
            val rmSum = com.salab.accounting.ui.parseBomMaterials(chosen.materialsJson).sumOf { m ->
                val rate = if (liveRmRates.isNotEmpty()) {
                    resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates)
                } else m.rate
                m.qty * rate
            }
            val exSum = com.salab.accounting.ui.parseBomExtras(chosen.extraListJson).sumOf { it.amount }
            return (rmSum + exSum) / chosen.outQty
        }
        return item.purchRate
    }

    fun safeParseBillLines(itemsJson: String): List<BillLine> {
        if (itemsJson.isBlank() || itemsJson == "[]") return emptyList()
        return try {
            gson.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    // ---------- NORMALIZATION & SINGLE-SOURCE MATH ----------

    fun normalizeTxn(txn: TxnEntity): TxnEntity {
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
    fun partyBalanceDelta(txn: TxnEntity): Double {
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

    fun partyDebitCreditOf(t: TxnEntity, partyId: Long, partyName: String): Pair<Double, Double> {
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

    fun txnTouchesParty(t: TxnEntity, party: PartyEntity): Boolean {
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

    fun cashImpactOf(t: TxnEntity): Double {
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
                "Split" -> parseSplitPayment(t.note)?.cashAmt ?: 0.0
                else -> 0.0
            }
            "Payment-In", "Other Income", "Loan Receipt", "Asset Sale" -> when (t.payMode) {
                "Cash" -> t.total
                "Split" -> parseSplitPayment(t.note)?.cashAmt ?: 0.0
                else -> 0.0
            }
            "Purchase" -> when (t.payMode) {
                "Cash" -> -t.paidAmt
                "Split" -> -(parseSplitPayment(t.note)?.cashAmt ?: 0.0)
                else -> 0.0
            }
            "Payment-Out", "Expense", "Loan EMI", "Asset Purchase", "Mfg Overhead" -> when (t.payMode) {
                "Cash" -> -t.total
                "Split" -> -(parseSplitPayment(t.note)?.cashAmt ?: 0.0)
                else -> 0.0
            }
            "Sale Return" -> when (t.payMode) {
                "Cash" -> -t.paidAmt
                "Split" -> -(parseSplitPayment(t.note)?.cashAmt ?: 0.0)
                else -> 0.0
            }
            "Purchase Return" -> when (t.payMode) {
                "Cash" -> t.paidAmt
                "Split" -> parseSplitPayment(t.note)?.cashAmt ?: 0.0
                else -> 0.0
            }
            else -> 0.0
        }
    }

    fun bankImpactOf(t: TxnEntity, bankName: String): Double {
        if (bankName.isBlank()) return 0.0
        val sp = if (t.payMode == "Split") parseSplitPayment(t.note) else null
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

    fun isUnassignedBankTxn(t: TxnEntity, knownBankNamesLower: Set<String> = emptySet()): Boolean {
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

    fun unassignedBankImpactOf(t: TxnEntity, knownBankNamesLower: Set<String> = emptySet()): Double {
        if (!isUnassignedBankTxn(t, knownBankNamesLower)) return 0.0
        val sp = if (t.payMode == "Split") parseSplitPayment(t.note) else null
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
    fun effectiveBillTaxBreakdown(txn: TxnEntity): BillTaxBreakdown {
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
        val netTax = round2((grossTax * factor) + billTaxExtra)
        val tcsAmt = round2(meta.tcsAmt.coerceAtLeast(0.0))
        val tdsAmt = round2(meta.tdsAmt.coerceAtLeast(0.0))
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
            extraCharge = round2(txn.extraCharge),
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
    fun nextVoucherNumber(
        txns: List<TxnEntity>,
        type: String,
        invStart: Int = 1,
        prefix: String = "",
        fyStartDate: String = ""
    ): String {
        val cleanPrefix = prefix.trim()
        val scoped = txns.filter { t ->
            t.type == type &&
                (fyStartDate.isBlank() || t.date.isBlank() || t.date >= fyStartDate)
        }
        val candidates = if (cleanPrefix.isNotBlank()) {
            scoped.mapNotNull { t ->
                val noTrim = t.no.trim()
                if (noTrim.startsWith(cleanPrefix, ignoreCase = true)) {
                    noTrim.substring(cleanPrefix.length).trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { Regex("(\\d+)\\s*$").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                } else null
            }
        } else {
            scoped.mapNotNull { t ->
                Regex("(\\d+)\\s*$").find(t.no.trim())?.groupValues?.get(1)?.toIntOrNull()
            }
        }
        val maxNum = candidates.maxOrNull() ?: 0
        return maxOf(maxNum + 1, invStart.coerceAtLeast(1)).toString()
    }

    fun itemCostRate(itm: ItemEntity?): Double {
        if (itm == null) return 0.0
        return if (itm.purchRate > 0.0) itm.purchRate else itm.saleRate
    }

    fun signedStockMovement(
        t: TxnEntity,
        itemId: Long,
        excludeDeliveryChallans: Boolean = false
    ): Double {
        if (t.type == "Stock Adjust") {
            val adj = parseStockAdjLink(t.note)
            return if (adj != null && adj.itemId == itemId) adj.signedDelta else 0.0
        }
        val dir = when (t.type) {
            "Purchase", "Sale Return" -> 1.0
            "Sale", "Purchase Return" -> -1.0
            "Delivery Challan" -> if (excludeDeliveryChallans) 0.0 else -1.0
            else -> 0.0
        }
        if (dir == 0.0) return 0.0
        return safeParseBillLines(t.itemsJson).filter { it.itemId == itemId }.sumOf { l ->
            val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
            val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
            dir * (qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor)
        }
    }

    /**
     * Computes true Trading Stock value as of any date by reversing later movements from current stock.
     */
    fun computeStockValuationAsOn(
        asOnDate: String,
        inclusive: Boolean, // true = closing as on date; false = opening before date
        items: List<ItemEntity>,
        allTxns: List<TxnEntity>,
        allProds: List<ProductionEntity>,
        openingRates: Map<Long, Double> = emptyMap(),
        excludeDeliveryChallans: Boolean = false,
        useHistoricalCost: Boolean = true
    ): Double {
        if (items.isEmpty()) return 0.0
        // Note: ItemEntity.stock already reflects Delivery Challans; add back unbilled DCs when P&L excludes DC dispatch from COGS.
        fun dcAddBackQty(itemId: Long, txnsPool: List<TxnEntity>): Double {
            if (!excludeDeliveryChallans) return 0.0
            return txnsPool.filter { it.type == "Delivery Challan" }.sumOf { t ->
                -signedStockMovement(t, itemId, excludeDeliveryChallans = false)
            }
        }
        if (asOnDate.isBlank()) {
            return if (inclusive) {
                items.sumOf { itm ->
                    val qty = itm.stock + dcAddBackQty(itm.id, allTxns)
                    qty * itemCostRate(itm)
                }
            } else {
                // Opening before all recorded txns/prods (prefer explicit openingRates when provided)
                items.sumOf { itm ->
                    val netTx = allTxns.sumOf { signedStockMovement(it, itm.id, excludeDeliveryChallans = false) }
                    val netPr = allProds.sumOf { p ->
                        var d = 0.0
                        if (p.fgId == itm.id) d += p.qtyProduced
                        parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
                        d
                    }
                    val rate = openingRates[itm.id]?.takeIf { it > 0.0 } ?: itemCostRate(itm)
                    (itm.stock - netTx - netPr) * rate
                }
            }
        }
        val upToTxns = allTxns.filter { t ->
            if (inclusive) t.date <= asOnDate else t.date < asOnDate
        }
        val upToProds = allProds.filter { p ->
            if (inclusive) p.date <= asOnDate else p.date < asOnDate
        }
        val laterTxns = allTxns.filter { t ->
            if (inclusive) t.date > asOnDate else t.date >= asOnDate
        }
        val laterProds = allProds.filter { p ->
            if (inclusive) p.date > asOnDate else p.date >= asOnDate
        }
        val rawQtyMap = HashMap<Long, Double>(items.size)
        val itemsAsOn = items.map { itm ->
            val netTx = laterTxns.sumOf { signedStockMovement(it, itm.id, excludeDeliveryChallans = false) }
            val netPr = laterProds.sumOf { p ->
                var d = 0.0
                if (p.fgId == itm.id) d += p.qtyProduced
                parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
                d
            }
            val rawQty = itm.stock - netTx - netPr
            rawQtyMap[itm.id] = rawQty
            itm.copy(stock = rawQty)
        }
        val histRates = if (useHistoricalCost && (upToTxns.isNotEmpty() || upToProds.isNotEmpty() || openingRates.isNotEmpty())) {
            computeRawMaterialCostRates(itemsAsOn, upToTxns, upToProds, openingRates)
        } else emptyMap()

        return items.sumOf { itm ->
            val rawQty = rawQtyMap[itm.id] ?: itm.stock
            val qtyOnDate = rawQty + dcAddBackQty(itm.id, upToTxns)
            val lr = histRates[itm.id]
            val rateOnDate = when {
                !useHistoricalCost -> itemCostRate(itm)
                lr != null && lr.hasCostHistory && lr.weightedAvgRate > 0.0 -> lr.weightedAvgRate
                openingRates[itm.id]?.let { it > 0.0 } == true -> openingRates[itm.id] ?: itemCostRate(itm)
                else -> itemCostRate(itm)
            }
            qtyOnDate * rateOnDate
        }
    }

    fun loansBalanceAsOn(loans: List<LoanEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double {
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

    fun assetsValueAsOn(assets: List<AssetEntity>, allTxns: List<TxnEntity>, asOnDate: String): Double {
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
    fun computePnLSummary(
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

    // ---------- ATOMIC DB MUTATIONS (EVERY ENTRY / EDIT / DELETE ADJUSTS ALL TABLES!) ----------

    /**
     * Pure helper preserving the invariant: whenever an item has variants,
     * item.stock always equals variants.sumOf { it.stock }.
     * Returns Pair(updatedItem, appliedVariantName).
     */
    fun applyVariantStockDeltaHelper(fresh: ItemEntity, variantName: String, delta: Double): Pair<ItemEntity, String> {
        if (delta == 0.0) return fresh to variantName.trim()
        val cleanV = variantName.trim()
        val vars = parseVariants(fresh.variantsJson)
        if (vars.isEmpty()) {
            return fresh.copy(stock = fresh.stock + delta) to ""
        }
        if (cleanV.isNotBlank()) {
            val matchedIdx = vars.indexOfFirst { it.name.trim().equals(cleanV, true) }
            val updatedVars = if (matchedIdx >= 0) {
                vars.mapIndexed { idx, v -> if (idx == matchedIdx) v.copy(stock = v.stock + delta) else v }
            } else {
                vars + SizeVariant(name = cleanV, stock = delta, rate = fresh.saleRate)
            }
            val exactName = if (matchedIdx >= 0) vars[matchedIdx].name else cleanV
            return fresh.copy(stock = updatedVars.sumOf { it.stock }, variantsJson = variantsToJson(updatedVars)) to exactName
        }
        // Blank variantName on a variant-enabled item:
        // 1) If only 1 variant exists, update it directly.
        if (vars.size == 1) {
            val only = vars[0].copy(stock = vars[0].stock + delta)
            return fresh.copy(stock = only.stock, variantsJson = variantsToJson(listOf(only))) to only.name
        }
        // 2) If multiple variants exist, route to Common / Standard / Default / Unassigned bucket
        //    so real garment sizes are never silently altered AND sum == stock stays intact.
        val bucketIdx = vars.indexOfFirst {
            it.name.trim().lowercase(Locale.US) in setOf("common", "standard", "default", "unassigned")
        }
        val updatedVars = if (bucketIdx >= 0) {
            vars.mapIndexed { idx, v -> if (idx == bucketIdx) v.copy(stock = v.stock + delta) else v }
        } else {
            vars + SizeVariant(name = "Unassigned", stock = delta, rate = fresh.saleRate)
        }
        val appliedName = if (bucketIdx >= 0) vars[bucketIdx].name else "Unassigned"
        return fresh.copy(stock = updatedVars.sumOf { it.stock }, variantsJson = variantsToJson(updatedVars)) to appliedName
    }

    fun parseGodownMap(json: String): LinkedHashMap<String, Double> {
        if (json.isBlank() || json.trim() == "{}") return linkedMapOf()
        return try {
            val raw: Map<String, Double>? = gson.fromJson(json, godownMapType)
            val out = linkedMapOf<String, Double>()
            raw?.forEach { (k, v) ->
                if (k.isNotBlank() && v.isFinite()) out[k.trim()] = round2(v)
            }
            out
        } catch (_: Exception) {
            linkedMapOf()
        }
    }

    fun resolveGodownKey(map: Map<String, Double>, target: String): String {
        val clean = target.trim()
        if (clean.isEmpty()) return ""
        return map.keys.firstOrNull { it.trim().equals(clean, ignoreCase = true) } ?: clean
    }

    fun encodeGodownTag(note: String, godownName: String): String {
        val clean = godownName.trim()
        val stripped = note.replace(Regex("\\[GDN:[^\\]]*]"), "").replace(Regex("\\s{2,}"), " ").trim()
        if (clean.isEmpty()) return stripped
        return "$stripped [GDN:${b64Enc(clean)}]".trim()
    }

    fun parseGodownName(note: String): String =
        readTag(note, "GDN")?.takeIf { it.isNotBlank() }?.let { b64Dec(it).trim() }.orEmpty()

    fun parseProdGodownName(note: String): String = parseGodownName(note)

    fun applyGodownStockDeltaJson(
        currentJson: String,
        preDeltaStock: Double,
        targetGodown: String,
        delta: Double,
        defaultGodown: String = targetGodown
    ): String {
        val cleanTarget = targetGodown.trim()
        if (cleanTarget.isEmpty() || abs(delta) < 1e-9) return currentJson
        val gMap = parseGodownMap(currentJson)
        if (gMap.isEmpty() && abs(preDeltaStock) > 0.0001) {
            val cleanDef = defaultGodown.trim().ifBlank { cleanTarget }
            gMap[cleanDef] = round2(preDeltaStock)
        }
        val key = resolveGodownKey(gMap, cleanTarget)
        gMap[key] = round2((gMap[key] ?: 0.0) + delta)
        return gson.toJson(gMap)
    }

    /**
     * Computes available stock inside a specific godown, matching `applyGodownStockDeltaJson` seeding rules:
     * when `godownStocksJson` is empty, stock is treated as living in `defaultGodown`.
     */
    fun computeAvailableGodownStock(
        godownStocksJson: String,
        totalStock: Double,
        targetGodown: String,
        defaultGodown: String
    ): Double {
        val cleanTarget = targetGodown.trim()
        if (cleanTarget.isEmpty()) return totalStock
        val gMap = parseGodownMap(godownStocksJson)
        if (gMap.isEmpty()) {
            val cleanDef = defaultGodown.trim().ifBlank { cleanTarget }
            return if (cleanTarget.equals(cleanDef, ignoreCase = true)) totalStock else 0.0
        }
        return gMap.entries.firstOrNull { it.key.trim().equals(cleanTarget, ignoreCase = true) }?.value ?: 0.0
    }

    fun findGodownActiveStockItems(items: List<ItemEntity>, godownName: String): List<Pair<ItemEntity, Double>> {
        val clean = godownName.trim()
        if (clean.isEmpty()) return emptyList()
        return items.mapNotNull { itm ->
            val gMap = parseGodownMap(itm.godownStocksJson)
            val qty = gMap.entries.firstOrNull { it.key.trim().equals(clean, ignoreCase = true) }?.value ?: 0.0
            if (abs(qty) > 0.0001) itm to round2(qty) else null
        }
    }

    fun resolveFreeQtyVariant(freeVariantName: String?, activeVariantKeys: Collection<String>): String {
        val explicit = freeVariantName?.trim().orEmpty()
        if (explicit.isNotEmpty()) return explicit
        if (activeVariantKeys.size == 1) return activeVariantKeys.first().trim()
        return ""
    }

    private suspend fun applyStockDelta(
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

    private suspend fun applyGodownTransferMap(dao: AppDao, link: GodownXferLink, reverse: Boolean) {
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

    private suspend fun applyEffects(dao: AppDao, txn: TxnEntity, reverse: Boolean) {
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

    fun partyBalanceAsOn(party: PartyEntity, asOnDate: String, allTxns: List<TxnEntity>): Double {
        if (asOnDate.isBlank()) return party.bal
        val afterNet = allTxns.filter { it.date > asOnDate && txnTouchesParty(it, party) }
            .sumOf { t -> val (dr, cr) = partyDebitCreditOf(t, party.id, party.name); dr - cr }
        return party.bal - afterNet
    }

    fun deleteTxnNoteSafe(note: String): String = stripInternalTags(note)

    private val COST_AFFECTING_TXN_TYPES = setOf(
        "Purchase", "Purchase Return", "Sale", "Sale Return", "Delivery Challan", "Stock Adjust"
    )

    private fun extractCostItemIdsFromTxn(t: TxnEntity): Set<Long> = when (t.type) {
        "Stock Adjust" -> parseStockAdjLink(t.note)?.itemId?.takeIf { it > 0L }?.let { setOf(it) } ?: emptySet()
        in COST_AFFECTING_TXN_TYPES -> safeParseBillLines(t.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
        else -> emptySet()
    }

    private suspend fun syncBomMaterialRates(
        dao: AppDao,
        allBoms: List<BomEntity>,
        ratesMap: Map<Long, LiveRmRate>,
        onlyItemIds: Set<Long>? = null
    ): Int {
        if (allBoms.isEmpty() || ratesMap.isEmpty()) return 0
        var updatedCount = 0
        allBoms.forEach { bom ->
            val mats = com.salab.accounting.ui.parseBomMaterials(bom.materialsJson)
            if (mats.isEmpty()) return@forEach
            var changed = false
            val updatedMats = mats.map { m ->
                if (onlyItemIds != null && m.itemId !in onlyItemIds) return@map m
                val r = ratesMap[m.itemId] ?: return@map m
                if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(m.rate - r.weightedAvgRate) > 0.005) {
                    changed = true
                    m.copy(rate = r.weightedAvgRate)
                } else m
            }
            if (changed) {
                dao.insertBom(bom.copy(materialsJson = gson.toJson(updatedMats)))
                updatedCount++
            }
        }
        return updatedCount
    }

    private suspend fun syncItemsMovingAvgCost(
        dao: AppDao,
        firmId: Long,
        affectedItemIds: Set<Long>,
        openingRates: Map<Long, Double> = emptyMap()
    ) {
        if (affectedItemIds.isEmpty()) return
        val allItems = dao.getItemsForFirm(firmId)
        val targets = allItems.filter { it.id in affectedItemIds }
        if (targets.isEmpty()) return
        val allTxns = dao.getTxnsForFirm(firmId)
        val allProds = dao.getProductionsForFirm(firmId)
        val allBoms = dao.getBomsForFirm(firmId)
        val ratesMap = computeRawMaterialCostRates(targets, allTxns, allProds, openingRates, allBoms)
        targets.forEach { fresh ->
            val r = ratesMap[fresh.id] ?: return@forEach
            if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(fresh.purchRate - r.weightedAvgRate) > 0.005) {
                dao.insertItem(fresh.copy(purchRate = r.weightedAvgRate))
            }
        }
        syncBomMaterialRates(dao, allBoms, ratesMap, affectedItemIds)
    }

    suspend fun syncAllItemsAndBomsMovingAvg(
        db: AppDatabase,
        firmId: Long,
        openingRates: Map<Long, Double> = emptyMap()
    ): Int {
        val dao = db.dao()
        var changes = 0
        db.withTransaction {
            val allItems = dao.getItemsForFirm(firmId)
            if (allItems.isEmpty()) return@withTransaction
            val allTxns = dao.getTxnsForFirm(firmId)
            val allProds = dao.getProductionsForFirm(firmId)
            if (allTxns.isEmpty() && allProds.isEmpty()) return@withTransaction
            val allBoms = dao.getBomsForFirm(firmId)
            val ratesMap = computeRawMaterialCostRates(allItems, allTxns, allProds, openingRates, allBoms)
            allItems.forEach { fresh ->
                val r = ratesMap[fresh.id] ?: return@forEach
                if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(fresh.purchRate - r.weightedAvgRate) > 0.005) {
                    dao.insertItem(fresh.copy(purchRate = r.weightedAvgRate))
                    changes++
                }
            }
            changes += syncBomMaterialRates(dao, allBoms, ratesMap, null)
        }
        return changes
    }

    private val STOCK_VOUCHER_TYPES = setOf("Sale", "Purchase", "Sale Return", "Purchase Return", "Delivery Challan")

    suspend fun saveNewTransaction(
        db: AppDatabase,
        rawTxn: TxnEntity,
        openingRates: Map<Long, Double> = emptyMap()
    ): TxnEntity {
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

    suspend fun replaceTransaction(
        db: AppDatabase,
        oldTxn: TxnEntity,
        newRawTxn: TxnEntity,
        openingRates: Map<Long, Double> = emptyMap()
    ): TxnEntity {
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

    suspend fun deleteTransaction(
        db: AppDatabase,
        txn: TxnEntity,
        openingRates: Map<Long, Double> = emptyMap()
    ) {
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
    fun computePartyLoyaltyPoints(partyId: Long, openingPts: Double, pointsPer100: Double, allTxns: List<TxnEntity>): Double {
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

    suspend fun applyManualStockAdjust(
        db: AppDatabase,
        firmId: Long,
        item: ItemEntity,
        variantName: String,
        signedDelta: Double,
        date: String,
        reason: String,
        godownName: String = ""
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

    suspend fun applyOpeningPartyAdjust(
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

    suspend fun saveSizeMatrixWithAudit(
        db: AppDatabase,
        firmId: Long,
        originalItem: ItemEntity,
        newVariants: List<SizeVariant>,
        date: String,
        godownName: String = ""
    ) {
        val dao = db.dao()
        val oldVars = parseVariants(originalItem.variantsJson)
        db.withTransaction {
            val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
            val effGdn = godownName.trim().ifBlank { defaultGdn }
            var runningStock = originalItem.stock
            var runningGdnJson = originalItem.godownStocksJson
            newVariants.forEach { nv ->
                val ov = oldVars.find { it.name.equals(nv.name, true) }
                val baseOldStock = when {
                    ov != null -> ov.stock
                    oldVars.isEmpty() && nv.name.equals("Standard", true) -> originalItem.stock
                    else -> 0.0
                }
                val delta = nv.stock - baseOldStock
                if (abs(delta) > 0.0001) {
                    val baseNote = "Size Matrix Update " + encodeStockAdjTag(originalItem.id, nv.name, delta)
                    val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                    val adjTxn = TxnEntity(
                        id = nextId(),
                        firmId = firmId,
                        type = "Stock Adjust",
                        no = "SZ",
                        date = date,
                        partyName = "${originalItem.name} (${nv.name}) (${if (delta > 0) "+" else ""}$delta)",
                        total = abs(delta) * itemCostRate(originalItem),
                        payMode = "Stock",
                        note = finalNote
                    )
                    dao.insertTxn(adjTxn)
                    if (effGdn.isNotBlank()) {
                        runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                    }
                    runningStock += delta
                }
            }
            val updatedTotal = newVariants.sumOf { it.stock }
            val json = if (oldVars.isNotEmpty() || newVariants.size > 1 || newVariants.firstOrNull()?.name != "Standard")
                variantsToJson(newVariants) else originalItem.variantsJson
            dao.insertItem(originalItem.copy(stock = updatedTotal, variantsJson = json, godownStocksJson = runningGdnJson))
        }
    }

    // ---------- GODOWN TRANSFER (ATOMIC + REVERSIBLE) ----------

    suspend fun createGodownTransfer(
        db: AppDatabase,
        firmId: Long,
        item: ItemEntity,
        fromGodown: String,
        toGodown: String,
        qty: Double,
        date: String
    ) {
        val dao = db.dao()
        val txn = TxnEntity(
            id = nextId(),
            firmId = firmId,
            type = "Godown Transfer",
            no = "GT",
            date = date,
            partyName = "$fromGodown → $toGodown",
            total = qty,
            paidAmt = 0.0,
            balDue = 0.0,
            payMode = "Stock",
            note = "${item.name}: $qty ${item.unit} " + encodeGodownXferTag(item.id, fromGodown, toGodown, qty)
        )
        db.withTransaction {
            dao.insertTxn(txn)
            applyEffects(dao, txn, reverse = false)
        }
    }

    // ---------- BOM PRODUCTION (FIXES DUPLICATE RM / SELF-REF BUG + FULL ROLLBACK!) ----------

    fun findDuplicateBoms(boms: List<BomEntity>): List<BomEntity> {
        if (boms.size <= 1) return emptyList()
        val duplicates = mutableListOf<BomEntity>()
        boms.groupBy { Triple(it.firmId, it.fgId, it.variantName.trim().lowercase(Locale.US)) }
            .values
            .forEach { grp ->
                if (grp.size > 1) {
                    val keep = grp.maxByOrNull { it.id } ?: return@forEach
                    grp.filter { it.id != keep.id }.forEach { duplicates.add(it) }
                }
            }
        return duplicates
    }

    suspend fun saveBomUnique(db: AppDatabase, rawBom: BomEntity): Pair<BomEntity, Int> {
        val dao = db.dao()
        val cleanVar = rawBom.variantName.trim()
        var saved = rawBom.copy(variantName = cleanVar)
        var removedCount = 0
        db.withTransaction {
            val existingForFirm = dao.getBomsForFirm(rawBom.firmId)
            val sameSlot = existingForFirm.filter {
                it.fgId == rawBom.fgId && it.variantName.trim().equals(cleanVar, ignoreCase = true)
            }
            val maxSlotId = sameSlot.maxByOrNull { it.id }?.id
            val canonicalId = when {
                rawBom.id != 0L && sameSlot.any { it.id == rawBom.id } -> rawBom.id
                maxSlotId != null -> maxSlotId
                rawBom.id != 0L -> rawBom.id
                else -> nextId()
            }
            sameSlot.filter { it.id != canonicalId }.forEach { dup ->
                dao.deleteBom(dup)
                removedCount++
            }
            saved = rawBom.copy(id = canonicalId, variantName = cleanVar)
            dao.insertBom(saved)
        }
        return saved to removedCount
    }

    suspend fun deduplicateBomsForFirm(db: AppDatabase, firmId: Long): Int {
        val dao = db.dao()
        var removed = 0
        db.withTransaction {
            val dups = findDuplicateBoms(dao.getBomsForFirm(firmId))
            dups.forEach { dup ->
                dao.deleteBom(dup)
                removed++
            }
        }
        return removed
    }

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
    ) {
        val dao = db.dao()
        db.withTransaction {
            applyBomProductionInternal(
                dao, firmId, bom, qtyToProduce, mats, extraOverheadBatch, date,
                variantNameOverride, extraCosts, alreadyScaledForBatch, payMode, bankName,
                productionIdOverride, userNote, openingRates, godownName, allowDefaultGodown = true
            )
        }
    }

    private suspend fun applyBomProductionInternal(
        dao: AppDao,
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
        godownName: String = "",
        allowDefaultGodown: Boolean = true
    ) {
        val chosenVariant = (variantNameOverride ?: bom.variantName).trim()
        val factor = if (alreadyScaledForBatch) 1.0 else if (bom.outQty > 0.0) qtyToProduce / bom.outQty else 1.0
        val batchMats = mats.map { m -> m.copy(qty = m.qty * factor) }
        val cleanPay = when (payMode.trim()) {
            "Cash" -> "Cash"
            "Bank / UPI" -> "Bank / UPI"
            else -> "Cost Only"
        }
        val cleanBank = if (cleanPay == "Bank / UPI") bankName.trim() else ""
        val rawBatchExtras = if (extraCosts.isNotEmpty()) {
            extraCosts.map { ex -> ex.copy(amount = ex.amount * factor) }
        } else if (extraOverheadBatch > 0.0) {
            listOf(
                com.salab.accounting.ui.BomExtraCost(
                    name = "Overhead",
                    amount = extraOverheadBatch * factor,
                    payMode = cleanPay,
                    bankName = cleanBank.takeIf { it.isNotBlank() }
                )
            )
        } else emptyList()
        val batchExtras = rawBatchExtras.map { ex ->
            val em = resolveExtraPayMode(ex, cleanPay)
            val eb = if (em == "Bank / UPI") resolveExtraBankName(ex, cleanBank, cleanPay).takeIf { it.isNotBlank() } else null
            ex.copy(payMode = em, bankName = eb)
        }
        val (summaryPay, summaryBank) = summarizeExtraPayMode(batchExtras, cleanPay, cleanBank)

        val rmCost = batchMats.sumOf { it.qty * it.rate }
        val exCost = if (extraCosts.isNotEmpty()) batchExtras.sumOf { it.amount } else extraOverheadBatch * factor
        val totalCost = rmCost + exCost
        val unitCost = if (qtyToProduce > 0.0) totalCost / qtyToProduce else 0.0
        val prodId = productionIdOverride ?: nextId()

        run {
            val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
            val effGdn = godownName.trim().ifBlank { if (allowDefaultGodown) defaultGdn else "" }
            val usedSnapshot = mutableListOf<ProdUsedItem>()
            batchMats.forEach { m ->
                if (m.qty > 0.0 && m.itemId != 0L) {
                    val appliedRmVar = applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), -m.qty, effGdn, defaultGdn)
                    usedSnapshot.add(
                        ProdUsedItem(
                            itemId = m.itemId,
                            qty = m.qty,
                            isFg = false,
                            variantName = appliedRmVar,
                            appliedRate = m.rate,
                            godownName = effGdn.takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            val fgFresh = dao.getItemById(bom.fgId)
            val prevRate = fgFresh?.purchRate ?: 0.0
            if (fgFresh != null) {
                val preFgStock = fgFresh.stock
                val (updFg, appliedFgVar) = applyVariantStockDeltaHelper(fgFresh, chosenVariant, qtyToProduce)
                val finalFgGdnJson = if (effGdn.isNotBlank()) {
                    applyGodownStockDeltaJson(updFg.godownStocksJson, preFgStock, effGdn, qtyToProduce, defaultGdn)
                } else updFg.godownStocksJson
                dao.insertItem(updFg.copy(purchRate = unitCost, godownStocksJson = finalFgGdnJson))
                usedSnapshot.add(
                    ProdUsedItem(
                        itemId = bom.fgId,
                        qty = qtyToProduce,
                        isFg = true,
                        variantName = appliedFgVar,
                        prevPurchRate = prevRate,
                        godownName = effGdn.takeIf { it.isNotBlank() }
                    )
                )
            }
            val rawProdNote = encodeProdFullNote(
                baseNote = userNote,
                used = usedSnapshot,
                extraOverhead = exCost,
                variantName = chosenVariant,
                payMode = summaryPay,
                bankName = summaryBank,
                matsUsedForBatch = batchMats,
                extrasForBatch = batchExtras
            )
            val prodNote = if (effGdn.isNotBlank()) encodeGodownTag(rawProdNote, effGdn) else rawProdNote
            dao.insertProduction(
                ProductionEntity(
                    id = prodId,
                    firmId = firmId,
                    bomId = bom.id,
                    fgId = bom.fgId,
                    fgName = bom.fgName,
                    qtyProduced = qtyToProduce,
                    totalCost = totalCost,
                    unitCost = unitCost,
                    date = date,
                    note = prodNote
                )
            )
            // Link Cash/Bank payment entries per (payMode, bankName) group (never double-counted in P&L OpExp!)
            val ohPostings = buildMfgOverheadPostings(batchExtras, cleanPay, cleanBank)
            if (ohPostings.isNotEmpty()) {
                val label = if (chosenVariant.isNotBlank()) "${bom.fgName} ($chosenVariant)" else bom.fgName
                ohPostings.forEachIndexed { idx, post ->
                    val headLabel = if (post.items.size == 1) post.items.first().name else "${post.items.size} items"
                    val itemDetail = post.items.joinToString(", ") {
                        "${it.name} ₹${"%.2f".format(Locale.US, round2(it.amount))}"
                    }
                    dao.insertTxn(
                        normalizeTxn(
                            TxnEntity(
                                id = nextId(),
                                firmId = firmId,
                                type = "Mfg Overhead",
                                no = if (ohPostings.size > 1) "MFG-${idx + 1}" else "MFG",
                                date = date,
                                partyName = "Mfg Cost: $label ($headLabel)",
                                total = post.amount,
                                paidAmt = post.amount,
                                balDue = 0.0,
                                payMode = post.payMode,
                                bankName = post.bankName,
                                note = "Production Cost: $itemDetail [PROD_ID:$prodId]"
                            )
                        )
                    )
                }
            }
            // Recompute exact Ind AS 2 Moving Weighted Average cost for FG and all consumed RMs
            val affectedIds = buildSet {
                if (bom.fgId > 0L) add(bom.fgId)
                batchMats.forEach { if (it.itemId > 0L) add(it.itemId) }
            }
            syncItemsMovingAvgCost(dao, firmId, affectedIds, openingRates)
        }
    }

    suspend fun rollbackAndDeleteProduction(
        db: AppDatabase,
        prod: ProductionEntity,
        openingRates: Map<Long, Double> = emptyMap()
    ) {
        val dao = db.dao()
        db.withTransaction {
            val affected = rollbackProductionInternal(dao, prod)
            syncItemsMovingAvgCost(dao, prod.firmId, affected, openingRates)
        }
    }

    private suspend fun rollbackProductionInternal(dao: AppDao, prod: ProductionEntity): Set<Long> {
        val latest = dao.getProductionById(prod.id) ?: prod
        val defaultGdn = dao.getGodownsForFirm(latest.firmId).firstOrNull()?.name.orEmpty()
        val prodFallbackGdn = parseProdGodownName(latest.note)
        val used = parseProdUsedList(latest.note)
        if (used.isNotEmpty()) {
            used.filter { it.isFg }.forEach { fg ->
                val fgGdn = fg.godownName.orEmpty().ifBlank { prodFallbackGdn }
                applyStockDelta(dao, fg.itemId, fg.variantName, -fg.qty, fgGdn, defaultGdn)
                if (fg.prevPurchRate > 0.0) {
                    dao.getItemById(fg.itemId)?.let { itm ->
                        dao.insertItem(itm.copy(purchRate = fg.prevPurchRate))
                    }
                }
            }
            used.filter { !it.isFg }.forEach { rm ->
                val rmGdn = rm.godownName.orEmpty().ifBlank { prodFallbackGdn }
                applyStockDelta(dao, rm.itemId, rm.variantName, rm.qty, rmGdn, defaultGdn)
            }
        } else {
            val bom = dao.getBomById(latest.bomId)
            val vName = parseProdVariant(latest).ifBlank { bom?.variantName ?: "" }
            applyStockDelta(dao, latest.fgId, vName, -latest.qtyProduced, prodFallbackGdn, defaultGdn)
            if (bom != null && bom.outQty > 0.0) {
                val factor = latest.qtyProduced / bom.outQty
                com.salab.accounting.ui.parseBomMaterials(bom.materialsJson).forEach { m ->
                    applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), m.qty * factor, prodFallbackGdn, defaultGdn)
                }
            }
        }
        val affectedIds = buildSet {
            if (latest.fgId > 0L) add(latest.fgId)
            used.forEach { if (it.itemId > 0L) add(it.itemId) }
        }
        // Delete linked Mfg Overhead Cash/Bank txn if present
        dao.getTxnsForFirm(latest.firmId).filter { parseProdId(it.note) == latest.id }.forEach { t ->
            dao.deleteTxn(t)
        }
        dao.deleteProduction(latest)
        return affectedIds
    }

    suspend fun restoreProductionBatch(
        db: AppDatabase,
        prod: ProductionEntity,
        linkedOverheadTxns: List<TxnEntity> = emptyList(),
        openingRates: Map<Long, Double> = emptyMap()
    ): Boolean {
        val dao = db.dao()
        var restored = false
        db.withTransaction {
            if (prod.id != 0L && dao.getProductionById(prod.id) != null) {
                return@withTransaction
            }
            val defaultGdn = dao.getGodownsForFirm(prod.firmId).firstOrNull()?.name.orEmpty()
            val prodFallbackGdn = parseProdGodownName(prod.note)
            val used = parseProdUsedList(prod.note)
            val legacyMatIds = mutableSetOf<Long>()
            if (used.isNotEmpty()) {
                used.filter { it.isFg }.forEach { fg ->
                    val fgGdn = fg.godownName.orEmpty().ifBlank { prodFallbackGdn }
                    applyStockDelta(dao, fg.itemId, fg.variantName, fg.qty, fgGdn, defaultGdn)
                }
                used.filter { !it.isFg }.forEach { rm ->
                    val rmGdn = rm.godownName.orEmpty().ifBlank { prodFallbackGdn }
                    applyStockDelta(dao, rm.itemId, rm.variantName, -rm.qty, rmGdn, defaultGdn)
                }
            } else {
                val bom = dao.getBomById(prod.bomId)
                val vName = parseProdVariant(prod).ifBlank { bom?.variantName ?: "" }
                applyStockDelta(dao, prod.fgId, vName, prod.qtyProduced, prodFallbackGdn, defaultGdn)
                if (bom != null && bom.outQty > 0.0) {
                    val factor = prod.qtyProduced / bom.outQty
                    com.salab.accounting.ui.parseBomMaterials(bom.materialsJson).forEach { m ->
                        if (m.itemId > 0L) legacyMatIds.add(m.itemId)
                        applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), -m.qty * factor, prodFallbackGdn, defaultGdn)
                    }
                }
            }
            dao.insertProduction(prod)
            linkedOverheadTxns.forEach { rawOh ->
                val normOh = normalizeTxn(rawOh.copy(firmId = prod.firmId))
                if (normOh.id == 0L || dao.getTxnById(normOh.id) == null) {
                    dao.insertTxn(normOh)
                }
            }
            val affectedIds = buildSet {
                if (prod.fgId > 0L) add(prod.fgId)
                used.forEach { if (it.itemId > 0L) add(it.itemId) }
                addAll(legacyMatIds)
            }
            syncItemsMovingAvgCost(dao, prod.firmId, affectedIds, openingRates)
            restored = true
        }
        return restored
    }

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
    ) {
        val dao = db.dao()
        db.withTransaction {
            val latestOld = dao.getProductionById(oldProd.id) ?: oldProd
            val oldGdn = parseProdGodownName(latestOld.note)
            val effNewGdn = godownName.trim().ifBlank { oldGdn }
            val oldAffected = rollbackProductionInternal(dao, latestOld)
            applyBomProductionInternal(
                dao = dao,
                firmId = firmId,
                bom = bom,
                qtyToProduce = qtyToProduce,
                mats = matsBatch,
                extraOverheadBatch = extrasBatch.sumOf { it.amount },
                date = date,
                variantNameOverride = variantName,
                extraCosts = extrasBatch,
                alreadyScaledForBatch = true,
                payMode = payMode,
                bankName = bankName,
                productionIdOverride = latestOld.id,
                userNote = userNote,
                openingRates = openingRates,
                godownName = effNewGdn,
                allowDefaultGodown = false
            )
            val newAffected = buildSet {
                if (bom.fgId > 0L) add(bom.fgId)
                matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
            }
            val removedOnly = oldAffected - newAffected
            if (removedOnly.isNotEmpty()) {
                syncItemsMovingAvgCost(dao, firmId, removedOnly, openingRates)
            }
        }
    }

    suspend fun saveItemWithVariantAudit(
        db: AppDatabase,
        firmId: Long,
        originalItem: ItemEntity?,
        updatedItem: ItemEntity,
        date: String,
        renamedVariantMap: Map<String, String> = emptyMap(), // oldName -> newName
        godownName: String = ""
    ) {
        val dao = db.dao()
        db.withTransaction {
            val newVars = parseVariants(updatedItem.variantsJson)
            val syncedItem = if (newVars.isNotEmpty()) {
                updatedItem.copy(stock = newVars.sumOf { it.stock })
            } else updatedItem

            dao.insertItem(syncedItem)

            if (originalItem != null) {
                // Rename sync for Item name
                if (originalItem.name != syncedItem.name) {
                    dao.getBomsForFirm(firmId).forEach { b ->
                        if (b.fgId == syncedItem.id && b.fgName != syncedItem.name) {
                            dao.insertBom(b.copy(fgName = syncedItem.name))
                        }
                    }
                    dao.getProductionsForFirm(firmId).forEach { pr ->
                        if (pr.fgId == syncedItem.id && pr.fgName != syncedItem.name) {
                            dao.insertProduction(pr.copy(fgName = syncedItem.name))
                        }
                    }
                }
                // Rename sync for renamed Variants inside BOMs
                if (renamedVariantMap.isNotEmpty()) {
                    dao.getBomsForFirm(firmId).forEach { b ->
                        if (b.fgId == syncedItem.id && b.variantName.isNotBlank()) {
                            val hit = renamedVariantMap.entries.find { it.key.equals(b.variantName, true) }
                            if (hit != null && hit.value != b.variantName) {
                                dao.insertBom(b.copy(variantName = hit.value))
                            }
                        }
                    }
                }
                // Record Stock Adjust audit entries (+ Godown Sync) for changed stock
                val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
                val effGdn = godownName.trim().ifBlank { defaultGdn }
                var runningStock = originalItem.stock
                var runningGdnJson = syncedItem.godownStocksJson
                val oldVars = parseVariants(originalItem.variantsJson)
                if (newVars.isNotEmpty() || oldVars.isNotEmpty()) {
                    val revMap = renamedVariantMap.entries.associate { it.value.lowercase() to it.key }
                    newVars.forEach { nv ->
                        val matchOldKey = revMap[nv.name.lowercase()] ?: nv.name
                        val ov = oldVars.find { it.name.equals(matchOldKey, true) }
                        val prevStk = ov?.stock ?: 0.0
                        val delta = nv.stock - prevStk
                        if (abs(delta) > 0.0001) {
                            val baseNote = "Variant Edit " + encodeStockAdjTag(syncedItem.id, nv.name, delta)
                            val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                            dao.insertTxn(
                                TxnEntity(
                                    id = nextId(),
                                    firmId = firmId,
                                    type = "Stock Adjust",
                                    no = "EDIT",
                                    date = date,
                                    partyName = "${syncedItem.name} (${nv.name}) (${if (delta > 0) "+" else ""}$delta)",
                                    total = abs(delta) * itemCostRate(syncedItem),
                                    payMode = "Stock",
                                    note = finalNote
                                )
                            )
                            if (effGdn.isNotBlank()) {
                                runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                            }
                            runningStock += delta
                        }
                    }
                    // Any removed variant with stock > 0 -> audit out
                    oldVars.forEach { ov ->
                        val renamedTo = renamedVariantMap.entries.find { it.key.equals(ov.name, true) }?.value
                        val stillPresent = newVars.any { it.name.equals(renamedTo ?: ov.name, true) }
                        if (!stillPresent && abs(ov.stock) > 0.0001) {
                            val remDelta = -ov.stock
                            val baseNote = "Variant Removed " + encodeStockAdjTag(syncedItem.id, ov.name, remDelta)
                            val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                            dao.insertTxn(
                                TxnEntity(
                                    id = nextId(),
                                    firmId = firmId,
                                    type = "Stock Adjust",
                                    no = "DEL",
                                    date = date,
                                    partyName = "${syncedItem.name} (${ov.name}) (-${ov.stock})",
                                    total = abs(ov.stock) * itemCostRate(syncedItem),
                                    payMode = "Stock",
                                    note = finalNote
                                )
                            )
                            if (effGdn.isNotBlank()) {
                                runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, remDelta, defaultGdn)
                            }
                            runningStock += remDelta
                        }
                    }
                } else {
                    val delta = syncedItem.stock - originalItem.stock
                    if (abs(delta) > 0.0001) {
                        val baseNote = "Item Edit " + encodeStockAdjTag(syncedItem.id, "", delta)
                        val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                        dao.insertTxn(
                            TxnEntity(
                                id = nextId(),
                                firmId = firmId,
                                type = "Stock Adjust",
                                no = "EDIT",
                                date = date,
                                partyName = "${syncedItem.name} (${if (delta > 0) "+" else ""}$delta)",
                                total = abs(delta) * itemCostRate(syncedItem),
                                payMode = "Stock",
                                note = finalNote
                            )
                        )
                        if (effGdn.isNotBlank()) {
                            runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                        }
                    }
                }
                if (runningGdnJson != syncedItem.godownStocksJson) {
                    dao.insertItem(syncedItem.copy(godownStocksJson = runningGdnJson))
                }
            }
        }
    }

    // ---------- CHEQUE CLEAR / BOUNCE / DELETE (ADJUSTS BANK & PARTY!) ----------

    suspend fun settleChequeCleared(
        db: AppDatabase,
        cheque: ChequeEntity,
        partyId: Long,
        bankName: String,
        clearDate: String
    ) {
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

    suspend fun reverseChequeStatus(db: AppDatabase, cheque: ChequeEntity, newStatus: String) {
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

    suspend fun deleteChequeWithRollback(db: AppDatabase, cheque: ChequeEntity): List<TxnEntity> {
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

    suspend fun createLoanWithOptionalReceipt(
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

    suspend fun payLoanEmiSplit(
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
                note = "${noteText.trim().ifBlank { "EMI (Prin ₹%.0f + Int ₹%.0f)".format(principalAmt, interestAmt) }} [LOAN_ID:${loan.id}] [LOAN_PRIN:${"%.2f".format(java.util.Locale.US, principalAmt)}] [LOAN_INT:${"%.2f".format(java.util.Locale.US, interestAmt)}]".trim()
            )
        )
        db.withTransaction {
            dao.insertTxn(emiTxn)
            applyEffects(dao, emiTxn, reverse = false)
        }
    }

    suspend fun deleteLoanWithOptionalRollback(db: AppDatabase, loan: LoanEntity, rollbackLinkedTxns: Boolean): List<TxnEntity> {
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

    suspend fun saveAssetWithOptionalPurchase(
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

    suspend fun sellAsset(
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
                note = "Asset Sold (Book ₹%.0f) [ASSET_ID:${asset.id}] [ASSET_OP:SALE] [ASSET_BV:${"%.2f".format(java.util.Locale.US, asset.value)}] ${encodeAssetSnapTag(asset)}".format(asset.value)
            )
        )
        db.withTransaction {
            dao.insertTxn(sTxn)
            dao.deleteAsset(asset)
        }
    }

    suspend fun deleteAssetWithOptionalRollback(db: AppDatabase, asset: AssetEntity, rollbackPurchase: Boolean): List<TxnEntity> {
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

    suspend fun savePartyWithRenameSync(db: AppDatabase, party: PartyEntity, oldName: String?) {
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
                dao.getChequesForFirm(party.firmId).forEach { c ->
                    if (c.partyName.trim().equals(oldName.trim(), true)) {
                        dao.insertCheque(c.copy(partyName = party.name))
                    }
                }
            }
        }
    }

    suspend fun saveBankWithRenameSync(db: AppDatabase, bank: BankEntity, oldName: String?) {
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

    suspend fun saveItemWithRenameSync(db: AppDatabase, item: ItemEntity, oldName: String?) {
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
            }
        }
    }

    // ---------- FULL FIRM RECONCILIATION & AUTO-FIX ----------

    fun auditFirm(
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        banks: List<BankEntity>,
        loans: List<LoanEntity>,
        assets: List<AssetEntity>,
        prods: List<ProductionEntity>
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
        val unassignedOnlyTxns = txns.filter { isUnassignedBankTxn(it) }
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
        val dupInv = txns.filter { it.type in INVOICE_TYPES && it.no.isNotBlank() }
            .groupBy { it.type to it.no.trim().lowercase() }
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
        val stockVal = items.sumOf { it.stock * itemCostRate(it) }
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

    suspend fun autoFixSafeIssues(db: AppDatabase, firmId: Long, defaultBankName: String?): Int {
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

    private fun perfSpanDays(fromDate: String, toDate: String, allSaleDates: List<String>, asOnIso: String): Long {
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

    fun computePartyPerformance(
        parties: List<PartyEntity>,
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        fromDate: String = "",
        toDate: String = "",
        asOnIso: String = ""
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

    fun computeItemPerformance(
        items: List<ItemEntity>,
        txns: List<TxnEntity>,
        fromDate: String = "",
        toDate: String = "",
        asOnIso: String = "",
        includeZeroSale: Boolean = true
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
}
