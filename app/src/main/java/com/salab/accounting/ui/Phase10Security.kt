package com.salab.accounting.ui

import android.content.Context
import kotlinx.coroutines.delay
import com.salab.accounting.data.AccountingEngine
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.StaffModePrefs
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


data class TrashEntry(
    val id: Long,
    val firmId: Long,
    val kind: String, // "TXN", "PARTY", "ITEM", "PRODUCTION"
    val title: String,
    val subtitle: String,
    val amount: Double = 0.0,
    val deletedAt: String = "",
    val payloadJson: String = "",
    val metaJson: String = ""
)

data class OpeningAuditEntry(
    val id: Long,
    val firmId: Long,
    val kind: String, // "PARTY" or "ITEM"
    val targetId: Long,
    val targetName: String,
    val date: String,
    val prevValue: Double,
    val newValue: Double,
    val delta: Double,
    val unitOrLabel: String = "",
    val reason: String = "",
    val createdAt: String = ""
)

data class PartyExtraMeta(
    val aadhar: String = "",
    val pan: String = "",
    val showPhoneOnInv: Boolean = true,
    val showPanOnInv: Boolean = true,
    val showAadharOnInv: Boolean = true,
    val extraField3: String? = null,
    val showExtra3OnInv: Boolean = false,
    val extraDate: String? = null,
    val showExtraDateOnInv: Boolean = false,
    val openingLoyaltyPoints: Double = 0.0
)

data class PartySettings(
    val gstinEnabled: Boolean = true,
    val partyGroupingEnabled: Boolean = true,
    val shippingAddressEnabled: Boolean = true,
    val loyaltyPointsEnabled: Boolean = false,
    val loyaltyPointsPer100: Double = 1.0,
    val field1Enabled: Boolean = true,
    val field1Label: String = "Aadhaar Number",
    val field1ShowInPrint: Boolean = true,
    val field2Enabled: Boolean = true,
    val field2Label: String = "PAN Number",
    val field2ShowInPrint: Boolean = true,
    val field3Enabled: Boolean = false,
    val field3Label: String = "Additional Field 3",
    val field3ShowInPrint: Boolean = false,
    val dateFieldEnabled: Boolean = false,
    val dateFieldLabel: String = "Date Field",
    val dateFieldShowInPrint: Boolean = false
)

data class ItemExtraMeta(
    val description: String = "",
    val batchTracking: Boolean = false,
    val saleTaxIncl: Boolean = true,
    val purchTaxIncl: Boolean = false,
    val discOnSalePct: Double = 0.0,
    val rateRangeGroup: String? = null,
    val packingLabel: String? = null,
    val rateRemark: String? = null,
    val mrp: Double = 0.0,
    val customField1: String? = null,
    val customField2: String? = null,
    val openingPurchRate: Double? = null
)

data class TaxGstSettings(
    val gstEnabled: Boolean = true,
    val hsnSacEnabled: Boolean = true,
    val compositeScheme: Boolean = false,
    val tcsEnabled: Boolean = false,
    val tcsDefaultPct: Double = 0.0,
    val tdsEnabled: Boolean = false,
    val tdsDefaultPct: Double = 0.0,
    val taxSlabs: List<Double> = listOf(0.0, 5.0, 12.0, 18.0, 28.0)
)

data class ItemSettings(
    val enableItem: Boolean = true,
    val itemType: String = "Products and Services", // Products and Services | Products Only | Services Only
    val stockMaintenance: Boolean = true,
    val manufacturingEnabled: Boolean = true,
    val itemUnitsEnabled: Boolean = true,
    val defaultUnitEnabled: Boolean = false,
    val defaultUnit: String = "Box",
    val itemCategoryEnabled: Boolean = true,
    val partyWiseItemRate: Boolean = false,
    val wholesalePriceEnabled: Boolean = true,
    val qtyDecimalPlaces: Int = 4,
    val itemWiseTax: Boolean = true,
    val calculateTaxOnMrp: Boolean = false,
    val itemWiseDiscount: Boolean = true,
    val updateSalePriceFromTxn: Boolean = false,
    val showMrpField: Boolean = false,
    val showBatchField: Boolean = true,
    val showPackingField: Boolean = false,
    val customFieldsEnabled: Boolean = false,
    val customField1Label: String = "Brand",
    val customField2Label: String = "Material",
    val descriptionEnabled: Boolean = true,
    val descriptionLabel: String = "Description"
)

data class GeneralSettings(
    val appLanguage: String = "English",
    val businessCurrency: String = "₹",
    val decimalPlaces: Int = 2,
    val dateFormat: String = "dd/MM/yyyy",
    val warnUnsavedChanges: Boolean = true,
    val appTheme: String = "Trending",
    val fingerprintEnabled: Boolean = false,
    val godownManagement: Boolean = true,
    val enableEstimate: Boolean = true,
    val enableProformaInvoice: Boolean = false,
    val enableOtherIncome: Boolean = false,
    val enableSalePurchaseOrder: Boolean = true,
    val enableFixedAssets: Boolean = true,
    val enableDeliveryChallan: Boolean = true,
    val enableGoodsReturnOnChallan: Boolean = true,
    val printAmountOnChallan: Boolean = false
)

data class TransactionSettings(
    val showInvoiceNumber: Boolean = true,
    val cashSaleByDefault: Boolean = false,
    val billingNameOfParties: Boolean = false,
    val poDetailsOfCustomer: Boolean = false,
    val addTimeOnTransactions: Boolean = false,
    val allowInclusiveTaxToggle: Boolean = true,
    val displayPurchasePrice: Boolean = true,
    val showLast5SalePrices: Boolean = false,
    val freeItemQty: Boolean = false,
    val enableCountColumn: Boolean = false,
    val countLabel: String = "Count",
    val barcodeScanning: Boolean = false,
    val transactionWiseTax: Boolean = false,
    val transactionWiseDiscount: Boolean = true,
    val roundOffEnabled: Boolean = true,
    val roundOffMethod: String = "Nearest",
    val roundOffTo: Int = 1,
    val shareTxnAs: String = "Share as PDF",
    val passcodeForEditDelete: Boolean = false,
    val discountDuringPayment: Boolean = true,
    val linkPaymentsToInvoices: Boolean = false,
    val defaultPaymentTermsDays: Int = 0,
    val enableInvoicePreview: Boolean = false,
    val termsAndConditionsEnabled: Boolean = true,
    val termsText: String = "Goods once sold will not be taken back.\nAll disputes subject to local jurisdiction.",
    val additionalFieldsEnabled: Boolean = false,
    val additionalField1Label: String = "Broker Name",
    val additionalField2Label: String = "Salesman",
    val transportationDetailsEnabled: Boolean = true,
    val additionalChargesEnabled: Boolean = true,
    val additionalChargeLabel: String = "Packing / Freight",
    val showProfitWhileMakingSale: Boolean = false,
    val reverseCharge: Boolean = false,
    val stateOfSupplyEnabled: Boolean = true,
    val ewayBillNoEnabled: Boolean = true
)

