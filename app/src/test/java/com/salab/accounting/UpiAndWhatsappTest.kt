package com.salab.accounting

import com.salab.accounting.features.upi.QrEccLevel
import com.salab.accounting.features.upi.UpiQrGenerator
import com.salab.accounting.features.whatsapp.MsgLanguage
import com.salab.accounting.features.whatsapp.ReminderTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpiAndWhatsappTest {

    @Test
    fun upiIdValidation_acceptsValidAndRejectsInvalid() {
        assertTrue(UpiQrGenerator.isValidUpiId("omhosiery@okicici"))
        assertTrue(UpiQrGenerator.isValidUpiId("om.enterprises-1@hdfcbank"))
        assertFalse(UpiQrGenerator.isValidUpiId(""))
        assertFalse(UpiQrGenerator.isValidUpiId("not-an-upi"))
        assertFalse(UpiQrGenerator.isValidUpiId("a@b@c"))
        assertFalse(UpiQrGenerator.isValidUpiId("a..b@okaxis"))
        assertFalse(UpiQrGenerator.isValidUpiId("@okaxis"))
        assertFalse(UpiQrGenerator.isValidUpiId("om@"))
    }

    @Test
    fun upiUriBuilder_encodesSpacesAsPercent20AndFormatsAmount() {
        val uri = UpiQrGenerator.buildUpiUri(
            upiId = "omhosiery@okicici",
            payeeName = "OM HOSIERY AGRA",
            amount = 12500.5,
            note = "Sale #INV-101"
        )
        assertTrue(uri.startsWith("upi://pay?pa=omhosiery%40okicici"))
        assertTrue(uri.contains("&pn=OM%20HOSIERY%20AGRA"))
        assertTrue(uri.contains("&am=12500.50"))
        assertTrue(uri.contains("&cu=INR"))
        assertTrue(uri.contains("&tn=Sale%20%23INV-101"))
        assertFalse(uri.contains("+"))
    }

    @Test
    fun upiUriBuilder_omitsZeroOrInvalidAmount() {
        val uri = UpiQrGenerator.buildUpiUri("shop@ybl", "Shop", amount = 0.0)
        assertTrue(uri.startsWith("upi://pay?pa=shop%40ybl"))
        assertFalse(uri.contains("&am="))
        assertEquals("", UpiQrGenerator.buildUpiUri("bad-upi", "Shop", amount = 100.0))
    }

    @Test
    fun qrEncoder_generatesValidFinderAndTimingPatternsAcrossVersions() {
        val samples = listOf(
            "upi://pay?pa=a@ok&cu=INR",
            "upi://pay?pa=omhosiery@okicici&pn=OM%20HOSIERY&am=12500.50&cu=INR&tn=Inv%20101",
            "upi://pay?pa=omenterprises.agra@hdfcbank&pn=Om%20Enterprises%20Agra&am=45890.00&cu=INR&tn=Bill%20OE-2026-0042",
            "K".repeat(260) // Forces V10-L fallback
        )
        for (sample in samples) {
            val m = UpiQrGenerator.encodeQrMatrix(sample, QrEccLevel.M)
            assertEquals(17 + 4 * m.version, m.size)
            // Top-left finder corners dark & inner center dark
            assertTrue(m.isDark(0, 0) && m.isDark(6, 0) && m.isDark(0, 6) && m.isDark(6, 6))
            assertTrue(m.isDark(3, 3))
            // Separator light
            assertFalse(m.isDark(7, 0) || m.isDark(0, 7))
            // Top-right & bottom-left finder centers dark
            assertTrue(m.isDark(3, m.size - 4))
            assertTrue(m.isDark(m.size - 4, 3))
            // Dark module at (4*v + 9, 8)
            assertTrue(m.isDark(4 * m.version + 9, 8))
            // Timing pattern alternating at row 6
            assertTrue(m.isDark(6, 8))
            assertFalse(m.isDark(6, 9))
        }
    }

    @Test
    fun phoneNormalization_handlesIndianFormats() {
        assertEquals("919876543210", ReminderTemplates.normalizePhoneForWhatsApp("9876543210"))
        assertEquals("919876543210", ReminderTemplates.normalizePhoneForWhatsApp("098765-43210"))
        assertEquals("919876543210", ReminderTemplates.normalizePhoneForWhatsApp("+91 98765 43210"))
        assertNull(ReminderTemplates.normalizePhoneForWhatsApp("12345"))
    }

    @Test
    fun whatsappTemplates_buildAllThreeLanguagesWithUpi() {
        val en = ReminderTemplates.buildDueReminderMessage(
            MsgLanguage.ENGLISH, "Om Hosiery", "Rama Traders", 65375.0,
            isReceivable = true, pendingBillCount = 2, oldestAgeDays = 45, firmUpi = "om@okicici"
        )
        val hi = ReminderTemplates.buildDueReminderMessage(
            MsgLanguage.HINDI, "Om Hosiery", "Rama Traders", 65375.0,
            isReceivable = true, pendingBillCount = 2, oldestAgeDays = 45, firmUpi = "om@okicici"
        )
        val hg = ReminderTemplates.buildDueReminderMessage(
            MsgLanguage.HINGLISH, "Om Hosiery", "Rama Traders", 65375.0,
            isReceivable = true, pendingBillCount = 2, oldestAgeDays = 45, firmUpi = "om@okicici"
        )
        assertTrue(en.contains("65375") && en.contains("om@okicici"))
        assertTrue(hi.contains("बकाया") && hi.contains("om@okicici"))
        assertTrue(hg.contains("pending balance") && hg.contains("om@okicici"))

        val url = ReminderTemplates.buildWhatsAppUrl("9876543210", en)
        assertNotNull(url)
        assertTrue(url.startsWith("https://wa.me/919876543210?text="))
        assertFalse(url.contains(" "))
    }

    @Test
    fun invoiceAndReceiptTemplates_includeAmountsAndBalance() {
        val inv = ReminderTemplates.buildInvoiceShareMessage(
            MsgLanguage.HINGLISH, "Om Enterprises", "Hotel Taj",
            "Sale", "OE-42", "30/12/2026", 18500.0, 10000.0, 8500.0, "oe@hdfcbank"
        )
        assertTrue(inv.contains("OE-42") && inv.contains("18500") && inv.contains("8500") && inv.contains("oe@hdfcbank"))

        val rcp = ReminderTemplates.buildPaymentReceiptMessage(
            MsgLanguage.ENGLISH, "Om Enterprises", "Hotel Taj",
            "Payment-In", "R-12", "30/12/2026", 8500.0, "Bank / UPI", discountAmt = 50.0, remainingBalance = 0.0
        )
        assertTrue(rcp.contains("Payment Receipt") && rcp.contains("8500") && rcp.contains("Discount"))
    }
}
