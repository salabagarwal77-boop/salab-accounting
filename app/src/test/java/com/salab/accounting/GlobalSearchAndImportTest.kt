package com.salab.accounting

import com.salab.accounting.features.importcsv.CsvImportDuplicateMode
import com.salab.accounting.features.importcsv.CsvImportEngine
import com.salab.accounting.features.search.GlobalEntityType
import com.salab.accounting.features.search.GlobalSearchEngine
import com.salab.accounting.features.search.SearchBankInput
import com.salab.accounting.features.search.SearchChequeInput
import com.salab.accounting.features.search.SearchItemInput
import com.salab.accounting.features.search.SearchPartyInput
import com.salab.accounting.features.search.SearchResultKind
import com.salab.accounting.features.search.SearchTxnInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalSearchAndImportTest {

    @Test
    fun globalSearch_findsByGstinPhoneBillNoAmountVehicleAndBarcode() {
        val parties = listOf(
            SearchPartyInput(1L, "Rama Hosiery", phone = "9876543210", gstin = "09ABCDE1234F1Z5", balance = 65375.0)
        )
        val items = listOf(
            SearchItemInput(2L, "Cotton Vest 85", code = "2000000001014", hsn = "6109", saleRate = 550.0, purchRate = 390.0, stock = 40.0)
        )
        val txns = listOf(
            SearchTxnInput(3L, "Sale", no = "OE-101", date = "2026-12-20", partyName = "Rama Hosiery", total = 12500.0, balDue = 5000.0, transport = "UP80AT4521 | Shree Transport")
        )
        val banks = listOf(SearchBankInput(4L, "HDFC Current", ac = "5020001234", ifsc = "HDFC0001234"))
        val cheques = listOf(SearchChequeInput(5L, "Rama Hosiery", chequeNo = "445566", amount = 5000.0, status = "Pending"))

        assertEquals(GlobalEntityType.PARTY, GlobalSearchEngine.search("09ABCDE1234F1Z5", parties = parties).first().entityType)
        assertEquals(GlobalEntityType.PARTY, GlobalSearchEngine.search("987654", parties = parties).first().entityType)
        assertEquals(GlobalEntityType.TXN, GlobalSearchEngine.search("12500", txns = txns).first().entityType)
        assertEquals(GlobalEntityType.TXN, GlobalSearchEngine.search("UP80AT4521", txns = txns).first().entityType)
        assertEquals(GlobalEntityType.ITEM, GlobalSearchEngine.search("2000000001014", items = items).first().entityType)
        assertEquals(GlobalEntityType.BANK, GlobalSearchEngine.search("HDFC0001234", banks = banks).first().entityType)
        assertEquals(GlobalEntityType.CHEQUE, GlobalSearchEngine.search("445566", cheques = cheques).first().entityType)

        // Staff Mode hides banks and avoids matching hidden purchase cost
        val bankHidden = GlobalSearchEngine.search("HDFC", banks = banks, hideBankCash = true)
        assertTrue(bankHidden.isEmpty())
        val costHidden = GlobalSearchEngine.search("390", items = items, filter = SearchResultKind.ITEM, hidePurchaseCost = true)
        assertTrue(costHidden.isEmpty())
    }

    @Test
    fun csvParser_handlesUtf8BomQuotedCommasEscapedQuotesAndTabs() {
        val csv = "\uFEFF\"Name\",\"Address\"\r\n\"Om, \"\"Agra\"\"\",Balkeshwar"
        val grid = CsvImportEngine.parseCsvGrid(csv)
        assertEquals(2, grid.size)
        assertEquals("Name", grid[0][0])
        assertEquals("Om, \"Agra\"", grid[1][0])

        val tsv = "Item Name\tSale Rate\tStock\nVest\t550\t12"
        assertEquals('\t', CsvImportEngine.detectDelimiter(tsv))
        val tGrid = CsvImportEngine.parseCsvGrid(tsv)
        assertEquals("550", tGrid[1][1])
    }

    @Test
    fun parsePartiesCsv_supportsDrCrAndDuplicateModes() {
        val csv = """
            Customer Name,Mobile,GST No,Opening Balance,Balance Type
            Rama Hosiery,9876543210,09ABCDE1234F1Z5,25000,Dr
            Shree Mills,9811122233,,18000,Cr
            ,9999999999,,100,Dr
        """.trimIndent()

        val skipPrev = CsvImportEngine.parsePartiesCsv(csv, setOf("rama hosiery"), CsvImportDuplicateMode.SKIP)
        assertEquals(1, skipPrev.rowsToAdd.size)
        assertEquals(0, skipPrev.rowsToUpdate.size)
        assertEquals(1, skipPrev.skippedCount)
        assertEquals(1, skipPrev.errors.size)
        assertEquals(-18000.0, skipPrev.rowsToAdd[0].openingBalance, 0.01)

        val updPrev = CsvImportEngine.parsePartiesCsv(csv, setOf("rama hosiery"), CsvImportDuplicateMode.UPDATE)
        assertEquals(1, updPrev.rowsToAdd.size)
        assertEquals(1, updPrev.rowsToUpdate.size)
        assertEquals(25000.0, updPrev.rowsToUpdate[0].openingBalance, 0.01)
    }

    @Test
    fun parseItemsAndTemplates_roundTripCleanly() {
        val pTpl = CsvImportEngine.parsePartiesCsv(CsvImportEngine.buildPartiesTemplateCsv(), emptySet())
        assertEquals(2, pTpl.rowsToAdd.size)
        assertTrue(pTpl.errors.isEmpty())
        assertEquals(25000.0, pTpl.rowsToAdd[0].openingBalance, 0.01)
        assertEquals(-18000.0, pTpl.rowsToAdd[1].openingBalance, 0.01)

        val iTpl = CsvImportEngine.parseItemsCsv(CsvImportEngine.buildItemsTemplateCsv(), emptySet())
        assertEquals(2, iTpl.rowsToAdd.size)
        assertTrue(iTpl.errors.isEmpty())
        assertEquals(40.0, iTpl.rowsToAdd[0].openingStock, 0.01)
        assertEquals("Service", iTpl.rowsToAdd[1].type)
        assertEquals(0.0, iTpl.rowsToAdd[1].openingStock, 0.01)
        assertFalse(iTpl.rowsToAdd[0].code.isBlank())
    }

    @Test
    fun csvImport_validatesBadNumbersNormalizesStateTracksGstZeroAndDedupesBarcode() {
        val partyCsv = """
            Party Name,GSTIN,State,Opening Balance,Credit Limit
            Delhi Buyer,07ABCDE1234F1Z5,,1000,0
            Bad Limit,,Delhi,500,abc
        """.trimIndent()
        val pRes = CsvImportEngine.parsePartiesCsv(partyCsv, emptySet(), CsvImportDuplicateMode.UPDATE, "09-Uttar Pradesh")
        assertEquals(1, pRes.rowsToAdd.size)
        assertEquals("07-Delhi", pRes.rowsToAdd[0].state)
        assertTrue(pRes.rowsToAdd[0].creditLimitProvided)
        assertEquals(0.0, pRes.rowsToAdd[0].creditLimit, 0.001)
        assertEquals(1, pRes.errors.size)

        val itemCsv = """
            Item Name,Barcode,GST%,Sale Rate,Purchase Rate
            Exempt Cloth,BC-100,0,250,150
            Dup Barcode,BC-100,5,300,200
            Bad Gst,BC-200,150,100,50
        """.trimIndent()
        val iRes = CsvImportEngine.parseItemsCsv(itemCsv, emptySet(), emptySet(), CsvImportDuplicateMode.UPDATE)
        assertEquals(1, iRes.rowsToAdd.size)
        assertTrue(iRes.rowsToAdd[0].gstProvided)
        assertEquals(0.0, iRes.rowsToAdd[0].gstPct, 0.001)
        assertEquals(2, iRes.errors.size)
    }
}
