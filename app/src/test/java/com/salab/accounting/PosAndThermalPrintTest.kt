package com.salab.accounting

import com.salab.accounting.features.pos.PosCartItem
import com.salab.accounting.features.pos.PosPayMode
import com.salab.accounting.features.pos.QuickPosLogic
import com.salab.accounting.features.thermalprint.EscPosCommandBuilder
import com.salab.accounting.features.thermalprint.ThermalPaperWidth
import com.salab.accounting.features.thermalprint.ThermalReceiptData
import com.salab.accounting.features.thermalprint.ThermalReceiptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PosAndThermalPrintTest {

    @Test
    fun escPosBuilder_sanitizesAsciiAndFormatsWidthCorrectly() {
        assertEquals("Rs.1,250 - Agra -> Delhi", EscPosCommandBuilder.sanitizeAscii("₹1,250 — Agra → Delhi"))
        val row58 = EscPosCommandBuilder.formatLeftRight("Item Total", "Rs.500.00", ThermalPaperWidth.MM_58.cols)
        assertEquals(ThermalPaperWidth.MM_58.cols, row58.length)
        val row80 = EscPosCommandBuilder.formatLeftRight("Item Total", "Rs.500.00", ThermalPaperWidth.MM_80.cols)
        assertEquals(ThermalPaperWidth.MM_80.cols, row80.length)
    }

    @Test
    fun escPosBuilder_generatesInitQrAndReceiptBytes() {
        val data = ThermalReceiptData(
            firmName = "OM HOSIERY",
            gstin = "09ABCDE1234F1Z5",
            billNo = "POS-101",
            dateDisplay = "31/12/2026",
            partyName = "Walk-in",
            lines = listOf(ThermalReceiptLine("Cotton Vest 85", 2.0, "Box", 500.0, 1000.0)),
            subtotal = 1000.0,
            taxAmount = 47.62,
            grandTotal = 1000.0,
            paidAmount = 1000.0,
            upiId = "om@okicici",
            upiQrPayload = "upi://pay?pa=om%40okicici&pn=OM&am=1000.00&cu=INR"
        )
        val bytes = EscPosCommandBuilder.buildReceiptBytes(data, ThermalPaperWidth.MM_58, autoCut = true, includeUpiQr = true)
        assertTrue(bytes.size > 100)
        // Starts with ESC @ (0x1B 0x40)
        assertEquals(0x1B.toByte(), bytes[0])
        assertEquals(0x40.toByte(), bytes[1])
        // Ends with partial cut GS V 66 3 (0x1D 0x56 0x42 0x03)
        assertEquals(0x1D.toByte(), bytes[bytes.size - 4])
        assertEquals(0x56.toByte(), bytes[bytes.size - 3])
        // Contains native QR command prefix GS ( k (0x1D 0x28 0x6B)
        var hasQrCmd = false
        for (i in 0 until bytes.size - 2) {
            if (bytes[i] == 0x1D.toByte() && bytes[i + 1] == 0x28.toByte() && bytes[i + 2] == 0x6B.toByte()) {
                hasQrCmd = true
                break
            }
        }
        assertTrue(hasQrCmd)

        val preview = EscPosCommandBuilder.buildReceiptPreviewText(data, ThermalPaperWidth.MM_58)
        assertTrue(preview.contains("OM HOSIERY") && preview.contains("POS-101"))
    }

    @Test
    fun quickPosLogic_handlesGstInclusiveAndExclusive() {
        val incl = QuickPosLogic.computeLineAmounts(qty = 2.0, rate = 112.0, gstPct = 12.0, discountPct = 0.0, isInclusiveGst = true, gstActive = true)
        assertEquals(224.0, incl.total, 0.01)
        assertEquals(200.0, incl.taxable, 0.01)
        assertEquals(24.0, incl.tax, 0.01)

        val excl = QuickPosLogic.computeLineAmounts(qty = 2.0, rate = 100.0, gstPct = 12.0, discountPct = 0.0, isInclusiveGst = false, gstActive = true)
        assertEquals(200.0, excl.taxable, 0.01)
        assertEquals(24.0, excl.tax, 0.01)
        assertEquals(224.0, excl.total, 0.01)
    }

    @Test
    fun quickPosLogic_calculatesCashChangeSplitAndCreditBalances() {
        val cart = listOf(
            PosCartItem("1", 1L, "Soap", unitRate = 49.5, qty = 3.0, gstPct = 0.0)
        )
        val cash = QuickPosLogic.computeCartSummary(
            cart = cart, isInclusiveGst = true, gstActive = false,
            billDiscAmt = 0.0, roundToNearestRupee = true,
            payMode = PosPayMode.CASH, cashTendered = 200.0
        )
        // 49.5 * 3 = 148.5 -> rounded 149.0 -> change 51.0
        assertEquals(149.0, cash.grandTotal, 0.01)
        assertEquals(0.5, cash.roundOff, 0.01)
        assertEquals(51.0, cash.changeReturn, 0.01)
        assertEquals(0.0, cash.balanceDue, 0.01)

        val split = QuickPosLogic.computeCartSummary(
            cart = cart, isInclusiveGst = true, gstActive = false,
            billDiscAmt = 0.0, roundToNearestRupee = true,
            payMode = PosPayMode.SPLIT, splitCash = 100.0, splitUpi = 49.0
        )
        assertEquals(149.0, split.paidAmt, 0.01)
        assertEquals(0.0, split.balanceDue, 0.01)

        val credit = QuickPosLogic.computeCartSummary(
            cart = cart, isInclusiveGst = true, gstActive = false,
            billDiscAmt = 0.0, roundToNearestRupee = true,
            payMode = PosPayMode.CREDIT
        )
        assertEquals(0.0, credit.paidAmt, 0.01)
        assertEquals(149.0, credit.balanceDue, 0.01)
    }

    @Test
    fun quickPosLogic_addIncrementAndRemoveCartItem() {
        val base = PosCartItem(QuickPosLogic.makeCartKey(10L, "M"), 10L, "Vest", variantName = "M", unitRate = 120.0, qty = 1.0)
        val c1 = QuickPosLogic.addOrIncrementItem(emptyList(), base)
        val c2 = QuickPosLogic.addOrIncrementItem(c1, base.copy(qty = 2.0))
        assertEquals(1, c2.size)
        assertEquals(3.0, c2[0].qty, 0.01)
        val removed = QuickPosLogic.updateItemQty(c2, base.cartKey, 0.0)
        assertFalse(removed.isNotEmpty())
    }

    @Test
    fun quickPosLogic_resolveDefaultRateAndUpdatesItemRate() {
        assertEquals(250.0, QuickPosLogic.resolveDefaultRate(250.0, 200.0, 300.0, 220.0), 0.001)
        assertEquals(200.0, QuickPosLogic.resolveDefaultRate(0.0, 200.0, 300.0, 220.0), 0.001)
        assertEquals(300.0, QuickPosLogic.resolveDefaultRate(0.0, 0.0, 300.0, 220.0), 0.001)
        assertEquals(220.0, QuickPosLogic.resolveDefaultRate(0.0, 0.0, 0.0, 220.0), 0.001)
        assertEquals(0.0, QuickPosLogic.resolveDefaultRate(0.0, 0.0, 0.0, 0.0), 0.001)

        val base = listOf(PosCartItem(QuickPosLogic.makeCartKey(1L, "80"), 1L, "Bloomer", variantName = "80", unitRate = 120.0, qty = 3.0))
        val updated = QuickPosLogic.updateItemRate(base, base[0].cartKey, 135.5)
        assertEquals(135.5, updated[0].unitRate, 0.001)
        // Negative / NaN rates are ignored safely
        assertEquals(135.5, QuickPosLogic.updateItemRate(updated, base[0].cartKey, -10.0)[0].unitRate, 0.001)
        assertEquals(135.5, QuickPosLogic.updateItemRate(updated, base[0].cartKey, Double.NaN)[0].unitRate, 0.001)
    }

    @Test
    fun quickPosLogic_splitOverpaymentClampsCashFirstThenUpiAndSupportsMrpTax() {
        val cart = listOf(PosCartItem("1", 1L, "Soap", unitRate = 500.0, qty = 1.0, gstPct = 18.0, mrp = 590.0))
        val splitOver = QuickPosLogic.computeCartSummary(
            cart = cart, isInclusiveGst = true, gstActive = true,
            billDiscAmt = 0.0, roundToNearestRupee = true,
            payMode = PosPayMode.SPLIT, splitCash = 400.0, splitUpi = 200.0
        )
        assertEquals(500.0, splitOver.grandTotal, 0.01)
        assertEquals(500.0, splitOver.paidAmt, 0.01)
        assertEquals(100.0, splitOver.changeReturn, 0.01)
        assertEquals(200.0, splitOver.appliedSplitUpi, 0.01)
        assertEquals(300.0, splitOver.appliedSplitCash, 0.01)

        val splitUpiOver = QuickPosLogic.computeCartSummary(
            cart = cart, isInclusiveGst = true, gstActive = true,
            billDiscAmt = 0.0, roundToNearestRupee = true,
            payMode = PosPayMode.SPLIT, splitCash = 100.0, splitUpi = 600.0
        )
        assertEquals(500.0, splitUpiOver.appliedSplitUpi, 0.01)
        assertEquals(0.0, splitUpiOver.appliedSplitCash, 0.01)
        assertEquals(200.0, splitUpiOver.changeReturn, 0.01)

        val mrpCalc = QuickPosLogic.computeLineAmounts(
            qty = 1.0, rate = 500.0, gstPct = 18.0, discountPct = 0.0,
            isInclusiveGst = true, gstActive = true, mrpUnit = 590.0, taxOnMrp = true
        )
        assertEquals(90.0, mrpCalc.tax, 0.01)
        assertEquals(410.0, mrpCalc.taxable, 0.01)
        assertEquals(500.0, mrpCalc.total, 0.01)
    }
}
