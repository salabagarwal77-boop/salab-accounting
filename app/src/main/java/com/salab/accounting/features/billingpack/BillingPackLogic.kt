package com.salab.accounting.features.billingpack

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

// ---------- 1. MULTI-LINE ADDITIONAL BILL CHARGES ----------

data class BillExtraCharge(
    val label: String,
    val amount: Double,
    val gstPct: Double = 0.0
) {
    fun taxAmount(): Double {
        val safeAmt = if (amount.isFinite()) amount else 0.0
        val safeGst = if (gstPct.isFinite() && gstPct > 0.0) gstPct else 0.0
        return round(safeAmt * safeGst) / 100.0
    }

    fun totalWithTax(): Double {
        val safeAmt = if (amount.isFinite()) amount else 0.0
        return round((safeAmt + taxAmount()) * 100.0) / 100.0
    }
}

object ExtraChargesCodec {

    const val TAG_KEY = "CHGS"
    const val MAX_CHARGES = 8

    val DEFAULT_CHARGE_PRESETS = listOf(
        "Freight / Bhada",
        "Hamali / Tulai",
        "Packing",
        "Forwarding",
        "Insurance"
    )

    private val gson = Gson()
    private val listType = object : TypeToken<List<BillExtraCharge>>() {}.type
    private val tagRegex = Regex("\\[$TAG_KEY:([^\\]]*)]")
    private const val B64_URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private fun round2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun totalBase(charges: List<BillExtraCharge>): Double =
        round2(charges.sumOf { if (it.amount.isFinite()) it.amount else 0.0 })

    fun totalTax(charges: List<BillExtraCharge>): Double =
        round2(charges.sumOf { it.taxAmount() })

    fun totalWithTax(charges: List<BillExtraCharge>): Double =
        round2(totalBase(charges) + totalTax(charges))

    fun summaryLabel(charges: List<BillExtraCharge>): String =
        charges.map { it.label.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" + ")
            .take(48)