data class InvoicePrintSettings(
    val defaultPrinter: String = "Regular",
    val template: String = "Boxed",
    val accentColorHex: String = "#1565C0",
    val alternateLanguage: String = "None",
    val printTextSize: String = "Normal",
    val pageSize: String = "A4",
    val orientation: String = "Portrait",
    val repeatHeaderAllPages: Boolean = false,
    val printCompanyName: Boolean = true,
    val companyNameTextSize: String = "Large",
    val printCompanyLogo: Boolean = true,
    val printAddress: Boolean = true,
    val printEmail: Boolean = true,
    val printPhone: Boolean = true,
    val printGstinOnSale: Boolean = true,
    val printBillOfSupplyForNonTax: Boolean = false,
    val extraTopSpace: Int = 0,
    val printOriginalDuplicate: Boolean = true,
    val defaultCopies: String = "Original",
    val titleSale: String = "Tax Invoice",
    val titlePurchase: String = "Purchase Bill",
    val titleEstimate: String = "Estimate / Quotation",
    val titleProforma: String = "Proforma Invoice",
    val titleDeliveryChallan: String = "Delivery Challan",
    val titleCreditNote: String = "Credit Note",
    val titleDebitNote: String = "Debit Note",
    val titleSaleOrder: String = "Sale Order",
    val titlePurchaseOrder: String = "Purchase Order",
    val expandTableFullPage: Boolean = true,
    val showColHsn: Boolean = true,
    val showColUnit: Boolean = true,
    val showColGst: Boolean = true,
    val showColDiscount: Boolean = true,
    val showColFreeQty: Boolean = true,
    val showColCount: Boolean = false,
    val showColItemDesc: Boolean = true,
    val showColBatchMfg: Boolean = true,
    val showTotalItemQty: Boolean = true,
    val amountWithDecimal: Boolean = true,
    val showReceivedAmount: Boolean = true,
    val showBalanceAmount: Boolean = true,
    val showPartyCurrentBalance: Boolean = false,
    val showTaxDetails: Boolean = true,
    val amountGrouping: Boolean = true,
    val amountInWordsFormat: String = "Indian",
    val showYouSaved: Boolean = false,
    val printDescription: Boolean = true,
    val printTermsAndConditions: Boolean = true,
    val printReceivedBy: Boolean = false,
    val printDeliveredBy: Boolean = false,
    val printSignatureText: Boolean = true,
    val customSignatureText: String = "Authorized Signatory",
    val printPaymentMode: Boolean = false,
    val printAcknowledgement: Boolean = false,
    val printPageNumbers: Boolean = false,
    val includeBankAndSign: Boolean = true,
    val fitSinglePage: Boolean = true,
    val traditionalHeaderText: String = "|| श्री गणेशाय नमः ||",
    val showTraditionalSymbols: Boolean = true,
    val thermalPaperWidth: String = "80mm",
    val thermalTextSize: String = "Normal",
    val thermalPrintLogo: Boolean = true,
    val thermalPrintAddress: Boolean = true,
    val thermalPrintPhone: Boolean = true,
    val thermalPrintGstin: Boolean = true,
    val thermalPrintBank: Boolean = true,
    val thermalPrintSign: Boolean = true,
    val thermalPrintTerms: Boolean = false,
    val thermalFooterText: String = "Thank You! Visit Again"
) {
    fun customTitleFor(txnType: String): String = when (txnType) {
        "Sale" -> titleSale.ifBlank { "Tax Invoice" }
        "Purchase" -> titlePurchase.ifBlank { "Purchase Bill" }
        "Quotation" -> titleEstimate.ifBlank { "Estimate / Quotation" }
        "Proforma Invoice" -> titleProforma.ifBlank { "Proforma Invoice" }
        "Delivery Challan" -> titleDeliveryChallan.ifBlank { "Delivery Challan" }
        "Sale Return" -> titleCreditNote.ifBlank { "Credit Note" }
        "Purchase Return" -> titleDebitNote.ifBlank { "Debit Note" }
        "Sale Order" -> titleSaleOrder.ifBlank { "Sale Order" }
        "Purchase Order" -> titlePurchaseOrder.ifBlank { "Purchase Order" }
        else -> txnType
    }
}

data class FirmPrefixes(
    val saleInvoice: String = "",
    val creditNote: String = "",
    val saleOrder: String = "",
    val purchaseOrder: String = "",
    val estimate: String = "",
    val deliveryChallan: String = "",
    val paymentIn: String = "",
    val saleFa: String = "",
    val proformaInvoice: String = "",
    val purchase: String = "",
    val debitNote: String = "",
    val paymentOut: String = ""
) {
    fun prefixFor(txnType: String): String = when (txnType) {
        "Sale" -> saleInvoice
        "Sale Return" -> creditNote
        "Sale Order" -> saleOrder
        "Purchase Order" -> purchaseOrder
        "Quotation" -> estimate
        "Delivery Challan" -> deliveryChallan
        "Payment-In" -> paymentIn
        "Asset Sale" -> saleFa
        "Proforma Invoice" -> proformaInvoice
        "Purchase" -> purchase
        "Purchase Return" -> debitNote
        "Payment-Out" -> paymentOut
        else -> ""
    }
}

data class AuditLogEntry(
    val timestamp: String = "",
    val action: String = "EDIT",
    val txnType: String = "",
    val invNo: String = "",
    val partyName: String = "",
    val oldTotal: Double = 0.0,
    val newTotal: Double = 0.0,
    val summary: String = ""
)

object AppPrefs {
    private const val PREF_NAME = "salab_accounting_prefs"
    private const val SECURITY_PREF_NAME = "salab_security_prefs"
    private const val KEY_PIN = "app_lock_pin"
    private const val KEY_PIN_FAILED_ATTEMPTS = "pin_failed_attempts"
    private const val KEY_PIN_LOCKOUT_UNTIL_MS = "pin_lockout_until_ms"
    private const val KEY_LAST_BACKUP = "last_backup_ts"
    private const val KEY_AUTO_BACKUP_MODE = "auto_backup_mode"
    private const val KEY_FAV_REPORTS = "fav_report_ids"
    private const val KEY_ACTIVE_FIRM_ID = "active_firm_id"
    private const val KEY_DEFAULT_INV_TEMPLATE = "default_inv_template"
    private const val KEY_DEFAULT_INV_BANK_SIGN = "default_inv_bank_sign"
    private const val KEY_DEFAULT_INV_FIT_SINGLE = "default_inv_fit_single"
    private const val KEY_GENERAL_SETTINGS = "general_settings_json"
    private const val KEY_TRANSACTION_SETTINGS = "transaction_settings_json"
    private const val KEY_INVOICE_PRINT_SETTINGS = "invoice_print_settings_json"
    private const val KEY_TAX_GST_SETTINGS = "tax_gst_settings_json"
    private const val KEY_ITEM_SETTINGS = "item_settings_json"
    private const val KEY_PARTY_SETTINGS = "party_settings_json"
    private const val KEY_TRASH_PREFIX = "firm_trash_"
    private const val KEY_RC_HIDDEN_PREFIX = "rate_card_hidden_items_"
    private const val KEY_LOCK_DATE_PREFIX = "firm_lock_date_"
    private const val KEY_RECONCILED_TXNS_PREFIX = "firm_reconciled_txns_"
    private const val KEY_OPENING_AUDIT_PREFIX = "firm_opening_audit_"

    @Volatile var cachedCurrencySymbol: String = "₹"
    @Volatile var cachedDecimalPlaces: Int = 2
    @Volatile var cachedDateFormat: String = "dd/MM/yyyy"
    @Volatile var cachedQtyDecimalPlaces: Int = 4

    private fun prefs(context: Context) = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private fun securityPrefs(context: Context) = context.getSharedPreferences(SECURITY_PREF_NAME, Context.MODE_PRIVATE)

