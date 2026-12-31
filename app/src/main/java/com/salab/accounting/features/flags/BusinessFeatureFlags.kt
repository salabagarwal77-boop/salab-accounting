package com.salab.accounting.features.flags

import android.content.Context
import com.salab.accounting.features.attachments.AttachmentPrefs
import com.salab.accounting.features.barcode.ReorderPrefs
import com.salab.accounting.features.importcsv.CsvImportPrefs
import com.salab.accounting.features.gstportal.GstPortalPrefs
import com.salab.accounting.features.tracking.TrackingPrefs
import com.salab.accounting.features.fieldops.FieldOpsPrefs
import com.salab.accounting.features.projects.ProjectAndRentalPrefs
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.CreditGuardMode
import com.salab.accounting.features.pos.PosPrefs
import com.salab.accounting.features.thermalprint.ThermalPrintPrefs
import com.salab.accounting.features.drivebackup.DriveBackupPrefs
import com.salab.accounting.features.security.StaffModePrefs
import com.salab.accounting.features.upi.UpiQrPrefs
import com.salab.accounting.features.whatsapp.WhatsAppPrefs
import com.salab.accounting.ui.AppPrefs

enum class FeaturePreset(
    val id: String,
    val label: String,
    val shortDesc: String
) {
    WHOLESALE("wholesale", "Wholesale", "Variants, Bilty, Free Qty, GST"),
    RETAIL("retail", "Retail", "Fast Billing, MRP, Stock, Loyalty"),
    FACTORY("factory", "Factory / BOM", "Manufacturing, Godown, Costing"),
    SERVICE("service", "Service", "Estimates, Proforma, Clean UI"),
    ALL("all", "All ON", "Sabhi live features ON"),
    CUSTOM("custom", "Custom", "Aapka apna mix")
}

enum class FeatureCategory(
    val id: String,
    val title: String,
    val subtitle: String
) {
    BILLING("billing", "Billing & Payments", "POS, UPI QR, reminders, payment linking"),
    INVENTORY("inventory", "Inventory & Tracking", "Items, stock, units, MRP, expiry & IMEI"),
    MFG("mfg", "Manufacturing & Job-Work", "BOM formulas, production & karigar tracking"),
    WHOLESALE("wholesale", "Wholesale & Sales Docs", "Orders, challan, bilty, free qty & charges"),
    FINANCE("finance", "Cash, Assets & Tax", "GST, HSN, TDS/TCS, assets, projects & rental"),
    PRINT_SEC("print_sec", "Print, Backup & Security", "Thermal print, Drive backup & staff mode")
}

data class FeatureToggleSpec(
    val id: String,
    val title: String,
    val description: String,
    val category: FeatureCategory,
    val isAvailableNow: Boolean = true,
    val targetPhase: String = "",
    val settingsSection: String? = null,
    val requiresItemModule: Boolean = false
)

object BusinessFeatureFlags {

    private const val PREF_NAME = "salab_feature_hub_prefs"
    private const val KEY_ACTIVE_PRESET = "active_preset_id"

