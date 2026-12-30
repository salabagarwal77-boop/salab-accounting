package com.salab.accounting.features.whatsapp

import com.salab.accounting.features.upi.UpiQrGenerator
import java.util.Locale
import kotlin.math.abs

enum class MsgLanguage(val id: String, val label: String) {
    HINGLISH("hinglish", "Hinglish"),
    ENGLISH("english", "English"),
    HINDI("hindi", "हिन्दी");

    companion object {
        fun fromId(raw: String?): MsgLanguage =
            values().find { it.id == raw } ?: HINGLISH
    }
}

enum class ReminderTemplateType(val title: String) {
    DUE_REMINDER("Payment Reminder"),
    INVOICE_SHARE("Bill Summary"),
    PAYMENT_RECEIPT("Payment Receipt")
}

object ReminderTemplates {

    private fun fmtAmt(v: Double): String {
        val safe = if (v.isFinite()) abs(v) else 0.0
        val two = "%.2f".format(Locale.US, safe)
        return if (two.endsWith(".00")) two.dropLast(3) else two
    }

    /**
     * Normalizes Indian mobile numbers (10-digit, 0-prefixed 11-digit, 91-prefixed 12-digit, or international >= 10 digits).
     * Returns null if fewer than 10 digits exist.
     */
    fun normalizePhoneForWhatsApp(rawPhone: String): String? {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.length < 10) return null
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    fun buildWhatsAppUrl(rawPhone: String, message: String): String {
        val phone = normalizePhoneForWhatsApp(rawPhone) ?: return ""
        return "https://wa.me/$phone?text=${UpiQrGenerator.percentEncode(message)}"
    }

    fun buildDueReminderMessage(
        lang: MsgLanguage,
        firmName: String,
        partyName: String,
        balanceAmt: Double,
        isReceivable: Boolean = true,
        pendingBillCount: Int = 0,
        oldestAgeDays: Long = 0L,
        firmUpi: String = "",
        curSym: String = "₹"
    ): String {
        val cleanFirm = firmName.trim().ifBlank { "our firm" }
        val cleanParty = partyName.trim().ifBlank { "Customer" }
        val amtStr = "$curSym ${fmtAmt(balanceAmt)}"
        val hasUpi = isReceivable && UpiQrGenerator.isValidUpiId(firmUpi)
        val billsInfoEn = if (pendingBillCount > 0) {
            " ($pendingBillCount pending bill(s), oldest ${oldestAgeDays}d)"
        } else ""
        val billsInfoHi = if (pendingBillCount > 0) {
            " ($pendingBillCount बकाया बिल, सबसे पुराना ${oldestAgeDays} दिन)"
        } else ""

        return when (lang) {
            MsgLanguage.ENGLISH -> buildString {
                appendLine("Hello $cleanParty,")
                if (isReceivable) {
                    appendLine("Friendly reminder from *$cleanFirm*: Your pending balance is *$amtStr*$billsInfoEn.")
                    appendLine("Kindly arrange payment at your earliest convenience.")
                } else {
                    appendLine("Update from *$cleanFirm*: Payable balance on our ledger is *$amtStr*$billsInfoEn.")
                }
                if (hasUpi) appendLine("Pay via UPI: ${firmUpi.trim()}")
                append("Thank you!")
            }

            MsgLanguage.HINDI -> buildString {
                appendLine("नमस्ते $cleanParty जी,")
                if (isReceivable) {
                    appendLine("*$cleanFirm* की तरफ से विनम्र स्मरण-पत्र: आपका बकाया बैलेंस *$amtStr*$billsInfoHi है।")
                    appendLine("कृपया शीघ्र भुगतान करने की कृपा करें।")
                } else {
                    appendLine("*$cleanFirm* की तरफ से सूचना: हमारे खाते में देय राशि *$amtStr*$billsInfoHi है।")
                }
                if (hasUpi) appendLine("UPI द्वारा भुगतान करें: ${firmUpi.trim()}")
                append("धन्यवाद!")
            }

            MsgLanguage.HINGLISH -> buildString {
                appendLine("Namaste $cleanParty ji,")
                if (isReceivable) {
                    appendLine("*$cleanFirm* ki taraf se reminder: Aapka pending balance *$amtStr*$billsInfoEn hai.")
                    appendLine("Kripya jaldi payment clear karne ki kripa karein.")
                } else {
                    appendLine("*$cleanFirm* ki taraf se update: Hamare ledger me payable balance *$amtStr*$billsInfoEn hai.")
                }
                if (hasUpi) appendLine("UPI ID: ${firmUpi.trim()}")
                append("Dhanyavaad!")
            }
        }
    }