    fun parseCharges(note: String): List<BillExtraCharge> {
        if (note.isBlank()) return emptyList()
        val encoded = tagRegex.find(note)?.groupValues?.get(1)?.trim().orEmpty()
        if (encoded.isEmpty()) return emptyList()
        return try {
            val json = String(urlB64Decode(encoded), Charsets.UTF_8)
            val raw: List<BillExtraCharge> = gson.fromJson(json, listType) ?: emptyList()
            raw.filter { it.label.isNotBlank() && it.amount.isFinite() && abs(it.amount) > 0.0001 }
                .take(MAX_CHARGES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun stripChargesTag(note: String): String =
        note.replace(tagRegex, "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

    fun encodeChargesTag(baseNote: String, charges: List<BillExtraCharge>): String {
        val cleaned = stripChargesTag(baseNote)
        val valid = charges
            .map {
                BillExtraCharge(
                    label = it.label.trim().take(30),
                    amount = round2(it.amount),
                    gstPct = if (it.gstPct.isFinite() && it.gstPct > 0.0) round2(it.gstPct) else 0.0
                )
            }
            .filter { it.label.isNotEmpty() && abs(it.amount) > 0.0001 }
            .take(MAX_CHARGES)
        if (valid.isEmpty()) return cleaned
        val encoded = urlB64Encode(gson.toJson(valid).toByteArray(Charsets.UTF_8))
        val tag = "[$TAG_KEY:$encoded]"
        return if (cleaned.isBlank()) tag else "$cleaned $tag"
    }

    private fun urlB64Encode(bytes: ByteArray): String {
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
            sb.append(B64_URL[(triple ushr 18) and 0x3F])
            sb.append(B64_URL[(triple ushr 12) and 0x3F])
            if (has1) sb.append(B64_URL[(triple ushr 6) and 0x3F])
            if (has2) sb.append(B64_URL[triple and 0x3F])
            i += 3
        }
        return sb.toString()
    }

    private fun b64Val(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch.code - 'A'.code
        in 'a'..'z' -> ch.code - 'a'.code + 26
        in '0'..'9' -> ch.code - '0'.code + 52
        '-' -> 62
        '_' -> 63
        else -> -1
    }

    private fun urlB64Decode(encoded: String): ByteArray {
        val clean = encoded.trimEnd('=').filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val v0 = b64Val(clean[i])
            val v1 = if (i + 1 < clean.length) b64Val(clean[i + 1]) else -1
            if (v0 < 0 || v1 < 0) throw IllegalArgumentException("Invalid URL-safe Base64")
            val has2 = i + 2 < clean.length
            val has3 = i + 3 < clean.length
            val v2 = if (has2) b64Val(clean[i + 2]) else 0
            val v3 = if (has3) b64Val(clean[i + 3]) else 0
            if (v2 < 0 || v3 < 0) throw IllegalArgumentException("Invalid URL-safe Base64")
            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (has2) out.add(((triple ushr 8) and 0xFF).toByte())
            if (has3) out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }
}

// ---------- 2. COMPOUND / DUAL UNIT & LOOSE QTY HELPERS ----------

object CompoundUnitHelper {

    private val LOOSE_DECIMAL_UNITS = setOf("kg", "grm", "gm", "g", "ltr", "lt", "ml", "mtr", "m", "ft")

    private fun round4(v: Double): Double = if (v.isFinite()) round(v * 10000.0) / 10000.0 else 0.0

    fun fmtCompact(v: Double): String {
        if (!v.isFinite()) return "0"
        val r = round4(v)
        return if (r % 1.0 == 0.0) {
            "%.0f".format(Locale.US, r)
        } else {
            "%.4f".format(Locale.US, r).trimEnd('0').trimEnd('.')
        }
    }

    fun convertRateBetweenUnits(
        currentRate: Double,
        fromUnit: String,
        toUnit: String,
        primaryUnit: String,
        secondaryUnit: String,
        convFactor: Double
    ): Double {
        if (!currentRate.isFinite() || currentRate <= 0.0) return currentRate
        if (secondaryUnit.isBlank() || !convFactor.isFinite() || convFactor <= 0.0) return currentRate
        val fromPrimary = fromUnit.equals(primaryUnit, ignoreCase = true)
        val fromSec = fromUnit.equals(secondaryUnit, ignoreCase = true)
        val toPrimary = toUnit.equals(primaryUnit, ignoreCase = true)
        val toSec = toUnit.equals(secondaryUnit, ignoreCase = true)
        return when {
            fromPrimary && toSec -> round4(currentRate / convFactor)
            fromSec && toPrimary -> round4(currentRate * convFactor)
            else -> currentRate
        }
    }

    fun convertQtyToBase(
        qty: Double,
        selectedUnit: String,
        primaryUnit: String,
        secondaryUnit: String,
        convFactor: Double
    ): Double {
        if (!qty.isFinite() || qty <= 0.0) return 0.0
        if (secondaryUnit.isNotBlank() && convFactor.isFinite() && convFactor > 0.0 &&
            selectedUnit.equals(secondaryUnit, ignoreCase = true)
        ) {
            return round4(qty / convFactor)
        }
        return round4(qty)
    }

    fun formatLooseQtyHint(
        qty: Double,
        selectedUnit: String,
        primaryUnit: String,
        secondaryUnit: String,
        convFactor: Double
    ): String {
        if (!qty.isFinite() || qty <= 0.0 || primaryUnit.isBlank() || secondaryUnit.isBlank() || convFactor <= 0.0) {
            return ""
        }
        return when {
            selectedUnit.equals(primaryUnit, ignoreCase = true) -> {
                val eqSec = qty * convFactor
                "${fmtCompact(qty)} $primaryUnit = ${fmtCompact(eqSec)} $secondaryUnit"
            }
            selectedUnit.equals(secondaryUnit, ignoreCase = true) -> {
                val eqBase = qty / convFactor
                "${fmtCompact(qty)} $secondaryUnit = ${fmtCompact(eqBase)} $primaryUnit"
            }
            else -> ""
        }
    }

    fun quickQtyPresets(unit: String): List<Double> {
        val u = unit.trim().lowercase(Locale.US)
        return if (u in LOOSE_DECIMAL_UNITS) {
            listOf(0.25, 0.5, 1.0, 2.0, 5.0)
        } else if (u == "dzn") {
            listOf(0.5, 1.0, 2.0, 5.0, 10.0)
        } else {
            listOf(1.0, 2.0, 5.0, 10.0, 12.0)
        }
    }
}

// ---------- 3. CREDIT LIMIT & OVERDUE GUARD ----------

enum class CreditGuardMode(val id: String, val label: String) {
    OFF("off", "OFF (No alert)"),
    WARN("warn", "Warn Only"),
    PIN_BLOCK("pin_block", "Owner PIN Override");

    companion object {
        fun fromId(raw: String?): CreditGuardMode =
            values().find { it.id == raw } ?: WARN
    }
}

enum class CreditGuardAction {
    ALLOW,
    WARN,
    BLOCK_PIN_OVERRIDE
}

data class CreditGuardResult(
    val action: CreditGuardAction,
    val limitExceeded: Boolean,
    val overdueExceeded: Boolean,
    val projectedBalance: Double,
    val creditLimit: Double,
    val excessAmount: Double,
    val oldestOverdueDays: Long,
    val maxOverdueDays: Int,
    val message: String
)

object CreditGuardLogic {

    fun evaluate(
        mode: CreditGuardMode,
        voucherType: String,
        currentPartyBalance: Double,
        newBillDueAmount: Double,
        partyCreditLimit: Double,
        oldestOverdueDays: Long,
        maxOverdueDays: Int,
        hasOwnerPin: Boolean
    ): CreditGuardResult {
        val projected = round((currentPartyBalance + newBillDueAmount.coerceAtLeast(0.0)) * 100.0) / 100.0
        val isCreditSale = voucherType == "Sale" && newBillDueAmount > 0.005
        val limitHit = isCreditSale && partyCreditLimit > 0.0 && projected > partyCreditLimit + 0.005
        val overdueHit = isCreditSale && maxOverdueDays > 0 && oldestOverdueDays > maxOverdueDays.toLong()
        val excess = if (limitHit) round((projected - partyCreditLimit) * 100.0) / 100.0 else 0.0

        if (mode == CreditGuardMode.OFF || (!limitHit && !overdueHit)) {
            return CreditGuardResult(
                action = CreditGuardAction.ALLOW,
                limitExceeded = limitHit,
                overdueExceeded = overdueHit,
                projectedBalance = projected,
                creditLimit = partyCreditLimit,
                excessAmount = excess,
                oldestOverdueDays = oldestOverdueDays,
                maxOverdueDays = maxOverdueDays,
                message = ""
            )
        }

        val parts = mutableListOf<String>()
        if (limitHit) {
            parts.add(
                "Credit limit exceeded: naya balance ₹%.0f, limit ₹%.0f se ₹%.0f zyada hai."
                    .format(Locale.US, projected, partyCreditLimit, excess)
            )
        }
        if (overdueHit) {
            parts.add(
                "Overdue alert: sabse purana bill $oldestOverdueDays din purana hai (limit: $maxOverdueDays din)."
            )
        }
        val act = if (mode == CreditGuardMode.PIN_BLOCK && hasOwnerPin) {
            CreditGuardAction.BLOCK_PIN_OVERRIDE
        } else {
            CreditGuardAction.WARN
        }
        return CreditGuardResult(
            action = act,
            limitExceeded = limitHit,
            overdueExceeded = overdueHit,
            projectedBalance = projected,
            creditLimit = partyCreditLimit,
            excessAmount = excess,
            oldestOverdueDays = oldestOverdueDays,
            maxOverdueDays = maxOverdueDays,
            message = parts.joinToString("\n")
        )
    }
}

// ---------- 4. LAST SOLD RATE MEMORY ----------

data class LastPartyItemRate(
    val rate: Double,
    val qty: Double,
    val unit: String,
    val date: String,
    val billNo: String
)

data class SaleHistoryCandidate(
    val txnId: Long,
    val partyId: Long,
    val txnType: String,
    val date: String,
    val billNo: String,
    val itemId: Long,
    val rate: Double,
    val qty: Double,
    val unit: String
)

object LastRateMemory {

    fun findLatestForPartyItem(
        history: List<SaleHistoryCandidate>,
        partyId: Long,
        itemId: Long,
        txnType: String
    ): LastPartyItemRate? {
        if (partyId <= 0L || itemId <= 0L) return null
        val best = history
            .filter { it.partyId == partyId && it.itemId == itemId && it.txnType == txnType && it.rate > 0.0 }
            .maxWithOrNull(compareBy<SaleHistoryCandidate> { it.date }.thenBy { it.txnId })
            ?: return null
        return LastPartyItemRate(
            rate = best.rate,
            qty = best.qty,
            unit = best.unit,
            date = best.date,
            billNo = best.billNo
        )
    }
}

// ---------- 5. RECURRING / AUTO-REPEAT BILLS ----------

enum class RecurringFrequency(val id: String, val label: String) {
    WEEKLY("weekly", "Weekly"),
    MONTHLY("monthly", "Monthly"),
    QUARTERLY("quarterly", "Quarterly"),
    YEARLY("yearly", "Yearly");

    companion object {
        fun fromId(raw: String?): RecurringFrequency =
            values().find { it.id == raw } ?: MONTHLY
    }
}

data class RecurringBillTemplate(
    val id: Long,
    val firmId: Long,
    val title: String,
    val frequencyId: String,
    val nextDueDate: String,
    val lastGeneratedDate: String = "",
    val voucherType: String,
    val partyId: Long,
    val partyName: String,
    val totalAmt: Double,
    val sourceTxnJson: String,
    val active: Boolean = true
) {
    val frequency: RecurringFrequency get() = RecurringFrequency.fromId(frequencyId)
}

object RecurringDateHelper {

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 30
    }

    private fun parseIso(iso: String): Triple<Int, Int, Int>? {
        val parts = iso.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (y !in 1970..2100 || m !in 1..12 || d !in 1..daysInMonth(y, m)) return null
        return Triple(y, m, d)
    }

    private fun formatIso(y: Int, m: Int, d: Int): String =
        "%04d-%02d-%02d".format(Locale.US, y, m, d)

    fun addDays(iso: String, days: Int): String {
        val parsed = parseIso(iso) ?: return iso
        var y = parsed.first
        var m = parsed.second
        var d = parsed.third + days
        while (d > daysInMonth(y, m)) {
            d -= daysInMonth(y, m)
            m++
            if (m > 12) {
                m = 1
                y++
            }
        }
        while (d < 1) {
            m--
            if (m < 1) {
                m = 12
                y--
            }
            d += daysInMonth(y, m)
        }
        return formatIso(y, m, d)
    }

    fun addMonthsClamped(iso: String, months: Int): String {
        val parsed = parseIso(iso) ?: return iso
        val totalMonths = (parsed.first * 12 + (parsed.second - 1)) + months
        val y = totalMonths / 12
        val m = (totalMonths % 12) + 1
        val d = parsed.third.coerceAtMost(daysInMonth(y, m))
        return formatIso(y, m, d)
    }

    fun nextDueDateIso(currentDueIso: String, frequency: RecurringFrequency): String = when (frequency) {
        RecurringFrequency.WEEKLY -> addDays(currentDueIso, 7)
        RecurringFrequency.MONTHLY -> addMonthsClamped(currentDueIso, 1)
        RecurringFrequency.QUARTERLY -> addMonthsClamped(currentDueIso, 3)
        RecurringFrequency.YEARLY -> addMonthsClamped(currentDueIso, 12)
    }

    fun isDueOnOrBefore(nextDueIso: String, todayIso: String): Boolean {
        if (nextDueIso.isBlank() || todayIso.isBlank()) return false
        return nextDueIso.trim() <= todayIso.trim()
    }
}
