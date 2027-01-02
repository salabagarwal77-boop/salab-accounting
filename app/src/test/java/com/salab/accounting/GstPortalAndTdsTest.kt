package com.salab.accounting

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.salab.accounting.features.gstportal.GstFirmInput
import com.salab.accounting.features.gstportal.GstItemInput
import com.salab.accounting.features.gstportal.GstLineInput
import com.salab.accounting.features.gstportal.GstPartyInput
import com.salab.accounting.features.gstportal.GstPortalJsonEngine
import com.salab.accounting.features.gstportal.GstTxnInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GstPortalAndTdsTest {

    private val gson = Gson()
    private val firm = GstFirmInput(
        name = "OM ENTERPRISES",
        gstin = "09ABCDE1234F1Z5",
        addr = "Balkeshwar, Agra 282004",
        state = "09-Uttar Pradesh"
    )
    private val parties = listOf(
        GstPartyInput(1L, "Delhi Wholesalers", gstin = "07FGHIJ5678K1Z2", addr = "Chandni Chowk, Delhi 110006", state = "07-Delhi"),
        GstPartyInput(2L, "Walk-in Buyer", gstin = "", addr = "Agra 282001", state = "09-Uttar Pradesh")
    )
    private val items = listOf(
        GstItemInput(10L, "Floor Cleaner", type = "Goods", hsn = "3402", unit = "Box"),
        GstItemInput(20L, "Consulting Service", type = "Service", hsn = "9983", unit = "Nos")
    )

    @Test
    fun helpers_mapUqcDatesPinAndGstinCorrectly() {
        assertTrue(GstPortalJsonEngine.isValidGstin("09abcde1234f1z5"))
        assertFalse(GstPortalJsonEngine.isValidGstin("INVALID"))
        assertEquals("09", GstPortalJsonEngine.extractStateCode("09-Uttar Pradesh"))
        assertEquals(282004, GstPortalJsonEngine.extractPinCode("Balkeshwar, Agra 282004"))
        assertEquals("31-12-2026", GstPortalJsonEngine.formatDateDdMmYyyyDash("2026-12-31"))
        assertEquals("31/12/2026", GstPortalJsonEngine.formatDateDdMmYyyySlash("2026-12-31"))
        assertEquals("122026", GstPortalJsonEngine.formatFilingPeriodMmYyyy("2026-12-31"))
        assertEquals("BOX", GstPortalJsonEngine.mapUqc("Box"))
        assertEquals("DOZ", GstPortalJsonEngine.mapUqc("Dzn"))
        assertEquals("KGS", GstPortalJsonEngine.mapUqc("Kg"))
        assertEquals("PCS", GstPortalJsonEngine.mapUqc("Pcs"))
    }

    @Test
    fun gstr1PortalJson_buildsB2bB2csCdnrAndHsnSections() {
        val txns = listOf(
            GstTxnInput(
                id = 100L, type = "Sale", no = "OE-1", date = "2026-12-10",
                partyId = 1L, partyName = "Delhi Wholesalers", isInterState = true, reverseCharge = true,
                total = 59000.0, tcsAmt = 50.0,
                lines = listOf(GstLineInput(10L, "Floor Cleaner", "Box", qty = 100.0, rate = 500.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "3402"))
            ),
            GstTxnInput(
                id = 101L, type = "Sale", no = "OE-2", date = "2026-12-12",
                partyId = 2L, partyName = "Walk-in Buyer", isInterState = false,
                total = 1180.0,
                lines = listOf(GstLineInput(20L, "Consulting Service", "Nos", qty = 1.0, rate = 1000.0, gstPct = 18.0, taxable = 1000.0, tax = 180.0, total = 1180.0, hsn = "9983"))
            ),
            GstTxnInput(
                id = 102L, type = "Sale Return", no = "CN-1", date = "2026-12-15",
                partyId = 1L, partyName = "Delhi Wholesalers", isInterState = true,
                total = 5900.0,
                lines = listOf(GstLineInput(10L, "Floor Cleaner", "Box", qty = 10.0, rate = 500.0, gstPct = 18.0, taxable = 5000.0, tax = 900.0, total = 5900.0, hsn = "3402"))
            )
        )
        val json = GstPortalJsonEngine.buildGstr1PortalJson(firm, parties, items, txns, "2026-12-31")
        val obj = gson.fromJson(json, JsonObject::class.java)
        assertEquals("09ABCDE1234F1Z5", obj.get("gstin").asString)
        assertEquals("122026", obj.get("fp").asString)
        assertEquals(1, obj.getAsJsonArray("b2b").size())
        val inv = obj.getAsJsonArray("b2b")[0].asJsonObject.getAsJsonArray("inv")[0].asJsonObject
        assertEquals("Y", inv.get("rchrg").asString)
        assertEquals("07", inv.get("pos").asString)
        assertEquals(1, obj.getAsJsonArray("b2cs").size())
        assertEquals(1, obj.getAsJsonArray("cdnr").size())
        assertEquals(2, obj.getAsJsonObject("hsn").getAsJsonArray("data").size())
    }

    @Test
    fun eWayBillAndEInvoiceJson_includeRequiredTotalsAndServiceFlags() {
        val sale = GstTxnInput(
            id = 200L, type = "Sale", no = "OE-10", date = "2026-12-20",
            partyId = 1L, partyName = "Delhi Wholesalers", isInterState = true, reverseCharge = false,
            total = 64900.0, transporterName = "Agra Goods", vehicleNo = "up80 at 1234",
            lines = listOf(
                GstLineInput(10L, "Floor Cleaner", "Box", qty = 100.0, rate = 500.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "3402"),
                GstLineInput(20L, "Consulting Service", "Nos", qty = 1.0, rate = 5000.0, gstPct = 18.0, taxable = 5000.0, tax = 900.0, total = 5900.0, hsn = "9983")
            )
        )
        val eway = gson.fromJson(GstPortalJsonEngine.buildEwayBillJson(firm, parties, items, listOf(sale)), JsonObject::class.java)
        val bill = eway.getAsJsonArray("billLists")[0].asJsonObject
        assertEquals("O", bill.get("supplyType").asString)
        assertEquals(282004, bill.get("fromPincode").asInt)
        assertEquals(110006, bill.get("toPincode").asInt)
        assertEquals("UP80AT1234", bill.get("vehicleNo").asString)
        assertEquals(9900.0, bill.get("igstValue").asDouble, 0.01)

        val eInvArr = gson.fromJson(GstPortalJsonEngine.buildEInvoiceJson(firm, parties, items, listOf(sale)), JsonArray::class.java)
        assertEquals(1, eInvArr.size())
        val doc = eInvArr[0].asJsonObject
        assertEquals("1.1", doc.get("Version").asString)
        val list = doc.getAsJsonArray("ItemList")
        assertEquals("N", list[0].asJsonObject.get("IsServc").asString)
        assertEquals("Y", list[1].asJsonObject.get("IsServc").asString)
        assertEquals(64900.0, doc.getAsJsonObject("ValDtls").get("TotInvVal").asDouble, 0.01)
    }

    @Test
    fun complianceSummaryAndValidation_computeTdsTcsRcmSacAndWarnings() {
        val txns = listOf(
            GstTxnInput(id = 1L, type = "Sale", no = "S1", date = "2026-12-01", partyId = 1L, total = 60000.0, reverseCharge = true, tcsAmt = 60.0, tdsAmt = 100.0, lines = listOf(GstLineInput(20L, "Consult", "Nos", 1.0, rate = 50000.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "9983"))),
            GstTxnInput(id = 2L, type = "Purchase", no = "P1", date = "2026-12-05", partyId = 1L, total = 10000.0, reverseCharge = true, tdsAmt = 200.0, lines = listOf(GstLineInput(10L, "Cleaner", "Box", 10.0, rate = 1000.0, gstPct = 0.0, taxable = 10000.0, tax = 0.0, total = 10000.0, hsn = "")))
        )
        val sum = GstPortalJsonEngine.computeComplianceSummary(parties, items, txns)
        assertEquals(1, sum.rcmOutwardCount)
        assertEquals(50000.0, sum.rcmOutwardTaxable, 0.01)
        assertEquals(1, sum.rcmInwardCount)
        assertEquals(200.0, sum.tdsPayableAmt, 0.01)
        assertEquals(100.0, sum.tdsReceivableAmt, 0.01)
        assertEquals(60.0, sum.tcsTotalAmt, 0.01)
        assertEquals(50000.0, sum.serviceSacTaxable, 0.01)

        val valRep = GstPortalJsonEngine.validateForPortal(firm.copy(gstin = ""), parties, items, txns)
        assertTrue(valRep.warnings.any { it.contains("GSTIN") })
        assertTrue(valRep.warnings.any { it.contains("Vehicle") })
    }

    @Test
    fun gstr1PortalJson_routesB2clCdnurDocIssueDedupesHsnAndFixesEInvoiceDiscount() {
        val unregInter = GstPartyInput(3L, "Outstate Retail", gstin = "", addr = "Jaipur 302001", state = "08-Rajasthan")
        val allParties = parties + unregInter
        val txns = listOf(
            GstTxnInput(
                id = 301L, type = "Sale", no = "INV-1", date = "2026-12-05",
                partyId = 3L, partyName = "Outstate Retail", isInterState = true,
                total = 118000.0,
                lines = listOf(
                    GstLineInput(10L, "Floor Cleaner A", "Box", qty = 100.0, rate = 500.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "3402"),
                    GstLineInput(11L, "Floor Cleaner B", "Box", qty = 100.0, rate = 500.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "3402")
                )
            ),
            GstTxnInput(
                id = 302L, type = "Sale Return", no = "CN-9", date = "2026-12-08",
                partyId = 3L, partyName = "Outstate Retail", isInterState = true,
                total = 118000.0,
                lines = listOf(GstLineInput(10L, "Floor Cleaner A", "Box", qty = 200.0, rate = 500.0, gstPct = 18.0, taxable = 100000.0, tax = 18000.0, total = 118000.0, hsn = "3402"))
            ),
            GstTxnInput(
                id = 303L, type = "Sale", no = "B2B-1", date = "2026-12-10",
                partyId = 1L, partyName = "Delhi Wholesalers", isInterState = true,
                billDiscAmt = 1000.0, total = 57820.0,
                lines = listOf(GstLineInput(10L, "Floor Cleaner", "Box", qty = 100.0, rate = 500.0, gstPct = 18.0, taxable = 50000.0, tax = 9000.0, total = 59000.0, hsn = "3402"))
            )
        )
        val g1 = gson.fromJson(GstPortalJsonEngine.buildGstr1PortalJson(firm, allParties, items, txns, "2026-12-31"), JsonObject::class.java)
        assertEquals(1, g1.getAsJsonArray("b2cl").size())
        assertEquals(1, g1.getAsJsonArray("cdnur").size())
        assertEquals(2, g1.getAsJsonObject("doc_issue").getAsJsonArray("doc_det").size())
        assertEquals(1, g1.getAsJsonObject("hsn").getAsJsonArray("data").size())

        val eInv = gson.fromJson(GstPortalJsonEngine.buildEInvoiceJson(firm, allParties, items, listOf(txns[2])), JsonArray::class.java)
        assertEquals(0.0, eInv[0].asJsonObject.getAsJsonObject("ValDtls").get("Discount").asDouble, 0.001)
    }

    @Test
    fun complianceSummary_reversesPurchaseReturnRcmAndSaleReturnServiceCount() {
        val txns = listOf(
            GstTxnInput(id = 1L, type = "Purchase", no = "P1", date = "2026-12-01", partyId = 1L, total = 10000.0, reverseCharge = true, lines = listOf(GstLineInput(10L, "RM", "Box", 10.0, rate = 1000.0, gstPct = 0.0, taxable = 10000.0, tax = 0.0, total = 10000.0))),
            GstTxnInput(id = 2L, type = "Purchase Return", no = "PR1", date = "2026-12-02", partyId = 1L, total = 3000.0, reverseCharge = true, lines = listOf(GstLineInput(10L, "RM", "Box", 3.0, rate = 1000.0, gstPct = 0.0, taxable = 3000.0, tax = 0.0, total = 3000.0))),
            GstTxnInput(id = 3L, type = "Sale", no = "S1", date = "2026-12-03", partyId = 1L, total = 1180.0, lines = listOf(GstLineInput(20L, "Svc", "Nos", 1.0, rate = 1000.0, gstPct = 18.0, taxable = 1000.0, tax = 180.0, total = 1180.0, hsn = "9983"))),
            GstTxnInput(id = 4L, type = "Sale Return", no = "SR1", date = "2026-12-04", partyId = 1L, total = 1180.0, lines = listOf(GstLineInput(20L, "Svc", "Nos", 1.0, rate = 1000.0, gstPct = 18.0, taxable = 1000.0, tax = 180.0, total = 1180.0, hsn = "9983")))
        )
        val sum = GstPortalJsonEngine.computeComplianceSummary(parties, items, txns)
        assertEquals(7000.0, sum.rcmInwardTaxable, 0.01)
        assertEquals(0, sum.serviceSacCount)
        assertEquals(0.0, sum.serviceSacTaxable, 0.01)
    }

    @Test
    fun gstr1DocIssue_sortsNumericallyAndSeparatesPrefixesEvenWhenTxnsDescending() {
        val txns = listOf(
            // Simulates Room DAO order: ORDER BY date DESC, id DESC
            GstTxnInput(id = 404L, type = "Sale", no = "OE-2", date = "2026-12-20", partyId = 2L, total = 500.0),
            GstTxnInput(id = 403L, type = "Sale", no = "INV-10", date = "2026-12-18", partyId = 2L, total = 1000.0),
            GstTxnInput(id = 402L, type = "Sale", no = "INV-2", date = "2026-12-12", partyId = 2L, total = 1000.0),
            GstTxnInput(id = 401L, type = "Sale", no = "INV-1", date = "2026-12-01", partyId = 2L, total = 1000.0),
            GstTxnInput(id = 405L, type = "Sale", no = "INV-1", date = "2026-12-01", partyId = 2L, total = 1000.0),
            GstTxnInput(id = 406L, type = "Sale Return", no = "CN-12", date = "2026-12-22", partyId = 2L, total = 200.0),
            GstTxnInput(id = 407L, type = "Sale Return", no = "CN-3", date = "2026-12-05", partyId = 2L, total = 200.0)
        )
        val g1 = gson.fromJson(GstPortalJsonEngine.buildGstr1PortalJson(firm, parties, items, txns, "2026-12-31"), JsonObject::class.java)
        val docDet = g1.getAsJsonObject("doc_issue").getAsJsonArray("doc_det")
        assertEquals(2, docDet.size())

        val saleSeries = docDet[0].asJsonObject.getAsJsonArray("docs")
        assertEquals(2, saleSeries.size())
        // "inv-" sorts before "oe-"
        val invRow = saleSeries[0].asJsonObject
        assertEquals("INV-1", invRow.get("from").asString)
        assertEquals("INV-10", invRow.get("to").asString)
        assertEquals(3, invRow.get("totnum").asInt)
        assertEquals(3, invRow.get("net_issue").asInt)

        val oeRow = saleSeries[1].asJsonObject
        assertEquals("OE-2", oeRow.get("from").asString)
        assertEquals("OE-2", oeRow.get("to").asString)
        assertEquals(1, oeRow.get("totnum").asInt)

        val cnSeries = docDet[1].asJsonObject.getAsJsonArray("docs")
        assertEquals(1, cnSeries.size())
        assertEquals("CN-3", cnSeries[0].asJsonObject.get("from").asString)
        assertEquals("CN-12", cnSeries[0].asJsonObject.get("to").asString)
        assertEquals(2, cnSeries[0].asJsonObject.get("totnum").asInt)
    }
}
