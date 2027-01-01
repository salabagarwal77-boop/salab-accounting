package com.salab.accounting

import com.salab.accounting.features.fieldops.BeatOrderSyncCodec
import com.salab.accounting.features.fieldops.BeatOrderSyncItem
import com.salab.accounting.features.fieldops.JobWorkBalanceCalculator
import com.salab.accounting.features.fieldops.JobWorkChallanInput
import com.salab.accounting.features.fieldops.JobWorkLineItem
import com.salab.accounting.features.fieldops.JobWorkLinesCodec
import com.salab.accounting.features.fieldops.RouteAssignmentInput
import com.salab.accounting.features.fieldops.RouteCollectionAnalyzer
import com.salab.accounting.features.fieldops.RoutePartyInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldOpsTest {

    @Test
    fun jobWorkCalculator_tracksPendingBalanceMazdooriAndItc04Overdue() {
        val challans = listOf(
            JobWorkChallanInput(
                id = 1L, challanNo = "JWI-1", karigarName = "Ramesh Karigar", karigarGstin = "09ABCDE1234F1Z5",
                direction = "Issue", natureOfWork = "Stitching", itemName = "Cotton Fabric", unit = "Mtr",
                qty = 100.0, itemValue = 12000.0, challanDate = "2025-11-01", assetType = "Inputs"
            ),
            JobWorkChallanInput(
                id = 2L, challanNo = "JWR-1", karigarName = "Ramesh Karigar", karigarGstin = "09ABCDE1234F1Z5",
                direction = "Receive", natureOfWork = "Stitching", itemName = "Cotton Fabric", unit = "Mtr",
                qty = 70.0, wastageQty = 5.0, itemValue = 9000.0, pieceRate = 18.0, challanDate = "2026-01-15",
                assetType = "Inputs", linkedIssueId = 1L
            ),
            JobWorkChallanInput(
                id = 3L, challanNo = "JWI-2", karigarName = "Mahesh Die Maker",
                direction = "Issue", itemName = "Casting Die", unit = "Nos",
                qty = 1.0, itemValue = 50000.0, challanDate = "2025-11-01", assetType = "Capital Goods"
            )
        )
        val ledger = JobWorkBalanceCalculator.computeKarigarBalances(challans, todayIso = "2026-12-31")
        assertEquals(2, ledger.size)
        val ramesh = ledger.first { it.karigarName == "Ramesh Karigar" }
        assertEquals(25.0, ramesh.totalPendingQty, 0.01) // 100 - 70 - 5
        assertEquals(1260.0, ramesh.totalMazdooriPayable, 0.01) // 70 * 18
        assertEquals(1, ramesh.overdueCount) // Inputs > 365 days

        val mahesh = ledger.first { it.karigarName == "Mahesh Die Maker" }
        assertEquals(0, mahesh.overdueCount) // Capital Goods limit = 1095 days

        val itc = JobWorkBalanceCalculator.computeItc04Summary(challans, todayIso = "2026-12-31")
        assertEquals(2, itc.sentCount)
        assertEquals(1, itc.receivedCount)
        assertEquals(1, itc.overdueIssues.size)
        assertEquals("JWI-1", itc.overdueIssues[0].challanNo)

        val csv = JobWorkBalanceCalculator.buildItc04Csv(challans)
        assertTrue(csv.contains("Table 4 (Sent)") && csv.contains("Table 5A (Received)") && csv.contains("1260.00"))
    }

    @Test
    fun routeCollectionAnalyzer_overridesGroupAndSortsBySeqAndBalance() {
        val parties = listOf(
            RoutePartyInput(1L, "A Traders", phone = "9876543210", groupName = "Kamla Nagar", balance = 12000.0),
            RoutePartyInput(2L, "B Mart", groupName = "General", balance = 25000.0),
            RoutePartyInput(3L, "C Zero Bal", groupName = "Kamla Nagar", balance = 0.0)
        )
        val assigns = listOf(
            RouteAssignmentInput(2L, areaRoute = "Kamla Nagar", salesmanName = "Suresh", visitDay = "Monday", targetCollection = 15000.0, visitSeq = 1),
            RouteAssignmentInput(1L, areaRoute = "Balkeshwar", salesmanName = "Suresh", visitDay = "Monday", targetCollection = 5000.0, visitSeq = 2)
        )
        val stops = RouteCollectionAnalyzer.buildStops(parties, assigns, salesmanFilter = "Suresh", dayFilter = "Monday")
        assertEquals(2, stops.size)
        assertEquals("B Mart", stops[0].partyName)
        assertEquals("Kamla Nagar", stops[0].areaRoute)
        assertEquals("A Traders", stops[1].partyName)

        val stats = RouteCollectionAnalyzer.summarizeAllParties(parties, assigns, stops)
        assertEquals(37000.0, stats.totalBalanceDue, 0.01)
        assertEquals(20000.0, stats.totalTarget, 0.01)
        assertTrue(stats.distinctRoutes.containsAll(listOf("Kamla Nagar", "Balkeshwar")))
    }

    @Test
    fun beatOrderSyncCodec_roundTripsDeduplicatesAndRejectsBadJson() {
        val orders = listOf(
            BeatOrderSyncItem("BO-1", "2026-12-30", "Suresh", "Kamla Nagar", "B Mart", "10 Box Vest", 5500.0, 2000.0, "Cash"),
            BeatOrderSyncItem("BO-2", "2026-12-30", "Suresh", "Balkeshwar", "A Traders", "5 Box Brief", 3000.0, 0.0, "Cash")
        )
        val json = BeatOrderSyncCodec.exportPackJson("OM HOSIERY", "2026-12-31", orders)
        val existing = setOf(BeatOrderSyncCodec.dedupKey("BO-1", "2026-12-30", "B Mart"))
        val res = BeatOrderSyncCodec.parseAndDedupePack(json, existing)
        assertTrue(res.error.isEmpty())
        assertEquals(1, res.duplicateCount)
        assertEquals(1, res.newOrders.size)
        assertEquals("BO-2", res.newOrders[0].orderNo)

        val (ordSum, colSum) = BeatOrderSyncCodec.summarizePackValue(orders)
        assertEquals(8500.0, ordSum, 0.01)
        assertEquals(2000.0, colSum, 0.01)

        val bad = BeatOrderSyncCodec.parseAndDedupePack("{\"format\":\"WRONG\"}", emptySet())
        assertFalse(bad.error.isEmpty())
    }

    @Test
    fun jobWorkLinesCodec_roundTripsMultiItemVariantsAndBalances() {
        val lines = listOf(JobWorkLineItem(10L, "Bloomer Box", "60", "6108", "Box", 20.0, 0.0, 4000.0, 15.0, 300.0), JobWorkLineItem(10L, "Bloomer Box", "65", "6108", "Box", 30.0, 0.0, 6000.0, 15.0, 450.0))
        val encoded = JobWorkLinesCodec.encodeNoteWithLines("Karigar urgent", lines)
        assertEquals("Karigar urgent", JobWorkLinesCodec.stripLinesTag(encoded))
        val decoded = JobWorkLinesCodec.parseLines(encoded)
        assertEquals(2, decoded.size)
        val issue = JobWorkChallanInput(1L, "JWI-1", karigarName = "Ramesh", direction = "Issue", itemName = "Bloomer Box (+1 more)", qty = 50.0, challanDate = "2026-12-01", lines = decoded)
        val receive = JobWorkChallanInput(2L, "JWR-1", karigarName = "Ramesh", direction = "Receive", itemName = "Bloomer Box (60)", qty = 18.0, wastageQty = 2.0, pieceRate = 15.0, jobCharges = 270.0, challanDate = "2026-12-10", linkedIssueId = 1L, lines = listOf(JobWorkLineItem(10L, "Bloomer Box", "60", "6108", "Box", 18.0, 2.0, 3600.0, 15.0, 270.0)))
        val ledger = JobWorkBalanceCalculator.computeKarigarBalances(listOf(issue, receive), "2026-12-31")
        assertEquals(0.0, ledger[0].itemBalances.first { it.variantName == "60" }.pendingQty, 0.01)
        assertEquals(30.0, ledger[0].itemBalances.first { it.variantName == "65" }.pendingQty, 0.01)
        assertTrue(JobWorkBalanceCalculator.buildItc04Csv(listOf(issue, receive)).contains("Variant / Size"))
    }
}
