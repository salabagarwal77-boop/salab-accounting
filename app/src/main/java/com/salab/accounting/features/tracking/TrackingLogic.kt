package com.salab.accounting.features.tracking

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

// ---------- 1. PURE-JVM ISO DATE MATH (API 24+ SAFE, ZERO java.time) ----------

object TrackingDateHelper {

    fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 30
    }

    fun parseIso(iso: String): Triple<Int, Int, Int>? {
        val parts = iso.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (y !in 1970..2100 || m !in 1..12 || d !in 1..daysInMonth(y, m)) return null
        return Triple(y, m, d)
    }

    fun isValidIsoDate(iso: String): Boolean = parseIso(iso) != null

    /**
     * Howard Hinnant days-from-civil algorithm: exact Gregorian day count since 1970-01-01.
     */
    fun toEpochDay(iso: String): Long? {
        val parsed = parseIso(iso) ?: return null
        val yRaw = parsed.first.toLong()
        val m = parsed.second.toLong()
        val d = parsed.third.toLong()
        val y = if (m <= 2L) yRaw - 1L else yRaw
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val mp = if (m > 2L) m - 3L else m + 9L
        val doy = (153L * mp + 2L) / 5L + d - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }

    fun daysBetween(fromIso: String, toIso: String): Long? {
        val a = toEpochDay(fromIso) ?: return null
        val b = toEpochDay(toIso) ?: return null
        return b - a
    }

    fun addMonthsClamped(iso: String, months: Int): String {
        val parsed = parseIso(iso) ?: return ""
        val totalMonths = (parsed.first * 12 + (parsed.second - 1)) + months
        if (totalMonths < 0) return ""
        val y = totalMonths / 12
        val m = (totalMonths % 12) + 1
        val d = parsed.third.coerceAtMost(daysInMonth(y, m))
        return "%04d-%02d-%02d".format(Locale.US, y, m, d)
    }

    fun formatDisplayShort(iso: String): String {
        val parsed = parseIso(iso) ?: return iso
        return "%02d/%02d/%04d".format(Locale.US, parsed.third, parsed.second, parsed.first)
    }
}

// ---------- 2. BATCH & EXPIRY ALERTS (30 / 60 / 90 DAYS + FEFO) ----------

enum class ExpiryBucket(val id: String, val label: String) {
    EXPIRED("expired", "Expired"),
    DAYS_30("30d", "≤ 30 Days"),
    DAYS_60("60d", "31–60 Days"),
    DAYS_90("90d", "61–90 Days"),
    SAFE("safe", "> 90 Days"),
    NO_EXPIRY("none", "No Expiry")
}

data class BatchInput(
    val id: Long,
    val itemId: Long,
    val itemName: String,
    val batchNo: String,
    val mfgDate: String = "",
    val expiryDate: String = "",
    val qty: Double = 0.0,
    val mrp: Double = 0.0,
    val purchRate: Double = 0.0,
    val supplierName: String = ""
)

data class BatchExpiryStatus(
    val batch: BatchInput,
    val daysToExpiry: Long?,
    val bucket: ExpiryBucket,
    val stockValueAtCost: Double
)

data class BatchExpirySummary(
    val expiredCount: Int,
    val expiredQty: Double,
    val expiredValue: Double,
    val d30Count: Int,
    val d30Value: Double,
    val d60Count: Int,
    val d90Count: Int,
    val activeSafeCount: Int,
    val alertCount: Int // expired + expiring <= 30d (with qty > 0)
)

object BatchExpiryAnalyzer {

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun classifyBucket(daysToExpiry: Long?): ExpiryBucket = when {
        daysToExpiry == null -> ExpiryBucket.NO_EXPIRY
        daysToExpiry < 0L -> ExpiryBucket.EXPIRED
        daysToExpiry <= 30L -> ExpiryBucket.DAYS_30
        daysToExpiry <= 60L -> ExpiryBucket.DAYS_60
        daysToExpiry <= 90L -> ExpiryBucket.DAYS_90
        else -> ExpiryBucket.SAFE
    }