    val ALL_FEATURES: List<FeatureToggleSpec> = listOf(
        // ---------- BILLING & PAYMENTS ----------
        FeatureToggleSpec(
            id = "link_payments",
            title = "Bill-by-Bill Payment Link",
            description = "Payment-In/Out ko specific bills se adjust karein",
            category = FeatureCategory.BILLING,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "loyalty_points",
            title = "Customer Loyalty Points",
            description = "Repeat buyers ke liye purchase points balance",
            category = FeatureCategory.BILLING,
            settingsSection = "party"
        ),
        FeatureToggleSpec(
            id = "show_profit_sale",
            title = "Show Profit on Sale Bill",
            description = "Bill banate waqt estimated margin dikhaye",
            category = FeatureCategory.BILLING,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "upi_qr_invoice",
            title = "UPI Dynamic QR on Invoice",
            description = "Exact bill amount wala offline QR print karein",
            category = FeatureCategory.BILLING,
            settingsSection = "invoice_print"
        ),
        FeatureToggleSpec(
            id = "whatsapp_reminders",
            title = "WhatsApp Bill & Reminders",
            description = "1-tap Hindi/Hinglish/English due message",
            category = FeatureCategory.BILLING,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "quick_pos",
            title = "Quick Retail POS Mode",
            description = "10-sec single-screen cash/UPI counter bill",
            category = FeatureCategory.BILLING,
            settingsSection = "transaction"
        ),

        // ---------- INVENTORY & TRACKING ----------
        FeatureToggleSpec(
            id = "enable_items",
            title = "Items & Inventory Module",
            description = "Items tab, catalog aur stock screens ON/OFF",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item"
        ),
        FeatureToggleSpec(
            id = "stock_maintenance",
            title = "Stock Quantity Tracking",
            description = "Har bill par auto stock plus/minus karein",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "enable_units",
            title = "Item Units (Box / Dzn / Pcs)",
            description = "Items par unit selection aur print dikhaye",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "enable_categories",
            title = "Categories & Range Groups",
            description = "Rate range groups aur category filter chip",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "wholesale_price",
            title = "Wholesale Rate Support",
            description = "Retail ke saath alag wholesale rate column",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "party_wise_rate",
            title = "Party-Wise Item Rate",
            description = "Alag parties ke liye custom sale rate yaad rakhe",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "item_mrp_field",
            title = "MRP Field on Items",
            description = "Retail items aur bills par MRP dikhaye",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "item_batch_field",
            title = "Batch Field on Items",
            description = "Lot ya batch number save karne ka field",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "item_packing_field",
            title = "Packing Label Field",
            description = "Box / Poly loose packing tag rate card ke liye",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "godown_mgmt",
            title = "Multi-Godown & Transfers",
            description = "Alag stores/godowns me stock track karein",
            category = FeatureCategory.INVENTORY,
            settingsSection = "general",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "barcode_toggle",
            title = "Barcode Scan & Sticker Labels",
            description = "Camera scan, HID gun & sticker label PDF",
            category = FeatureCategory.INVENTORY,
            settingsSection = "transaction",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "auto_reorder",
            title = "Low-Stock Alert & Auto Reorder",
            description = "Supplier-wise low stock list & 1-tap PO",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "batch_expiry_alerts",
            title = "Batch & Expiry Alerts (30/60/90d)",
            description = "Medical aur FMCG ke liye expiry warning",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "serial_imei",
            title = "Serial / IMEI & Warranty",
            description = "Mobile/electronics piece-wise serial tracking",
            category = FeatureCategory.INVENTORY,
            settingsSection = "item",
            requiresItemModule = true
        ),

        // ---------- MANUFACTURING & JOB-WORK ----------
        FeatureToggleSpec(
            id = "manufacturing",
            title = "BOM & Manufacturing",
            description = "Formula costing, production batches aur slips",
            category = FeatureCategory.MFG,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "mfg_yield_scrap",
            title = "Wastage, Scrap & By-Products",
            description = "Yield %, scrap & by-product recovery credit",
            category = FeatureCategory.MFG,
            settingsSection = "item",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "job_work_karigar",
            title = "Job-Work / Karigar Challan",
            description = "Issue-receive balance, mazdoori & ITC-04",
            category = FeatureCategory.MFG,
            settingsSection = "item",
            requiresItemModule = true
        ),

        // ---------- WHOLESALE & SALES DOCS ----------
        FeatureToggleSpec(
            id = "estimate_quote",
            title = "Estimate / Quotation",
            description = "Kachha estimate aur quotation vouchers",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "proforma_invoice",
            title = "Proforma Invoice",
            description = "Advance order ke liye proforma bills",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "sale_purch_order",
            title = "Sale & Purchase Orders",
            description = "Order bookings ko 1-tap bill me badlein",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "delivery_challan",
            title = "Delivery Challan",
            description = "Bina bill ke maal dispatch/challan voucher",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "free_item_qty",
            title = "Scheme / Free Quantity (10+1)",
            description = "Paid qty ke saath free piece tracking",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction",
            requiresItemModule = true
        ),
        FeatureToggleSpec(
            id = "transport_details",
            title = "Transport / Bilty / LR Fields",
            description = "Transporter, vehicle no., bilty aur nag details",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "additional_charges",
            title = "Extra Charges (Freight / Packing)",
            description = "Bill par bhada, packing aur forwarding lines",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "eway_bill_no",
            title = "e-Way Bill Number Field",
            description = "Bill header aur PDF par e-Way Bill No. show",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "party_grouping",
            title = "Party Groups / Areas",
            description = "Wholesale parties ko group/route wise filter",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "party"
        ),
        FeatureToggleSpec(
            id = "route_salesman_beat",
            title = "Routes, Salesman & Beat Sync",
            description = "Collection sheet PDF & offline beat orders",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "party"
        ),
        FeatureToggleSpec(
            id = "shipping_addr",
            title = "Separate Shipping Address",
            description = "Billing se alag delivery address print karein",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "party"
        ),
        FeatureToggleSpec(
            id = "photo_attachments",
            title = "Bilty & Bill Photo Attach",
            description = "LR/purchase bill photo entry ke saath save",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "credit_limit_guard",
            title = "Credit Limit & Overdue Guard",
            description = "Limit ya overdue din cross hone par alert / PIN lock",
            category = FeatureCategory.WHOLESALE,
            settingsSection = "transaction"
        ),
        FeatureToggleSpec(
            id = "recurring_bills",
            title = "Recurring / Repeat Bills",
            description = "Monthly / weekly auto-repeat bill templates",
            category = FeatureCategory.BILLING,
            settingsSection = "transaction"
        ),

        // ---------- CASH, ASSETS & TAX ----------
        FeatureToggleSpec(
            id = "gst_enabled",
            title = "GST Tax Calculation",
            description = "CGST/SGST/IGST slabs aur GST reports",
            category = FeatureCategory.FINANCE,
            settingsSection = "taxes_gst"
        ),
        FeatureToggleSpec(
            id = "hsn_sac",
            title = "HSN / SAC Codes",
            description = "Invoice aur HSN summary me code column",
            category = FeatureCategory.FINANCE,
            settingsSection = "taxes_gst"
        ),
        FeatureToggleSpec(
            id = "gst_portal_json",
            title = "GST Portal JSON (GSTR-1 / e-Way / e-Inv)",
            description = "Offline GSTN/NIC JSON exports & TDS/RCM hub",
            category = FeatureCategory.FINANCE,
            settingsSection = "taxes_gst"
        ),
        FeatureToggleSpec(
            id = "tds_enabled",
            title = "TDS Deduction Option",
            description = "Contractors/services ke liye TDS setting",
            category = FeatureCategory.FINANCE,
            settingsSection = "taxes_gst"
        ),
        FeatureToggleSpec(
            id = "tcs_enabled",
            title = "TCS Collection Option",
            description = "High-value wholesale ke liye TCS setting",
            category = FeatureCategory.FINANCE,
            settingsSection = "taxes_gst"
        ),
        FeatureToggleSpec(
            id = "fixed_assets",
            title = "Fixed Assets (FA)",
            description = "Machine, gadi aur shop assets khareed/bikri",
            category = FeatureCategory.FINANCE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "other_income",
            title = "Other Income Entries",
            description = "Commission, interest ya rent income voucher",
            category = FeatureCategory.FINANCE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "project_pnl",
            title = "Project / Site / Vehicle P&L",
            description = "Site ya gadi-wise income aur kharcha report",
            category = FeatureCategory.FINANCE,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "rental_ledger",
            title = "Returnable Rental Ledger",
            description = "Tent, shuttering aur jar/cylinder tracking",
            category = FeatureCategory.FINANCE,
            settingsSection = "general"
        ),

        // ---------- PRINT, BACKUP & SECURITY ----------
        FeatureToggleSpec(
            id = "drive_auto_backup",
            title = "Encrypted & Cloud Folder Backup",
            description = "AES-256 encrypted .salabenc & SAF folder sync",
            category = FeatureCategory.PRINT_SEC,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "staff_pin_mode",
            title = "Staff PIN & Hide Profit Mode",
            description = "Staff ko cost, margin, delete aur settings hide",
            category = FeatureCategory.PRINT_SEC,
            settingsSection = "general"
        ),
        FeatureToggleSpec(
            id = "bt_thermal_print",
            title = "Bluetooth Thermal Print (58/80mm)",
            description = "Direct ESC/POS printer se instant bill print",
            category = FeatureCategory.PRINT_SEC,
            settingsSection = "invoice_print"
        ),
        FeatureToggleSpec(
            id = "bulk_csv_import",
            title = "Bulk CSV / Excel Import",
            description = "Parties, Items & Opening Stock 1-tap import",
            category = FeatureCategory.PRINT_SEC,
            settingsSection = "general"
        )
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getActivePreset(context: Context): FeaturePreset {
        val raw = prefs(context).getString(KEY_ACTIVE_PRESET, FeaturePreset.CUSTOM.id)
        return FeaturePreset.values().find { it.id == raw } ?: FeaturePreset.CUSTOM
    }

    private fun setActivePresetInternal(context: Context, preset: FeaturePreset) {
        prefs(context).edit().putString(KEY_ACTIVE_PRESET, preset.id).apply()
    }

    fun isEnabled(context: Context, featureId: String): Boolean {
        val itm = AppPrefs.getItemSettings(context)
        val gen = AppPrefs.getGeneralSettings(context)
        val txn = AppPrefs.getTransactionSettings(context)
        val tax = AppPrefs.getTaxGstSettings(context)
        val pty = AppPrefs.getPartySettings(context)
        return when (featureId) {
            "enable_items" -> itm.enableItem
            "stock_maintenance" -> itm.stockMaintenance
            "enable_units" -> itm.itemUnitsEnabled
            "enable_categories" -> itm.itemCategoryEnabled
            "wholesale_price" -> itm.wholesalePriceEnabled
            "party_wise_rate" -> itm.partyWiseItemRate
            "item_mrp_field" -> itm.showMrpField
            "item_batch_field" -> itm.showBatchField
            "item_packing_field" -> itm.showPackingField
            "manufacturing" -> itm.manufacturingEnabled
            "godown_mgmt" -> gen.godownManagement
            "estimate_quote" -> gen.enableEstimate
            "proforma_invoice" -> gen.enableProformaInvoice
            "sale_purch_order" -> gen.enableSalePurchaseOrder
            "delivery_challan" -> gen.enableDeliveryChallan
            "fixed_assets" -> gen.enableFixedAssets
            "other_income" -> gen.enableOtherIncome
            "free_item_qty" -> txn.freeItemQty
            "transport_details" -> txn.transportationDetailsEnabled
            "additional_charges" -> txn.additionalChargesEnabled
            "eway_bill_no" -> txn.ewayBillNoEnabled
            "barcode_toggle" -> txn.barcodeScanning
            "show_profit_sale" -> txn.showProfitWhileMakingSale
            "link_payments" -> txn.linkPaymentsToInvoices
            "gst_enabled" -> tax.gstEnabled
            "hsn_sac" -> tax.hsnSacEnabled
            "tds_enabled" -> tax.tdsEnabled
            "tcs_enabled" -> tax.tcsEnabled
            "loyalty_points" -> pty.loyaltyPointsEnabled
            "party_grouping" -> pty.partyGroupingEnabled
            "shipping_addr" -> pty.shippingAddressEnabled
            "upi_qr_invoice" -> UpiQrPrefs.isEnabled(context)
            "whatsapp_reminders" -> WhatsAppPrefs.isEnabled(context)
            "photo_attachments" -> AttachmentPrefs.isEnabled(context)
            "drive_auto_backup" -> DriveBackupPrefs.isFeatureEnabled(context)
            "staff_pin_mode" -> StaffModePrefs.isFeatureEnabled(context)
            "credit_limit_guard" -> BillingPackPrefs.getCreditGuardMode(context) != CreditGuardMode.OFF
            "recurring_bills" -> BillingPackPrefs.isRecurringEnabled(context)
            "quick_pos" -> PosPrefs.isEnabled(context)
            "bt_thermal_print" -> ThermalPrintPrefs.isFeatureEnabled(context)
            "auto_reorder" -> ReorderPrefs.isEnabled(context)
            "bulk_csv_import" -> CsvImportPrefs.isEnabled(context)
            "gst_portal_json" -> GstPortalPrefs.isEnabled(context)
            "batch_expiry_alerts" -> TrackingPrefs.isBatchExpiryEnabled(context)
            "serial_imei" -> TrackingPrefs.isSerialImeiEnabled(context)
            "mfg_yield_scrap" -> TrackingPrefs.isMfgYieldEnabled(context)
            "job_work_karigar" -> FieldOpsPrefs.isJobWorkEnabled(context)
            "route_salesman_beat" -> FieldOpsPrefs.isRouteBeatEnabled(context)
            "project_pnl" -> ProjectAndRentalPrefs.isProjectPnlEnabled(context)
            "rental_ledger" -> ProjectAndRentalPrefs.isRentalLedgerEnabled(context)
            else -> false
        }
    }

    fun setEnabled(
        context: Context,
        featureId: String,
        enabled: Boolean,
        markCustom: Boolean = true
    ) {
        when (featureId) {
            "enable_items" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(enableItem = enabled))
            "stock_maintenance" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(stockMaintenance = enabled))
            "enable_units" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(itemUnitsEnabled = enabled))
            "enable_categories" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(itemCategoryEnabled = enabled))
            "wholesale_price" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(wholesalePriceEnabled = enabled))
            "party_wise_rate" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(partyWiseItemRate = enabled))
            "item_mrp_field" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(showMrpField = enabled))
            "item_batch_field" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(showBatchField = enabled))
            "item_packing_field" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(showPackingField = enabled))
            "manufacturing" -> AppPrefs.setItemSettings(context, AppPrefs.getItemSettings(context).copy(manufacturingEnabled = enabled))
            "godown_mgmt" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(godownManagement = enabled))
            "estimate_quote" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableEstimate = enabled))
            "proforma_invoice" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableProformaInvoice = enabled))
            "sale_purch_order" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableSalePurchaseOrder = enabled))
            "delivery_challan" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableDeliveryChallan = enabled))
            "fixed_assets" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableFixedAssets = enabled))
            "other_income" -> AppPrefs.setGeneralSettings(context, AppPrefs.getGeneralSettings(context).copy(enableOtherIncome = enabled))
            "free_item_qty" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(freeItemQty = enabled))
            "transport_details" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(transportationDetailsEnabled = enabled))
            "additional_charges" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(additionalChargesEnabled = enabled))
            "eway_bill_no" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(ewayBillNoEnabled = enabled))
            "barcode_toggle" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(barcodeScanning = enabled))
            "show_profit_sale" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(showProfitWhileMakingSale = enabled))
            "link_payments" -> AppPrefs.setTransactionSettings(context, AppPrefs.getTransactionSettings(context).copy(linkPaymentsToInvoices = enabled))
            "gst_enabled" -> AppPrefs.setTaxGstSettings(context, AppPrefs.getTaxGstSettings(context).copy(gstEnabled = enabled))
            "hsn_sac" -> AppPrefs.setTaxGstSettings(context, AppPrefs.getTaxGstSettings(context).copy(hsnSacEnabled = enabled))
            "tds_enabled" -> AppPrefs.setTaxGstSettings(context, AppPrefs.getTaxGstSettings(context).copy(tdsEnabled = enabled))
            "tcs_enabled" -> AppPrefs.setTaxGstSettings(context, AppPrefs.getTaxGstSettings(context).copy(tcsEnabled = enabled))
            "loyalty_points" -> AppPrefs.setPartySettings(context, AppPrefs.getPartySettings(context).copy(loyaltyPointsEnabled = enabled))
            "party_grouping" -> AppPrefs.setPartySettings(context, AppPrefs.getPartySettings(context).copy(partyGroupingEnabled = enabled))
            "shipping_addr" -> AppPrefs.setPartySettings(context, AppPrefs.getPartySettings(context).copy(shippingAddressEnabled = enabled))
            "upi_qr_invoice" -> UpiQrPrefs.setEnabled(context, enabled)
            "whatsapp_reminders" -> WhatsAppPrefs.setEnabled(context, enabled)
            "photo_attachments" -> AttachmentPrefs.setEnabled(context, enabled)
            "drive_auto_backup" -> DriveBackupPrefs.setFeatureEnabled(context, enabled)
            "staff_pin_mode" -> StaffModePrefs.setFeatureEnabled(context, enabled)
            "credit_limit_guard" -> BillingPackPrefs.setCreditGuardMode(context, if (enabled) CreditGuardMode.WARN else CreditGuardMode.OFF)
            "recurring_bills" -> BillingPackPrefs.setRecurringEnabled(context, enabled)
            "quick_pos" -> PosPrefs.setEnabled(context, enabled)
            "bt_thermal_print" -> ThermalPrintPrefs.setFeatureEnabled(context, enabled)
            "auto_reorder" -> ReorderPrefs.setEnabled(context, enabled)
            "bulk_csv_import" -> CsvImportPrefs.setEnabled(context, enabled)
            "gst_portal_json" -> GstPortalPrefs.setEnabled(context, enabled)
            "batch_expiry_alerts" -> TrackingPrefs.setBatchExpiryEnabled(context, enabled)
            "serial_imei" -> TrackingPrefs.setSerialImeiEnabled(context, enabled)
            "mfg_yield_scrap" -> TrackingPrefs.setMfgYieldEnabled(context, enabled)
            "job_work_karigar" -> FieldOpsPrefs.setJobWorkEnabled(context, enabled)
            "route_salesman_beat" -> FieldOpsPrefs.setRouteBeatEnabled(context, enabled)
            "project_pnl" -> ProjectAndRentalPrefs.setProjectPnlEnabled(context, enabled)
            "rental_ledger" -> ProjectAndRentalPrefs.setRentalLedgerEnabled(context, enabled)
        }
        if (markCustom) {
            setActivePresetInternal(context, FeaturePreset.CUSTOM)
        }
    }

    /**
     * Non-blocking dependency hint: never blocks the user from turning any switch ON.
     */
    fun getDependencyHint(
        context: Context,
        spec: FeatureToggleSpec,
        enabling: Boolean
    ): String? {
        if (!enabling) return null
        if (spec.requiresItemModule && !isEnabled(context, "enable_items")) {
            return "${spec.title} use karne ke liye Items module bhi ON karein?"
        }
        return null
    }

    fun applyPreset(context: Context, preset: FeaturePreset) {
        if (preset == FeaturePreset.CUSTOM) return
        val curItm = AppPrefs.getItemSettings(context)
        val curGen = AppPrefs.getGeneralSettings(context)
        val curTxn = AppPrefs.getTransactionSettings(context)
        val curTax = AppPrefs.getTaxGstSettings(context)
        val curPty = AppPrefs.getPartySettings(context)

        when (preset) {
            FeaturePreset.WHOLESALE -> {
                AttachmentPrefs.setEnabled(context, true)
                FieldOpsPrefs.setRouteBeatEnabled(context, true)
                ReorderPrefs.setEnabled(context, true)
                BillingPackPrefs.setCreditGuardMode(context, CreditGuardMode.WARN)
                BillingPackPrefs.setRecurringEnabled(context, true)
                AppPrefs.setItemSettings(
                    context,
                    curItm.copy(
                        enableItem = true,
                        stockMaintenance = true,
                        itemUnitsEnabled = true,
                        itemCategoryEnabled = true,
                        wholesalePriceEnabled = true,
                        partyWiseItemRate = true,
                        showMrpField = false,
                        showBatchField = true,
                        showPackingField = true,
                        manufacturingEnabled = false
                    )
                )
                AppPrefs.setGeneralSettings(
                    context,
                    curGen.copy(
                        godownManagement = true,
                        enableEstimate = true,
                        enableProformaInvoice = true,
                        enableSalePurchaseOrder = true,
                        enableDeliveryChallan = true,
                        enableFixedAssets = true,
                        enableOtherIncome = false
                    )
                )
                AppPrefs.setTransactionSettings(
                    context,
                    curTxn.copy(
                        freeItemQty = true,
                        transportationDetailsEnabled = true,
                        additionalChargesEnabled = true,
                        ewayBillNoEnabled = true,
                        barcodeScanning = false,
                        linkPaymentsToInvoices = true
                    )
                )
                AppPrefs.setTaxGstSettings(
                    context,
                    curTax.copy(gstEnabled = true, hsnSacEnabled = true)
                )
                AppPrefs.setPartySettings(
                    context,
                    curPty.copy(partyGroupingEnabled = true, shippingAddressEnabled = true, loyaltyPointsEnabled = false)
                )
            }

            FeaturePreset.RETAIL -> {
                AttachmentPrefs.setEnabled(context, true)
                ReorderPrefs.setEnabled(context, true)
                PosPrefs.setEnabled(context, true)
                ThermalPrintPrefs.setFeatureEnabled(context, true)
                AppPrefs.setItemSettings(
                    context,
                    curItm.copy(
                        enableItem = true,
                        stockMaintenance = true,
                        itemUnitsEnabled = true,
                        itemCategoryEnabled = true,
                        wholesalePriceEnabled = false,
                        partyWiseItemRate = false,
                        showMrpField = true,
                        showBatchField = false,
                        showPackingField = false,
                        manufacturingEnabled = false
                    )
                )
                AppPrefs.setGeneralSettings(
                    context,
                    curGen.copy(
                        godownManagement = false,
                        enableEstimate = true,
                        enableProformaInvoice = false,
                        enableSalePurchaseOrder = false,
                        enableDeliveryChallan = false,
                        enableFixedAssets = false,
                        enableOtherIncome = false
                    )
                )
                AppPrefs.setTransactionSettings(
                    context,
                    curTxn.copy(
                        freeItemQty = false,
                        transportationDetailsEnabled = false,
                        additionalChargesEnabled = false,
                        ewayBillNoEnabled = false,
                        barcodeScanning = true,
                        linkPaymentsToInvoices = false
                    )
                )
                AppPrefs.setTaxGstSettings(
                    context,
                    curTax.copy(gstEnabled = true, hsnSacEnabled = true)
                )
                AppPrefs.setPartySettings(
                    context,
                    curPty.copy(partyGroupingEnabled = false, shippingAddressEnabled = false, loyaltyPointsEnabled = true)
                )
            }

            FeaturePreset.FACTORY -> {
                AttachmentPrefs.setEnabled(context, true)
                FieldOpsPrefs.setJobWorkEnabled(context, true)
                TrackingPrefs.setMfgYieldEnabled(context, true)
                ReorderPrefs.setEnabled(context, true)
                AppPrefs.setItemSettings(
                    context,
                    curItm.copy(
                        enableItem = true,
                        stockMaintenance = true,
                        itemUnitsEnabled = true,
                        itemCategoryEnabled = true,
                        wholesalePriceEnabled = true,
                        partyWiseItemRate = false,
                        showMrpField = false,
                        showBatchField = true,
                        showPackingField = true,
                        manufacturingEnabled = true
                    )
                )
                AppPrefs.setGeneralSettings(
                    context,
                    curGen.copy(
                        godownManagement = true,
                        enableEstimate = true,
                        enableProformaInvoice = false,
                        enableSalePurchaseOrder = true,
                        enableDeliveryChallan = true,
                        enableFixedAssets = true,
                        enableOtherIncome = true
                    )
                )
                AppPrefs.setTransactionSettings(
                    context,
                    curTxn.copy(
                        freeItemQty = false,
                        transportationDetailsEnabled = true,
                        additionalChargesEnabled = true,
                        ewayBillNoEnabled = true,
                        barcodeScanning = false,
                        linkPaymentsToInvoices = true
                    )
                )
                AppPrefs.setTaxGstSettings(
                    context,
                    curTax.copy(gstEnabled = true, hsnSacEnabled = true)
                )
                AppPrefs.setPartySettings(
                    context,
                    curPty.copy(partyGroupingEnabled = true, shippingAddressEnabled = true, loyaltyPointsEnabled = false)
                )
            }

            FeaturePreset.SERVICE -> {
                AttachmentPrefs.setEnabled(context, false)
                ReorderPrefs.setEnabled(context, false)
                BillingPackPrefs.setRecurringEnabled(context, true)
                AppPrefs.setItemSettings(
                    context,
                    curItm.copy(
                        enableItem = true,
                        stockMaintenance = false,
                        itemUnitsEnabled = false,
                        itemCategoryEnabled = false,
                        wholesalePriceEnabled = false,
                        partyWiseItemRate = false,
                        showMrpField = false,
                        showBatchField = false,
                        showPackingField = false,
                        manufacturingEnabled = false
                    )
                )
                AppPrefs.setGeneralSettings(
                    context,
                    curGen.copy(
                        godownManagement = false,
                        enableEstimate = true,
                        enableProformaInvoice = true,
                        enableSalePurchaseOrder = false,
                        enableDeliveryChallan = false,
                        enableFixedAssets = false,
                        enableOtherIncome = true
                    )
                )
                AppPrefs.setTransactionSettings(
                    context,
                    curTxn.copy(
                        freeItemQty = false,
                        transportationDetailsEnabled = false,
                        additionalChargesEnabled = true,
                        ewayBillNoEnabled = false,
                        barcodeScanning = false,
                        linkPaymentsToInvoices = true
                    )
                )
                AppPrefs.setTaxGstSettings(
                    context,
                    curTax.copy(gstEnabled = true, hsnSacEnabled = true, tdsEnabled = true)
                )
                AppPrefs.setPartySettings(
                    context,
                    curPty.copy(partyGroupingEnabled = true, shippingAddressEnabled = false, loyaltyPointsEnabled = false)
                )
            }

            FeaturePreset.ALL -> {
                AttachmentPrefs.setEnabled(context, true)
                ProjectAndRentalPrefs.setProjectPnlEnabled(context, true)
                ProjectAndRentalPrefs.setRentalLedgerEnabled(context, true)
                FieldOpsPrefs.setJobWorkEnabled(context, true)
                FieldOpsPrefs.setRouteBeatEnabled(context, true)
                TrackingPrefs.setBatchExpiryEnabled(context, true)
                TrackingPrefs.setSerialImeiEnabled(context, true)
                TrackingPrefs.setMfgYieldEnabled(context, true)
                ReorderPrefs.setEnabled(context, true)
                PosPrefs.setEnabled(context, true)
                ThermalPrintPrefs.setFeatureEnabled(context, true)
                DriveBackupPrefs.setFeatureEnabled(context, true)
                StaffModePrefs.setFeatureEnabled(context, true)
                AppPrefs.setItemSettings(
                    context,
                    curItm.copy(
                        enableItem = true,
                        stockMaintenance = true,
                        itemUnitsEnabled = true,
                        itemCategoryEnabled = true,
                        wholesalePriceEnabled = true,
                        partyWiseItemRate = true,
                        showMrpField = true,
                        showBatchField = true,
                        showPackingField = true,
                        manufacturingEnabled = true
                    )
                )
                AppPrefs.setGeneralSettings(
                    context,
                    curGen.copy(
                        godownManagement = true,
                        enableEstimate = true,
                        enableProformaInvoice = true,
                        enableSalePurchaseOrder = true,
                        enableDeliveryChallan = true,
                        enableFixedAssets = true,
                        enableOtherIncome = true
                    )
                )
                AppPrefs.setTransactionSettings(
                    context,
                    curTxn.copy(
                        freeItemQty = true,
                        transportationDetailsEnabled = true,
                        additionalChargesEnabled = true,
                        ewayBillNoEnabled = true,
                        barcodeScanning = true,
                        showProfitWhileMakingSale = true,
                        linkPaymentsToInvoices = true
                    )
                )
                AppPrefs.setTaxGstSettings(
                    context,
                    curTax.copy(
                        gstEnabled = true,
                        hsnSacEnabled = true,
                        tdsEnabled = true,
                        tcsEnabled = true
                    )
                )
                AppPrefs.setPartySettings(
                    context,
                    curPty.copy(
                        partyGroupingEnabled = true,
                        shippingAddressEnabled = true,
                        loyaltyPointsEnabled = true
                    )
                )
            }

            FeaturePreset.CUSTOM -> Unit
        }
        UpiQrPrefs.setEnabled(context, true)
        WhatsAppPrefs.setEnabled(context, true)
        setActivePresetInternal(context, preset)
    }

    fun getLiveSnapshot(context: Context): Map<String, Boolean> {
        return ALL_FEATURES.filter { it.isAvailableNow }
            .associate { it.id to isEnabled(context, it.id) }
    }
}
