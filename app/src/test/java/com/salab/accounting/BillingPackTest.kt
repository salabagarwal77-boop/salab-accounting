package com.salab.accounting

import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.features.billingpack.BillExtraCharge
import com.salab.accounting.features.billingpack.CompoundUnitHelper
import com.salab.accounting.features.billingpack.CreditGuardAction
import com.salab.accounting.features.billingpack.CreditGuardLogic
import com.salab.accounting.features.billingpack.CreditGuardMode
import com.salab.accounting.features.billingpack.ExtraChargesCodec
import com.salab.accounting.features.billingpack.LastRateMemory
import com.salab.accounting.features.billingpack.RecurringDateHelper
import com.salab.accounting.features.billingpack.RecurringFrequency
import com.salab.accounting.features.billingpack.SaleHistoryCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingPackTest {

    @Test
    fun extraChargesCodec_roundTripsAndStripsFromNote() {
        val charges = listOf(
            BillExtraCharge("Freight / Bhada", 500.0, 18.0),
            BillExtraCharge("Hamali", 150.0, 0.0)
        )
        assertEquals(650.0, ExtraChargesCodec.totalBase(charges), 0.001)
        assertEquals(90.0, ExtraChargesCodec.totalTax(charges), 0.001)
        assertEquals(740.0, ExtraChargesCodec.totalWithTax(charges), 0.001)
        assertEquals("Freight / Bhada + Hamali", ExtraChargesCodec.summaryLabel(charges))

        val base = "Agra Dispatch [BNAME:Main]"
        val encoded = ExtraChargesCodec.encodeChargesTag(base, charges)
        assertTrue(encoded.contains("[CHGS:"))
        val parsed = ExtraChargesCodec.parseCharges(encoded)
        assertEquals(2, parsed.size)
        assertEquals("Freight / Bhada", parsed[0].label)
        assertEquals(500.0, parsed[0].amount, 0.001)
        assertEquals(18.0, parsed[0].gstPct, 0.001)
        assertEquals(base, ExtraChargesCodec.stripChargesTag(encoded))
        assertEquals("Agra Dispatch", AccountingEngine.stripInternalTags(encoded))
    }

    @Test
    fun compoundUnitHelper_convertsRatesAndLooseQtyAccurately() {
        assertEquals(12.5, CompoundUnitHelper.convertRateBetweenUnits(125.0, "Box", "Pcs", "Box", "Pcs", 10.0), 0.0001)
        assertEquals(125.0, CompoundUnitHelper.convertRateBetweenUnits(12.5, "Pcs", "Box", "Box", "Pcs", 10.0), 0.0001)
        assertEquals(0.25, CompoundUnitHelper.convertQtyToBase(250.0, "Grm", "Kg", "Grm", 1000.0), 0.0001)
        assertEquals("2.5 Kg = 2500 Grm", CompoundUnitHelper.formatLooseQtyHint(2.5, "Kg", "Kg", "Grm", 1000.0))
        assertEquals("15 Pcs = 1.5 Box", CompoundUnitHelper.formatLooseQtyHint(15.0, "Pcs", "Box", "Pcs", 10.0))
        assertTrue(CompoundUnitHelper.quickQtyPresets("Kg").contains(0.25))
        assertTrue(CompoundUnitHelper.quickQtyPresets("Box").contains(10.0))
    }

    @Test
    fun creditGuard_handlesWarnPinBlockAndOverdueDays() {
        val warn = CreditGuardLogic.evaluate(
            mode = CreditGuardMode.WARN,
            voucherType = "Sale",
            currentPartyBalance = 40000.0,
            newBillDueAmount = 15000.0,
            partyCreditLimit = 50000.0,
            oldestOverdueDays = 10L,
            maxOverdueDays = 30,
            hasOwnerPin = true
        )
        assertEquals(CreditGuardAction.WARN, warn.action)
        assertTrue(warn.limitExceeded)
        assertEquals(5000.0, warn.excessAmount, 0.01)

        val blocked = CreditGuardLogic.evaluate(
            mode = CreditGuardMode.PIN_BLOCK,
            voucherType = "Sale",
            currentPartyBalance = 10000.0,
            newBillDueAmount = 5000.0,
            partyCreditLimit = 50000.0,
            oldestOverdueDays = 45L,
            maxOverdueDays = 30,
            hasOwnerPin = true
        )
        assertEquals(CreditGuardAction.BLOCK_PIN_OVERRIDE, blocked.action)
        assertFalse(blocked.limitExceeded)
        assertTrue(blocked.overdueExceeded)

        val noPinFallback = CreditGuardLogic.evaluate(
            mode = CreditGuardMode.PIN_BLOCK,
            voucherType = "Sale",
            currentPartyBalance = 40000.0,
            newBillDueAmount = 15000.0,
            partyCreditLimit = 50000.0,
            oldestOverdueDays = 0L,
            maxOverdueDays = 0,
            hasOwnerPin = false
        )
        assertEquals(CreditGuardAction.WARN, noPinFallback.action)

        val ok = CreditGuardLogic.evaluate(
            mode = CreditGuardMode.PIN_BLOCK,
            voucherType = "Sale",
            currentPartyBalance = 10000.0,
            newBillDueAmount = 0.0, // Paid bill
            partyCreditLimit = 5000.0,
            oldestOverdueDays = 90L,
            maxOverdueDays = 30,
            hasOwnerPin = true
        )
        assertEquals(CreditGuardAction.ALLOW, ok.action)
    }

    @Test
    fun lastRateMemory_picksNewestEntryForPartyAndItem() {
        val hist = listOf(
            SaleHistoryCandidate(1L, 10L, "Sale", "2026-11-01", "S1", 99L, 400.0, 5.0, "Box"),
            SaleHistoryCandidate(5L, 10L, "Sale", "2026-12-20", "S5", 99L, 435.0, 8.0, "Box"),
            SaleHistoryCandidate(9L, 20L, "Sale", "2026-12-25", "S9", 99L, 999.0, 1.0, "Box")
        )
        val found = LastRateMemory.findLatestForPartyItem(hist, 10L, 99L, "Sale")
        assertNotNull(found)
        assertEquals(435.0, found!!.rate, 0.001)
        assertEquals("S5", found.billNo)
        assertNull(LastRateMemory.findLatestForPartyItem(hist, 10L, 777L, "Sale"))
    }

    @Test
    fun recurringDateHelper_clampsMonthEndAndLeapYear() {
        assertEquals("2026-02-28", RecurringDateHelper.nextDueDateIso("2026-01-31", RecurringFrequency.MONTHLY))
        assertEquals("2028-02-29", RecurringDateHelper.nextDueDateIso("2028-01-31", RecurringFrequency.MONTHLY))
        assertEquals("2026-01-08", RecurringDateHelper.nextDueDateIso("2026-01-01", RecurringFrequency.WEEKLY))
        assertEquals("2026-04-30", RecurringDateHelper.nextDueDateIso("2026-01-31", RecurringFrequency.QUARTERLY))
        assertEquals("2027-02-28", RecurringDateHelper.nextDueDateIso("2026-02-28", RecurringFrequency.YEARLY))
        assertTrue(RecurringDateHelper.isDueOnOrBefore("2026-12-30", "2026-12-31"))
        assertFalse(RecurringDateHelper.isDueOnOrBefore("2027-01-01", "2026-12-31"))
    }
}
