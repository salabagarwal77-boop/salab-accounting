package com.salab.accounting

import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.TxnEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountingEngineMathTest {

    @Test
    fun nextId_isStrictlyMonotonic() {
        var prev = AccountingEngine.nextId()
        repeat(50) {
            val cur = AccountingEngine.nextId()
            assertTrue("Expected $cur > $prev", cur > prev)
            prev = cur
        }
    }

    @Test
    fun round2_roundsToExactPaise() {
        assertEquals(12.35, AccountingEngine.round2(12.345001), 0.0001)
        assertEquals(100.0, AccountingEngine.round2(99.999), 0.0001)
        assertEquals(-4.57, AccountingEngine.round2(-4.567), 0.0001)
    }

    @Test
    fun openingAdjTag_roundTripAndSyncSign() {
        val rawPos = "Opening Adj: Audit " + AccountingEngine.encodeOpeningAdjTag(250.5)
        assertEquals(250.5, AccountingEngine.parseOpeningAdjDelta(rawPos) ?: 0.0, 0.001)
        val syncedPos = AccountingEngine.syncOpeningAdjTag(rawPos, 400.25)
        assertEquals(400.25, AccountingEngine.parseOpeningAdjDelta(syncedPos) ?: 0.0, 0.001)

        val rawNeg = "Opening Adj: Credit " + AccountingEngine.encodeOpeningAdjTag(-100.0)
        val syncedNeg = AccountingEngine.syncOpeningAdjTag(rawNeg, 175.0)
        assertEquals(-175.0, AccountingEngine.parseOpeningAdjDelta(syncedNeg) ?: 0.0, 0.001)
        assertEquals("Opening Adj: Credit", AccountingEngine.stripInternalTags(syncedNeg))
    }

    @Test
    fun partyBalanceDelta_respectsOpeningAdjAndPayments() {
        val opTxn = TxnEntity(
            id = 1L, firmId = 1L, type = "Opening Adj",
            total = 500.0, paidAmt = 500.0,
            note = "Test [OP_ADJ:-500.0]"
        )
        assertEquals(-500.0, AccountingEngine.partyBalanceDelta(opTxn), 0.001)

        val saleTxn = TxnEntity(
            id = 2L, firmId = 1L, type = "Sale",
            total = 1180.0, paidAmt = 180.0, balDue = 1000.0
        )
        assertEquals(1000.0, AccountingEngine.partyBalanceDelta(saleTxn), 0.001)
    }

    @Test
    fun remapTxnNoteTags_remapsNumericLinkIds() {
        val orig = "Cleared [CHQ_ID:10] [LOAN_ID:20] [ASSET_ID:30] [PROD_ID:40] [XFER:1:2]"
        val mapped = AccountingEngine.remapTxnNoteTags(
            rawNote = orig,
            partyIdMap = mapOf(1L to 101L, 2L to 102L),
            itemIdMap = emptyMap(),
            chequeIdMap = mapOf(10L to 110L),
            loanIdMap = mapOf(20L to 120L),
            assetIdMap = mapOf(30L to 130L),
            prodIdMap = mapOf(40L to 140L)
        )
        assertTrue(mapped.contains("[CHQ_ID:110]"))
        assertTrue(mapped.contains("[LOAN_ID:120]"))
        assertTrue(mapped.contains("[ASSET_ID:130]"))
        assertTrue(mapped.contains("[PROD_ID:140]"))
        assertTrue(mapped.contains("[XFER:101:102]"))
    }

    @Test
    fun effectiveBillTaxBreakdown_gstInclusiveRound2AndSplits() {
        val itemsJson = """[{"itemId":1,"name":"Box 10pc","qty":10.0,"rate":105.0,"gst":5.0,"discountPct":0.0,"discountAmt":0.0,"taxable":1000.0,"tax":50.0,"total":1050.0,"hsn":"6109"}]"""
        val intra = TxnEntity(
            id = 10L, firmId = 1L, type = "Sale",
            total = 1050.0, paidAmt = 0.0, balDue = 1050.0,
            itemsJson = itemsJson, isInterState = false
        )
        val bIntra = AccountingEngine.effectiveBillTaxBreakdown(intra)
        assertEquals(1000.0, bIntra.netTaxable, 0.01)
        assertEquals(50.0, bIntra.netTax, 0.01)
        assertEquals(25.0, bIntra.cgst, 0.01)
        assertEquals(25.0, bIntra.sgst, 0.01)
        assertEquals(0.0, bIntra.igst, 0.01)

        val inter = intra.copy(id = 11L, isInterState = true)
        val bInter = AccountingEngine.effectiveBillTaxBreakdown(inter)
        assertEquals(50.0, bInter.igst, 0.01)
        assertEquals(0.0, bInter.cgst, 0.01)
        assertEquals(0.0, bInter.sgst, 0.01)
    }

    @Test
    fun formatGstPct_handlesWholeAndDecimalSlabs() {
        assertEquals("0%", AccountingEngine.formatGstPct(0.0))
        assertEquals("5%", AccountingEngine.formatGstPct(5.0))
        assertEquals("1.5%", AccountingEngine.formatGstPct(1.5))
        assertEquals("0.25%", AccountingEngine.formatGstPct(0.25))
        assertEquals("7.5%", AccountingEngine.formatGstPct(7.50))
        assertEquals("40%", AccountingEngine.formatGstPct(40.0))
    }

    @Test
    fun effectiveBillTaxBreakdown_oddPaiseCgstPlusSgstEqualsNetTax() {
        val itemsJson = """[{"itemId":1,"name":"Custom Slab Item","qty":1.0,"rate":100.01,"gst":7.5,"discountPct":0.0,"discountAmt":0.0,"taxable":93.03,"tax":6.98,"total":100.01,"hsn":"3402"}]"""
        val oddTxn = TxnEntity(
            id = 20L, firmId = 1L, type = "Sale",
            total = 90.01, paidAmt = 0.0, balDue = 90.01,
            note = "[BDISC:10.0:10.0]",
            itemsJson = itemsJson, isInterState = false
        )
        val b = AccountingEngine.effectiveBillTaxBreakdown(oddTxn)
        assertEquals(b.netTax, AccountingEngine.round2(b.cgst + b.sgst), 0.0001)
    }
}