    data class PinVerifyResult(
        val ok: Boolean,
        val remainingLockoutSeconds: Long,
        val failedAttempts: Int
    )

    fun getPin(context: Context): String {
        val sp = securityPrefs(context)
        val stored = sp.getString(KEY_PIN, "") ?: ""
        if (stored.isNotBlank()) {
            return if (AccountingEngine.isHashedPinToken(stored)) {
                stored
            } else if (AccountingEngine.isValidFourDigitPin(stored)) {
                val hashed = AccountingEngine.hashPin(stored)
                sp.edit().putString(KEY_PIN, hashed).apply()
                hashed
            } else {
                stored
            }
        }
        // One-time migration of legacy plaintext PIN from backed-up prefs to excluded security prefs
        val lp = prefs(context)
        val legacy = lp.getString(KEY_PIN, "") ?: ""
        if (legacy.isNotBlank()) {
            val migrated = when {
                AccountingEngine.isHashedPinToken(legacy) -> legacy
                AccountingEngine.isValidFourDigitPin(legacy) -> AccountingEngine.hashPin(legacy)
                else -> legacy
            }
            sp.edit().putString(KEY_PIN, migrated).apply()
            lp.edit().remove(KEY_PIN).apply()
            return migrated
        }
        return ""
    }

    fun setPin(context: Context, pin: String) {
        val sp = securityPrefs(context)
        prefs(context).edit().remove(KEY_PIN).apply()
        if (pin.isBlank()) {
            sp.edit()
                .remove(KEY_PIN)
                .putInt(KEY_PIN_FAILED_ATTEMPTS, 0)
                .putLong(KEY_PIN_LOCKOUT_UNTIL_MS, 0L)
                .apply()
        } else {
            val token = when {
                AccountingEngine.isHashedPinToken(pin) -> pin
                AccountingEngine.isValidFourDigitPin(pin) -> AccountingEngine.hashPin(pin)
                else -> return
            }
            sp.edit()
                .putString(KEY_PIN, token)
                .putInt(KEY_PIN_FAILED_ATTEMPTS, 0)
                .putLong(KEY_PIN_LOCKOUT_UNTIL_MS, 0L)
                .apply()
        }
    }

    fun getPinFailedAttempts(context: Context): Int =
        securityPrefs(context).getInt(KEY_PIN_FAILED_ATTEMPTS, 0).coerceAtLeast(0)

    fun getPinLockoutRemainingSeconds(context: Context): Long {
        val untilMs = securityPrefs(context).getLong(KEY_PIN_LOCKOUT_UNTIL_MS, 0L)
        return AccountingEngine.remainingPinLockoutSeconds(System.currentTimeMillis(), untilMs)
    }

    fun verifyPinWithLockout(context: Context, candidatePin: String, fallbackExpected: String = ""): PinVerifyResult {
        val now = System.currentTimeMillis()
        val sp = securityPrefs(context)
        val curFails = sp.getInt(KEY_PIN_FAILED_ATTEMPTS, 0).coerceAtLeast(0)
        val lockUntil = sp.getLong(KEY_PIN_LOCKOUT_UNTIL_MS, 0L)
        val activeRem = AccountingEngine.remainingPinLockoutSeconds(now, lockUntil)
        if (activeRem > 0L) {
            return PinVerifyResult(ok = false, remainingLockoutSeconds = activeRem, failedAttempts = curFails)
        }
        val expectedToken = getPin(context).ifBlank { fallbackExpected }
        val matched = AccountingEngine.verifyPinToken(candidatePin, expectedToken)
        val next = AccountingEngine.nextPinLockoutState(curFails, matched, now)
        val editor = sp.edit()
            .putInt(KEY_PIN_FAILED_ATTEMPTS, next.failedAttempts)
            .putLong(KEY_PIN_LOCKOUT_UNTIL_MS, next.lockoutUntilMs)
        if (matched && AccountingEngine.needsPinHashUpgrade(expectedToken) && AccountingEngine.isValidFourDigitPin(candidatePin)) {
            editor.putString(KEY_PIN, AccountingEngine.hashPin(candidatePin))
        }
        editor.apply()
        val nextRem = AccountingEngine.remainingPinLockoutSeconds(now, next.lockoutUntilMs)
        return PinVerifyResult(ok = matched, remainingLockoutSeconds = nextRem, failedAttempts = next.failedAttempts)
    }

    fun getActiveFirmId(context: Context): Long = prefs(context).getLong(KEY_ACTIVE_FIRM_ID, 0L)

    fun setActiveFirmId(context: Context, firmId: Long) {
        prefs(context).edit().putLong(KEY_ACTIVE_FIRM_ID, firmId).apply()
    }

    fun getLastBackupTs(context: Context): Long = prefs(context).getLong(KEY_LAST_BACKUP, 0L)

