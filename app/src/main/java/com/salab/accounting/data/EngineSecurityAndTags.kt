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
import com.salab.accounting.data.AccountingEngine.PinLockoutState
import com.salab.accounting.data.AccountingEngine.LoanEmiSplit
import com.salab.accounting.data.AccountingEngine.AssetTxnLink
import com.salab.accounting.data.AccountingEngine.GodownXferLink
import com.salab.accounting.data.AccountingEngine.StockAdjLink
import com.salab.accounting.data.AccountingEngine.PartyXferLink
import com.salab.accounting.data.AccountingEngine.SplitPayment
import com.salab.accounting.data.AccountingEngine.ProdUsedItem
import com.salab.accounting.data.AccountingEngine.BankRefCounts
import com.salab.accounting.data.AccountingEngine.BillAllocation
import com.salab.accounting.data.AccountingEngine.PendingBillRow
import com.salab.accounting.data.AccountingEngine.MfgOverheadPosting

// ---------- APP PIN SECURITY (PURE JVM SALTED PBKDF2-HMAC-SHA1 v3$ + v2$ COMPAT + ESCALATING LOCKOUT) ----------

private const val PIN_HASH_PREFIX_V2 = "v2$"
private const val PIN_HASH_PREFIX_V3 = "v3$"

private const val PIN_PBKDF2_MIN_ITERATIONS = 10_000
private const val PIN_PBKDF2_MAX_ITERATIONS = 1_000_000
private const val PIN_PBKDF2_KEY_BITS = 256
private val secureRng = SecureRandom()

internal fun AccountingEngine.isValidFourDigitPinImpl(pin: String): Boolean =
    pin.length == 4 && pin.all { it in '0'..'9' }

private fun isLowerHex(s: String): Boolean =
    s.isNotEmpty() && s.all { it.isDigit() || it in 'a'..'f' }

internal fun AccountingEngine.isV2HashedPinTokenImpl(token: String): Boolean {
    val parts = token.split("$")
    return parts.size == 3 &&
        token.startsWith(PIN_HASH_PREFIX_V2) &&
        parts[1].length >= 16 &&
        parts[2].length == 64 &&
        isLowerHex(parts[1]) &&
        isLowerHex(parts[2])
}

