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
import com.salab.accounting.data.ItemEntity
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
        assertEquals(6, AppDatabase.CURRENT_SCHEMA_VERSION)
        assertTrue(AppDatabase.MIGRATIONS.isEmpty())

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
}
