package com.salab.accounting

import com.salab.accounting.features.barcode.BarcodeItemCandidate
import com.salab.accounting.features.barcode.BarcodeLogic
import com.salab.accounting.features.barcode.BarcodeVariantCandidate
import com.salab.accounting.features.reorder.PurchaseHistoryLine
import com.salab.accounting.features.reorder.ReorderEngine
import com.salab.accounting.features.reorder.ReorderItemInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeAndReorderTest {

    private fun modulesToRuns(mods: BooleanArray, scale: Int = 4): IntArray {
        val runs = ArrayList<Int>()
        val scaled = BooleanArray(mods.size * scale) { idx -> mods[idx / scale] }
        var i = 0
        while (i < scaled.size && !scaled[i]) i++
        while (i < scaled.size) {
            val cur = scaled[i]
            val s = i
            while (i < scaled.size && scaled[i] == cur) i++
            runs.add(i - s)
        }
        if (runs.size % 2 == 0) runs.removeAt(runs.lastIndex)
        return runs.toIntArray()
    }

    @Test
    fun code128b_encodeAndDecodeRoundtrip_worksForwardAndFromGrayRow() {
        val samples = listOf("SAL-000101", "OH-VEST-85", "ITEM-42", "Om@2026")
        for (sample in samples) {
            val enc = BarcodeLogic.encodeCode128B(sample)
            assertNotNull(enc)
            val runs = modulesToRuns(enc!!.modules, scale = 4)
            assertEquals(sample, BarcodeLogic.decodeCode128Runs(runs))

            // Synthetic grayscale luminance row with white quiet zones
            val quiet = 40
            val scale = 3
            val gray = IntArray(enc.modules.size * scale + quiet * 2) { 245 }
            for (m in enc.modules.indices) {
                if (enc.modules[m]) {
                    for (k in 0 until scale) {
                        gray[quiet + m * scale + k] = 20
                    }
                }
            }
            assertEquals(sample, BarcodeLogic.decodeLuminanceRow(gray))
            // Also upside-down!
            assertEquals(sample, BarcodeLogic.decodeLuminanceRow(gray.reversedArray()))
        }
    }

    @Test
    fun ean13_validationGenerationAndDecode_passCheckDigitRules() {
        val gen = BarcodeLogic.generateInternalEan13(1042L)
        assertTrue(gen.startsWith("200"))
        assertEquals(13, gen.length)
        assertTrue(BarcodeLogic.isValidEan13(gen))
        assertFalse(BarcodeLogic.isValidEan13(gen.dropLast(1) + ((gen.last() - '0' + 1) % 10)))

        val enc = BarcodeLogic.encodeAuto(gen)
        assertNotNull(enc)
        assertEquals("EAN13", enc!!.format)
        assertEquals(95, enc.modules.size)
        val runs = modulesToRuns(enc.modules, scale = 4)
        assertEquals(gen, BarcodeLogic.decodeEan13Runs(runs))
    }

    @Test
    fun reorderEngine_groupsByLatestSupplierAndSkipsServices() {
        val items = listOf(
            ReorderItemInput(1L, "Vest 85", "Box", "6109", 5.0, currentStock = 2.0, minStock = 10.0, purchRate = 400.0, saleRate = 550.0, type = "Goods"),
            ReorderItemInput(2L, "Brief 90", "Box", "6107", 5.0, currentStock = 0.0, minStock = 5.0, purchRate = 300.0, saleRate = 420.0, type = "Goods"),
            ReorderItemInput(3L, "Healthy Item", "Pcs", "6109", 5.0, currentStock = 50.0, minStock = 10.0, purchRate = 100.0, saleRate = 150.0, type = "Goods"),
            ReorderItemInput(4L, "Delivery Service", "Nos", "9965", 18.0, currentStock = 0.0, minStock = 0.0, purchRate = 0.0, saleRate = 500.0, type = "Service")
        )
        val history = listOf(
            PurchaseHistoryLine(1L, "2026-10-01", 10L, "Old Mill", 1L, 380.0),
            PurchaseHistoryLine(2L, "2026-12-15", 20L, "New Cotton Co", 1L, 395.0),
            PurchaseHistoryLine(3L, "2026-12-10", 20L, "New Cotton Co", 2L, 295.0)
        )
        val groups = ReorderEngine.buildLowStockGroups(items, history)
        assertEquals(1, groups.size)
        assertEquals("New Cotton Co", groups[0].supplierName)
        assertEquals(2, groups[0].rows.size)
        // Out of stock item sorts first
        assertEquals("Brief 90", groups[0].rows[0].name)
        assertEquals(5.0, groups[0].rows[0].suggestedQty, 0.01)
        assertEquals(8.0, groups[0].rows[1].suggestedQty, 0.01)
        val msg = ReorderEngine.buildSupplierOrderText("OM HOSIERY", groups[0])
        assertTrue(msg.contains("OM HOSIERY") && msg.contains("New Cotton Co") && msg.contains("Vest 85 — 8 Box"))
    }

    @Test
    fun variantBarcode_generatesValidUniqueEan13AndResolvesWithPriority() {
        val ean60 = BarcodeLogic.generateVariantEan13(500L, "60")
        val ean65 = BarcodeLogic.generateVariantEan13(500L, "65")
        assertTrue(ean60.startsWith("201") && ean60.length == 13)
        assertTrue(BarcodeLogic.isValidEan13(ean60))
        assertTrue(ean60 != ean65)
        val candidates = listOf(BarcodeItemCandidate(500L, "2000000005007", listOf(BarcodeVariantCandidate("60", "8901112223334"), BarcodeVariantCandidate("65", ""))))
        assertEquals("60", BarcodeLogic.resolveItemOrVariantBarcodeMatch("8901112223334", candidates)?.variantName)
        assertEquals("", BarcodeLogic.resolveItemOrVariantBarcodeMatch("2000000005007", candidates)?.variantName)
        assertEquals("65", BarcodeLogic.resolveItemOrVariantBarcodeMatch(ean65, candidates)?.variantName)
    }
}
