package com.salab.accounting

import com.salab.accounting.features.projects.ProjectEntryInput
import com.salab.accounting.features.projects.ProjectPnlCalculator
import com.salab.accounting.features.projects.ProjectRentalDateMath
import com.salab.accounting.features.projects.ProjectSiteInput
import com.salab.accounting.features.projects.RentalLedgerCalculator
import com.salab.accounting.features.projects.RentalRecordInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectRentalAndBackupTest {

    @Test
    fun projectPnlCalculator_computesProfitMarginBudgetAndCsv() {
        val site = ProjectSiteInput(
            id = 1L, name = "Agra Site A", clientName = "Sharma Builders",
            budget = 50000.0, contractValue = 120000.0, status = "Active"
        )
        val entries = listOf(
            ProjectEntryInput(10L, 1L, "Income", "Running Bill 1", amount = 80000.0),
            ProjectEntryInput(11L, 1L, "Material", "Cement & Steel", amount = 32000.0),
            ProjectEntryInput(12L, 1L, "Labour", "Masons", amount = 18000.0),
            ProjectEntryInput(13L, 1L, "Expense", "Diesel & Transport", amount = 6000.0),
            ProjectEntryInput(14L, 99L, "Expense", "Other Site", amount = 9999.0)
        )
        val sum = ProjectPnlCalculator.computeProjectPnl(site, entries)
        assertEquals(4, sum.entryCount)
        assertEquals(80000.0, sum.totalIncome, 0.01)
        assertEquals(56000.0, sum.totalCost, 0.01)
        assertEquals(24000.0, sum.netProfit, 0.01)
        assertEquals(30.0, sum.marginPct, 0.01)
        assertTrue(sum.isOverBudget)
        assertEquals(40000.0, sum.contractBalance, 0.01)

        val csv = ProjectPnlCalculator.buildProjectPnlCsv(listOf(sum))
        assertTrue(csv.contains("Agra Site A") && csv.contains("24000.00") && csv.contains("YES"))
    }

    @Test
    fun rentalLedgerCalculator_handlesDayWeekMonthRentAndDepositSettlement() {
        assertEquals(15L, ProjectRentalDateMath.daysBetween("2026-12-01", "2026-12-16"))
        assertEquals(3L, RentalLedgerCalculator.computeBillingPeriods(15L, "Week"))
        assertEquals(1L, RentalLedgerCalculator.computeBillingPeriods(15L, "Month"))

        val rec = RentalRecordInput(
            id = 1L, challanNo = "RNT-1", partyName = "Verma Tent House", itemName = "Shuttering Plate",
            unit = "Nos", qty = 10.0, depositAmt = 5000.0, rentRate = 20.0, rentPeriod = "Day",
            issueDate = "2026-12-01", dueReturnDate = "2026-12-10", returnedQty = 6.0, damagedQty = 1.0
        )
        val st = RentalLedgerCalculator.evaluateRecord(rec, todayIso = "2026-12-15", damageDeductionAmt = 300.0)
        assertEquals(3.0, st.pendingQty, 0.01)
        assertEquals(14L, st.elapsedDays)
        assertEquals(2800.0, st.accruedRent, 0.01) // 14 * 10 * 20
        assertEquals(1900.0, st.netRefundableDeposit, 0.01) // 5000 - 2800 - 300
        assertTrue(st.isOverdue)
        assertEquals("Overdue", st.derivedStatus)

        val closed = RentalLedgerCalculator.evaluateRecord(rec.copy(returnedQty = 9.0, returnDate = "2026-12-06"), todayIso = "2026-12-31")
        assertTrue(closed.isFullyReturned)
        assertFalse(closed.isOverdue)
        assertEquals("Returned", closed.derivedStatus)
        assertEquals(5L, closed.elapsedDays)
    }

    @Test
    fun rentalPartySummary_groupsOpenLotsAndOverdueCounts() {
        val list = listOf(
            RentalRecordInput(1L, "R1", "Gupta Caterers", "20L Jar", qty = 20.0, depositAmt = 2000.0, rentRate = 5.0, rentPeriod = "Day", issueDate = "2026-12-01", dueReturnDate = "2026-12-05"),
            RentalRecordInput(2L, "R2", "Gupta Caterers", "Gas Cylinder", qty = 2.0, depositAmt = 4000.0, returnedQty = 2.0, issueDate = "2026-12-01", returnDate = "2026-12-04")
        )
        val groups = RentalLedgerCalculator.summarizeByParty(list, todayIso = "2026-12-20")
        assertEquals(1, groups.size)
        assertEquals(1, groups[0].openRecords)
        assertEquals(20.0, groups[0].pendingQty, 0.01)
        assertEquals(2000.0, groups[0].depositHeld, 0.01)
        assertEquals(1, groups[0].overdueCount)
    }
}