    fun buildInvoiceShareMessage(
        lang: MsgLanguage,
        firmName: String,
        partyName: String,
        voucherType: String,
        billNo: String,
        dateDisplay: String,
        totalAmt: Double,
        paidAmt: Double,
        balDue: Double,
        firmUpi: String = "",
        curSym: String = "₹"
    ): String {
        val cleanFirm = firmName.trim().ifBlank { "our firm" }
        val cleanParty = partyName.trim().ifBlank { "Customer" }
        val noTag = if (billNo.isNotBlank()) " #${billNo.trim()}" else ""
        val hasUpi = balDue > 0.005 && UpiQrGenerator.isValidUpiId(firmUpi) &&
            voucherType in setOf("Sale", "Proforma Invoice", "Quotation", "Sale Order")

        return when (lang) {
            MsgLanguage.ENGLISH -> buildString {
                appendLine("*$cleanFirm*")
                appendLine("$voucherType$noTag | Date: $dateDisplay")
                appendLine("Hello $cleanParty, thank you for your business.")
                appendLine("Total: *$curSym ${fmtAmt(totalAmt)}*")
                if (paidAmt > 0.005) appendLine("Paid: $curSym ${fmtAmt(paidAmt)}")
                if (balDue > 0.005) appendLine("Balance Due: *$curSym ${fmtAmt(balDue)}*")
                if (hasUpi) appendLine("Pay via UPI: ${firmUpi.trim()}")
                append("Regards, $cleanFirm")
            }

            MsgLanguage.HINDI -> buildString {
                appendLine("*$cleanFirm*")
                appendLine("$voucherType$noTag | दिनांक: $dateDisplay")
                appendLine("नमस्ते $cleanParty जी, हमारे साथ व्यापार के लिए धन्यवाद।")
                appendLine("कुल राशि: *$curSym ${fmtAmt(totalAmt)}*")
                if (paidAmt > 0.005) appendLine("प्राप्त: $curSym ${fmtAmt(paidAmt)}")
                if (balDue > 0.005) appendLine("बकाया: *$curSym ${fmtAmt(balDue)}*")
                if (hasUpi) appendLine("UPI ID: ${firmUpi.trim()}")
                append("धन्यवाद, $cleanFirm")
            }

            MsgLanguage.HINGLISH -> buildString {
                appendLine("*$cleanFirm*")
                appendLine("$voucherType$noTag | Date: $dateDisplay")
                appendLine("Namaste $cleanParty ji, business ke liye shukriya.")
                appendLine("Total Bill: *$curSym ${fmtAmt(totalAmt)}*")
                if (paidAmt > 0.005) appendLine("Received: $curSym ${fmtAmt(paidAmt)}")
                if (balDue > 0.005) appendLine("Balance Due: *$curSym ${fmtAmt(balDue)}*")
                if (hasUpi) appendLine("UPI ID: ${firmUpi.trim()}")
                append("Dhanyavaad, $cleanFirm")
            }
        }
    }

    fun buildPaymentReceiptMessage(
        lang: MsgLanguage,
        firmName: String,
        partyName: String,
        voucherType: String,
        receiptNo: String,
        dateDisplay: String,
        paidAmt: Double,
        payMode: String,
        discountAmt: Double = 0.0,
        remainingBalance: Double? = null,
        curSym: String = "₹"
    ): String {
        val cleanFirm = firmName.trim().ifBlank { "our firm" }
        val cleanParty = partyName.trim().ifBlank { "Customer" }
        val isPayIn = voucherType == "Payment-In"
        val noTag = if (receiptNo.isNotBlank()) " #${receiptNo.trim()}" else ""

        return when (lang) {
            MsgLanguage.ENGLISH -> buildString {
                appendLine("*$cleanFirm* — ${if (isPayIn) "Payment Receipt" else "Payment Voucher"}$noTag")
                appendLine("Date: $dateDisplay | Party: $cleanParty")
                appendLine("${if (isPayIn) "Received" else "Paid"}: *$curSym ${fmtAmt(paidAmt)}* ($payMode)")
                if (discountAmt > 0.005) appendLine("Discount: $curSym ${fmtAmt(discountAmt)}")
                if (remainingBalance != null) appendLine("Current Balance: $curSym ${fmtAmt(remainingBalance)}")
                append("Thank you!")
            }

            MsgLanguage.HINDI -> buildString {
                appendLine("*$cleanFirm* — ${if (isPayIn) "भुगतान रसीद" else "भुगतान वाउचर"}$noTag")
                appendLine("दिनांक: $dateDisplay | पार्टी: $cleanParty")
                appendLine("${if (isPayIn) "प्राप्त राशि" else "भुगतान राशि"}: *$curSym ${fmtAmt(paidAmt)}* ($payMode)")
                if (discountAmt > 0.005) appendLine("छूट: $curSym ${fmtAmt(discountAmt)}")
                if (remainingBalance != null) appendLine("वर्तमान बैलेंस: $curSym ${fmtAmt(remainingBalance)}")
                append("धन्यवाद!")
            }

            MsgLanguage.HINGLISH -> buildString {
                appendLine("*$cleanFirm* — ${if (isPayIn) "Payment Receipt" else "Payment Voucher"}$noTag")
                appendLine("Date: $dateDisplay | Party: $cleanParty")
                appendLine("${if (isPayIn) "Received" else "Paid"}: *$curSym ${fmtAmt(paidAmt)}* ($payMode)")
                if (discountAmt > 0.005) appendLine("Discount: $curSym ${fmtAmt(discountAmt)}")
                if (remainingBalance != null) appendLine("Balance: $curSym ${fmtAmt(remainingBalance)}")
                append("Dhanyavaad!")
            }
        }
    }
}
