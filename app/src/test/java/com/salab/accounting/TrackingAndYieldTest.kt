package com.salab.accounting

import com.salab.accounting.features.tracking.BatchExpiryAnalyzer
import com.salab.accounting.features.tracking.BatchInput
import com.salab.accounting.features.tracking.ExpiryBucket
import com.salab.accounting.features.tracking.MfgYieldCalculator
import com.salab.accounting.features.tracking.SerialInput
import com.salab.accounting.features.tracking.SerialWarrantyAnalyzer
import com.salab.accounting.features.tracking.TrackingDateHelper
import com.salab.accounting.features.tracking.WarrantyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingAndYieldTest {

    @Test
    fun dateHelper_computesDaysBetweenAndClampsWarrantyMonths() {
        assertEquals(0L, TrackingDateHelper.daysBetween("2026-12-31", "2026-12-31"))
        assertEquals(30L, TrackingDateHelper.daysBetween("2026-12-01", "2026-12-31"))
        assertEquals(-5L, TrackingDateHelper.daysBetween("2026-12-31", "2026-12-26"))
        assertEquals("2028-02-29", TrackingDateHelper.addMonthsClamped("2027-01-31", 13))
        assertEquals("2027-02-28", TrackingDateHelper.addMonthsClamped("2026-01-31", 13))
        assertTrue(TrackingDateHelper.isValidIsoDate("2028-02-29"))
        assertFalse(TrackingDateHelper.isValidIsoDate("2026-02-29"))
    }

    @Test
    fun batchExpiryAnalyzer_classifiesBucketsAndSortsFefo() {
        val list = listOf(
            BatchInput(1L, 10L, "Syrup A", "B-SAFE", expiryDate = "2027-06-01", qty = 10.0, purchRate = 50.0),
            BatchInput(2L, 10L, "Syrup A", "B-EXP", expiryDate = "2026-12-20", qty = 5.0, purchRate = 50.0),
            BatchInput(3L, 11L, "Tab B", "B-30", expiryDate = "2027-01-15", qty = 20.0, purchRate = 10.0),
            BatchInput(4L, 11L, "Tab B", "B-60", expiryDate = "2027-02-15", qty = 10.0, purchRate = 10.0),
            BatchInput(5L, 12L, "Cream C", "B-90", expiryDate = "2027-03-20", qty = 4.0, purchRate = 100.0)
        )
        val analyzed = BatchExpiryAnalyzer.analyzeBatches(list, todayIso = "2026-12-31")
        assertEquals("B-EXP", analyzed[0].batch.batchNo)
        assertEquals(ExpiryBucket.EXPIRED, analyzed[0].bucket)
        assertEquals("B-30", analyzed[1].batch.batchNo)
        assertEquals(ExpiryBucket.DAYS_30, analyzed[1].bucket)
        assertEquals(ExpiryBucket.DAYS_60, analyzed[2].bucket)
        assertEquals(ExpiryBucket.DAYS_90, analyzed[3].bucket)
        assertEquals(ExpiryBucket.SAFE, analyzed[4].bucket)

        val sum = BatchExpiryAnalyzer.summarize(analyzed)
        assertEquals(1, sum.expiredCount)
        assertEquals(250.0, sum.expiredValue, 0.01)
        assertEquals(1, sum.d30Count)
        assertEquals(200.0, sum.d30Value, 0.01)
        assertEquals(2, sum.alertCount)
    }

    @Test
    fun serialWarrantyAnalyzer_computesWarrantyAndFiltersByImei() {
        val exp = SerialWarrantyAnalyzer.computeWarrantyExpiry("2026-01-31", 12)
        assertEquals("2027-01-31", exp)
        val (stSoon, daysSoon) = SerialWarrantyAnalyzer.evaluateWarranty(exp, "2027-01-15")
        assertEquals(WarrantyState.EXPIRING_SOON, stSoon)
        assertEquals(16L, daysSoon)

        val (stOver, _) = SerialWarrantyAnalyzer.evaluateWarranty("2026-11-01", "2026-12-31")
        assertEquals(WarrantyState.EXPIRED, stOver)

        val items = listOf(
            SerialInput(1L, 100L, "Phone X", serialNo = "356938035643809", imei2 = "356938035643810", status = "Sold", partyName = "Rahul", billNo = "INV-12"),
            SerialInput(2L, 100L, "Phone X", serialNo = "990000111122223", status = "In Stock")
        )
        val found = SerialWarrantyAnalyzer.filterSerials(items, "356938035643810", "Sold")
        assertEquals(1, found.size)
        assertEquals("Rahul", found[0].partyName)
    }

    @Test
    fun mfgYieldCalculator_computesYieldWastageAndNetUnitCostAfterRecovery() {
        val m = MfgYieldCalculator.computeMetrics(
            expectedQty = 100.0,
            actualGoodQty = 88.0,
            explicitWastageQty = null,
            scrapQty = 5.0,
            scrapValue = 600.0,
            byProductValue = 1400.0,
            grossBatchCost = 10800.0
        )
        assertEquals(88.0, m.yieldPct, 0.01)
        assertEquals(7.0, m.wastageQty, 0.01) // 100 - 88 - 5 = 7
        assertEquals(12.0, m.wastagePct, 0.01) // (7 + 5) / 100
        assertEquals(2000.0, m.totalRecoveryCredit, 0.01)
        assertEquals(8800.0, m.netEffectiveCost, 0.01)
        assertEquals(100.0, m.netUnitCost, 0.01)
        assertTrue(MfgYieldCalculator.isAbnormalLoss(m.yieldPct))
        assertFalse(MfgYieldCalculator.isAbnormalLoss(96.0))
    }
}