internal fun AccountingEngine.isV3HashedPinTokenImpl(token: String): Boolean {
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

internal fun AccountingEngine.isHashedPinTokenImpl(token: String): Boolean =
    isV3HashedPinToken(token) || isV2HashedPinToken(token)

internal fun AccountingEngine.needsPinHashUpgradeImpl(token: String): Boolean {
    if (token.isBlank()) return false
    if (!isV3HashedPinToken(token)) return true
    val iters = token.split("$").getOrNull(1)?.toIntOrNull() ?: return true
    return iters < PIN_PBKDF2_ITERATIONS
}

internal fun AccountingEngine.constantTimeEqualsImpl(a: String, b: String): Boolean {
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

internal fun AccountingEngine.hashPinV2LegacyImpl(pin: String, saltHexOverride: String?): String {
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

internal fun AccountingEngine.hashPinImpl(pin: String, saltHexOverride: String?, iterations: Int): String {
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

internal fun AccountingEngine.verifyPinTokenImpl(enteredPin: String, storedToken: String): Boolean {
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

internal fun AccountingEngine.nextPinLockoutStateImpl(currentFailedAttempts: Int, matched: Boolean, nowMs: Long): PinLockoutState {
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

internal fun AccountingEngine.remainingPinLockoutSecondsImpl(nowMs: Long, lockoutUntilMs: Long): Long {
    if (lockoutUntilMs <= nowMs) return 0L
    return ((lockoutUntilMs - nowMs) + 999L) / 1000L
}

/**
 * Counts all references to a bank account across transactions, cheques, BOM formulas,
 * and production snapshots so Delete Bank can warn users accurately before deleting.
 */
internal fun AccountingEngine.countBankReferencesImpl(
    bankName: String,
    txns: List<TxnEntity>,
    cheques: List<ChequeEntity>,
    boms: List<BomEntity>,
    productions: List<ProductionEntity>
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

internal fun AccountingEngine.findLinkedChequeTxnsImpl(txns: List<TxnEntity>, chequeId: Long): List<TxnEntity> =
    if (chequeId == 0L) emptyList() else txns.filter { parseChequeId(it.note) == chequeId }

internal fun AccountingEngine.findLinkedLoanTxnsImpl(txns: List<TxnEntity>, loanId: Long): List<TxnEntity> =
    if (loanId == 0L) emptyList() else txns.filter { parseLoanId(it.note) == loanId }

internal fun AccountingEngine.findLinkedAssetPurchaseTxnsImpl(txns: List<TxnEntity>, assetId: Long): List<TxnEntity> =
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

internal fun AccountingEngine.b64EncImpl(raw: String): String =
    pureUrlB64Encode(raw.toByteArray(Charsets.UTF_8))

internal fun AccountingEngine.b64DecImpl(enc: String): String = try {
    String(pureUrlB64Decode(enc), Charsets.UTF_8)
} catch (_: Exception) { enc }

internal fun AccountingEngine.encodeTagImpl(existingNote: String, key: String, value: String): String {
    val cleaned = existingNote.replace(Regex("\\[$key:[^\\]]*]"), "").trim()
    return "$cleaned [$key:$value]".trim()
}

internal fun AccountingEngine.stripInternalTagsImpl(note: String): String = note
    .replace(Regex("\\[(CHQ_ID|LOAN_ID|LOAN_PRIN|LOAN_INT|ASSET_ID|ASSET_OP|ASSET_BV|ASSET_SNAP|GDN|GDN_XFER|STK_ADJ|OP_ADJ|XFER|DIR|BXFER|SPLIT_PAY|CONV_FROM|CONV_TO|PGSTIN|USED|MFG_OH|PROD_ID|VAR|PAY|BANK|MATS|EX|BNAME|PONO|PODT|TIME|RCM|AF1|AF2|ECL|PDISC|TXNTX|TCS|TDS|BILL_ALLOC|ATT|CHGS|JW_LINES):[^\\]]*]"), "")
    .replace(Regex("\\s{2,}"), " ")
    .trim()

internal fun AccountingEngine.readTag(note: String, key: String): String? =
    Regex("\\[$key:([^\\]]*)]").find(note)?.groupValues?.get(1)?.trim()

internal fun AccountingEngine.encodeBillAllocTagImpl(allocs: Map<Long, Double>): String {
    val parts = allocs.entries
        .filter { it.key > 0L && it.value > 0.005 }
        .map { "${it.key}=${"%.2f".format(Locale.US, round2(it.value))}" }
    return if (parts.isEmpty()) "" else "[BILL_ALLOC:${parts.joinToString(",")}]"
}

internal fun AccountingEngine.parseBillAllocTagImpl(note: String): List<BillAllocation> {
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

internal fun AccountingEngine.daysBetweenIsoImpl(fromIso: String, toIso: String): Long {
    return try {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val d1 = sdf.parse(fromIso.take(10)) ?: return 0L
        val d2 = sdf.parse(toIso.take(10)) ?: return 0L
        ((d2.time - d1.time) / 86_400_000L).coerceAtLeast(0L)
    } catch (_: Exception) {
        0L
    }
}

internal fun AccountingEngine.computePendingBillsImpl(partyId: Long, isReceivable: Boolean, txns: List<TxnEntity>, asOnIso: String): List<PendingBillRow> {
    val payType = if (isReceivable) "Payment-In" else "Payment-Out"
    val retType = if (isReceivable) "Sale Return" else "Purchase Return"
    val partyTxns = txns.filter { it.partyId == partyId }

    val bills = partyTxns
        .filter {
            val isBillType = if (isReceivable) {
                it.type == "Sale" || it.type == "Delivery Challan"
            } else {
                it.type == "Purchase"
            }
            isBillType && it.balDue > 0.005
        }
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

internal fun AccountingEngine.parseChequeIdImpl(note: String): Long = readTag(note, "CHQ_ID")?.toLongOrNull() ?: 0L
internal fun AccountingEngine.parseLoanIdImpl(note: String): Long = readTag(note, "LOAN_ID")?.toLongOrNull() ?: 0L

internal fun AccountingEngine.parseLoanEmiSplitImpl(t: TxnEntity): LoanEmiSplit {
    val lid = parseLoanId(t.note)
    val prin = readTag(t.note, "LOAN_PRIN")?.let { parseFiniteDoubleOrNull(it) }
    val intr = readTag(t.note, "LOAN_INT")?.let { parseFiniteDoubleOrNull(it) }
    if (prin != null || intr != null) {
        return LoanEmiSplit(lid, prin ?: 0.0, intr ?: 0.0)
    }
    // Legacy Phase 16 Expense row titled "Loan EMI: ..." has no split tag -> treat as principal so P&L isn't double-counted
    return LoanEmiSplit(lid, t.total, 0.0)
}

internal fun AccountingEngine.isLegacyLoanEmiExpenseImpl(t: TxnEntity): Boolean =
    t.type == "Expense" && t.partyName.startsWith("Loan EMI:", ignoreCase = true)

internal fun AccountingEngine.isLoanEmiTxnImpl(t: TxnEntity): Boolean =
    t.type == "Loan EMI" || isLegacyLoanEmiExpense(t)

internal fun AccountingEngine.matchesLoanStatementTxnImpl(t: TxnEntity, loan: LoanEntity): Boolean {
    if (t.type != "Loan EMI" && t.type != "Loan Receipt" && !isLegacyLoanEmiExpense(t)) return false
    val lid = parseLoanId(t.note)
    return if (lid > 0L) lid == loan.id else (loan.title.isNotBlank() && t.partyName.contains(loan.title, ignoreCase = true))
}

internal fun AccountingEngine.parseAssetLinkImpl(note: String): AssetTxnLink? {
    val aid = readTag(note, "ASSET_ID")?.toLongOrNull() ?: return null
    val op = readTag(note, "ASSET_OP") ?: ""
    val bv = readTag(note, "ASSET_BV")?.let { parseFiniteDoubleOrNull(it) } ?: 0.0
    return AssetTxnLink(aid, op, bv)
}

internal fun AccountingEngine.encodeGodownXferTagImpl(itemId: Long, fromG: String, toG: String, qty: Double): String =
    "[GDN_XFER:$itemId:${b64Enc(fromG)}:${b64Enc(toG)}:$qty]"

internal fun AccountingEngine.parseGodownXferLinkImpl(note: String): GodownXferLink? {
    val raw = readTag(note, "GDN_XFER") ?: return null
    val p = raw.split(":")
    if (p.size != 4) return null
    val iid = p[0].toLongOrNull() ?: return null
    val q = parseFiniteDoubleOrNull(p[3]) ?: return null
    return GodownXferLink(iid, b64Dec(p[1]), b64Dec(p[2]), q)
}

internal fun AccountingEngine.encodeStockAdjTagImpl(itemId: Long, variantName: String, signedDelta: Double): String =
    "[STK_ADJ:$itemId:${b64Enc(variantName)}:$signedDelta]"

internal fun AccountingEngine.parseStockAdjLinkImpl(note: String): StockAdjLink? {
    val raw = readTag(note, "STK_ADJ") ?: return null
    val p = raw.split(":")
    if (p.size != 3) return null
    val iid = p[0].toLongOrNull() ?: return null
    val d = parseFiniteDoubleOrNull(p[2]) ?: return null
    return StockAdjLink(iid, b64Dec(p[1]), d)
}

internal fun AccountingEngine.encodeOpeningAdjTagImpl(signedDelta: Double): String = "[OP_ADJ:$signedDelta]"

internal fun AccountingEngine.parseOpeningAdjDeltaImpl(note: String): Double? = readTag(note, "OP_ADJ")?.let { parseFiniteDoubleOrNull(it) }

internal fun AccountingEngine.syncOpeningAdjTagImpl(note: String, newAbsTotal: Double): String {
    val oldSigned = parseOpeningAdjDelta(note) ?: 0.0
    val newSigned = if (oldSigned < 0.0) -abs(newAbsTotal) else abs(newAbsTotal)
    return encodeTag(note, "OP_ADJ", newSigned.toString())
}

/**
 * Remaps all internal entity-ID tags embedded in TxnEntity.note during backup restore / FY archive clone.
 */
internal fun AccountingEngine.remapBillAllocTagImpl(rawNote: String, txnIdMap: Map<Long, Long>): String {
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

internal fun AccountingEngine.remapTxnNoteTagsImpl(
    rawNote: String,
    partyIdMap: Map<Long, Long>,
    itemIdMap: Map<Long, Long>,
    chequeIdMap: Map<Long, Long>,
    loanIdMap: Map<Long, Long>,
    assetIdMap: Map<Long, Long>,
    prodIdMap: Map<Long, Long>,
    txnIdMap: Map<Long, Long>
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
internal fun AccountingEngine.remapProdNoteTagsImpl(rawNote: String, itemIdMap: Map<Long, Long>): String {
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

internal fun AccountingEngine.encodeAdjustDirTagImpl(note: String, isAdd: Boolean): String =
    encodeTag(note, "DIR", if (isAdd) "+" else "-")

internal fun AccountingEngine.isNegativeAdjustImpl(t: TxnEntity): Boolean = when (readTag(t.note, "DIR")) {
    "-" -> true
    "+" -> false
    else -> t.partyName.contains("(-)") || t.note.startsWith("[-]")
}

internal fun AccountingEngine.encodeBankTransferTagImpl(fromLabel: String, toLabel: String): String =
    "[BXFER:${b64Enc(fromLabel.trim())}:${b64Enc(toLabel.trim())}]"

internal fun AccountingEngine.parseBankTransferLinkImpl(t: TxnEntity): Pair<String, String>? {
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

internal fun AccountingEngine.encodeSplitPayTagImpl(cashAmt: Double, bankAmt: Double, bankName: String): String =
    "[SPLIT_PAY:${"%.2f".format(Locale.US, round2(cashAmt.coerceAtLeast(0.0)))}:${"%.2f".format(Locale.US, round2(bankAmt.coerceAtLeast(0.0)))}:${b64Enc(bankName.trim())}]"

internal fun AccountingEngine.parseSplitPaymentImpl(note: String): SplitPayment? {
    val raw = readTag(note, "SPLIT_PAY") ?: return null
    val parts = raw.split(":")
    if (parts.size < 2) return null
    val cAmt = parseFiniteDoubleOrNull(parts[0]) ?: return null
    val bAmt = parseFiniteDoubleOrNull(parts[1]) ?: return null
    val bName = if (parts.size >= 3 && parts[2].isNotBlank()) b64Dec(parts[2]).trim() else ""
    return SplitPayment(round2(cAmt.coerceAtLeast(0.0)), round2(bAmt.coerceAtLeast(0.0)), bName)
}

private fun AccountingEngine.fmtCompactAmt(v: Double): String {
    val c = round2(v)
    return if (c % 1.0 == 0.0) "%.0f".format(Locale.US, c) else "%.2f".format(Locale.US, c)
}

/**
 * Human-readable payment mode label for PDFs, receipts, thermal slips & WhatsApp summaries.
 * Expands Split payments into Cash + Bank/UPI breakup when [SPLIT_PAY] metadata is present.
 */
internal fun AccountingEngine.formatPayModeDisplayImpl(txn: TxnEntity, currencySymbol: String, includeBankName: Boolean): String {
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

internal fun AccountingEngine.encodeAssetSnapTagImpl(asset: AssetEntity): String =
    "[ASSET_SNAP:${b64Enc(gson.toJson(asset))}]"

internal fun AccountingEngine.parseAssetSnapImpl(note: String, fallbackFirmId: Long): AssetEntity? {
    val raw = readTag(note, "ASSET_SNAP") ?: return null
    return try {
        val parsed = gson.fromJson(b64Dec(raw), AssetEntity::class.java) ?: return null
        if (fallbackFirmId != 0L) parsed.copy(firmId = fallbackFirmId) else parsed
    } catch (_: Exception) {
        null
    }
}

internal fun AccountingEngine.fyStartDateFromLabelImpl(fyLabel: String): String {
    val m = Regex("(\\d{2,4})\\s*[-/]\\s*(\\d{2,4})").find(fyLabel) ?: return ""
    val y1 = m.groupValues[1].toIntOrNull() ?: return ""
    val fullYr = if (y1 < 100) 2000 + y1 else y1
    return "$fullYr-04-01"
}

internal fun AccountingEngine.parseConvertedToRefImpl(note: String): String? = readTag(note, "CONV_TO")
internal fun AccountingEngine.parseConvertedFromRefImpl(note: String): String? = readTag(note, "CONV_FROM")

internal fun AccountingEngine.encodePartyGstinTagImpl(note: String, gstin: String): String {
    val clean = normalizeGstin(gstin)
    return if (clean.isBlank()) {
        note.replace(Regex("\\[PGSTIN:[^\\]]*]"), "").replace(Regex("\\s{2,}"), " ").trim()
    } else {
        encodeTag(note, "PGSTIN", clean)
    }
}

internal fun AccountingEngine.parsePartyGstinTagImpl(note: String): String =
    readTag(note, "PGSTIN")?.let { normalizeGstin(it) }.orEmpty()

/**
 * Resolves a voucher's party GSTIN with deleted-party continuity:
 * 1) Live party matched by ID (reflects typo fixes / newly added GSTIN)
 * 2) Frozen [PGSTIN:...] snapshot stored on the voucher (survives party deletion)
 * 3) Legacy name match fallback when partyId is absent or missing without snapshot
 */
internal fun AccountingEngine.resolvePartyGstinForTxnImpl(
    t: TxnEntity,
    partyById: Map<Long, PartyEntity>,
    partyByNameLower: Map<String, PartyEntity>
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

internal fun AccountingEngine.encodePartyXferTagImpl(fromId: Long, toId: Long): String = "[XFER:$fromId:$toId]"

internal fun AccountingEngine.parsePartyXferLinkImpl(note: String): PartyXferLink? {
    val raw = readTag(note, "XFER") ?: return null
    val p = raw.split(":")
    if (p.size != 2) return null
    val f = p[0].toLongOrNull() ?: return null
    val t = p[1].toLongOrNull() ?: return null
    return PartyXferLink(f, t)
}

internal fun AccountingEngine.parseProdUsedListImpl(note: String): List<ProdUsedItem> {
    val raw = readTag(note, "USED") ?: return emptyList()
    return try {
        gson.fromJson<List<ProdUsedItem>>(b64Dec(raw), prodUsedListType) ?: emptyList()
    } catch (_: Exception) { emptyList() }
}

internal fun AccountingEngine.encodeProdUsedNoteImpl(baseNote: String, used: List<ProdUsedItem>, extraOverhead: Double): String {
    val usedEnc = b64Enc(gson.toJson(used))
    var n = baseNote.trim()
    n = encodeTag(n, "USED", usedEnc)
    if (extraOverhead > 0.0) n = encodeTag(n, "MFG_OH", "%.2f".format(java.util.Locale.US, extraOverhead))
    return n
}

internal fun AccountingEngine.parseProdIdImpl(note: String): Long = readTag(note, "PROD_ID")?.toLongOrNull() ?: 0L

internal fun AccountingEngine.parseProdVariantImpl(p: ProductionEntity): String {
    readTag(p.note, "VAR")?.let { return b64Dec(it) }
    return parseProdUsedList(p.note).firstOrNull { it.isFg }?.variantName ?: ""
}

internal fun AccountingEngine.parseProdPayModeImpl(p: ProductionEntity): String = readTag(p.note, "PAY") ?: "Cost Only"

internal fun AccountingEngine.parseProdBankNameImpl(p: ProductionEntity): String =
    readTag(p.note, "BANK")?.let { b64Dec(it) } ?: ""

internal fun AccountingEngine.parseProdMatsSnapshotImpl(p: ProductionEntity): List<com.salab.accounting.ui.BomMaterial> {
    val raw = readTag(p.note, "MATS") ?: return emptyList()
    return try {
        gson.fromJson<List<com.salab.accounting.ui.BomMaterial>>(b64Dec(raw), bomMatListType) ?: emptyList()
    } catch (_: Exception) { emptyList() }
}

internal fun AccountingEngine.parseProdExtrasSnapshotImpl(p: ProductionEntity): List<com.salab.accounting.ui.BomExtraCost> {
    val raw = readTag(p.note, "EX") ?: return emptyList()
    return try {
        gson.fromJson<List<com.salab.accounting.ui.BomExtraCost>>(b64Dec(raw), bomExtraListType) ?: emptyList()
    } catch (_: Exception) { emptyList() }
}

internal fun AccountingEngine.encodeProdFullNoteImpl(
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

internal fun AccountingEngine.parseProdOverheadImpl(p: ProductionEntity): Double {
    return readTag(p.note, "MFG_OH")?.let { parseFiniteDoubleOrNull(it) } ?: 0.0
}

internal fun AccountingEngine.resolveExtraPayModeImpl(ex: com.salab.accounting.ui.BomExtraCost, fallbackMode: String): String =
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

internal fun AccountingEngine.resolveExtraBankNameImpl(ex: com.salab.accounting.ui.BomExtraCost, fallbackBank: String, fallbackMode: String): String {
    if (resolveExtraPayMode(ex, fallbackMode) != "Bank / UPI") return ""
    val explicit = ex.bankName?.trim().orEmpty()
    return explicit.ifBlank { fallbackBank.trim() }
}

internal fun AccountingEngine.summarizeExtraPayModeImpl(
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

internal fun AccountingEngine.buildMfgOverheadPostingsImpl(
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
internal fun AccountingEngine.formatProdOverheadBreakupImpl(prod: ProductionEntity, currencySymbol: String): String {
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

internal fun AccountingEngine.deleteTxnNoteSafeImpl(note: String): String = stripInternalTags(note)
