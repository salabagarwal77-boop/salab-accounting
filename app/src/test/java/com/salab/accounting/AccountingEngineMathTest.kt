package com.salab.accounting

import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.AppDatabase
import com.salab.accounting.data.BomEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.ReportDataset
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import java.io.File
import com.salab.accounting.data.AssetEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.LoanEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.data.TxnEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun billByBillAllocation_explicitAndFifoAgeing() {
        val tag = AccountingEngine.encodeBillAllocTag(mapOf(101L to 400.0, 102L to 250.5))
        val parsed = AccountingEngine.parseBillAllocTag("Paid $tag")
        assertEquals(2, parsed.size)
        assertEquals(400.0, parsed[0].amount, 0.001)
        assertEquals("Paid", AccountingEngine.stripInternalTags("Paid $tag"))

        val sale1 = TxnEntity(id = 101L, firmId = 1L, type = "Sale", date = "2026-09-01", partyId = 5L, total = 1000.0, balDue = 1000.0, no = "INV-1")
        val sale2 = TxnEntity(id = 102L, firmId = 1L, type = "Sale", date = "2026-11-20", partyId = 5L, total = 500.0, balDue = 500.0, no = "INV-2")
        val payExplicit = TxnEntity(id = 201L, firmId = 1L, type = "Payment-In", date = "2026-12-01", partyId = 5L, total = 300.0, note = "[BILL_ALLOC:102=300.00]")
        val payFifo = TxnEntity(id = 202L, firmId = 1L, type = "Payment-In", date = "2026-12-05", partyId = 5L, total = 400.0)

        val pending = AccountingEngine.computePendingBills(5L, true, listOf(sale1, sale2, payExplicit, payFifo), "2026-12-23")
        assertEquals(2, pending.size)
        assertEquals(600.0, pending[0].remainingDue, 0.01) // sale1 reduced by FIFO 400
        assertEquals(200.0, pending[1].remainingDue, 0.01) // sale2 reduced by explicit 300
        assertTrue(pending[0].ageDays >= 90L)
        assertTrue(pending[1].ageDays in 31L..60L)
    }

    @Test
    fun liveBomCosting_computesLatestAndWeightedAvgPurchaseRates() {
        val rm = ItemEntity(id = 10L, firmId = 1L, name = "SLES Liquid", purchRate = 90.0)
        val p1 = TxnEntity(
            id = 301L, firmId = 1L, type = "Purchase", date = "2026-11-01",
            itemsJson = """[{"itemId":10,"name":"SLES Liquid","qty":10.0,"rate":100.0,"taxable":1000.0,"tax":180.0,"total":1180.0}]"""
        )
        val p2 = TxnEntity(
            id = 302L, firmId = 1L, type = "Purchase", date = "2026-12-01",
            itemsJson = """[{"itemId":10,"name":"SLES Liquid","qty":30.0,"rate":140.0,"taxable":4200.0,"tax":756.0,"total":4956.0}]"""
        )
        val rates = AccountingEngine.computeRawMaterialCostRates(listOf(rm), listOf(p1, p2))
        val rmRate = rates[10L]!!
        assertEquals(140.0, rmRate.latestRate, 0.01)
        assertEquals(130.0, rmRate.weightedAvgRate, 0.01)
    }

    @Test
    fun remapBillAllocTag_remapsLinksMergesDuplicatesAndDropsDeletedBills() {
        val txnMap = mapOf(101L to 901L, 102L to 902L, 201L to 950L)

        // Remaps valid links & drops deleted bill 999
        val remapped = AccountingEngine.remapBillAllocTag(
            "NEFT [BILL_ALLOC:101=400.00,999=100.00,102=250.50]",
            txnMap
        )
        assertEquals("NEFT [BILL_ALLOC:901=400.00,902=250.50]", remapped)

        // Drops tag cleanly when all referenced bills were deleted
        val dropped = AccountingEngine.remapBillAllocTag("Cash [BILL_ALLOC:888=500.00]", txnMap)
        assertEquals("Cash", dropped)

        // Merges duplicate bill IDs after mapping
        val merged = AccountingEngine.remapBillAllocTag("[BILL_ALLOC:101=150.00,101=200.25]", txnMap)
        assertEquals("[BILL_ALLOC:901=350.25]", merged)

        // Preserves tag during Pass 1 when txnIdMap is empty
        val untouched = AccountingEngine.remapBillAllocTag("Paid [BILL_ALLOC:101=300.00]", emptyMap())
        assertEquals("Paid [BILL_ALLOC:101=300.00]", untouched)

        // Works through remapTxnNoteTags alongside other internal tags
        val combined = AccountingEngine.remapTxnNoteTags(
            rawNote = "Settled [CHQ_ID:10] [BILL_ALLOC:102=120.00]",
            partyIdMap = emptyMap(),
            itemIdMap = emptyMap(),
            chequeIdMap = mapOf(10L to 110L),
            loanIdMap = emptyMap(),
            assetIdMap = emptyMap(),
            prodIdMap = emptyMap(),
            txnIdMap = txnMap
        )
        assertTrue(combined.contains("[CHQ_ID:110]"))
        assertTrue(combined.contains("[BILL_ALLOC:902=120.00]"))
    }

    @Test
    fun appDatabase_readsSqliteHeaderUserVersionSafely() {
        assertEquals(9, AppDatabase.CURRENT_SCHEMA_VERSION)
        assertEquals(3, AppDatabase.MIGRATIONS.size)
        assertEquals(6, AppDatabase.MIGRATIONS[0].startVersion)
        assertEquals(7, AppDatabase.MIGRATIONS[0].endVersion)
        assertEquals(7, AppDatabase.MIGRATIONS[1].startVersion)
        assertEquals(8, AppDatabase.MIGRATIONS[1].endVersion)
        assertEquals(8, AppDatabase.MIGRATIONS[2].startVersion)
        assertEquals(9, AppDatabase.MIGRATIONS[2].endVersion)

        val validFile = File.createTempFile("salab_hdr_ok_", ".db")
        val badFile = File.createTempFile("salab_hdr_bad_", ".db")
        try {
            val bytes = ByteArray(100)
            val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
            System.arraycopy(magic, 0, bytes, 0, magic.size)
            // Big-endian user_version = 6 at offset 60..63
            bytes[63] = 6
            validFile.writeBytes(bytes)
            assertEquals(6, AppDatabase.readSqliteUserVersion(validFile))

            // Check multi-byte big-endian encoding (0x0102 = 258)
            bytes[62] = 1
            bytes[63] = 2
            validFile.writeBytes(bytes)
            assertEquals(258, AppDatabase.readSqliteUserVersion(validFile))

            badFile.writeBytes("not a sqlite database file".toByteArray(Charsets.US_ASCII))
            assertEquals(0, AppDatabase.readSqliteUserVersion(badFile))
            assertEquals(0, AppDatabase.readSqliteUserVersion(File(validFile.path + ".missing")))
        } finally {
            validFile.delete()
            badFile.delete()
        }
    }

    @Test
    fun multiSheetXlsx_buildsValidOpenXmlWithFourUniqueSheets() {
        val firm = FirmEntity(id = 1L, name = "Om Enterprises & Co.", gstin = "09ABCDE1234F1Z5")
        fun sample(id: String, title: String) = ReportDataset(
            reportId = id,
            title = title,
            category = "GST reports",
            dateRangeLabel = "01/12/2026 TO 31/12/2026",
            headers = listOf("Party", "Taxable", "Total"),
            rows = listOf(listOf("A < B & C", "100.00", "105.00")),
            totalsRow = listOf("TOTAL", "100.00", "105.00"),
            numericCols = setOf(1, 2)
        )
        val sheets = listOf(
            "B2B" to sample("gstr1_b2b", "GSTR-1 B2B"),
            "B2C" to sample("gstr1_b2c", "GSTR-1 B2C"),
            "CDNR" to sample("gstr1_cdnr", "GSTR-1 CDNR"),
            "HSN" to sample("sale_summary_hsn", "HSN Summary")
        )
        val bytes = NativeExportUtils.buildMultiSheetXlsxBytes(firm, sheets)
        assertTrue(bytes.isNotEmpty())

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/_rels/workbook.xml.rels"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        for (i in 1..4) assertTrue(entries.containsKey("xl/worksheets/sheet$i.xml"))

        val wb = entries["xl/workbook.xml"]!!
        listOf("B2B", "B2C", "CDNR", "HSN").forEach { tab ->
            assertTrue("Missing tab $tab", wb.contains("name=\"$tab\""))
        }
        val rels = entries["xl/_rels/workbook.xml.rels"]!!
        assertTrue(rels.contains("Id=\"rId5\""))
        assertTrue(rels.contains("Target=\"styles.xml\""))
        assertTrue(entries["xl/worksheets/sheet1.xml"]!!.contains("A &lt; B &amp; C"))
    }

    @Test
    fun nextVoucherNumber_handlesPaymentPrefixesAndFloor() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Payment-In", no = "REC-9"),
            TxnEntity(id = 2L, firmId = 1L, type = "Payment-In", no = "PYI-14"),
            TxnEntity(id = 3L, firmId = 1L, type = "Payment-In", no = "MANUAL"),
            TxnEntity(id = 4L, firmId = 1L, type = "Payment-Out", no = "PAY-3")
        )
        assertEquals("15", AccountingEngine.nextVoucherNumber(txns, "Payment-In", invStart = 1))
        assertEquals("50", AccountingEngine.nextVoucherNumber(txns, "Payment-In", invStart = 50))
        assertEquals("4", AccountingEngine.nextVoucherNumber(txns, "Payment-Out", invStart = 1))
        assertEquals("10", AccountingEngine.nextVoucherNumber(emptyList(), "Payment-In", invStart = 10))
    }

    @Test
    fun computePendingBills_handlesPartialDiscountAndAgeingBoundaries() {
        val s91 = TxnEntity(id = 11L, firmId = 1L, type = "Sale", date = "2026-10-01", partyId = 9L, total = 1000.0, balDue = 1000.0, no = "S-91")
        val s61 = TxnEntity(id = 12L, firmId = 1L, type = "Sale", date = "2026-10-31", partyId = 9L, total = 800.0, balDue = 800.0, no = "S-61")
        val s31 = TxnEntity(id = 13L, firmId = 1L, type = "Sale", date = "2026-11-30", partyId = 9L, total = 600.0, balDue = 600.0, no = "S-31")
        val s30 = TxnEntity(id = 14L, firmId = 1L, type = "Sale", date = "2026-12-01", partyId = 9L, total = 400.0, balDue = 400.0, no = "S-30")
        // Explicit partial on S-61 (250 cash + 50 payment discount = 300 total credit), plus 100 leftover going FIFO to S-91
        val pay = TxnEntity(
            id = 21L, firmId = 1L, type = "Payment-In", date = "2026-12-10", partyId = 9L,
            total = 350.0, note = "Partial [PDISC:50.00] [BILL_ALLOC:12=300.00]"
        )

        val pending = AccountingEngine.computePendingBills(
            partyId = 9L,
            isReceivable = true,
            txns = listOf(s91, s61, s31, s30, pay),
            asOnIso = "2026-12-31"
        )
        assertEquals(4, pending.size)
        assertEquals(900.0, pending[0].remainingDue, 0.01) // s91 reduced by leftover FIFO 100
        assertEquals(91L, pending[0].ageDays)
        assertEquals(500.0, pending[1].remainingDue, 0.01) // s61 reduced by explicit 300
        assertEquals(61L, pending[1].ageDays)
        assertEquals(600.0, pending[2].remainingDue, 0.01)
        assertEquals(31L, pending[2].ageDays)
        assertEquals(400.0, pending[3].remainingDue, 0.01)
        assertEquals(30L, pending[3].ageDays)
    }

    @Test
    fun daysBetweenIso_clampsNegativeAndHandlesMalformedDates() {
        assertEquals(0L, AccountingEngine.daysBetweenIso("2026-12-24", "2026-12-24"))
        assertEquals(0L, AccountingEngine.daysBetweenIso("2026-12-31", "2026-12-01"))
        assertEquals(0L, AccountingEngine.daysBetweenIso("bad-date", "2026-12-31"))
        assertEquals(30L, AccountingEngine.daysBetweenIso("2026-12-01", "2026-12-31"))
        assertEquals(31L, AccountingEngine.daysBetweenIso("2026-11-30", "2026-12-31"))
    }

    @Test
    fun computeItemBomMfgCost_prefersVariantBomAndScalesByOutQty() {
        val fg = ItemEntity(id = 77L, firmId = 1L, name = "Floor Cleaner", purchRate = 45.0)
        val commonBom = BomEntity(
            id = 1L, firmId = 1L, fgId = 77L, fgName = "Floor Cleaner", variantName = "", outQty = 10.0,
            materialsJson = """[{"itemId":1,"name":"SLES","unit":"Kg","qty":2.0,"rate":100.0}]""",
            extraListJson = """[{"name":"Packing","amount":50.0}]"""
        )
        val varBom = BomEntity(
            id = 2L, firmId = 1L, fgId = 77L, fgName = "Floor Cleaner", variantName = "5L", outQty = 5.0,
            materialsJson = """[{"itemId":1,"name":"SLES","unit":"Kg","qty":2.5,"rate":100.0}]""",
            extraListJson = """[{"name":"Can & Cap","amount":100.0}]"""
        )
        assertEquals(25.0, AccountingEngine.computeItemBomMfgCost(fg, listOf(commonBom, varBom), ""), 0.01)
        assertEquals(70.0, AccountingEngine.computeItemBomMfgCost(fg, listOf(commonBom, varBom), "5L"), 0.01)
        assertEquals(25.0, AccountingEngine.computeItemBomMfgCost(fg, listOf(commonBom, varBom), "1L"), 0.01)
        assertEquals(45.0, AccountingEngine.computeItemBomMfgCost(fg, emptyList(), "5L"), 0.01)
    }

    @Test
    fun multiSheetXlsx_gstr2BundleAndSummaryRowsRenderValidOpenXml() {
        val firm = FirmEntity(id = 1L, name = "Om Enterprises", gstin = "09ABCDE1234F1Z5")
        val g2 = ReportDataset(
            reportId = "gstr_2",
            title = "GSTR-2",
            category = "GST reports",
            dateRangeLabel = "01/12/2026 TO 31/12/2026",
            headers = listOf("Supplier", "Taxable", "ITC"),
            rows = listOf(listOf("Raw Chem <Pvt> & Co.", "1000.00", "180.00")),
            totalsRow = listOf("TOTAL", "1000.00", "180.00"),
            numericCols = setOf(1, 2),
            summaryTitle = "Pending Bills & Ageing Summary",
            summaryHeaders = listOf("Bill No", "Age", "Pending Due"),
            summaryRows = listOf(listOf("INV-10", "45d", "500.00")),
            summaryTotalsRow = listOf("TOTAL", "45d max", "500.00"),
            summaryNote = "0-30d: Rs. 0.00 | 31-60d: Rs. 500.00"
        )
        val g3b = g2.copy(reportId = "gstr_3b", title = "GSTR-3B", summaryHeaders = emptyList(), summaryRows = emptyList())
        val rates = g2.copy(reportId = "gst_rate_report", title = "GST Rate Report", summaryHeaders = emptyList(), summaryRows = emptyList())

        val bytes = NativeExportUtils.buildMultiSheetXlsxBytes(
            firm,
            listOf("GSTR-2" to g2, "GSTR-3B" to g3b, "GST-Rates" to rates)
        )
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        val wb = entries["xl/workbook.xml"]!!
        listOf("GSTR-2", "GSTR-3B", "GST-Rates").forEach { tab ->
            assertTrue("Missing tab $tab", wb.contains("name=\"$tab\""))
        }
        assertTrue(entries["xl/_rels/workbook.xml.rels"]!!.contains("Id=\"rId4\""))
        val s1 = entries["xl/worksheets/sheet1.xml"]!!
        assertTrue(s1.contains("Raw Chem &lt;Pvt&gt; &amp; Co."))
        assertTrue(s1.contains("Pending Bills &amp; Ageing Summary"))
        assertTrue(s1.contains("INV-10"))
        assertTrue(s1.contains("0-30d: Rs. 0.00 | 31-60d: Rs. 500.00"))
    }

    @Test
    fun findDuplicateBoms_detectsSameFgAndVariantIgnoringCaseAndWhitespace() {
        val b1 = BomEntity(id = 10L, firmId = 1L, fgId = 100L, fgName = "Ladies Bloomer", variantName = "50", outQty = 10.0)
        val b2 = BomEntity(id = 20L, firmId = 1L, fgId = 100L, fgName = "Ladies Bloomer", variantName = " 50 ", outQty = 12.0)
        val b3 = BomEntity(id = 30L, firmId = 1L, fgId = 100L, fgName = "Ladies Bloomer", variantName = "55", outQty = 10.0)
        val b4 = BomEntity(id = 40L, firmId = 1L, fgId = 100L, fgName = "Ladies Bloomer", variantName = "", outQty = 10.0)

        val dups = AccountingEngine.findDuplicateBoms(listOf(b1, b2, b3, b4))
        assertEquals(1, dups.size)
        assertEquals(10L, dups.first().id)
    }

    @Test
    fun movingWeightedAverage_handlesConsumptionReturnAndOpeningStock() {
        // Case 1: Buy 1000 @ 355, Buy 800 @ 400 -> 1800 @ 375.00
        val clothIdle = ItemEntity(id = 1L, firmId = 1L, name = "Cloth", stock = 1800.0, purchRate = 0.0)
        val buy1 = TxnEntity(
            id = 101L, firmId = 1L, type = "Purchase", date = "2026-12-01",
            itemsJson = """[{"itemId":1,"name":"Cloth","qty":1000.0,"rate":355.0,"taxable":355000.0,"tax":17750.0,"total":372750.0}]"""
        )
        val buy2 = TxnEntity(
            id = 102L, firmId = 1L, type = "Purchase", date = "2026-12-10",
            itemsJson = """[{"itemId":1,"name":"Cloth","qty":800.0,"rate":400.0,"taxable":320000.0,"tax":16000.0,"total":336000.0}]"""
        )
        val r1 = AccountingEngine.computeRawMaterialCostRates(listOf(clothIdle), listOf(buy1, buy2))[1L]!!
        assertEquals(375.0, r1.weightedAvgRate, 0.01)
        assertEquals(400.0, r1.latestRate, 0.01)
        assertEquals(1800.0, r1.onHandQty, 0.01)
        assertEquals(675000.0, r1.onHandValue, 0.01)

        // Case 2: 900 kg consumed BEFORE Buy 2 -> 100@355 + 800@400 = 900 @ 395.00
        val prodUsedNote = AccountingEngine.encodeProdUsedNote(
            "",
            listOf(AccountingEngine.ProdUsedItem(itemId = 1L, qty = 900.0, isFg = false, appliedRate = 355.0)),
            0.0
        )
        val prod = com.salab.accounting.data.ProductionEntity(
            id = 201L, firmId = 1L, bomId = 1L, fgId = 99L, fgName = "Bloomer",
            qtyProduced = 500.0, totalCost = 319500.0, unitCost = 639.0,
            date = "2026-12-05", note = prodUsedNote
        )
        val clothAfterUse = clothIdle.copy(stock = 900.0)
        val r2 = AccountingEngine.computeRawMaterialCostRates(
            listOf(clothAfterUse), listOf(buy1, buy2), listOf(prod)
        )[1L]!!
        assertEquals(395.0, r2.weightedAvgRate, 0.01)
        assertEquals(375.0, r2.cumulativeAvgRate, 0.01)
        assertEquals(400.0, r2.latestRate, 0.01)
        assertEquals(355500.0, r2.onHandValue, 0.01)

        // Case 3: Purchase Return of 200 @ 400 -> (355500 - 80000) / 700 = 393.57
        val pRet = TxnEntity(
            id = 103L, firmId = 1L, type = "Purchase Return", date = "2026-12-12",
            itemsJson = """[{"itemId":1,"name":"Cloth","qty":200.0,"rate":400.0,"taxable":80000.0,"tax":4000.0,"total":84000.0}]"""
        )
        val r3 = AccountingEngine.computeRawMaterialCostRates(
            listOf(clothAfterUse.copy(stock = 700.0)), listOf(buy1, buy2, pRet), listOf(prod)
        )[1L]!!
        assertEquals(393.57, r3.weightedAvgRate, 0.01)
        assertEquals(700.0, r3.onHandQty, 0.01)

        // Case 4: Opening stock (100 @ 300) + Buy (100 @ 400) + Buy (100 @ 500) = 300 @ 400.00 (no drift even if item.purchRate updated)
        val clothOp = ItemEntity(id = 2L, firmId = 1L, name = "Elastic", stock = 300.0, purchRate = 350.0)
        val opBuy1 = TxnEntity(
            id = 301L, firmId = 1L, type = "Purchase", date = "2026-12-01",
            itemsJson = """[{"itemId":2,"name":"Elastic","qty":100.0,"rate":400.0,"taxable":40000.0,"tax":0.0,"total":40000.0}]"""
        )
        val opBuy2 = TxnEntity(
            id = 302L, firmId = 1L, type = "Purchase", date = "2026-12-05",
            itemsJson = """[{"itemId":2,"name":"Elastic","qty":100.0,"rate":500.0,"taxable":50000.0,"tax":0.0,"total":50000.0}]"""
        )
        val r4 = AccountingEngine.computeRawMaterialCostRates(
            listOf(clothOp), listOf(opBuy1, opBuy2), emptyList(), mapOf(2L to 300.0)
        )[2L]!!
        assertEquals(400.0, r4.weightedAvgRate, 0.01)
        assertEquals(500.0, r4.latestRate, 0.01)
        assertTrue(r1.hasCostHistory)
        assertTrue(r4.hasCostHistory)

        // Case 5: Item with NO purchase/production history keeps manual BOM rate intact (hasCostHistory == false)
        val sticker = ItemEntity(id = 3L, firmId = 1L, name = "Sticker", stock = 500.0, purchRate = 0.0)
        val rSticker = AccountingEngine.computeRawMaterialCostRates(listOf(sticker), listOf(buy1))[3L]!!
        assertTrue(!rSticker.hasCostHistory)
        assertEquals(0.0, rSticker.weightedAvgRate, 0.01)

        // Case 6: Legacy production without [USED] note still deducts RM using BOM fallback for exact Moving Avg
        val legacyBom = BomEntity(
            id = 55L, firmId = 1L, fgId = 99L, fgName = "Bloomer", outQty = 10.0,
            materialsJson = """[{"itemId":1,"name":"Cloth","unit":"Kg","qty":18.0,"rate":355.0}]"""
        )
        val legacyProd = com.salab.accounting.data.ProductionEntity(
            id = 501L, firmId = 1L, bomId = 55L, fgId = 99L, fgName = "Bloomer",
            qtyProduced = 500.0, totalCost = 319500.0, unitCost = 639.0,
            date = "2026-12-05", note = ""
        )
        val rLegacy = AccountingEngine.computeRawMaterialCostRates(
            listOf(clothAfterUse), listOf(buy1, buy2), listOf(legacyProd), emptyMap(), listOf(legacyBom)
        )[1L]!!
        assertEquals(395.0, rLegacy.weightedAvgRate, 0.01)
        assertEquals(355500.0, rLegacy.onHandValue, 0.01)
    }

    @Test
    fun mfgOverheadPostings_splitsPerCostModeAggregatesSameBankAndHandlesLegacy() {
        val mixed = listOf(
            com.salab.accounting.ui.BomExtraCost("Labour Charge", 41.0, payMode = "Cash"),
            com.salab.accounting.ui.BomExtraCost("Packing", 25.0, payMode = "Bank / UPI", bankName = "HDFC"),
            com.salab.accounting.ui.BomExtraCost("Transport", 15.0, payMode = "Bank / UPI", bankName = "HDFC"),
            com.salab.accounting.ui.BomExtraCost("Stitching", 10.0, payMode = "Bank / UPI", bankName = "ICICI"),
            com.salab.accounting.ui.BomExtraCost("Factory Rent", 20.0, payMode = "Cost Only")
        )
        val postings = AccountingEngine.buildMfgOverheadPostings(mixed, "Cash", "")
        assertEquals(3, postings.size)
        assertEquals("Cash", postings[0].payMode)
        assertEquals(41.0, postings[0].amount, 0.001)
        assertEquals("Bank / UPI", postings[1].payMode)
        assertEquals("HDFC", postings[1].bankName)
        assertEquals(40.0, postings[1].amount, 0.001)
        assertEquals("Bank / UPI", postings[2].payMode)
        assertEquals("ICICI", postings[2].bankName)
        assertEquals(10.0, postings[2].amount, 0.001)
        assertEquals("Split" to "", AccountingEngine.summarizeExtraPayMode(mixed, "Cash", ""))

        // Legacy entries without payMode inherit fallback mode/bank cleanly
        val legacy = listOf(
            com.salab.accounting.ui.BomExtraCost("Labour Charge", 30.0),
            com.salab.accounting.ui.BomExtraCost("Packing", 11.0)
        )
        val legacyPost = AccountingEngine.buildMfgOverheadPostings(legacy, "Bank / UPI", "SBI")
        assertEquals(1, legacyPost.size)
        assertEquals("Bank / UPI", legacyPost[0].payMode)
        assertEquals("SBI", legacyPost[0].bankName)
        assertEquals(41.0, legacyPost[0].amount, 0.001)
        assertEquals("Bank / UPI" to "SBI", AccountingEngine.summarizeExtraPayMode(legacy, "Bank / UPI", "SBI"))

        // Cost Only produces zero cash/bank postings
        val unpaid = listOf(com.salab.accounting.ui.BomExtraCost("Labour", 50.0, payMode = "Cost Only"))
        assertTrue(AccountingEngine.buildMfgOverheadPostings(unpaid, "Cash", "").isEmpty())
        assertEquals("Cost Only" to "", AccountingEngine.summarizeExtraPayMode(unpaid, "Cash", ""))
    }

    @Test
    fun applyVariantStockDeltaHelper_alwaysKeepsStockSyncedWithVariantSum() {
        // Case 1: Single variant with blank variantName updates that variant directly
        val single = ItemEntity(
            id = 1L, firmId = 1L, name = "Elastic Roll", stock = 100.0,
            variantsJson = """[{"name":"1 Inch","stock":100.0,"rate":50.0}]"""
        )
        val (u1, applied1) = AccountingEngine.applyVariantStockDeltaHelper(single, "", -15.5)
        assertEquals("1 Inch", applied1)
        assertEquals(84.5, u1.stock, 0.001)
        assertEquals(84.5, com.salab.accounting.ui.parseVariants(u1.variantsJson).sumOf { it.stock }, 0.001)

        // Case 2: Multi-variant item with blank variantName routes to Unassigned without touching real garment sizes
        val multi = ItemEntity(
            id = 2L, firmId = 1L, name = "Bloomer Box", stock = 100.0, saleRate = 200.0,
            variantsJson = """[{"name":"70","stock":40.0,"rate":180.0},{"name":"80","stock":60.0,"rate":200.0}]"""
        )
        val (u2, applied2) = AccountingEngine.applyVariantStockDeltaHelper(multi, "", -10.0)
        assertEquals("Unassigned", applied2)
        val v2 = com.salab.accounting.ui.parseVariants(u2.variantsJson)
        assertEquals(90.0, u2.stock, 0.001)
        assertEquals(90.0, v2.sumOf { it.stock }, 0.001)
        assertEquals(40.0, v2.find { it.name == "70" }!!.stock, 0.001)
        assertEquals(60.0, v2.find { it.name == "80" }!!.stock, 0.001)

        // Rollback exact same applied variant removes drift cleanly
        val (u2Back, _) = AccountingEngine.applyVariantStockDeltaHelper(u2, applied2, 10.0)
        assertEquals(100.0, u2Back.stock, 0.001)
        assertEquals(100.0, com.salab.accounting.ui.parseVariants(u2Back.variantsJson).sumOf { it.stock }, 0.001)

        // Case 3: Exact case-insensitive variant match
        val (u3, applied3) = AccountingEngine.applyVariantStockDeltaHelper(multi, " 80 ", 5.0)
        assertEquals("80", applied3)
        assertEquals(105.0, u3.stock, 0.001)
        assertEquals(65.0, com.salab.accounting.ui.parseVariants(u3.variantsJson).find { it.name == "80" }!!.stock, 0.001)
    }

    @Test
    fun auditFirm_reportsExactNegativeAndVariantMismatchItems() {
        val ok = ItemEntity(id = 1L, firmId = 1L, name = "Sticker", stock = 50.0, variantsJson = "[]")
        val neg = ItemEntity(id = 2L, firmId = 1L, name = "Cloth Roll", stock = -12.5, unit = "Kg", variantsJson = "[]")
        val mis = ItemEntity(
            id = 3L, firmId = 1L, name = "Natkhat Box", stock = 410.0,
            variantsJson = """[{"name":"70","stock":200.0,"rate":0.0},{"name":"80","stock":200.0,"rate":0.0}]"""
        )
        val rep = AccountingEngine.auditFirm(
            parties = emptyList(),
            items = listOf(ok, neg, mis),
            txns = emptyList(),
            banks = emptyList(),
            loans = emptyList(),
            assets = emptyList(),
            prods = emptyList()
        )
        assertEquals(1, rep.negativeStockCount)
        assertEquals(2L, rep.negativeStockItems.single().id)
        assertEquals(1, rep.variantMismatchCount)
        val (mItem, mTotal, mSum) = rep.variantMismatchItems.single()
        assertEquals(3L, mItem.id)
        assertEquals(410.0, mTotal, 0.001)
        assertEquals(400.0, mSum, 0.001)
    }

    @Test
    fun gstStateHelpers_resolveFromGstinNormalizeNamesAndDetectInterState() {
        assertEquals("07-Delhi", AccountingEngine.resolveGstStateFromGstin("07ABCDE1234F1Z5"))
        assertEquals("09-Uttar Pradesh", AccountingEngine.resolveGstStateFromGstin("09BRZPA7477E1Z5"))
        assertEquals("27-Maharashtra", AccountingEngine.resolveGstStateFromGstin("27"))
        assertEquals(null, AccountingEngine.resolveGstStateFromGstin("XXABCDE1234F1Z5"))
        assertEquals(null, AccountingEngine.resolveGstStateFromGstin("0"))

        assertEquals("07-Delhi", AccountingEngine.normalizeGstState("Delhi", "09-Uttar Pradesh"))
        assertEquals("09-Uttar Pradesh", AccountingEngine.normalizeGstState("", "09-Uttar Pradesh"))
        assertEquals("08-Rajasthan", AccountingEngine.normalizeGstState("08-Rajasthan", "09-Uttar Pradesh"))

        assertTrue(!AccountingEngine.isInterStateGst("09-Uttar Pradesh", "09BRZPA7477E1Z5", "09-Uttar Pradesh"))
        assertTrue(AccountingEngine.isInterStateGst("09-Uttar Pradesh", "09BRZPA7477E1Z5", "07-Delhi"))
        assertTrue(AccountingEngine.isInterStateGst("", "09BRZPA7477E1Z5", "07-Delhi"))
        assertTrue(AccountingEngine.isInterStateGst("09-Uttar Pradesh", "", "", "27ABCDE1234F1Z5"))
        assertTrue(!AccountingEngine.isInterStateGst("09-Uttar Pradesh", "", "", ""))
        assertEquals("97-Other Territory", AccountingEngine.resolveGstStateFromGstin("97ABCDE1234F1Z5"))
        assertEquals("96-Foreign Country", AccountingEngine.normalizeGstState("Foreign Country", "09-Uttar Pradesh"))
        assertTrue(AccountingEngine.isInterStateGst("09-Uttar Pradesh", "09BRZPA7477E1Z5", "96-Foreign Country"))
        assertTrue(AccountingEngine.isInterStateGst("09-Uttar Pradesh", "09BRZPA7477E1Z5", "97-Other Territory"))
        assertEquals(38, AccountingEngine.GST_STATES_LIST.size)
    }

    @Test
    fun godownHelpers_seedTransferReverseAndCaseInsensitiveMerge() {
        // Seed pre-delta stock on default godown when map is empty, then deduct from Shop
        val seeded = AccountingEngine.applyGodownStockDeltaJson(
            currentJson = "{}",
            preDeltaStock = 50.0,
            targetGodown = "Shop",
            delta = -10.0,
            defaultGodown = "Main"
        )
        val m1 = AccountingEngine.parseGodownMap(seeded)
        assertEquals(50.0, m1["Main"] ?: 0.0, 0.001)
        assertEquals(-10.0, m1["Shop"] ?: 0.0, 0.001)
        assertEquals(40.0, m1.values.sum(), 0.001)

        // Case-insensitive reverse merges into existing "Shop" key without duplicate
        val reversed = AccountingEngine.applyGodownStockDeltaJson(
            currentJson = seeded,
            preDeltaStock = 40.0,
            targetGodown = "shop",
            delta = 10.0,
            defaultGodown = "Main"
        )
        val m2 = AccountingEngine.parseGodownMap(reversed)
        assertEquals(2, m2.size)
        assertEquals(50.0, m2["Main"] ?: 0.0, 0.001)
        assertEquals(0.0, m2["Shop"] ?: 0.0, 0.001)

        // Empty stock seed does not add bogus zero entry for default godown
        val freshIn = AccountingEngine.applyGodownStockDeltaJson("{}", 0.0, "Warehouse", 25.5, "Main")
        val m3 = AccountingEngine.parseGodownMap(freshIn)
        assertEquals(1, m3.size)
        assertEquals(25.5, m3["Warehouse"] ?: 0.0, 0.001)
    }

    @Test
    fun godownTag_roundTripAndStripInternalTags() {
        val tagged = AccountingEngine.encodeGodownTag("Cash bill [PONO:42]", "Main Godown")
        assertEquals("Main Godown", AccountingEngine.parseGodownName(tagged))
        assertEquals("Main Godown", AccountingEngine.parseProdGodownName(tagged))
        assertEquals("Cash bill", AccountingEngine.stripInternalTags(tagged))

        // Re-encoding replaces previous tag cleanly; blank removes it
        val replaced = AccountingEngine.encodeGodownTag(tagged, "Shop #2")
        assertEquals("Shop #2", AccountingEngine.parseGodownName(replaced))
        val cleared = AccountingEngine.encodeGodownTag(replaced, "")
        assertEquals("", AccountingEngine.parseGodownName(cleared))
        assertEquals("Cash bill [PONO:42]", cleared)
    }

    @Test
    fun resolveFreeQtyVariant_prefersExplicitOrSingleAndProtectsMultiVariant() {
        assertEquals("75", AccountingEngine.resolveFreeQtyVariant("75", listOf("70", "80")))
        assertEquals("80", AccountingEngine.resolveFreeQtyVariant("", listOf("80")))
        assertEquals("80", AccountingEngine.resolveFreeQtyVariant(null, listOf("80")))
        // Multi-variant with blank freeVariantName must NOT mutate arbitrary first size
        assertEquals("", AccountingEngine.resolveFreeQtyVariant("", listOf("70", "80")))
        assertEquals("", AccountingEngine.resolveFreeQtyVariant(null, listOf("70", "80", "90")))
    }

    @Test
    fun pinSecurity_hashSaltedUniqueAndVerifyConstantTime() {
        assertTrue(AccountingEngine.isValidFourDigitPin("0429"))
        assertTrue(!AccountingEngine.isValidFourDigitPin("123"))
        assertTrue(!AccountingEngine.isValidFourDigitPin("12a4"))

        val h1 = AccountingEngine.hashPin("4826")
        val h2 = AccountingEngine.hashPin("4826")
        assertTrue(AccountingEngine.isHashedPinToken(h1))
        assertTrue(AccountingEngine.isHashedPinToken(h2))
        assertTrue("Expected distinct salts per hash", h1 != h2)

        assertTrue(AccountingEngine.verifyPinToken("4826", h1))
        assertTrue(AccountingEngine.verifyPinToken("4826", h2))
        assertTrue(!AccountingEngine.verifyPinToken("4827", h1))
        assertTrue(!AccountingEngine.verifyPinToken("", h1))
        assertTrue(!AccountingEngine.verifyPinToken("4826", ""))

        // Legacy plaintext token fallback works before migration
        assertTrue(AccountingEngine.verifyPinToken("1234", "1234"))
        assertTrue(!AccountingEngine.verifyPinToken("1235", "1234"))

        assertTrue(AccountingEngine.constantTimeEquals("abc", "abc"))
        assertTrue(!AccountingEngine.constantTimeEquals("abc", "abd"))
        assertTrue(!AccountingEngine.constantTimeEquals("abc", "abcd"))
    }

    @Test
    fun pinSecurity_pbkdf2V3FormatCompatAndUpgradeFlag() {
        val v3a = AccountingEngine.hashPin("4826", iterations = 10_000)
        val v3b = AccountingEngine.hashPin("4826", iterations = 10_000)
        assertTrue(v3a.startsWith("v3$10000$"))
        assertTrue(AccountingEngine.isV3HashedPinToken(v3a))
        assertTrue(AccountingEngine.isHashedPinToken(v3a))
        assertTrue("Expected distinct PBKDF2 salts", v3a != v3b)
        assertTrue(AccountingEngine.verifyPinToken("4826", v3a))
        assertTrue(!AccountingEngine.verifyPinToken("4827", v3a))
        assertTrue("Lower iterations should require upgrade", AccountingEngine.needsPinHashUpgrade(v3a))

        val v3Prod = AccountingEngine.hashPin("0915")
        assertTrue(v3Prod.startsWith("v3$" + AccountingEngine.PIN_PBKDF2_ITERATIONS + "$"))
        assertTrue(AccountingEngine.verifyPinToken("0915", v3Prod))
        assertTrue(!AccountingEngine.needsPinHashUpgrade(v3Prod))

        // Backward compatibility with v2$ single-round SHA-256 tokens
        val v2 = AccountingEngine.hashPinV2Legacy("7319")
        assertTrue(AccountingEngine.isV2HashedPinToken(v2))
        assertTrue(AccountingEngine.isHashedPinToken(v2))
        assertTrue(AccountingEngine.verifyPinToken("7319", v2))
        assertTrue(!AccountingEngine.verifyPinToken("7318", v2))
        assertTrue(AccountingEngine.needsPinHashUpgrade(v2))

        // Plaintext token should also flag upgrade
        assertTrue(AccountingEngine.needsPinHashUpgrade("1234"))
        assertTrue(!AccountingEngine.needsPinHashUpgrade(""))

        // Tampered iteration count or malformed token must fail cleanly
        assertTrue(!AccountingEngine.isV3HashedPinToken("v3$5$00112233445566778899aabbccddeeff$" + "a".repeat(64)))
        assertTrue(!AccountingEngine.verifyPinToken("4826", "v3$9999999$00112233445566778899aabbccddeeff$" + "a".repeat(64)))
    }

    @Test
    fun pinSecurity_lockoutEscalationCapAndReset() {
        val t0 = 1_000_000L
        var fails = 0
        repeat(4) {
            val st = AccountingEngine.nextPinLockoutState(fails, matched = false, nowMs = t0)
            fails = st.failedAttempts
            assertEquals(0L, st.lockoutUntilMs)
        }
        // 5th failure -> 30s lockout
        val s5 = AccountingEngine.nextPinLockoutState(fails, matched = false, nowMs = t0)
        assertEquals(5, s5.failedAttempts)
        assertEquals(30L, AccountingEngine.remainingPinLockoutSeconds(t0, s5.lockoutUntilMs))
        assertEquals(15L, AccountingEngine.remainingPinLockoutSeconds(t0 + 15_000L, s5.lockoutUntilMs))
        assertEquals(0L, AccountingEngine.remainingPinLockoutSeconds(t0 + 30_000L, s5.lockoutUntilMs))

        // 10th failure -> 2m lockout
        val s10 = AccountingEngine.nextPinLockoutState(9, matched = false, nowMs = t0)
        assertEquals(120L, AccountingEngine.remainingPinLockoutSeconds(t0, s10.lockoutUntilMs))

        // 15th & 20th failure -> capped at 5m
        val s15 = AccountingEngine.nextPinLockoutState(14, matched = false, nowMs = t0)
        assertEquals(300L, AccountingEngine.remainingPinLockoutSeconds(t0, s15.lockoutUntilMs))
        val s20 = AccountingEngine.nextPinLockoutState(19, matched = false, nowMs = t0)
        assertEquals(300L, AccountingEngine.remainingPinLockoutSeconds(t0, s20.lockoutUntilMs))

        // Successful match resets attempts and lockout
        val ok = AccountingEngine.nextPinLockoutState(19, matched = true, nowMs = t0)
        assertEquals(0, ok.failedAttempts)
        assertEquals(0L, ok.lockoutUntilMs)
    }

    @Test
    fun internalTags_hindiUnicodeAndSpecialCharsRoundTrip() {
        val rawGdn = "मुख्य गोदाम — Agra #2 (10×12)"
        val base = "बिल टिप्पणी: श्री गणेशाय नमः"
        val tagged = AccountingEngine.encodeGodownTag(
            AccountingEngine.encodeTag(base, "PONO", "PO/2026-27/09"),
            rawGdn
        )
        assertEquals(rawGdn, AccountingEngine.parseGodownName(tagged))
        assertEquals(base, AccountingEngine.stripInternalTags(tagged))

        val encDec = AccountingEngine.b64Dec(AccountingEngine.b64Enc("ॐ नमः शिवाय | ₹1,250.50 [A&B]"))
        assertEquals("ॐ नमः शिवाय | ₹1,250.50 [A&B]", encDec)
    }

    @Test
    fun findGodownActiveStockItems_detectsPositiveNegativeAndCaseInsensitiveKeys() {
        val i1 = ItemEntity(id = 1L, firmId = 1L, name = "Bloomer Box", stock = 12.0, godownStocksJson = """{"Main Godown":12.0,"Shop":0.0}""")
        val i2 = ItemEntity(id = 2L, firmId = 1L, name = "Panty Box", stock = -3.0, godownStocksJson = """{"main godown":-3.0}""")
        val i3 = ItemEntity(id = 3L, firmId = 1L, name = "Zero Item", stock = 0.0, godownStocksJson = """{"Main Godown":0.0}""")
        val i4 = ItemEntity(id = 4L, firmId = 1L, name = "Other Store", stock = 5.0, godownStocksJson = """{"Shop":5.0}""")

        val hits = AccountingEngine.findGodownActiveStockItems(listOf(i1, i2, i3, i4), "Main Godown")
        assertEquals(2, hits.size)
        assertEquals(1L, hits[0].first.id)
        assertEquals(12.0, hits[0].second, 0.001)
        assertEquals(2L, hits[1].first.id)
        assertEquals(-3.0, hits[1].second, 0.001)

        assertTrue(AccountingEngine.findGodownActiveStockItems(listOf(i1, i3), "Shop").isEmpty())
        assertTrue(AccountingEngine.findGodownActiveStockItems(listOf(i1, i2), "   ").isEmpty())
    }

    @Test
    fun billTaxPct_appliesOnNetTaxableNotTaxInclusiveTotal() {
        val lines = """[{"itemId":1,"name":"Cotton Box","qty":10,"rate":112,"taxable":1000,"tax":120,"gst":12,"total":1120}]"""
        val txn = TxnEntity(
            id = 9001L,
            firmId = 1L,
            type = "Sale",
            no = "1",
            date = "2026-04-10",
            total = 1170.0,
            itemsJson = lines,
            note = "[TXNTX:5.00]"
        )
        val b = AccountingEngine.effectiveBillTaxBreakdown(txn)
        assertEquals(1000.0, b.netTaxable, 0.001)
        assertEquals(50.0, b.billTaxExtra, 0.001)
        assertEquals(170.0, b.netTax, 0.001)
    }

    @Test
    fun pnl_excludesUnbilledDeliveryChallanFromCogsDistortion() {
        val item = ItemEntity(id = 10L, firmId = 1L, name = "Bloomer", purchRate = 100.0, saleRate = 150.0, stock = 6.0)
        val purch = TxnEntity(
            id = 1L, firmId = 1L, type = "Purchase", no = "P1", date = "2026-04-01",
            total = 1000.0,
            itemsJson = """[{"itemId":10,"name":"Bloomer","qty":10,"rate":100,"taxable":1000,"tax":0,"gst":0,"total":1000}]"""
        )
        val dc = TxnEntity(
            id = 2L, firmId = 1L, type = "Delivery Challan", no = "DC1", date = "2026-04-05",
            total = 600.0,
            itemsJson = """[{"itemId":10,"name":"Bloomer","qty":4,"rate":150,"taxable":600,"tax":0,"gst":0,"total":600}]"""
        )
        val pnl = AccountingEngine.computePnLSummary("2026-04-01", "2026-04-30", listOf(item), listOf(purch, dc), emptyList())
        assertEquals(1000.0, pnl.closingStockVal, 0.001)
        assertEquals(0.0, pnl.cogs, 0.001)
        assertEquals(0.0, pnl.grossProfit, 0.001)
    }

    @Test
    fun computeStockValuationAsOn_usesHistoricalPurchaseCostNotLatestRate() {
        val item = ItemEntity(id = 20L, firmId = 1L, name = "Elastic", purchRate = 200.0, stock = 20.0)
        val janPurch = TxnEntity(
            id = 1L, firmId = 1L, type = "Purchase", no = "1", date = "2026-01-05",
            total = 1000.0,
            itemsJson = """[{"itemId":20,"name":"Elastic","qty":10,"rate":100,"taxable":1000,"tax":0,"gst":0,"total":1000}]"""
        )
        val febPurch = TxnEntity(
            id = 2L, firmId = 1L, type = "Purchase", no = "2", date = "2026-02-05",
            total = 2000.0,
            itemsJson = """[{"itemId":20,"name":"Elastic","qty":10,"rate":200,"taxable":2000,"tax":0,"gst":0,"total":2000}]"""
        )
        val valJan = AccountingEngine.computeStockValuationAsOn("2026-01-31", true, listOf(item), listOf(janPurch, febPurch), emptyList())
        val valFeb = AccountingEngine.computeStockValuationAsOn("2026-02-28", true, listOf(item), listOf(janPurch, febPurch), emptyList())
        assertEquals(1000.0, valJan, 0.01)
        assertEquals(3000.0, valFeb, 0.01)
    }

    @Test
    fun assetsAndLoansAsOn_reversePostCutoffMovements() {
        val loanJan = LoanEntity(id = 1L, firmId = 1L, title = "CC Loan", principal = 10000.0, balance = 7000.0, date = "2026-01-01")
        val loanMar = LoanEntity(id = 2L, firmId = 1L, title = "New Loan", principal = 5000.0, balance = 5000.0, date = "2026-03-01")
        val emiFeb = TxnEntity(
            id = 10L, firmId = 1L, type = "Loan EMI", date = "2026-02-15", total = 3200.0, paidAmt = 3200.0,
            note = "[LOAN_ID:1] [LOAN_PRIN:3000.00] [LOAN_INT:200.00]"
        )
        assertEquals(10000.0, AccountingEngine.loansBalanceAsOn(listOf(loanJan, loanMar), listOf(emiFeb), "2026-01-31"), 0.01)
        assertEquals(7000.0, AccountingEngine.loansBalanceAsOn(listOf(loanJan, loanMar), listOf(emiFeb), "2026-02-28"), 0.01)

        val soldAsset = AssetEntity(id = 5L, firmId = 1L, name = "Machine A", value = 50000.0, date = "2026-01-10")
        val activeMar = AssetEntity(id = 6L, firmId = 1L, name = "Printer B", value = 12000.0, date = "2026-03-05")
        val saleFeb = TxnEntity(
            id = 11L, firmId = 1L, type = "Asset Sale", date = "2026-02-20", total = 45000.0, paidAmt = 45000.0,
            note = "Asset Sold [ASSET_ID:5] [ASSET_OP:SALE] [ASSET_BV:50000.00] ${AccountingEngine.encodeAssetSnapTag(soldAsset)}"
        )
        assertEquals(50000.0, AccountingEngine.assetsValueAsOn(listOf(activeMar), listOf(saleFeb), "2026-01-31"), 0.01)
        assertEquals(0.0, AccountingEngine.assetsValueAsOn(listOf(activeMar), listOf(saleFeb), "2026-02-28"), 0.01)
        assertEquals(12000.0, AccountingEngine.assetsValueAsOn(listOf(activeMar), listOf(saleFeb), "2026-03-31"), 0.01)
    }

    @Test
    fun structuredAdjustDirAndBankTransferTags_handleArrowsInBankNames() {
        val adjNeg = TxnEntity(
            id = 1L, firmId = 1L, type = "Cash Adjust", partyName = "Cash Adjust", total = 250.0, paidAmt = 250.0,
            note = AccountingEngine.encodeAdjustDirTag("tea", isAdd = false)
        )
        assertTrue(AccountingEngine.isNegativeAdjust(adjNeg))
        assertEquals(-250.0, AccountingEngine.cashImpactOf(adjNeg), 0.001)

        val trickyBank = "HDFC → Main"
        val bxfer = TxnEntity(
            id = 2L, firmId = 1L, type = "Bank Transfer", partyName = "Cash → $trickyBank", total = 1500.0, paidAmt = 1500.0,
            note = AccountingEngine.encodeBankTransferTag("Cash", trickyBank)
        )
        assertEquals(-1500.0, AccountingEngine.cashImpactOf(bxfer), 0.001)
        assertEquals(1500.0, AccountingEngine.bankImpactOf(bxfer, trickyBank), 0.001)
        assertEquals("Cash" to trickyBank, AccountingEngine.parseBankTransferLink(bxfer))
    }

    @Test
    fun splitPayment_splitsCashAndBankAndDetectsUnassignedBank() {
        val sale = TxnEntity(
            id = 50L, firmId = 1L, type = "Sale", payMode = "Split", total = 1000.0, paidAmt = 700.0, balDue = 300.0,
            bankName = "HDFC",
            note = AccountingEngine.encodeSplitPayTag(300.0, 400.0, "HDFC")
        )
        assertEquals(300.0, AccountingEngine.cashImpactOf(sale), 0.001)
        assertEquals(400.0, AccountingEngine.bankImpactOf(sale, "HDFC"), 0.001)
        assertEquals(0.0, AccountingEngine.bankImpactOf(sale, "SBI"), 0.001)
        assertFalse(AccountingEngine.isUnassignedBankTxn(sale, setOf("hdfc")))
        assertTrue(AccountingEngine.isUnassignedBankTxn(sale, setOf("sbi")))
        assertEquals(400.0, AccountingEngine.unassignedBankImpactOf(sale, setOf("sbi")), 0.001)
    }

    @Test
    fun nextVoucherNumber_respectsPrefixAndFyStartDate() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Sale", no = "INV-12", date = "2025-11-10"),
            TxnEntity(id = 2L, firmId = 1L, type = "Sale", no = "OM-3", date = "2026-04-02"),
            TxnEntity(id = 3L, firmId = 1L, type = "Sale", no = "INV-2", date = "2026-04-05")
        )
        assertEquals("3", AccountingEngine.nextVoucherNumber(txns, "Sale", invStart = 1, prefix = "INV-", fyStartDate = "2026-04-01"))
        assertEquals("4", AccountingEngine.nextVoucherNumber(txns, "Sale", invStart = 1, prefix = "OM-", fyStartDate = "2026-04-01"))
        assertEquals("13", AccountingEngine.nextVoucherNumber(txns, "Sale", invStart = 1, prefix = "INV-", fyStartDate = ""))
        assertEquals("2026-04-01", AccountingEngine.fyStartDateFromLabel("FY26-27"))
    }

    @Test
    fun gstinValidation_checksExact15CharFormatAndStateCodes() {
        assertTrue(AccountingEngine.isValidGstin("09BRZPA7477E1Z5"))
        assertTrue(AccountingEngine.isValidGstin("07abcde1234f1z5")) // normalized uppercase
        assertTrue(AccountingEngine.isValidGstin("27AAACH7409R1ZZ"))
        assertFalse(AccountingEngine.isValidGstin("09ABCDE1234"))     // 11 chars — incomplete
        assertFalse(AccountingEngine.isValidGstin("00ABCDE1234F1Z5")) // invalid state code 00
        assertFalse(AccountingEngine.isValidGstin("09ABCDE1234F1X5")) // 14th char must be Z
        assertFalse(AccountingEngine.isValidGstin("09ABCDE1234F0Z5")) // 13th char cannot be 0
        assertEquals("09BRZPA7477E1Z5", AccountingEngine.normalizeGstin(" 09brzpa7477e1z5 "))
    }

    @Test
    fun partyGstinSnapshot_fallsBackWhenPartyDeletedAndStripsFromNote() {
        val base = "Urgent delivery"
        val tagged = AccountingEngine.encodePartyGstinTag(base, "09brzpa7477e1z5")
        assertEquals("09BRZPA7477E1Z5", AccountingEngine.parsePartyGstinTag(tagged))
        assertEquals(base, AccountingEngine.stripInternalTags(tagged))

        val txn = TxnEntity(id = 1L, firmId = 1L, type = "Sale", partyId = 99L, partyName = "Deleted Trader", note = tagged)
        // Deleted party (not in map) -> snapshot keeps B2B intact
        assertEquals("09BRZPA7477E1Z5", AccountingEngine.resolvePartyGstinForTxn(txn, emptyMap()))

        // Live party takes priority over stale snapshot
        val live = PartyEntity(id = 99L, firmId = 1L, name = "Updated Trader", gstin = "07ABCDE1234F1Z5")
        assertEquals("07ABCDE1234F1Z5", AccountingEngine.resolvePartyGstinForTxn(txn, mapOf(99L to live)))

        // Clearing PGSTIN tag removes it cleanly
        val cleared = AccountingEngine.encodePartyGstinTag(tagged, "")
        assertEquals("", AccountingEngine.parsePartyGstinTag(cleared))
        assertEquals(base, cleared)
    }

    @Test
    fun splitCgstSgst_handlesOddPaiseSymmetricallyForSaleAndReturn() {
        val (cp, sp) = AccountingEngine.splitCgstSgst(1.01)
        assertEquals(0.51, cp, 0.0001)
        assertEquals(0.50, sp, 0.0001)
        assertEquals(1.01, AccountingEngine.round2(cp + sp), 0.0001)

        val (cn, sn) = AccountingEngine.splitCgstSgst(-1.01)
        assertEquals(-0.51, cn, 0.0001)
        assertEquals(-0.50, sn, 0.0001)
        assertEquals(0.0, AccountingEngine.round2(cp + cn), 0.0001)
        assertEquals(0.0, AccountingEngine.round2(sp + sn), 0.0001)

        val (cz, sz) = AccountingEngine.splitCgstSgst(0.0)
        assertEquals(0.0, cz, 0.0001)
        assertEquals(0.0, sz, 0.0001)
    }

    @Test
    fun effectiveBillTaxBreakdown_emptyLinesAndBillTaxExtraIntraSplit() {
        val emptySale = TxnEntity(id = 1L, firmId = 1L, type = "Sale", total = 500.0, extraCharge = 20.0, roundOff = 0.0, itemsJson = "[]")
        val bEmpty = AccountingEngine.effectiveBillTaxBreakdown(emptySale)
        assertEquals(480.0, bEmpty.netTaxable, 0.001)
        assertEquals(0.0, bEmpty.netTax, 0.001)

        val oddExtra = TxnEntity(
            id = 2L, firmId = 1L, type = "Sale", total = 101.01, isInterState = false,
            itemsJson = """[{"itemId":1,"name":"S","qty":1,"rate":100,"taxable":100,"tax":0,"gst":0,"total":100}]""",
            note = "[TXNTX:1.01]"
        )
        val bExtra = AccountingEngine.effectiveBillTaxBreakdown(oddExtra)
        assertEquals(1.01, bExtra.billTaxExtra, 0.001)
        assertEquals(1.01, bExtra.netTax, 0.001)
        assertEquals(0.51, bExtra.cgst, 0.001)
        assertEquals(0.50, bExtra.sgst, 0.001)
    }

    @Test
    fun isNegativeAdjust_handlesLegacyAndStructuredDirTag() {
        val legacyNeg = TxnEntity(id = 1L, firmId = 1L, type = "Cash Adjust", partyName = "Cash Adjust (-)", total = 100.0)
        val legacyBracket = TxnEntity(id = 2L, firmId = 1L, type = "Bank Adjust", partyName = "Bank Adjust", note = "[-] fee", total = 50.0)
        val dirNeg = TxnEntity(id = 3L, firmId = 1L, type = "Cash Adjust", partyName = "Shortage", note = AccountingEngine.encodeAdjustDirTag("audit", isAdd = false), total = 75.0)
        val dirPos = TxnEntity(id = 4L, firmId = 1L, type = "Cash Adjust", partyName = "Owner (-) note", note = AccountingEngine.encodeAdjustDirTag("deposit", isAdd = true), total = 200.0)

        assertTrue(AccountingEngine.isNegativeAdjust(legacyNeg))
        assertTrue(AccountingEngine.isNegativeAdjust(legacyBracket))
        assertTrue(AccountingEngine.isNegativeAdjust(dirNeg))
        assertFalse(AccountingEngine.isNegativeAdjust(dirPos))
    }

    @Test
    fun resolvePartyGstinForTxn_prefersIdThenSnapshotThenLegacyName() {
        val p1 = PartyEntity(id = 1L, firmId = 1L, name = "Alpha Traders", gstin = "09ABCDE1234F1Z5")
        val p2 = PartyEntity(id = 2L, firmId = 1L, name = "Old Name", gstin = "07XYZAB1234C1Z2")
        val byId = mapOf(1L to p1, 2L to p2)
        val byName = mapOf("alpha traders" to p1, "old name" to p2)

        // Legacy bill saved with partyId = 0L resolves by name
        val legacy = TxnEntity(id = 10L, firmId = 1L, type = "Sale", partyId = 0L, partyName = "alpha traders")
        assertEquals("09ABCDE1234F1Z5", AccountingEngine.resolvePartyGstinForTxn(legacy, byId, byName))

        // Deleted partyId = 77L with snapshot does NOT accidentally grab a different party with same name
        val deletedWithSnap = TxnEntity(
            id = 11L, firmId = 1L, type = "Sale", partyId = 77L, partyName = "Alpha Traders",
            note = AccountingEngine.encodePartyGstinTag("", "27AAACH7409R1ZZ")
        )
        assertEquals("27AAACH7409R1ZZ", AccountingEngine.resolvePartyGstinForTxn(deletedWithSnap, byId, byName))
    }

    @Test
    fun formatPayModeDisplay_formatsSplitCashBankAndLegacyModes() {
        val splitFull = TxnEntity(
            id = 1L, firmId = 1L, type = "Sale", payMode = "Split",
            note = AccountingEngine.encodeSplitPayTag(300.0, 450.5, "HDFC")
        )
        assertEquals("Split (Cash ₹300 + Bank ₹450.50 HDFC)", AccountingEngine.formatPayModeDisplay(splitFull))
        assertEquals("Split (Cash Rs.300 + Bank Rs.450.50)", AccountingEngine.formatPayModeDisplay(splitFull, currencySymbol = "Rs.", includeBankName = false))

        val bankMode = TxnEntity(id = 2L, firmId = 1L, type = "Payment-In", payMode = "Bank / UPI", bankName = "ICICI")
        assertEquals("Bank / UPI (ICICI)", AccountingEngine.formatPayModeDisplay(bankMode))
        assertEquals("Bank / UPI", AccountingEngine.formatPayModeDisplay(bankMode, includeBankName = false))

        val cashMode = TxnEntity(id = 3L, firmId = 1L, type = "Sale", payMode = "Cash")
        assertEquals("Cash", AccountingEngine.formatPayModeDisplay(cashMode))

        val legacySplitNoTag = TxnEntity(id = 4L, firmId = 1L, type = "Sale", payMode = "Split", note = "")
        assertEquals("Split", AccountingEngine.formatPayModeDisplay(legacySplitNoTag))
    }

    @Test
    fun stripInternalTags_cleansAllPhase96To98TagsIncludingPgstinAndSplitPay() {
        val note = listOf(
            "Urgent bill",
            AccountingEngine.encodeAdjustDirTag("", false),
            AccountingEngine.encodeBankTransferTag("Cash", "HDFC → Main"),
            AccountingEngine.encodeSplitPayTag(100.0, 200.0, "SBI"),
            AccountingEngine.encodePartyGstinTag("", "09BRZPA7477E1Z5"),
            "[CONV_FROM:12:Quotation:Q-1]",
            "[CONV_TO:Sale#INV-5]",
            "[BILL_ALLOC:101=500.00]"
        ).filter { it.isNotBlank() }.joinToString(" ")
        assertEquals("Urgent bill", AccountingEngine.stripInternalTags(note))
        assertEquals("", AccountingEngine.stripInternalTags(AccountingEngine.encodeAdjustDirTag("", true)))
    }

    @Test
    fun encodeAdjustDirTag_preservesSignForFyCloseOpeningEntries() {
        val negCash = TxnEntity(
            id = 1L, firmId = 1L, type = "Cash Adjust", no = "OP-1",
            partyName = "Custom Renamed Opening",
            total = 250.0, paidAmt = 250.0, payMode = "Cash",
            note = AccountingEngine.encodeAdjustDirTag("Brought forward from FY25-26", false)
        )
        assertTrue(AccountingEngine.isNegativeAdjust(negCash))
        assertEquals(-250.0, AccountingEngine.cashImpactOf(negCash), 0.001)
        assertEquals("Brought forward from FY25-26", AccountingEngine.stripInternalTags(negCash.note))

        val posBank = TxnEntity(
            id = 2L, firmId = 1L, type = "Bank Adjust", no = "OP-B1",
            partyName = "Opening Bank (-)",
            total = 500.0, paidAmt = 500.0, payMode = "Bank / UPI", bankName = "HDFC",
            note = AccountingEngine.encodeAdjustDirTag("Unassigned Bank/UPI brought forward from FY25-26", true)
        )
        assertFalse(AccountingEngine.isNegativeAdjust(posBank))
        assertEquals(500.0, AccountingEngine.bankImpactOf(posBank, "HDFC"), 0.001)
    }

    @Test
    fun splitCgstSgst_exactIntegerPaiseAndNoNegativeZero() {
        assertEquals(0.52 to 0.51, AccountingEngine.splitCgstSgst(1.03))
        assertEquals(-0.52 to -0.51, AccountingEngine.splitCgstSgst(-1.03))
        assertEquals(0.01 to 0.0, AccountingEngine.splitCgstSgst(0.01))
        val (cz, sz) = AccountingEngine.splitCgstSgst(-0.004)
        assertEquals(0.0, cz, 0.0)
        assertEquals(0.0, sz, 0.0)
        assertFalse(java.lang.Double.doubleToRawLongBits(cz) == java.lang.Double.doubleToRawLongBits(-0.0))
        assertFalse(java.lang.Double.doubleToRawLongBits(sz) == java.lang.Double.doubleToRawLongBits(-0.0))
    }

    @Test
    fun splitPaymentInOut_withDiscountAndBillAlloc_impactsPartyCashBankAndPendingBills() {
        val sale = TxnEntity(
            id = 501L, firmId = 1L, type = "Sale", date = "2026-12-01",
            partyId = 7L, partyName = "Sharma Store", total = 1500.0, paidAmt = 0.0, balDue = 1500.0, no = "INV-1"
        )
        val payNote = listOf(
            "Part cash + UPI",
            "[PDISC:100.00]",
            AccountingEngine.encodeSplitPayTag(400.0, 600.0, "HDFC"),
            AccountingEngine.encodeBillAllocTag(mapOf(501L to 1100.0))
        ).joinToString(" ")
        val payIn = TxnEntity(
            id = 502L, firmId = 1L, type = "Payment-In", date = "2026-12-10",
            partyId = 7L, partyName = "Sharma Store", total = 1000.0, paidAmt = 1000.0, balDue = 0.0,
            payMode = "Split", bankName = "HDFC", note = payNote
        )
        assertEquals(-1100.0, AccountingEngine.partyBalanceDelta(payIn), 0.001)
        assertEquals(400.0, AccountingEngine.cashImpactOf(payIn), 0.001)
        assertEquals(600.0, AccountingEngine.bankImpactOf(payIn, "HDFC"), 0.001)
        assertEquals(0.0, AccountingEngine.bankImpactOf(payIn, "SBI"), 0.001)
        assertFalse(AccountingEngine.isUnassignedBankTxn(payIn, setOf("hdfc")))
        assertEquals("Split (Cash ₹400 + Bank ₹600 HDFC)", AccountingEngine.formatPayModeDisplay(payIn))
        assertEquals("Part cash + UPI", AccountingEngine.stripInternalTags(payIn.note))

        val pending = AccountingEngine.computePendingBills(7L, true, listOf(sale, payIn), "2026-12-28")
        assertEquals(1, pending.size)
        assertEquals(400.0, pending[0].remainingDue, 0.001)
    }

    @Test
    fun splitExpenseAndOtherIncome_splitCashAndBankAndDetectUnassignedBank() {
        val exp = TxnEntity(
            id = 601L, firmId = 1L, type = "Expense", date = "2026-12-20",
            partyName = "Tea & Diesel", total = 1200.0, paidAmt = 1200.0,
            payMode = "Split", bankName = "", note = AccountingEngine.encodeSplitPayTag(500.0, 700.0, "")
        )
        assertEquals(-500.0, AccountingEngine.cashImpactOf(exp), 0.001)
        assertEquals(-700.0, AccountingEngine.unassignedBankImpactOf(exp, setOf("hdfc")), 0.001)
        assertTrue(AccountingEngine.isUnassignedBankTxn(exp, setOf("hdfc")))

        val inc = TxnEntity(
            id = 602L, firmId = 1L, type = "Other Income", date = "2026-12-21",
            partyName = "Scrap Sale", total = 900.0, paidAmt = 900.0,
            payMode = "Split", bankName = "ICICI", note = AccountingEngine.encodeSplitPayTag(300.0, 600.0, "ICICI")
        )
        assertEquals(300.0, AccountingEngine.cashImpactOf(inc), 0.001)
        assertEquals(600.0, AccountingEngine.bankImpactOf(inc, "ICICI"), 0.001)
        assertFalse(AccountingEngine.isUnassignedBankTxn(inc, setOf("icici")))
    }

    @Test
    fun splitPayment_cashOnlyZeroBankDoesNotFlagUnassignedBank() {
        val payOut = TxnEntity(
            id = 701L, firmId = 1L, type = "Payment-Out", date = "2026-12-25",
            partyId = 3L, partyName = "Raw Supplier", total = 850.0, paidAmt = 850.0,
            payMode = "Split", bankName = "", note = AccountingEngine.encodeSplitPayTag(850.0, 0.0, "")
        )
        assertEquals(850.0, AccountingEngine.partyBalanceDelta(payOut), 0.001)
        assertEquals(-850.0, AccountingEngine.cashImpactOf(payOut), 0.001)
        assertEquals(0.0, AccountingEngine.bankImpactOf(payOut, "HDFC"), 0.001)
        assertFalse(AccountingEngine.isUnassignedBankTxn(payOut, setOf("hdfc")))
        assertEquals("Split (Cash ₹850)", AccountingEngine.formatPayModeDisplay(payOut))
    }

    @Test
    fun parseFiniteDoubleOrNull_rejectsBlankNaNInfinityAndMalformedText() {
        assertEquals(12.5, AccountingEngine.parseFiniteDoubleOrNull("12.5") ?: -1.0, 0.0001)
        assertEquals(0.0, AccountingEngine.parseFiniteDoubleOrNull(" 0 ") ?: -1.0, 0.0001)
        assertEquals(-4.2, AccountingEngine.parseFiniteDoubleOrNull("-4.2") ?: 0.0, 0.0001)
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull(""))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("."))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("-"))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("abc"))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("NaN"))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("Infinity"))
        assertEquals(null, AccountingEngine.parseFiniteDoubleOrNull("-Infinity"))
    }

    @Test
    fun computeSafeBomSyncFactor_preventsZeroWipeOnCorruptBomOutQty() {
        val (outNormal, fNormal) = AccountingEngine.computeSafeBomSyncFactor(10.0, 25.0)
        assertEquals(10.0, outNormal, 0.0001)
        assertEquals(0.4, fNormal, 0.0001)

        val (outZero, fZero) = AccountingEngine.computeSafeBomSyncFactor(0.0, 15.0)
        assertEquals(15.0, outZero, 0.0001)
        assertEquals(1.0, fZero, 0.0001)

        val (outNeg, fNeg) = AccountingEngine.computeSafeBomSyncFactor(-5.0, 8.0)
        assertEquals(8.0, outNeg, 0.0001)
        assertEquals(1.0, fNeg, 0.0001)

        val (outNan, fNan) = AccountingEngine.computeSafeBomSyncFactor(Double.NaN, 12.0)
        assertEquals(12.0, outNan, 0.0001)
        assertEquals(1.0, fNan, 0.0001)

        val (outBadBatch, fBadBatch) = AccountingEngine.computeSafeBomSyncFactor(10.0, 0.0)
        assertEquals(1.0, outBadBatch, 0.0001)
        assertEquals(1.0, fBadBatch, 0.0001)
    }

    @Test
    fun prodUserNote_roundTripsThroughEncodeProdFullNoteAndStripInternalTags() {
        val note = AccountingEngine.encodeProdFullNote(
            baseNote = "Lot #42 checked by supervisor",
            used = listOf(AccountingEngine.ProdUsedItem(itemId = 1L, qty = 5.0, isFg = false)),
            extraOverhead = 250.0,
            variantName = "70",
            payMode = "Cash",
            bankName = "",
            matsUsedForBatch = emptyList(),
            extrasForBatch = emptyList()
        )
        assertTrue(note.contains("[USED:"))
        assertTrue(note.contains("[MFG_OH:250.00]"))
        assertEquals("Lot #42 checked by supervisor", AccountingEngine.stripInternalTags(note))
        assertEquals("Lot #42 checked by supervisor", AccountingEngine.stripInternalTags(AccountingEngine.encodeGodownTag(note, "Main Godown")))
    }

    @Test
    fun batchDisplayFactor_andNormalizeScaledValue_preserveTinyChemicalRatios() {
        val fTiny = AccountingEngine.computeBatchDisplayFactor(0.001, 10.0)
        assertEquals(0.0001, fTiny, 1e-10)
        // Old coerceAtLeast(0.001) bug made 0.005 / 0.001 = 5 instead of 50!
        assertEquals(50.0, AccountingEngine.normalizeScaledBatchValue(0.005, fTiny), 1e-6)

        assertEquals(1.0, AccountingEngine.computeBatchDisplayFactor(0.0, 10.0), 1e-9)
        assertEquals(1.0, AccountingEngine.computeBatchDisplayFactor(5.0, 0.0), 1e-9)
        assertEquals(1.0, AccountingEngine.computeBatchDisplayFactor(Double.NaN, 10.0), 1e-9)
        assertEquals(0.0, AccountingEngine.normalizeScaledBatchValue(Double.POSITIVE_INFINITY, 2.0), 1e-9)
    }

    @Test
    fun computeAvailableGodownStock_matchesSeedingAndCaseInsensitiveLookup() {
        // Empty map: total stock belongs to default godown, other godowns are 0
        assertEquals(50.0, AccountingEngine.computeAvailableGodownStock("{}", 50.0, "Main Godown", "Main Godown"), 0.001)
        assertEquals(0.0, AccountingEngine.computeAvailableGodownStock("{}", 50.0, "Shop", "Main Godown"), 0.001)

        // Populated map: case-insensitive match, missing key returns 0
        val gJson = """{"Main Godown":12.5,"Shop":37.5}"""
        assertEquals(12.5, AccountingEngine.computeAvailableGodownStock(gJson, 50.0, "main godown", "Main Godown"), 0.001)
        assertEquals(37.5, AccountingEngine.computeAvailableGodownStock(gJson, 50.0, "SHOP", "Main Godown"), 0.001)
        assertEquals(0.0, AccountingEngine.computeAvailableGodownStock(gJson, 50.0, "Warehouse", "Main Godown"), 0.001)

        // Blank target godown falls back to total stock
        assertEquals(50.0, AccountingEngine.computeAvailableGodownStock(gJson, 50.0, "", "Main Godown"), 0.001)
    }

    @Test
    fun convertRmSecondaryToBase_preservesTotalCostAndHandlesPrimaryUnit() {
        // 500 Grm @ ₹0.20/Grm (1 Kg = 1000 Grm) -> 0.5 Kg @ ₹200/Kg (total ₹100)
        val (bq, br) = AccountingEngine.convertRmSecondaryToBase(500.0, 0.20, 1000.0, usingSecondaryUnit = true)
        assertEquals(0.5, bq, 1e-6)
        assertEquals(200.0, br, 1e-6)
        assertEquals(100.0, bq * br, 1e-6)

        // Primary unit untouched
        val (pq, pr) = AccountingEngine.convertRmSecondaryToBase(2.5, 180.0, 1000.0, usingSecondaryUnit = false)
        assertEquals(2.5, pq, 1e-6)
        assertEquals(180.0, pr, 1e-6)

        // Invalid convFactor leaves values untouched
        val (zq, zr) = AccountingEngine.convertRmSecondaryToBase(5.0, 10.0, 0.0, usingSecondaryUnit = true)
        assertEquals(5.0, zq, 1e-6)
        assertEquals(10.0, zr, 1e-6)
    }

    @Test
    fun formatProdOverheadBreakup_expandsSplitCashBankAndCostOnly() {
        val extras = listOf(
            com.salab.accounting.ui.BomExtraCost("Labour", 500.0, payMode = "Cash"),
            com.salab.accounting.ui.BomExtraCost("Packing", 300.0, payMode = "Bank / UPI", bankName = "HDFC"),
            com.salab.accounting.ui.BomExtraCost("Transport", 200.0, payMode = "Bank / UPI", bankName = "ICICI"),
            com.salab.accounting.ui.BomExtraCost("Rent Share", 150.0, payMode = "Cost Only")
        )
        val note = AccountingEngine.encodeProdFullNote(
            baseNote = "",
            used = emptyList(),
            extraOverhead = 1150.0,
            variantName = "",
            payMode = "Split",
            bankName = "",
            matsUsedForBatch = emptyList(),
            extrasForBatch = extras
        )
        val prod = com.salab.accounting.data.ProductionEntity(
            id = 801L, firmId = 1L, bomId = 1L, fgId = 10L, fgName = "Floor Cleaner",
            qtyProduced = 50.0, totalCost = 5000.0, unitCost = 100.0, date = "2026-12-28", note = note
        )
        assertEquals(
            "Split (Cash ₹500 + Bank HDFC ₹300 + Bank ICICI ₹200 + Unpaid ₹150)",
            AccountingEngine.formatProdOverheadBreakup(prod)
        )
        assertEquals(
            "Split (Cash Rs.500 + Bank HDFC Rs.300 + Bank ICICI Rs.200 + Unpaid Rs.150)",
            AccountingEngine.formatProdOverheadBreakup(prod, currencySymbol = "Rs.")
        )
    }

    @Test
    fun formatProdOverheadBreakup_handlesSingleModesAndLegacySplitWithoutSnapshot() {
        val costOnly = com.salab.accounting.data.ProductionEntity(
            id = 802L, firmId = 1L, bomId = 1L, fgId = 10L, fgName = "Item",
            qtyProduced = 10.0, totalCost = 100.0, unitCost = 10.0, date = "2026-12-28", note = ""
        )
        assertEquals("", AccountingEngine.formatProdOverheadBreakup(costOnly))

        val bankOnly = costOnly.copy(
            id = 803L,
            note = "[PAY:Bank / UPI] [BANK:${AccountingEngine.b64Enc("SBI")}]"
        )
        assertEquals("Bank: SBI", AccountingEngine.formatProdOverheadBreakup(bankOnly))

        val legacySplit = costOnly.copy(id = 804L, note = "[PAY:Split]")
        assertEquals("Split", AccountingEngine.formatProdOverheadBreakup(legacySplit))
    }

    @Test
    fun parseBomHelpers_reuseSharedGsonAndHandleMalformedJsonSafely() {
        val matsJson = """[{"itemId":1,"name":"SLES","unit":"Kg","qty":2.5,"rate":120.0}]"""
        val extrasJson = """[{"name":"Labour","amount":300.0,"payMode":"Cash"}]"""
        val mats = com.salab.accounting.ui.parseBomMaterials(matsJson)
        val extras = com.salab.accounting.ui.parseBomExtras(extrasJson)
        assertEquals(1, mats.size)
        assertEquals("SLES", mats[0].name)
        assertEquals(2.5, mats[0].qty, 0.001)
        assertEquals(1, extras.size)
        assertEquals("Cash", extras[0].payMode)
        assertTrue(com.salab.accounting.ui.parseBomMaterials("{bad json").isEmpty())
        assertTrue(com.salab.accounting.ui.parseBomExtras("not-an-array").isEmpty())
    }

    @Test
    fun formatQtyCompact4_handlesTinyDecimalsNegativeZeroAndNonFinite() {
        assertEquals("0.0005", AccountingEngine.formatQtyCompact4(0.0005))
        assertEquals("2.345", AccountingEngine.formatQtyCompact4(2.34500))
        assertEquals("10", AccountingEngine.formatQtyCompact4(10.0))
        assertEquals("0", AccountingEngine.formatQtyCompact4(-0.00001))
        assertEquals("0", AccountingEngine.formatQtyCompact4(Double.NaN))
        assertEquals("0", AccountingEngine.formatQtyCompact4(Double.POSITIVE_INFINITY))
        assertEquals("0", AccountingEngine.formatQtyCompact4(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun formatPayModeDisplay_handlesCashOnlySplitAndBankIncludedForReports() {
        val cashOnlySplit = TxnEntity(
            id = 901L, firmId = 1L, type = "Sale", payMode = "Split", bankName = "",
            note = AccountingEngine.encodeSplitPayTag(750.0, 0.0, "")
        )
        assertEquals("Split (Cash ₹750)", AccountingEngine.formatPayModeDisplay(cashOnlySplit, "₹"))

        val mixedSplit = TxnEntity(
            id = 902L, firmId = 1L, type = "Loan EMI", payMode = "Split", bankName = "HDFC",
            note = AccountingEngine.encodeSplitPayTag(1000.0, 2500.5, "HDFC")
        )
        assertEquals("Split (Cash ₹1000 + Bank ₹2500.50 HDFC)", AccountingEngine.formatPayModeDisplay(mixedSplit, "₹"))
        assertEquals("Split (Cash ₹1000 + Bank ₹2500.50)", AccountingEngine.formatPayModeDisplay(mixedSplit, "₹", includeBankName = false))

        val bankTxn = TxnEntity(id = 903L, firmId = 1L, type = "Sale", payMode = "Bank / UPI", bankName = "ICICI")
        assertEquals("Bank / UPI (ICICI)", AccountingEngine.formatPayModeDisplay(bankTxn, "₹"))
    }

    @Test
    fun formatProdOverheadBreakup_ignoresBankOnCostOnlyAndHandlesUnassignedSplitBank() {
        val costOnlyWithStaleBank = com.salab.accounting.data.ProductionEntity(
            id = 910L, firmId = 1L, bomId = 1L, fgId = 5L, fgName = "Cleaner",
            qtyProduced = 20.0, totalCost = 1000.0, unitCost = 50.0, date = "2026-12-29",
            note = "[BANK:${AccountingEngine.b64Enc("HDFC")}]"
        )
        assertEquals("", AccountingEngine.formatProdOverheadBreakup(costOnlyWithStaleBank))

        val extras = listOf(
            com.salab.accounting.ui.BomExtraCost("Labour", 200.0, payMode = "Cash"),
            com.salab.accounting.ui.BomExtraCost("Transport", 100.0, payMode = "Bank / UPI", bankName = "")
        )
        val note = AccountingEngine.encodeProdFullNote(
            baseNote = "",
            used = emptyList(),
            extraOverhead = 300.0,
            variantName = "",
            payMode = "Split",
            bankName = "",
            matsUsedForBatch = emptyList(),
            extrasForBatch = extras
        )
        val prod = costOnlyWithStaleBank.copy(id = 911L, note = note)
        assertEquals("Split (Cash ₹200 + Bank ₹100)", AccountingEngine.formatProdOverheadBreakup(prod))
        assertEquals("Split (Cash Rs.200 + Bank Rs.100)", AccountingEngine.formatProdOverheadBreakup(prod, currencySymbol = "Rs."))
    }

    @Test
    fun countBankReferences_countsAdjustTransferOtherTxnsSplitChequesBomsAndProds() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Bank Adjust", payMode = "Bank / UPI", bankName = "HDFC", total = 500.0),
            TxnEntity(
                id = 2L, firmId = 1L, type = "Bank Transfer", payMode = "Cash", bankName = "HDFC",
                partyName = "Cash → hdfc", total = 1000.0,
                note = AccountingEngine.encodeBankTransferTag("Cash", "hdfc")
            ),
            TxnEntity(id = 3L, firmId = 1L, type = "Sale", payMode = "Bank / UPI", bankName = "HDFC", total = 2000.0, paidAmt = 2000.0),
            TxnEntity(
                id = 4L, firmId = 1L, type = "Payment-In", payMode = "Split", bankName = "HDFC",
                total = 1500.0, paidAmt = 1500.0,
                note = AccountingEngine.encodeSplitPayTag(500.0, 1000.0, "HDFC")
            ),
            // Cash-only Split referencing HDFC in bankName must NOT count as bank ref
            TxnEntity(
                id = 5L, firmId = 1L, type = "Payment-Out", payMode = "Split", bankName = "HDFC",
                total = 400.0, paidAmt = 400.0,
                note = AccountingEngine.encodeSplitPayTag(400.0, 0.0, "HDFC")
            ),
            TxnEntity(id = 6L, firmId = 1L, type = "Sale", payMode = "Bank / UPI", bankName = "ICICI", total = 900.0, paidAmt = 900.0)
        )
        val cheques = listOf(
            com.salab.accounting.data.ChequeEntity(id = 10L, firmId = 1L, partyName = "A", bankName = "hdfc", chequeNo = "101", amount = 500.0),
            com.salab.accounting.data.ChequeEntity(id = 11L, firmId = 1L, partyName = "B", bankName = "SBI", chequeNo = "102", amount = 600.0)
        )
        val boms = listOf(
            BomEntity(
                id = 20L, firmId = 1L, fgId = 5L, fgName = "Cleaner", outQty = 10.0,
                extraListJson = """[{"name":"Labour","amount":100.0,"payMode":"Bank / UPI","bankName":"HDFC"}]"""
            )
        )
        val prodExtras = listOf(
            com.salab.accounting.ui.BomExtraCost("Transport", 200.0, payMode = "Bank / UPI", bankName = "HDFC")
        )
        val prodNote = AccountingEngine.encodeProdFullNote(
            baseNote = "", used = emptyList(), extraOverhead = 200.0, variantName = "",
            payMode = "Split", bankName = "", matsUsedForBatch = emptyList(), extrasForBatch = prodExtras
        )
        val prods = listOf(
            com.salab.accounting.data.ProductionEntity(
                id = 30L, firmId = 1L, bomId = 20L, fgId = 5L, fgName = "Cleaner",
                qtyProduced = 10.0, totalCost = 500.0, unitCost = 50.0, date = "2026-12-29", note = prodNote
            )
        )
        val rc = AccountingEngine.countBankReferences("HDFC", txns, cheques, boms, prods)
        assertEquals(2, rc.directAdjustTransferCount)
        assertEquals(2, rc.otherTxnCount)
        assertEquals(1, rc.chequeCount)
        assertEquals(1, rc.bomCount)
        assertEquals(1, rc.productionCount)
        assertEquals(5, rc.totalOtherRefs)
        assertEquals(7, rc.totalAllRefs)

        val emptyRc = AccountingEngine.countBankReferences("   ", txns, cheques, boms, prods)
        assertEquals(0, emptyRc.totalAllRefs)
    }

    @Test
    fun linkedEntityTxnFinders_matchLoanAssetPurchaseAndChequeIdsExactly() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Loan Receipt", date = "2026-01-01", total = 10000.0, note = "[LOAN_ID:55]"),
            TxnEntity(id = 2L, firmId = 1L, type = "Loan EMI", date = "2026-06-01", total = 2000.0, note = "[LOAN_ID:55] [LOAN_PRIN:1800] [LOAN_INT:200]"),
            TxnEntity(id = 3L, firmId = 1L, type = "Loan EMI", date = "2026-06-01", total = 1000.0, note = "[LOAN_ID:99]"),
            TxnEntity(id = 4L, firmId = 1L, type = "Asset Purchase", date = "2026-05-01", total = 5000.0, note = "[ASSET_ID:77] [ASSET_OP:PURCH]"),
            TxnEntity(id = 5L, firmId = 1L, type = "Asset Sale", date = "2026-07-01", total = 4000.0, note = "[ASSET_ID:77] [ASSET_OP:SALE]"),
            TxnEntity(id = 6L, firmId = 1L, type = "Payment-In", date = "2026-08-01", total = 1500.0, note = "Cleared [CHQ_ID:88]")
        )
        assertEquals(listOf(1L, 2L), AccountingEngine.findLinkedLoanTxns(txns, 55L).map { it.id })
        assertTrue(AccountingEngine.findLinkedLoanTxns(txns, 0L).isEmpty())
        assertEquals(listOf(4L), AccountingEngine.findLinkedAssetPurchaseTxns(txns, 77L).map { it.id })
        assertEquals(listOf(6L), AccountingEngine.findLinkedChequeTxns(txns, 88L).map { it.id })
    }

    @Test
    fun tagParsers_ignoreNonFiniteNaNAndInfinityValuesSafely() {
        assertEquals(null, AccountingEngine.parseOpeningAdjDelta("[OP_ADJ:NaN]"))
        assertEquals(null, AccountingEngine.parseOpeningAdjDelta("[OP_ADJ:Infinity]"))
        assertEquals(0.0, AccountingEngine.parseProdOverhead(
            com.salab.accounting.data.ProductionEntity(
                id = 1L, firmId = 1L, bomId = 1L, fgId = 1L, fgName = "X",
                qtyProduced = 1.0, totalCost = 10.0, unitCost = 10.0, date = "2026-12-29", note = "[MFG_OH:NaN]"
            )
        ), 0.0001)
        assertEquals(null, AccountingEngine.parseGodownXferLink("[GDN_XFER:1:QQ==:Qg==:Infinity]"))
        assertEquals(null, AccountingEngine.parseStockAdjLink("[STK_ADJ:1::NaN]"))
        assertEquals(null, AccountingEngine.parseSplitPayment("[SPLIT_PAY:NaN:100.00:SERGQw==]"))
        assertTrue(AccountingEngine.parseBillAllocTag("[BILL_ALLOC:10=Infinity,11=NaN,12=25.50]").size == 1)
        assertEquals(25.50, AccountingEngine.parseBillAllocTag("[BILL_ALLOC:10=Infinity,11=NaN,12=25.50]").single().amount, 0.001)
    }

    @Test
    fun bankRefCounts_handlesCaseInsensitiveAndMultipleBankExtrasInSingleBom() {
        val boms = listOf(
            BomEntity(
                id = 1L, firmId = 1L, fgId = 1L, fgName = "Item A", outQty = 1.0,
                extraListJson = """[{"name":"Lab","amount":50,"payMode":"Bank / UPI","bankName":"icici"},{"name":"Pack","amount":20,"payMode":"Bank / UPI","bankName":"ICICI"}]"""
            )
        )
        val rc = AccountingEngine.countBankReferences("ICICI", emptyList(), emptyList(), boms, emptyList())
        assertEquals(1, rc.bomCount)
        assertEquals(1, rc.totalAllRefs)
        assertEquals(0, AccountingEngine.countBankReferences("AXIS", emptyList(), emptyList(), boms, emptyList()).totalAllRefs)
    }

    @Test
    fun phase105_loanStatementMatcher_respectsLoanIdAndExcludesDisbursementFromEmiCount() {
        val homeLoan = LoanEntity(id = 10L, firmId = 1L, title = "Term Loan", lender = "SBI", principal = 500000.0, balance = 490000.0, rate = 9.0, date = "2026-04-01")
        val otherLoan = LoanEntity(id = 20L, firmId = 1L, title = "Term Loan 2", lender = "HDFC", principal = 200000.0, balance = 200000.0, rate = 10.0, date = "2026-05-01")
        val disbursed = TxnEntity(id = 1L, firmId = 1L, type = "Loan Receipt", date = "2026-04-01", partyName = "Term Loan", total = 500000.0, paidAmt = 500000.0, note = "[LOAN_ID:10]")
        val emi = TxnEntity(id = 2L, firmId = 1L, type = "Loan EMI", date = "2026-05-01", partyName = "Term Loan", total = 10000.0, paidAmt = 10000.0, note = "[LOAN_ID:10] [LOAN_PRIN:7000] [LOAN_INT:3000]")
        val otherLoanEmi = TxnEntity(id = 3L, firmId = 1L, type = "Loan EMI", date = "2026-06-01", partyName = "Term Loan 2 (Topup)", total = 5000.0, paidAmt = 5000.0, note = "[LOAN_ID:20] [LOAN_PRIN:4000] [LOAN_INT:1000]")
        val legacyEmi = TxnEntity(id = 4L, firmId = 1L, type = "Expense", date = "2026-06-10", partyName = "Loan EMI: Term Loan", total = 2500.0, paidAmt = 2500.0, note = "Legacy")

        val matched = listOf(disbursed, emi, otherLoanEmi, legacyEmi).filter { AccountingEngine.matchesLoanStatementTxn(it, homeLoan) }
        assertEquals(listOf(1L, 2L, 4L), matched.map { it.id })
        val emiOnly = matched.filter { AccountingEngine.isLoanEmiTxn(it) }
        assertEquals(12500.0, emiOnly.sumOf { it.total }, 0.001)
        assertFalse(AccountingEngine.matchesLoanStatementTxn(emi, otherLoan))
    }

    @Test
    fun phase105_gstPctAndDuplicateVariantHelpers() {
        assertTrue(AccountingEngine.isValidGstPct(0.0))
        assertTrue(AccountingEngine.isValidGstPct(18.0))
        assertTrue(AccountingEngine.isValidGstPct(100.0))
        assertFalse(AccountingEngine.isValidGstPct(-5.0))
        assertFalse(AccountingEngine.isValidGstPct(100.01))
        assertFalse(AccountingEngine.isValidGstPct(Double.NaN))
        assertFalse(AccountingEngine.isValidGstPct(Double.POSITIVE_INFINITY))

        assertEquals(emptyList<String>(), AccountingEngine.findDuplicateVariantNames(listOf("60", "65", "70", " ")))
        assertEquals(listOf("L"), AccountingEngine.findDuplicateVariantNames(listOf("L", "M", " l ")))
        assertEquals(listOf("XL"), AccountingEngine.findDuplicateVariantNames(listOf("XL", "xl", "Xl")))
        assertEquals(listOf("70", "XL"), AccountingEngine.findDuplicateVariantNames(listOf("70", "70", "XL", "xl", "70")))
    }

    @Test
    fun phase107_partyPerformance_ranksBestBuyerNetsReturnsAndTracksTopItem() {
        val p1 = PartyEntity(id = 1L, firmId = 1L, name = "Rama Hosiery", groupName = "Wholesale", bal = 1000.0)
        val p2 = PartyEntity(id = 2L, firmId = 1L, name = "Shyam Traders", groupName = "Retail", bal = 0.0)
        val p3 = PartyEntity(id = 3L, firmId = 1L, name = "Mill Supplier", groupName = "Supplier", bal = -5000.0)
        val p4 = PartyEntity(id = 4L, firmId = 1L, name = "Old Buyer", groupName = "General", bal = 0.0)

        val itmA = ItemEntity(id = 10L, firmId = 1L, name = "Bloomer Print", unit = "Box", purchRate = 200.0, saleRate = 300.0, stock = 50.0)
        val itmB = ItemEntity(id = 20L, firmId = 1L, name = "Vest Pack", unit = "Box", purchRate = 100.0, saleRate = 150.0, stock = 30.0)

        val sale1Json = """[{"itemId":10,"name":"Bloomer Print","unit":"Box","qty":10,"rate":300,"gst":5,"taxable":3000,"tax":150,"total":3150}]"""
        val sale2Json = """[{"itemId":10,"name":"Bloomer Print","unit":"Box","qty":5,"rate":300,"gst":5,"taxable":1500,"tax":75,"total":1575}]"""
        val ret2Json = """[{"itemId":10,"name":"Bloomer Print","unit":"Box","qty":3,"rate":300,"gst":5,"taxable":900,"tax":45,"total":945}]"""
        val saleSmallJson = """[{"itemId":20,"name":"Vest Pack","unit":"Box","qty":4,"rate":150,"gst":5,"taxable":600,"tax":30,"total":630}]"""
        val purchJson = """[{"itemId":10,"name":"Bloomer Print","unit":"Box","qty":20,"rate":200,"gst":5,"taxable":4000,"tax":200,"total":4200}]"""

        val txns = listOf(
            TxnEntity(id = 101L, firmId = 1L, type = "Sale", date = "2026-12-01", partyId = 1L, partyName = "Rama Hosiery", total = 3150.0, paidAmt = 1000.0, balDue = 2150.0, itemsJson = sale1Json),
            TxnEntity(id = 102L, firmId = 1L, type = "Sale", date = "2026-12-10", partyId = 1L, partyName = "Rama Hosiery", total = 1575.0, paidAmt = 500.0, balDue = 1075.0, itemsJson = sale2Json),
            TxnEntity(id = 103L, firmId = 1L, type = "Payment-In", date = "2026-12-15", partyId = 1L, partyName = "Rama Hosiery", total = 1000.0, paidAmt = 1000.0, note = "[PDISC:100]"),
            TxnEntity(id = 104L, firmId = 1L, type = "Sale", date = "2026-12-05", partyId = 2L, partyName = "Shyam Traders", total = 630.0, paidAmt = 630.0, balDue = 0.0, itemsJson = saleSmallJson),
            TxnEntity(id = 105L, firmId = 1L, type = "Sale Return", date = "2026-12-12", partyId = 2L, partyName = "Shyam Traders", total = 945.0, paidAmt = 0.0, itemsJson = ret2Json),
            TxnEntity(id = 106L, firmId = 1L, type = "Purchase", date = "2026-12-02", partyId = 3L, partyName = "Mill Supplier", total = 4200.0, paidAmt = 0.0, balDue = 4200.0, itemsJson = purchJson)
        )

        val rows = AccountingEngine.computePartyPerformance(
            parties = listOf(p1, p2, p3, p4),
            items = listOf(itmA, itmB),
            txns = txns,
            fromDate = "2026-12-01",
            toDate = "2026-12-31",
            asOnIso = "2026-12-29"
        )
        assertEquals("Rama Hosiery", rows.first().partyName)
        val rama = rows.first { it.partyId == 1L }
        assertEquals(2, rama.billCount)
        assertEquals(4500.0, rama.netSaleTaxable, 0.01)
        assertEquals(1500.0, rama.estProfit, 0.01)
        assertEquals(2600.0, rama.periodCollected, 0.01)
        assertEquals("Bloomer Print", rama.topItemName)
        assertTrue(rama.performanceScore >= 85)

        val shyam = rows.first { it.partyId == 2L }
        assertEquals(1, shyam.returnCount)
        assertEquals("High Return", shyam.badge)

        val supp = rows.first { it.partyId == 3L }
        assertEquals("Supplier", supp.badge)
        assertEquals(4000.0, supp.purchaseTaxable, 0.01)

        val oldB = rows.first { it.partyId == 4L }
        assertEquals("Inactive", oldB.badge)
        assertEquals(0, oldB.performanceScore)
    }

    @Test
    fun phase107_itemPerformance_tracksBestSellerFreeQtyVariantsAndDeadStock() {
        val itm1 = ItemEntity(id = 10L, firmId = 1L, name = "Bloomer Prince", unit = "Box", purchRate = 200.0, saleRate = 300.0, stock = 40.0, minStock = 5.0)
        val itm2 = ItemEntity(id = 20L, firmId = 1L, name = "Slow Item", unit = "Pcs", purchRate = 50.0, saleRate = 80.0, stock = 100.0, minStock = 5.0)
        val itm3 = ItemEntity(id = 30L, firmId = 1L, name = "Zero Cost Item", unit = "Pcs", purchRate = 0.0, saleRate = 100.0, stock = 10.0)

        val line1 = """[{"itemId":10,"name":"Bloomer Prince","unit":"Box","qty":10,"baseQty":10,"freeQty":1,"rate":300,"gst":5,"taxable":3000,"tax":150,"total":3150,"variantQtys":{"60":3,"70":7}}]"""
        val line2 = """[{"itemId":10,"name":"Bloomer Prince (70)","unit":"Box","qty":2,"baseQty":2,"rate":300,"gst":5,"taxable":600,"tax":30,"total":630,"variantName":"70"}]"""
        val line3 = """[{"itemId":30,"name":"Zero Cost Item","unit":"Pcs","qty":5,"rate":100,"gst":0,"taxable":500,"tax":0,"total":500}]"""

        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Sale", date = "2026-12-01", partyId = 1L, partyName = "Party A", total = 3150.0, itemsJson = line1),
            TxnEntity(id = 2L, firmId = 1L, type = "Sale", date = "2026-12-10", partyId = 2L, partyName = "Party B", total = 630.0, itemsJson = line2),
            TxnEntity(id = 3L, firmId = 1L, type = "Sale", date = "2026-12-15", partyId = 1L, partyName = "Party A", total = 500.0, itemsJson = line3)
        )

        val rows = AccountingEngine.computeItemPerformance(
            items = listOf(itm1, itm2, itm3),
            txns = txns,
            fromDate = "2026-12-01",
            toDate = "2026-12-31",
            asOnIso = "2026-12-29",
            includeZeroSale = true
        )
        assertEquals("Bloomer Prince", rows.first().itemName)
        val bp = rows.first { it.itemId == 10L }
        assertEquals(12.0, bp.soldQty, 0.01)
        assertEquals(1.0, bp.freeQty, 0.01)
        assertEquals(3600.0, bp.netSaleTaxable, 0.01)
        assertEquals(2600.0, bp.estCost, 0.01)
        assertEquals(1000.0, bp.estProfit, 0.01)
        assertEquals(2, bp.uniqueBuyerCount)
        assertEquals("70", bp.topVariantName)
        assertEquals("Party A", bp.topBuyerName)
        val daysLeftVal = bp.estDaysStockLeft
        assertTrue(daysLeftVal != null && daysLeftVal > 0.0)

        val dead = rows.first { it.itemId == 20L }
        assertEquals("Dead Stock", dead.badge)
        assertEquals(0, dead.performanceScore)

        val zc = rows.first { it.itemId == 30L }
        assertTrue(zc.hasMissingCost)

        val soldOnly = AccountingEngine.computeItemPerformance(listOf(itm1, itm2, itm3), txns, "2026-12-01", "2026-12-31", "2026-12-29", includeZeroSale = false)
        assertEquals(2, soldOnly.size)
    }

    @Test
    fun supplierBillDuplicate_isScopedPerPartyAndSequenceSkipsPurchase() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Purchase", no = "101", date = "2026-12-31", partyId = 10L, partyName = "Supplier A"),
            TxnEntity(id = 2L, firmId = 1L, type = "Purchase", no = "105", date = "2026-12-20", partyId = 20L, partyName = "Supplier B")
        )
        assertTrue(AccountingEngine.isSupplierVoucherType("Purchase"))
        assertTrue(AccountingEngine.isSupplierVoucherType("Purchase Return"))
        assertFalse(AccountingEngine.isSupplierVoucherType("Sale"))

        // Different supplier with same bill #101 -> NOT duplicate!
        assertNull(AccountingEngine.findDuplicateInvoice(txns, "Purchase", "101", partyId = 20L, partyName = "Supplier B"))
        // Same supplier with same bill #101 -> duplicate!
        assertNotNull(AccountingEngine.findDuplicateInvoice(txns, "Purchase", "101", partyId = 10L, partyName = "Supplier A"))
        // Purchase is exempt from chronological sequence conflict check!
        assertNull(AccountingEngine.checkSaleSequenceConflict(txns, "Purchase", "109", "2026-12-26", fyStartDate = "2026-04-01"))
        assertNull(AccountingEngine.checkSaleSequenceConflict(txns, "Purchase Return", "109", "2026-12-26", fyStartDate = "2026-04-01"))
    }

    @Test
    fun saleSequenceConflict_detectsBackdatedAndForwardOutOfOrderNumbers() {
        val txns = listOf(
            TxnEntity(id = 1L, firmId = 1L, type = "Sale", no = "130", date = "2026-12-31", partyId = 1L, partyName = "Afzal Garments"),
            TxnEntity(id = 2L, firmId = 1L, type = "Sale", no = "OE-5", date = "2026-12-30", partyId = 2L, partyName = "Other Series")
        )
        // Back-dated bill #132 on 26-Dec vs #130 on 31-Dec -> conflict!
        val backdated = AccountingEngine.checkSaleSequenceConflict(txns, "Sale", "132", "2026-12-26", fyStartDate = "2026-04-01")
        assertNotNull(backdated)
        assertEquals("130", backdated!!.otherNo)

        // Normal next bill #131 on 31-Dec -> OK!
        assertNull(AccountingEngine.checkSaleSequenceConflict(txns, "Sale", "131", "2026-12-31", fyStartDate = "2026-04-01"))

        // Forward-dated bill #125 on 2027-01-02 -> conflict with suggestion #131!
        val forward = AccountingEngine.checkSaleSequenceConflict(txns, "Sale", "125", "2027-01-02", fyStartDate = "2026-04-01")
        assertNotNull(forward)
        assertEquals("131", forward!!.suggestedNo)

        // Different prefix series ("INV-10" on 26-Dec) does not conflict with plain numeric "130" or "OE-5"
        assertNull(AccountingEngine.checkSaleSequenceConflict(txns, "Sale", "INV-10", "2026-12-26", prefix = "INV-", fyStartDate = "2026-04-01"))
        // Same prefix series ("OE-10" on 26-Dec vs "OE-5" on 30-Dec) DOES conflict
        assertEquals("OE-5", AccountingEngine.checkSaleSequenceConflict(txns, "Sale", "OE-10", "2026-12-26", prefix = "OE-", fyStartDate = "2026-04-01")?.otherNo)
    }

    @Test
    fun part1And2_splitClamp_hundredPctDisc_dcPending_tbUnpaidOh_stripJw_auditFy() {
        val overSplit = TxnEntity(
            id = 9101L, firmId = 1L, type = "Sale", payMode = "Split", total = 500.0, paidAmt = 500.0, balDue = 0.0,
            bankName = "HDFC", note = AccountingEngine.encodeSplitPayTag(400.0, 200.0, "HDFC")
        )
        assertEquals(200.0, AccountingEngine.bankImpactOf(overSplit, "HDFC"), 0.001)
        assertEquals(300.0, AccountingEngine.cashImpactOf(overSplit), 0.001)

        val discItem = ItemEntity(id = 9102L, firmId = 1L, name = "Promo Roll", purchRate = 0.0, stock = 5.0)
        val fullDiscPurch = TxnEntity(
            id = 9103L, firmId = 1L, type = "Purchase", no = "P-100", date = "2026-12-01", total = 0.0,
            itemsJson = "[{\"itemId\":9102,\"name\":\"Promo Roll\",\"qty\":5,\"rate\":100,\"discountPct\":100,\"discountAmt\":500,\"taxable\":0,\"tax\":0,\"gst\":0,\"total\":0}]"
        )
        val rates = AccountingEngine.computeRawMaterialCostRates(listOf(discItem), listOf(fullDiscPurch), emptyList(), emptyMap(), emptyList())
        assertEquals(0.0, rates[9102L]?.weightedAvgRate ?: 99.0, 0.001)

        val dc = TxnEntity(id = 9104L, firmId = 1L, type = "Delivery Challan", no = "DC-1", date = "2026-12-01", partyId = 55L, total = 800.0, paidAmt = 0.0, balDue = 800.0)
        val pend = AccountingEngine.computePendingBills(55L, true, listOf(dc), "2026-12-10")
        assertEquals(1, pend.size)
        assertEquals(800.0, pend[0].remainingDue, 0.01)

        val prodNote = AccountingEngine.encodeProdFullNote("Batch", emptyList(), 250.0, "", "Cost Only", "", emptyList(), emptyList())
        val prod = ProductionEntity(id = 9105L, firmId = 1L, bomId = 1L, fgId = 9102L, fgName = "Promo Roll", qtyProduced = 1.0, totalCost = 250.0, unitCost = 250.0, date = "2026-12-05", note = prodNote)
        val tb = AccountingEngine.computeTrialBalance("2026-12-01", "2026-12-31", emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf(prod))
        assertEquals(0.0, tb.rawDiff, 0.01)

        assertEquals("Urgent job", AccountingEngine.stripInternalTags("Urgent job [JW_LINES:W10=]"))

        val oldQ = TxnEntity(id = 9106L, firmId = 1L, type = "Quotation", no = "1", date = "2025-12-01", total = 100.0)
        val newQ = TxnEntity(id = 9107L, firmId = 1L, type = "Quotation", no = "1", date = "2026-05-01", total = 100.0)
        val aud = AccountingEngine.auditFirm(emptyList(), emptyList(), listOf(oldQ, newQ), emptyList(), emptyList(), emptyList(), emptyList(), activeFyStartDate = "2026-04-01")
        assertEquals(0, aud.duplicateInvNoCount)
    }
}