    /**
     * Evaluates batches against todayIso and returns them sorted in FEFO order (First Expired, First Out).
     */
    fun analyzeBatches(batches: List<BatchInput>, todayIso: String): List<BatchExpiryStatus> {
        return batches.map { b ->
            val days = if (b.expiryDate.isNotBlank()) TrackingDateHelper.daysBetween(todayIso, b.expiryDate) else null
            val unitRate = if (b.purchRate > 0.0) b.purchRate else b.mrp
            val valCost = r2(b.qty.coerceAtLeast(0.0) * unitRate.coerceAtLeast(0.0))
            BatchExpiryStatus(
                batch = b,
                daysToExpiry = days,
                bucket = classifyBucket(days),
                stockValueAtCost = valCost
            )
        }.sortedWith(
            compareBy<BatchExpiryStatus> { it.daysToExpiry == null }
                .thenBy { it.daysToExpiry ?: Long.MAX_VALUE }
                .thenBy { it.batch.itemName.lowercase(Locale.US) }
                .thenBy { it.batch.batchNo.lowercase(Locale.US) }
        )
    }

    fun summarize(statuses: List<BatchExpiryStatus>): BatchExpirySummary {
        var expCnt = 0; var expQty = 0.0; var expVal = 0.0
        var d30Cnt = 0; var d30Val = 0.0
        var d60Cnt = 0; var d90Cnt = 0; var safeCnt = 0
        statuses.forEach { st ->
            if (st.batch.qty <= 0.0001) return@forEach
            when (st.bucket) {
                ExpiryBucket.EXPIRED -> {
                    expCnt++
                    expQty += st.batch.qty
                    expVal += st.stockValueAtCost
                }
                ExpiryBucket.DAYS_30 -> {
                    d30Cnt++
                    d30Val += st.stockValueAtCost
                }
                ExpiryBucket.DAYS_60 -> d60Cnt++
                ExpiryBucket.DAYS_90 -> d90Cnt++
                ExpiryBucket.SAFE, ExpiryBucket.NO_EXPIRY -> safeCnt++
            }
        }
        return BatchExpirySummary(
            expiredCount = expCnt,
            expiredQty = r2(expQty),
            expiredValue = r2(expVal),
            d30Count = d30Cnt,
            d30Value = r2(d30Val),
            d60Count = d60Cnt,
            d90Count = d90Cnt,
            activeSafeCount = safeCnt,
            alertCount = expCnt + d30Cnt
        )
    }
}

// ---------- 3. SERIAL / IMEI & WARRANTY TRACKER ----------

enum class SerialStatus(val label: String) {
    IN_STOCK("In Stock"),
    SOLD("Sold"),
    RETURNED("Returned"),
    DEFECTIVE("Defective");

    companion object {
        val ALL_LABELS = values().map { it.label }
        fun fromLabel(raw: String?): SerialStatus =
            values().find { it.label.equals(raw?.trim(), ignoreCase = true) } ?: IN_STOCK
    }
}

enum class WarrantyState(val label: String) {
    ACTIVE("Under Warranty"),
    EXPIRING_SOON("Expiring ≤ 30d"),
    EXPIRED("Warranty Over"),
    NONE("No Warranty")
}

data class SerialInput(
    val id: Long,
    val itemId: Long,
    val itemName: String,
    val serialNo: String,
    val imei2: String = "",
    val status: String = "In Stock",
    val warrantyMonths: Int = 0,
    val warrantyExpiry: String = "",
    val partyName: String = "",
    val billNo: String = "",
    val saleDate: String = ""
)

object SerialWarrantyAnalyzer {

    fun computeWarrantyExpiry(saleDateIso: String, warrantyMonths: Int): String {
        if (warrantyMonths <= 0 || !TrackingDateHelper.isValidIsoDate(saleDateIso)) return ""
        return TrackingDateHelper.addMonthsClamped(saleDateIso, warrantyMonths)
    }

    fun evaluateWarranty(warrantyExpiryIso: String, todayIso: String): Pair<WarrantyState, Long?> {
        if (warrantyExpiryIso.isBlank()) return WarrantyState.NONE to null
        val days = TrackingDateHelper.daysBetween(todayIso, warrantyExpiryIso) ?: return WarrantyState.NONE to null
        return when {
            days < 0L -> WarrantyState.EXPIRED to days
            days <= 30L -> WarrantyState.EXPIRING_SOON to days
            else -> WarrantyState.ACTIVE to days
        }
    }