    fun markBackupNow(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP, System.currentTimeMillis()).apply()
    }

    fun getAutoBackupMode(context: Context): String = prefs(context).getString(KEY_AUTO_BACKUP_MODE, "off") ?: "off"

    fun setAutoBackupMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_AUTO_BACKUP_MODE, mode).apply()
    }

    fun getAutoBackupLabel(context: Context): String {
        val mode = getAutoBackupMode(context)
        val ts = getLastBackupTs(context)
        val lastStr = if (ts > 0L) {
            SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))
        } else ""
        return when (mode) {
            "daily" -> if (lastStr.isNotBlank()) "Auto: Daily • $lastStr" else "Auto: Daily enabled"
            "weekly" -> if (lastStr.isNotBlank()) "Auto: Weekly • $lastStr" else "Auto: Weekly enabled"
            else -> if (lastStr.isNotBlank()) "Last: $lastStr" else "Auto backup not enabled."
        }
    }

    fun isAutoBackupIntervalDue(context: Context): Boolean {
        val mode = getAutoBackupMode(context)
        if (mode == "off") return false
        val last = getLastBackupTs(context)
        if (last == 0L) return true
        val elapsed = System.currentTimeMillis() - last
        val intervalMs = when (mode) {
            "daily" -> 24L * 60L * 60L * 1000L
            "weekly" -> 7L * 24L * 60L * 60L * 1000L
            else -> Long.MAX_VALUE
        }
        return elapsed >= intervalMs
    }

    fun isBackupDue(context: Context, txnCount: Int): Boolean {
        if (txnCount <= 0) return false
        val last = getLastBackupTs(context)
        if (last == 0L) return true
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        return (System.currentTimeMillis() - last) > sevenDaysMs
    }

    fun getFavReports(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_FAV_REPORTS, "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun toggleFavReport(context: Context, reportId: String): Set<String> {
        val cur = getFavReports(context).toMutableSet()
        if (!cur.add(reportId)) cur.remove(reportId)
        setFavReports(context, cur)
        return cur
    }

    fun setFavReports(context: Context, ids: Set<String>) {
        val clean = ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) prefs(context).edit().remove(KEY_FAV_REPORTS).apply()
        else prefs(context).edit().putString(KEY_FAV_REPORTS, clean.joinToString(",")).apply()
    }

    // Per-firm Printing Bank ID (shown on invoices & highlighted with "✓ PRINTING")
    fun getPrintingBankId(context: Context, firmId: Long): Long =
        prefs(context).getLong("printing_bank_$firmId", 0L)

    fun setPrintingBankId(context: Context, firmId: Long, bankId: Long) {
        prefs(context).edit().putLong("printing_bank_$firmId", bankId).apply()
    }

    // Per-firm Logo & Signature local file paths (offline safe, no Room schema change!)
    fun getFirmLogoPath(context: Context, firmId: Long): String =
        prefs(context).getString("firm_logo_$firmId", "") ?: ""

    fun setFirmLogoPath(context: Context, firmId: Long, path: String) {
        prefs(context).edit().putString("firm_logo_$firmId", path).apply()
    }

    fun getFirmSignPath(context: Context, firmId: Long): String =
        prefs(context).getString("firm_sign_$firmId", "") ?: ""

    fun setFirmSignPath(context: Context, firmId: Long, path: String) {
        prefs(context).edit().putString("firm_sign_$firmId", path).apply()
    }

    fun getFirmActiveFy(context: Context, firmId: Long): String =
        prefs(context).getString("firm_active_fy_$firmId", "") ?: ""

    fun setFirmActiveFy(context: Context, firmId: Long, fyLabel: String) {
        prefs(context).edit().putString("firm_active_fy_$firmId", fyLabel.trim()).apply()
    }

    fun getInvoicePrintSettings(context: Context): InvoicePrintSettings {
        val raw = prefs(context).getString(KEY_INVOICE_PRINT_SETTINGS, "") ?: ""
        return if (raw.isBlank()) {
            val legacyTpl = prefs(context).getString(KEY_DEFAULT_INV_TEMPLATE, "Boxed") ?: "Boxed"
            val validTpl = if (legacyTpl in setOf("Boxed", "Tally", "Classic", "Compact", "Traditional")) legacyTpl else "Boxed"
            InvoicePrintSettings(
                template = validTpl,
                includeBankAndSign = prefs(context).getBoolean(KEY_DEFAULT_INV_BANK_SIGN, true),
                fitSinglePage = prefs(context).getBoolean(KEY_DEFAULT_INV_FIT_SINGLE, true)
            )
        } else {
            try {
                val parsed = metaGson.fromJson(raw, InvoicePrintSettings::class.java) ?: InvoicePrintSettings()
                @Suppress("USELESS_ELVIS")
                parsed.copy(
                    template = (parsed.template ?: "Boxed").takeIf { it in setOf("Boxed", "Tally", "Classic", "Compact", "Traditional") } ?: "Boxed",
                    defaultCopies = (parsed.defaultCopies ?: "Original").trim().ifBlank { "Original" },
                    printTextSize = (parsed.printTextSize ?: "Normal").ifBlank { "Normal" },
                    pageSize = (parsed.pageSize ?: "A4").ifBlank { "A4" },
                    orientation = (parsed.orientation ?: "Portrait").ifBlank { "Portrait" },
                    amountInWordsFormat = (parsed.amountInWordsFormat ?: "Indian").ifBlank { "Indian" },
                    accentColorHex = (parsed.accentColorHex ?: "#1565C0").ifBlank { "#1565C0" },
                    traditionalHeaderText = (parsed.traditionalHeaderText ?: "|| श्री गणेशाय नमः ||").ifBlank { "|| श्री गणेशाय नमः ||" },
                    customSignatureText = (parsed.customSignatureText ?: "Authorized Signatory").ifBlank { "Authorized Signatory" },
                    thermalFooterText = (parsed.thermalFooterText ?: "Thank You! Visit Again").ifBlank { "Thank You! Visit Again" }
                )
            } catch (_: Exception) {
                InvoicePrintSettings()
            }
        }
    }

    fun setInvoicePrintSettings(context: Context, settings: InvoicePrintSettings) {
        val validTpl = if (settings.template in setOf("Boxed", "Tally", "Classic", "Compact", "Traditional")) settings.template else "Boxed"
        val clean = settings.copy(template = validTpl, extraTopSpace = settings.extraTopSpace.coerceIn(0, 10))
        prefs(context).edit()
            .putString(KEY_INVOICE_PRINT_SETTINGS, metaGson.toJson(clean))
            .putString(KEY_DEFAULT_INV_TEMPLATE, clean.template)
            .putBoolean(KEY_DEFAULT_INV_BANK_SIGN, clean.includeBankAndSign)
            .putBoolean(KEY_DEFAULT_INV_FIT_SINGLE, clean.fitSinglePage)
            .apply()
    }

    fun getDefaultInvoiceTemplate(context: Context): String = getInvoicePrintSettings(context).template

    fun setDefaultInvoiceTemplate(context: Context, template: String) {
        setInvoicePrintSettings(context, getInvoicePrintSettings(context).copy(template = template))
    }

    fun getDefaultIncludeBankSign(context: Context): Boolean = getInvoicePrintSettings(context).includeBankAndSign

    fun setDefaultIncludeBankSign(context: Context, enabled: Boolean) {
        setInvoicePrintSettings(context, getInvoicePrintSettings(context).copy(includeBankAndSign = enabled))
    }

    fun getDefaultFitSinglePage(context: Context): Boolean = getInvoicePrintSettings(context).fitSinglePage

    fun setDefaultFitSinglePage(context: Context, enabled: Boolean) {
        setInvoicePrintSettings(context, getInvoicePrintSettings(context).copy(fitSinglePage = enabled))
    }


    private val metaGson = Gson()

    // Per-party Aadhaar, PAN & Invoice print flags (ZERO Room schema change!)
    fun getPartyMeta(context: Context, partyId: Long): PartyExtraMeta {
        val raw = prefs(context).getString("party_meta_$partyId", "") ?: ""
        if (raw.isBlank()) return PartyExtraMeta()
        return try {
            val m = metaGson.fromJson(raw, PartyExtraMeta::class.java) ?: PartyExtraMeta()
            @Suppress("USELESS_ELVIS")
            m.copy(
                aadhar = m.aadhar ?: "",
                pan = m.pan ?: "",
                extraField3 = m.extraField3?.takeIf { it.isNotBlank() },
                extraDate = m.extraDate?.takeIf { it.isNotBlank() },
                openingLoyaltyPoints = if (m.openingLoyaltyPoints.isNaN() || m.openingLoyaltyPoints.isInfinite()) 0.0 else m.openingLoyaltyPoints
            )
        } catch (_: Exception) {
            PartyExtraMeta()
        }
    }

    fun setPartyMeta(context: Context, partyId: Long, meta: PartyExtraMeta) {
        prefs(context).edit().putString("party_meta_$partyId", metaGson.toJson(meta)).apply()
    }

    fun clearPartyMeta(context: Context, partyId: Long) {
        prefs(context).edit().remove("party_meta_$partyId").apply()
    }

    // Per-item Description, Batch Tracking, Tax Inclusive flags (ZERO Room schema change!)
    fun getItemMeta(context: Context, itemId: Long): ItemExtraMeta {
        val raw = prefs(context).getString("item_meta_$itemId", "") ?: ""
        if (raw.isBlank()) return ItemExtraMeta()
        return try {
            val m = metaGson.fromJson(raw, ItemExtraMeta::class.java) ?: ItemExtraMeta()
            @Suppress("USELESS_ELVIS")
            m.copy(
                description = m.description ?: "",
                mrp = if (m.mrp.isNaN() || m.mrp.isInfinite()) 0.0 else m.mrp,
                openingPurchRate = m.openingPurchRate?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 }
            )
        } catch (_: Exception) {
            ItemExtraMeta()
        }
    }

    fun setItemMeta(context: Context, itemId: Long, meta: ItemExtraMeta) {
        prefs(context).edit().putString("item_meta_$itemId", metaGson.toJson(meta)).apply()
    }

    fun clearItemMeta(context: Context, itemId: Long) {
        prefs(context).edit().remove("item_meta_$itemId").apply()
    }

    fun getOpeningPurchRatesMap(context: Context, items: List<ItemEntity>): Map<Long, Double> {
        val out = mutableMapOf<Long, Double>()
        items.forEach { itm ->
            val op = getItemMeta(context, itm.id).openingPurchRate
            if (op != null && op > 0.0 && !op.isNaN() && !op.isInfinite()) {
                out[itm.id] = op
            }
        }
        return out
    }

    fun captureMissingOpeningPurchRates(context: Context, items: List<ItemEntity>, targetIds: Set<Long>): Map<Long, Double> {
        if (targetIds.isEmpty()) return getOpeningPurchRatesMap(context, items)
        items.forEach { itm ->
            if (itm.id in targetIds) {
                val meta = getItemMeta(context, itm.id)
                if (meta.openingPurchRate == null && itm.purchRate > 0.0 && !itm.purchRate.isNaN() && !itm.purchRate.isInfinite()) {
                    setItemMeta(context, itm.id, meta.copy(openingPurchRate = itm.purchRate))
                }
            }
        }
        return getOpeningPurchRatesMap(context, items)
    }

    fun resetOpeningPurchRatesForItems(context: Context, items: List<ItemEntity>) {
        items.forEach { itm ->
            val meta = getItemMeta(context, itm.id)
            val newOp = itm.purchRate.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() }
            if (meta.openingPurchRate != newOp) {
                setItemMeta(context, itm.id, meta.copy(openingPurchRate = newOp))
            }
        }
    }

    fun currencySymbol(context: Context): String {
        val cached = cachedCurrencySymbol.trim()
        return if (cached.isNotEmpty()) cached else getGeneralSettings(context).businessCurrency.ifBlank { "₹" }
    }

    fun getGeneralSettings(context: Context): GeneralSettings {
        val raw = prefs(context).getString(KEY_GENERAL_SETTINGS, "") ?: ""
        val parsed = if (raw.isBlank()) GeneralSettings() else try {
            val g = metaGson.fromJson(raw, GeneralSettings::class.java) ?: GeneralSettings()
            @Suppress("USELESS_ELVIS")
            g.copy(
                appLanguage = (g.appLanguage ?: "").ifBlank { "English" },
                businessCurrency = (g.businessCurrency ?: "").ifBlank { "₹" },
                decimalPlaces = g.decimalPlaces.coerceIn(0, 4),
                dateFormat = (g.dateFormat ?: "").ifBlank { "dd/MM/yyyy" },
                appTheme = (g.appTheme ?: "").ifBlank { "Trending" }
            )
        } catch (_: Exception) {
            GeneralSettings()
        }
        cachedCurrencySymbol = parsed.businessCurrency.ifBlank { "₹" }
        cachedDecimalPlaces = parsed.decimalPlaces.coerceIn(0, 4)
        cachedDateFormat = parsed.dateFormat.ifBlank { "dd/MM/yyyy" }
        return parsed
    }

    fun setGeneralSettings(context: Context, settings: GeneralSettings) {
        val clean = settings.copy(
            businessCurrency = settings.businessCurrency.ifBlank { "₹" },
            decimalPlaces = settings.decimalPlaces.coerceIn(0, 4),
            dateFormat = settings.dateFormat.ifBlank { "dd/MM/yyyy" }
        )
        cachedCurrencySymbol = clean.businessCurrency
        cachedDecimalPlaces = clean.decimalPlaces
        cachedDateFormat = clean.dateFormat
        prefs(context).edit().putString(KEY_GENERAL_SETTINGS, metaGson.toJson(clean)).apply()
    }

    fun getTransactionSettings(context: Context): TransactionSettings {
        val raw = prefs(context).getString(KEY_TRANSACTION_SETTINGS, "") ?: ""
        if (raw.isBlank()) return TransactionSettings()
        return try {
            val t = metaGson.fromJson(raw, TransactionSettings::class.java) ?: TransactionSettings()
            @Suppress("USELESS_ELVIS")
            t.copy(
                countLabel = (t.countLabel ?: "").ifBlank { "Count" },
                roundOffMethod = (t.roundOffMethod ?: "").ifBlank { "Nearest" },
                roundOffTo = t.roundOffTo.coerceAtLeast(1),
                shareTxnAs = (t.shareTxnAs ?: "").ifBlank { "Share as PDF" },
                defaultPaymentTermsDays = t.defaultPaymentTermsDays.coerceAtLeast(0),
                termsText = t.termsText ?: "Goods once sold will not be taken back.\nAll disputes subject to local jurisdiction.",
                additionalField1Label = (t.additionalField1Label ?: "").ifBlank { "Broker Name" },
                additionalField2Label = (t.additionalField2Label ?: "").ifBlank { "Salesman" },
                additionalChargeLabel = (t.additionalChargeLabel ?: "").ifBlank { "Packing / Freight" }
            )
        } catch (_: Exception) {
            TransactionSettings()
        }
    }

    fun setTransactionSettings(context: Context, settings: TransactionSettings) {
        prefs(context).edit().putString(KEY_TRANSACTION_SETTINGS, metaGson.toJson(settings)).apply()
    }

    fun getFirmPrefixes(context: Context, firmId: Long): FirmPrefixes {
        val raw = prefs(context).getString("firm_prefixes_$firmId", "") ?: ""
        if (raw.isBlank()) return FirmPrefixes()
        return try {
            val p = metaGson.fromJson(raw, FirmPrefixes::class.java) ?: FirmPrefixes()
            @Suppress("USELESS_ELVIS")
            p.copy(
                saleInvoice = p.saleInvoice ?: "",
                creditNote = p.creditNote ?: "",
                saleOrder = p.saleOrder ?: "",
                purchaseOrder = p.purchaseOrder ?: "",
                estimate = p.estimate ?: "",
                deliveryChallan = p.deliveryChallan ?: "",
                paymentIn = p.paymentIn ?: "",
                saleFa = p.saleFa ?: "",
                proformaInvoice = p.proformaInvoice ?: "",
                purchase = p.purchase ?: "",
                debitNote = p.debitNote ?: "",
                paymentOut = p.paymentOut ?: ""
            )
        } catch (_: Exception) {
            FirmPrefixes()
        }
    }

    fun setFirmPrefixes(context: Context, firmId: Long, prefixes: FirmPrefixes) {
        prefs(context).edit().putString("firm_prefixes_$firmId", metaGson.toJson(prefixes)).apply()
    }

    fun getTaxGstSettings(context: Context): TaxGstSettings {
        val raw = prefs(context).getString(KEY_TAX_GST_SETTINGS, "") ?: ""
        if (raw.isBlank()) return TaxGstSettings()
        return try {
            val parsed = metaGson.fromJson(raw, TaxGstSettings::class.java) ?: TaxGstSettings()
            @Suppress("USELESS_ELVIS")
            val rawSlabs = parsed.taxSlabs ?: emptyList()
            val cleanSlabs = rawSlabs.filter { it.isFinite() && it in 0.0..100.0 }.distinct().sorted()
                .ifEmpty { listOf(0.0, 5.0, 12.0, 18.0, 28.0) }
            parsed.copy(
                taxSlabs = cleanSlabs,
                tcsDefaultPct = if (parsed.tcsDefaultPct.isFinite()) parsed.tcsDefaultPct.coerceIn(0.0, 50.0) else 0.0,
                tdsDefaultPct = if (parsed.tdsDefaultPct.isFinite()) parsed.tdsDefaultPct.coerceIn(0.0, 50.0) else 0.0
            )
        } catch (_: Exception) {
            TaxGstSettings()
        }
    }

    fun setTaxGstSettings(context: Context, settings: TaxGstSettings) {
        val cleanSlabs = settings.taxSlabs.filter { it >= 0.0 && it <= 100.0 }.distinct().sorted()
            .ifEmpty { listOf(0.0, 5.0, 12.0, 18.0, 28.0) }
        val clean = settings.copy(
            taxSlabs = cleanSlabs,
            tcsDefaultPct = settings.tcsDefaultPct.coerceIn(0.0, 50.0),
            tdsDefaultPct = settings.tdsDefaultPct.coerceIn(0.0, 50.0)
        )
        prefs(context).edit().putString(KEY_TAX_GST_SETTINGS, metaGson.toJson(clean)).apply()
    }

    fun addTaxSlab(context: Context, rawSlab: Double): TaxGstSettings {
        val clean = kotlin.math.round(rawSlab * 100.0) / 100.0
        val cur = getTaxGstSettings(context)
        if (clean in 0.0..100.0) {
            val next = cur.copy(taxSlabs = (cur.taxSlabs + clean).distinct().sorted())
            setTaxGstSettings(context, next)
            return next
        }
        return cur
    }

    fun getItemSettings(context: Context): ItemSettings {
        val raw = prefs(context).getString(KEY_ITEM_SETTINGS, "") ?: ""
        val parsed = if (raw.isBlank()) ItemSettings() else try {
            val s = metaGson.fromJson(raw, ItemSettings::class.java) ?: ItemSettings()
            @Suppress("USELESS_ELVIS")
            s.copy(
                itemType = (s.itemType ?: "").ifBlank { "Products and Services" },
                defaultUnit = (s.defaultUnit ?: "").trim().ifBlank { "Box" },
                qtyDecimalPlaces = s.qtyDecimalPlaces.coerceIn(0, 4),
                customField1Label = (s.customField1Label ?: "").trim().ifBlank { "Brand" },
                customField2Label = (s.customField2Label ?: "").trim().ifBlank { "Material" },
                descriptionLabel = (s.descriptionLabel ?: "").trim().ifBlank { "Description" }
            )
        } catch (_: Exception) {
            ItemSettings()
        }
        cachedQtyDecimalPlaces = parsed.qtyDecimalPlaces.coerceIn(0, 4)
        return parsed.copy(qtyDecimalPlaces = cachedQtyDecimalPlaces)
    }

    fun setItemSettings(context: Context, settings: ItemSettings) {
        val clean = settings.copy(
            qtyDecimalPlaces = settings.qtyDecimalPlaces.coerceIn(0, 4),
            defaultUnit = settings.defaultUnit.trim().ifBlank { "Box" },
            descriptionLabel = settings.descriptionLabel.trim().ifBlank { "Description" },
            customField1Label = settings.customField1Label.trim().ifBlank { "Brand" },
            customField2Label = settings.customField2Label.trim().ifBlank { "Material" }
        )
        cachedQtyDecimalPlaces = clean.qtyDecimalPlaces
        prefs(context).edit().putString(KEY_ITEM_SETTINGS, metaGson.toJson(clean)).apply()
    }

    fun getPartySettings(context: Context): PartySettings {
        val raw = prefs(context).getString(KEY_PARTY_SETTINGS, "") ?: ""
        if (raw.isBlank()) return PartySettings()
        return try {
            val p = metaGson.fromJson(raw, PartySettings::class.java) ?: PartySettings()
            @Suppress("USELESS_ELVIS")
            p.copy(
                field1Label = (p.field1Label ?: "").trim().ifBlank { "Aadhaar Number" },
                field2Label = (p.field2Label ?: "").trim().ifBlank { "PAN Number" },
                field3Label = (p.field3Label ?: "").trim().ifBlank { "Additional Field 3" },
                dateFieldLabel = (p.dateFieldLabel ?: "").trim().ifBlank { "Date Field" },
                loyaltyPointsPer100 = if (p.loyaltyPointsPer100.isNaN() || p.loyaltyPointsPer100 < 0.0) 1.0 else p.loyaltyPointsPer100
            )
        } catch (_: Exception) {
            PartySettings()
        }
    }

    fun setPartySettings(context: Context, settings: PartySettings) {
        val clean = settings.copy(
            field1Label = settings.field1Label.trim().ifBlank { "Aadhaar Number" },
            field2Label = settings.field2Label.trim().ifBlank { "PAN Number" },
            field3Label = settings.field3Label.trim().ifBlank { "Additional Field 3" },
            dateFieldLabel = settings.dateFieldLabel.trim().ifBlank { "Date Field" },
            loyaltyPointsPer100 = settings.loyaltyPointsPer100.coerceIn(0.0, 100.0)
        )
        prefs(context).edit().putString(KEY_PARTY_SETTINGS, metaGson.toJson(clean)).apply()
    }

    fun getTrashEntries(context: Context, firmId: Long): List<TrashEntry> {
        val raw = prefs(context).getString("$KEY_TRASH_PREFIX$firmId", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<TrashEntry>>() {}.type
            metaGson.fromJson<List<TrashEntry>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addTrashEntry(context: Context, entry: TrashEntry) {
        val cur = getTrashEntries(context, entry.firmId).toMutableList()
        cur.removeAll { it.id == entry.id && it.kind == entry.kind }
        cur.add(0, entry)
        val trimmed = cur.take(100)
        prefs(context).edit().putString("$KEY_TRASH_PREFIX${entry.firmId}", metaGson.toJson(trimmed)).apply()
    }

    fun removeTrashEntry(context: Context, firmId: Long, entryId: Long, kind: String) {
        val cur = getTrashEntries(context, firmId).filterNot { it.id == entryId && it.kind == kind }
        setTrashEntries(context, firmId, cur)
    }

    fun setTrashEntries(context: Context, firmId: Long, entries: List<TrashEntry>) {
        val trimmed = entries.take(100)
        if (trimmed.isEmpty()) prefs(context).edit().remove("$KEY_TRASH_PREFIX$firmId").apply()
        else prefs(context).edit().putString("$KEY_TRASH_PREFIX$firmId", metaGson.toJson(trimmed)).apply()
    }

    fun getRateCardHiddenItemIds(context: Context, firmId: Long): Set<Long> {
        val raw = prefs(context).getString("$KEY_RC_HIDDEN_PREFIX$firmId", "") ?: ""
        if (raw.isBlank()) return emptySet()
        return raw.split(",").mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    fun setRateCardItemHidden(context: Context, firmId: Long, itemId: Long, hidden: Boolean) {
        val cur = getRateCardHiddenItemIds(context, firmId).toMutableSet()
        if (hidden) cur.add(itemId) else cur.remove(itemId)
        prefs(context).edit().putString("$KEY_RC_HIDDEN_PREFIX$firmId", cur.joinToString(",")).apply()
    }

    fun setRateCardHiddenItemIds(context: Context, firmId: Long, ids: Set<Long>) {
        if (ids.isEmpty()) {
            prefs(context).edit().remove("$KEY_RC_HIDDEN_PREFIX$firmId").apply()
        } else {
            prefs(context).edit().putString("$KEY_RC_HIDDEN_PREFIX$firmId", ids.joinToString(",")).apply()
        }
    }

    fun clearRateCardHiddenItems(context: Context, firmId: Long) {
        prefs(context).edit().remove("$KEY_RC_HIDDEN_PREFIX$firmId").apply()
    }

    // --- Date-Lock / Closed FY Backdated Entry Guard (per-firm, yyyy-MM-dd) ---
    fun getFirmLockDate(context: Context, firmId: Long): String =
        prefs(context).getString("$KEY_LOCK_DATE_PREFIX$firmId", "")?.trim() ?: ""

    fun setFirmLockDate(context: Context, firmId: Long, lockDateIso: String) {
        val clean = lockDateIso.trim()
        if (clean.isBlank()) {
            prefs(context).edit().remove("$KEY_LOCK_DATE_PREFIX$firmId").apply()
        } else {
            prefs(context).edit().putString("$KEY_LOCK_DATE_PREFIX$firmId", clean).apply()
        }
    }

    fun isDateLocked(context: Context, firmId: Long, dateIso: String): Boolean {
        val lock = getFirmLockDate(context, firmId)
        val dt = dateIso.trim()
        return lock.length == 10 && dt.length >= 10 && dt.take(10) <= lock
    }

    // --- Bank / Cash Reconciliation Status (per-firm cleared Txn IDs) ---
    fun getReconciledTxnIds(context: Context, firmId: Long): Set<Long> {
        val raw = prefs(context).getString("$KEY_RECONCILED_TXNS_PREFIX$firmId", "") ?: ""
        if (raw.isBlank()) return emptySet()
        return raw.split(",").mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    fun setReconciledTxnIds(context: Context, firmId: Long, ids: Set<Long>) {
        if (ids.isEmpty()) {
            prefs(context).edit().remove("$KEY_RECONCILED_TXNS_PREFIX$firmId").apply()
        } else {
            prefs(context).edit().putString("$KEY_RECONCILED_TXNS_PREFIX$firmId", ids.joinToString(",")).apply()
        }
    }

    fun toggleTxnReconciled(context: Context, firmId: Long, txnId: Long): Boolean {
        val cur = getReconciledTxnIds(context, firmId).toMutableSet()
        val nowCleared = if (txnId in cur) {
            cur.remove(txnId)
            false
        } else {
            cur.add(txnId)
            true
        }
        setReconciledTxnIds(context, firmId, cur)
        return nowCleared
    }

    // --- Audit Trail (Per-Firm Edit / Delete / Restore History Log) ---
    private const val KEY_AUDIT_LOG_PREFIX = "audit_log_firm_"

    fun getAuditLogs(context: Context, firmId: Long): List<AuditLogEntry> {
        val raw = prefs(context).getString("$KEY_AUDIT_LOG_PREFIX$firmId", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<AuditLogEntry>>() {}.type
            com.google.gson.Gson().fromJson<List<AuditLogEntry>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordAuditLog(
        context: Context,
        firmId: Long,
        action: String,
        txnType: String,
        invNo: String,
        partyName: String,
        oldTotal: Double,
        newTotal: Double,
        summary: String = ""
    ) {
        try {
            val ts = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
            val entry = AuditLogEntry(
                timestamp = ts,
                action = action,
                txnType = txnType,
                invNo = invNo,
                partyName = partyName,
                oldTotal = oldTotal,
                newTotal = newTotal,
                summary = summary
            )
            val list = getAuditLogs(context, firmId).toMutableList()
            list.add(0, entry)
            val capped = if (list.size > 400) list.take(400) else list
            prefs(context).edit().putString("$KEY_AUDIT_LOG_PREFIX$firmId", com.google.gson.Gson().toJson(capped)).apply()
        } catch (_: Exception) {}
    }

    fun setAuditLogs(context: Context, firmId: Long, entries: List<AuditLogEntry>) {
        if (entries.isEmpty()) {
            prefs(context).edit().remove("$KEY_AUDIT_LOG_PREFIX$firmId").apply()
        } else {
            prefs(context).edit().putString("$KEY_AUDIT_LOG_PREFIX$firmId", metaGson.toJson(entries.take(400))).apply()
        }
    }

    fun clearAuditLogs(context: Context, firmId: Long) {
        prefs(context).edit().remove("$KEY_AUDIT_LOG_PREFIX$firmId").apply()
    }

    fun removeReconciledTxnId(context: Context, firmId: Long, txnId: Long) {
        val cur = getReconciledTxnIds(context, firmId)
        if (txnId in cur) {
            setReconciledTxnIds(context, firmId, cur - txnId)
        }
    }

    // --- Opening Balance Adjustment Audit Log (per-firm) ---
    fun getOpeningAuditLog(context: Context, firmId: Long): List<OpeningAuditEntry> {
        val raw = prefs(context).getString("$KEY_OPENING_AUDIT_PREFIX$firmId", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<List<OpeningAuditEntry>>() {}.type
            metaGson.fromJson<List<OpeningAuditEntry>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun setOpeningAuditLog(context: Context, firmId: Long, entries: List<OpeningAuditEntry>) {
        if (entries.isEmpty()) {
            prefs(context).edit().remove("$KEY_OPENING_AUDIT_PREFIX$firmId").apply()
        } else {
            prefs(context).edit().putString("$KEY_OPENING_AUDIT_PREFIX$firmId", metaGson.toJson(entries.take(200))).apply()
        }
    }

    fun addOpeningAuditEntry(context: Context, entry: OpeningAuditEntry) {
        val cur = getOpeningAuditLog(context, entry.firmId).toMutableList()
        cur.removeAll { it.id == entry.id }
        cur.add(0, entry)
        setOpeningAuditLog(context, entry.firmId, cur.take(200))
    }

    fun clearOpeningAuditLog(context: Context, firmId: Long) {
        prefs(context).edit().remove("$KEY_OPENING_AUDIT_PREFIX$firmId").apply()
    }

    fun clearTrash(context: Context, firmId: Long) {
        prefs(context).edit().remove("$KEY_TRASH_PREFIX$firmId").apply()
    }

    fun clearFirmPrefs(context: Context, firmId: Long) {
        prefs(context).edit()
            .remove("printing_bank_$firmId")
            .remove("firm_logo_$firmId")
            .remove("firm_sign_$firmId")
            .remove("firm_active_fy_$firmId")
            .remove("firm_prefixes_$firmId")
            .remove("$KEY_TRASH_PREFIX$firmId")
            .remove("$KEY_RC_HIDDEN_PREFIX$firmId")
            .remove("$KEY_LOCK_DATE_PREFIX$firmId")
            .remove("$KEY_RECONCILED_TXNS_PREFIX$firmId")
            .remove("$KEY_OPENING_AUDIT_PREFIX$firmId")
            .remove("$KEY_AUDIT_LOG_PREFIX$firmId")
            .apply()
    }
}

@Composable
fun PinLockScreen(
    expectedPin: String,
    onUnlocked: () -> Unit,
    allowStaffPin: Boolean = false,
    showBiometricButton: Boolean = false,
    onBiometricClick: (() -> Unit)? = null,
    onUnlockedRole: ((AccessRole) -> Unit)? = null
) {
    val context = LocalContext.current
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var lockoutSec by remember { mutableStateOf(AppPrefs.getPinLockoutRemainingSeconds(context)) }

    LaunchedEffect(lockoutSec) {
        if (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = AppPrefs.getPinLockoutRemainingSeconds(context)
            if (lockoutSec == 0L) errorMsg = ""
        }
    }

    fun pushDigit(d: String) {
        if (lockoutSec > 0L) return
        if (entered.length < 4) {
            val next = entered + d
            entered = next
            errorMsg = ""
            if (next.length == 4) {
                // Check Staff PIN first (if enabled) so entering Staff PIN does not count as a failed Owner attempt
                if (allowStaffPin && StaffModePrefs.hasStaffPin(context) && StaffModePrefs.verifyStaffPin(context, next)) {
                    if (onUnlockedRole != null) onUnlockedRole(AccessRole.STAFF) else onUnlocked()
                    return
                }
                val res = AppPrefs.verifyPinWithLockout(context, next, expectedPin)
                if (res.ok) {
                    if (onUnlockedRole != null) onUnlockedRole(AccessRole.OWNER) else onUnlocked()
                } else {
                    entered = ""
                    lockoutSec = res.remainingLockoutSeconds
                    errorMsg = if (res.remainingLockoutSeconds > 0L) {
                        "Bahut galat tries (${res.failedAttempts}). ${res.remainingLockoutSeconds}s baad try karein."
                    } else {
                        "Galat PIN, dobara try karein (${res.failedAttempts}/5)"
                    }
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = BgLight) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(64.dp).clip(CircleShape).background(BrandBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Salab Accounting Locked", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextDark)
            Text("4-digit PIN enter karein", fontSize = 13.sp, color = TextMuted)
            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { idx ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (idx < entered.length) BrandBlue else Color.LightGray)
                    )
                }
            }

            if (lockoutSec > 0L) {
                Spacer(Modifier.height(10.dp))
                Text("Locked: ${lockoutSec}s baad dobara try karein", color = SaleRed, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            } else if (errorMsg.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(errorMsg, color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(28.dp))

            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9")
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { digit ->
                            Button(
                                onClick = { pushDigit(digit) },
                                enabled = lockoutSec == 0L,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = TextDark),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                                modifier = Modifier.size(68.dp)
                            ) {
                                Text(digit, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showBiometricButton && onBiometricClick != null) {
                        IconButton(
                            onClick = onBiometricClick,
                            enabled = lockoutSec == 0L,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = "Fingerprint Unlock", tint = BrandBlue, modifier = Modifier.size(34.dp))
                        }
                    } else {
                        Spacer(Modifier.size(68.dp))
                    }
                    Button(
                        onClick = { pushDigit("0") },
                        enabled = lockoutSec == 0L,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = TextDark),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                        modifier = Modifier.size(68.dp)
                    ) {
                        Text("0", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
                        modifier = Modifier.size(68.dp)
                    ) {
                        Icon(Icons.Default.Backspace, contentDescription = "Delete", tint = BrandBlue)
                    }
                }
            }
        }
    }
}

@Composable
fun AppPinSettingsDialog(
    currentPin: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val hasExisting = currentPin.isNotBlank()
    var currentInput by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf("") }
    var lockoutSec by remember { mutableStateOf(AppPrefs.getPinLockoutRemainingSeconds(context)) }

    LaunchedEffect(lockoutSec) {
        if (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = AppPrefs.getPinLockoutRemainingSeconds(context)
            if (lockoutSec == 0L) errMsg = ""
        }
    }

    fun checkExistingPin(): Boolean {
        if (!hasExisting) return true
        if (currentInput.length != 4) {
            errMsg = "Pehle current 4-digit PIN dalein"
            return false
        }
        val res = AppPrefs.verifyPinWithLockout(context, currentInput, currentPin)
        if (res.ok) return true
        currentInput = ""
        lockoutSec = res.remainingLockoutSeconds
        errMsg = if (res.remainingLockoutSeconds > 0L) {
            "Locked: ${res.remainingLockoutSeconds}s baad try karein"
        } else {
            "Current PIN galat hai (${res.failedAttempts}/5)"
        }
        return false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Lock (4-Digit PIN)", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (hasExisting) "PIN Lock abhi ON hai (salted PBKDF2 protected)." else "PIN Lock abhi OFF hai.",
                    fontSize = 12.sp,
                    color = if (hasExisting) SuccessGreen else TextMuted
                )
                if (hasExisting) {
                    OutlinedTextField(
                        value = currentInput,
                        onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) { currentInput = it; errMsg = "" } },
                        enabled = lockoutSec == 0L,
                        label = { Text("Current 4-Digit PIN *") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) { newPin = it; errMsg = "" } },
                    enabled = lockoutSec == 0L,
                    label = { Text("New 4-Digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) { confirmPin = it; errMsg = "" } },
                    enabled = lockoutSec == 0L,
                    label = { Text("Confirm 4-Digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (lockoutSec > 0L) {
                    Text("Locked: ${lockoutSec}s baad try karein", color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                } else if (errMsg.isNotBlank()) {
                    Text(errMsg, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasExisting) {
                    OutlinedButton(
                        enabled = lockoutSec == 0L,
                        onClick = {
                            if (checkExistingPin()) {
                                AppPrefs.setPin(context, "")
                                Toast.makeText(context, "PIN Lock Disabled", Toast.LENGTH_SHORT).show()
                                onSaved("")
                            }
                        }
                    ) { Text("Disable", color = SaleRed) }
                }
                Button(
                    enabled = lockoutSec == 0L,
                    onClick = {
                        if (!checkExistingPin()) return@Button
                        if (AccountingEngine.isValidFourDigitPin(newPin) && newPin == confirmPin) {
                            AppPrefs.setPin(context, newPin)
                            val savedToken = AppPrefs.getPin(context)
                            Toast.makeText(context, "PIN Lock Saved!", Toast.LENGTH_SHORT).show()
                            onSaved(savedToken)
                        } else {
                            errMsg = "Naye 4 digits match hone chahiye"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) { Text("Save PIN") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}


@Composable
fun PinVerifyDialog(
    expectedPin: String,
    actionLabel: String = "Edit / Delete",
    onVerified: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var lockoutSec by remember { mutableStateOf(AppPrefs.getPinLockoutRemainingSeconds(context)) }

    LaunchedEffect(lockoutSec) {
        if (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = AppPrefs.getPinLockoutRemainingSeconds(context)
            if (lockoutSec == 0L) err = ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter 4-Digit PIN", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$actionLabel ke liye passcode enter karein.", fontSize = 12.5.sp, color = TextMuted)
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) { input = it; err = "" } },
                    enabled = lockoutSec == 0L,
                    label = { Text("4-Digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (lockoutSec > 0L) {
                    Text("Locked: ${lockoutSec}s baad dobara try karein", color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                } else if (err.isNotBlank()) {
                    Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = lockoutSec == 0L,
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val res = AppPrefs.verifyPinWithLockout(context, input, expectedPin)
                    if (res.ok) {
                        onVerified()
                    } else {
                        input = ""
                        lockoutSec = res.remainingLockoutSeconds
                        err = if (res.remainingLockoutSeconds > 0L) {
                            "Bahut galat tries (${res.failedAttempts}). ${res.remainingLockoutSeconds}s baad try karein."
                        } else {
                            "Galat PIN (${res.failedAttempts}/5)"
                        }
                    }
                }
            ) { Text("Verify") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