    fun isValidSerialFormat(raw: String): Boolean {
        val clean = raw.trim()
        return clean.length in 3..40 && clean.none { it.isWhitespace() }
    }

    fun filterSerials(
        serials: List<SerialInput>,
        query: String,
        statusFilter: String = "All"
    ): List<SerialInput> {
        val q = query.trim().lowercase(Locale.US)
        return serials.filter { s ->
            val stOk = statusFilter == "All" || s.status.equals(statusFilter, ignoreCase = true)
            val qOk = q.isEmpty() ||
                s.serialNo.lowercase(Locale.US).contains(q) ||
                s.imei2.lowercase(Locale.US).contains(q) ||
                s.itemName.lowercase(Locale.US).contains(q) ||
                s.partyName.lowercase(Locale.US).contains(q) ||
                s.billNo.lowercase(Locale.US).contains(q)
            stOk && qOk
        }
    }
}

// ---------- 4. MANUFACTURING WASTAGE, SCRAP & BY-PRODUCT RECOVERY ----------

data class MfgYieldMetrics(
    val expectedQty: Double,
    val actualGoodQty: Double,
    val wastageQty: Double,
    val scrapQty: Double,
    val yieldPct: Double,
    val wastagePct: Double,
    val scrapRecoveryValue: Double,
    val byProductRecoveryValue: Double,
    val totalRecoveryCredit: Double,
    val grossBatchCost: Double,
    val netEffectiveCost: Double,
    val netUnitCost: Double
)

object MfgYieldCalculator {

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun computeMetrics(
        expectedQty: Double,
        actualGoodQty: Double,
        explicitWastageQty: Double? = null,
        scrapQty: Double = 0.0,
        scrapValue: Double = 0.0,
        byProductValue: Double = 0.0,
        grossBatchCost: Double = 0.0
    ): MfgYieldMetrics {
        val safeExp = if (expectedQty.isFinite() && expectedQty > 0.0) expectedQty else 0.0
        val safeGood = if (actualGoodQty.isFinite() && actualGoodQty > 0.0) actualGoodQty else 0.0
        val safeScrapQty = if (scrapQty.isFinite() && scrapQty > 0.0) scrapQty else 0.0
        val autoWastage = if (safeExp > 0.0) (safeExp - safeGood - safeScrapQty).coerceAtLeast(0.0) else 0.0
        val finalWastage = if (explicitWastageQty != null && explicitWastageQty.isFinite() && explicitWastageQty >= 0.0) {
            explicitWastageQty
        } else {
            autoWastage
        }
        val yieldPct = if (safeExp > 0.0) r2((safeGood / safeExp) * 100.0) else 0.0
        val totalLossQty = finalWastage + safeScrapQty
        val wastePct = if (safeExp > 0.0) r2((totalLossQty / safeExp) * 100.0) else 0.0
        val safeScrapVal = r2((if (scrapValue.isFinite()) scrapValue else 0.0).coerceAtLeast(0.0))
        val safeByProdVal = r2((if (byProductValue.isFinite()) byProductValue else 0.0).coerceAtLeast(0.0))
        val recoveryCredit = r2(safeScrapVal + safeByProdVal)
        val safeGrossCost = r2((if (grossBatchCost.isFinite()) grossBatchCost else 0.0).coerceAtLeast(0.0))
        val netCost = if (safeGrossCost > 0.0) r2((safeGrossCost - recoveryCredit).coerceAtLeast(0.0)) else 0.0
        val netUnit = if (safeGood > 0.0 && netCost > 0.0) r2(netCost / safeGood) else 0.0

        return MfgYieldMetrics(
            expectedQty = r2(safeExp),
            actualGoodQty = r2(safeGood),
            wastageQty = r2(finalWastage),
            scrapQty = r2(safeScrapQty),
            yieldPct = yieldPct,
            wastagePct = wastePct,
            scrapRecoveryValue = safeScrapVal,
            byProductRecoveryValue = safeByProdVal,
            totalRecoveryCredit = recoveryCredit,
            grossBatchCost = safeGrossCost,
            netEffectiveCost = netCost,
            netUnitCost = netUnit
        )
    }

    fun isAbnormalLoss(yieldPct: Double, thresholdPct: Double = 90.0): Boolean =
        yieldPct > 0.0 && yieldPct < thresholdPct
}
