package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.upi.UpiQrPrefs
import com.salab.accounting.features.whatsapp.MsgLanguage
import com.salab.accounting.features.whatsapp.WhatsAppPrefs
import com.salab.accounting.features.attachments.AttachmentPrefs
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.features.attachments.TxnAttachmentStore
import com.salab.accounting.features.drivebackup.DriveBackupPrefs
import com.salab.accounting.features.security.BiometricHelper
import com.salab.accounting.features.security.BiometricPrefs
import com.salab.accounting.features.security.StaffModePrefs
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.CreditGuardMode
import com.salab.accounting.features.pos.PosPrefs
import com.salab.accounting.features.thermalprint.ThermalPrintPrefs
import com.salab.accounting.features.gstportal.GstPortalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*


// ---------- SETTINGS HUB & UTILITIES DIALOGS ----------

private data class SettingsMenuEntry(
    val key: String,
    val title: String,
    val icon: ImageVector
)

private val SETTINGS_MAIN_ITEMS = listOf(
    SettingsMenuEntry("general", "General", Icons.Default.Settings),
    SettingsMenuEntry("transaction", "Transaction", Icons.Default.SwapVert),
    SettingsMenuEntry("invoice_print", "Invoice Print", Icons.Default.Print),
    SettingsMenuEntry("taxes_gst", "Taxes & GST", Icons.Default.Percent),
    SettingsMenuEntry("party", "Party", Icons.Default.People),
    SettingsMenuEntry("item", "Item", Icons.Default.Category)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(
    firms: List<FirmEntity>,
    activeFirmId: Long?,
    pinEnabled: Boolean,
    onBack: () -> Unit,
    onFirmSettings: () -> Unit,
    onManageCompanies: () -> Unit,
    onBackupSettings: () -> Unit,
    onPinSettings: () -> Unit,
    onBulkTaxUpdate: () -> Unit,
    onThemeChanged: (String) -> Unit,
    initialSection: String? = null,
    onOpenFeatureHub: (() -> Unit)? = null,
    onOpenDriveBackup: (() -> Unit)? = null,
    onOpenStaffPin: (() -> Unit)? = null,
    onOpenBtPrinter: (() -> Unit)? = null,
    onOpenGstCompliance: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var activeSection by remember(initialSection) { mutableStateOf(initialSection) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var gen by remember { mutableStateOf(AppPrefs.getGeneralSettings(context)) }
    var txn by remember { mutableStateOf(AppPrefs.getTransactionSettings(context)) }
    var prn by remember { mutableStateOf(AppPrefs.getInvoicePrintSettings(context)) }
    var taxGst by remember { mutableStateOf(AppPrefs.getTaxGstSettings(context)) }
    var itmCfg by remember { mutableStateOf(AppPrefs.getItemSettings(context)) }
    var ptyCfg by remember { mutableStateOf(AppPrefs.getPartySettings(context)) }
    var prefixFirmId by remember(firms.size, activeFirmId) { mutableStateOf(activeFirmId ?: firms.firstOrNull()?.id ?: 0L) }
    var prefixes by remember(prefixFirmId) { mutableStateOf(if (prefixFirmId != 0L) AppPrefs.getFirmPrefixes(context, prefixFirmId) else FirmPrefixes()) }

    fun updGen(next: GeneralSettings) {
        gen = next
        AppPrefs.setGeneralSettings(context, next)
    }
    fun updTxn(next: TransactionSettings) {
        txn = next
        AppPrefs.setTransactionSettings(context, next)
    }
    fun updPrn(next: InvoicePrintSettings) {
        prn = next
        AppPrefs.setInvoicePrintSettings(context, next)
    }
    fun updTax(next: TaxGstSettings) {
        taxGst = next
        AppPrefs.setTaxGstSettings(context, next)
    }
    fun updItm(next: ItemSettings) {
        itmCfg = next
        AppPrefs.setItemSettings(context, next)
    }
    fun updPty(next: PartySettings) {
        ptyCfg = next
        AppPrefs.setPartySettings(context, next)
    }
    fun updPfx(next: FirmPrefixes) {
        prefixes = next
        if (prefixFirmId != 0L) AppPrefs.setFirmPrefixes(context, prefixFirmId, next)
    }

    // Dialog states
    var showTermsDialog by remember { mutableStateOf(false) }
    var showAddFieldsDialog by remember { mutableStateOf(false) }
    var showAddChargeDialog by remember { mutableStateOf(false) }
    var showCountLabelDialog by remember { mutableStateOf(false) }
    var showPayTermsDialog by remember { mutableStateOf(false) }
    var showThemeColorDialog by remember { mutableStateOf(false) }
    var showDefaultCopiesDialog by remember { mutableStateOf(false) }
    var showTxnNamesDialog by remember { mutableStateOf(false) }
    var showTableColsDialog by remember { mutableStateOf(false) }
    var showSignTextDialog by remember { mutableStateOf(false) }
    var showThermalFooterDialog by remember { mutableStateOf(false) }
    var showTaxListDialog by remember { mutableStateOf(false) }
    var showTcsTdsDialog by remember { mutableStateOf<String?>(null) }
    var showAddItemFieldsDialog by remember { mutableStateOf(false) }
    var showItemCustomFieldsDialog by remember { mutableStateOf(false) }
    var showDescLabelDialog by remember { mutableStateOf(false) }
    var showPartyAddFieldsDialog by remember { mutableStateOf(false) }
    var showLoyaltyRateDialog by remember { mutableStateOf(false) }
    var upiQrEnabled by remember { mutableStateOf(UpiQrPrefs.isEnabled(context)) }
    var upiQrUseBalDue by remember { mutableStateOf(UpiQrPrefs.useBalanceDueForQr(context)) }
    var upiQrPaidBills by remember { mutableStateOf(UpiQrPrefs.showOnPaidBills(context)) }
    var waEnabled by remember { mutableStateOf(WhatsAppPrefs.isEnabled(context)) }
    var waLang by remember { mutableStateOf(WhatsAppPrefs.getLanguage(context)) }
    var attEnabled by remember { mutableStateOf(AttachmentPrefs.isEnabled(context)) }
    val attCountTotal = remember(activeSection, attEnabled) { TxnAttachmentStore.totalAttachmentCount(context) }
    val attBytesTotal = remember(activeSection, attEnabled) { TxnAttachmentStore.totalStorageBytes(context) }
    var bioEnabled by remember { mutableStateOf(BiometricPrefs.isEnabled(context)) }
    val bioAvail = remember { BiometricHelper.isDeviceBiometricAvailable(context) }
    val staffPinActive = remember(activeSection, pinEnabled) { StaffModePrefs.hasStaffPin(context) }
    var creditGuardMode by remember { mutableStateOf(BillingPackPrefs.getCreditGuardMode(context)) }
    var maxOverdueDays by remember { mutableStateOf(BillingPackPrefs.getMaxOverdueDays(context)) }
    var recurringEnabled by remember { mutableStateOf(BillingPackPrefs.isRecurringEnabled(context)) }
    var quickPosEnabled by remember { mutableStateOf(PosPrefs.isEnabled(context)) }
    var btThermalEnabled by remember { mutableStateOf(ThermalPrintPrefs.isFeatureEnabled(context)) }
    var gstPortalEnabled by remember { mutableStateOf(GstPortalPrefs.isEnabled(context)) }

    val selectedEntry = SETTINGS_MAIN_ITEMS.find { it.key == activeSection }
    val filteredItems = remember(searchQuery) {
        if (searchQuery.isBlank()) SETTINGS_MAIN_ITEMS
        else SETTINGS_MAIN_ITEMS.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
    }
    val q = searchQuery.trim().lowercase(Locale.US)
    fun matches(label: String): Boolean = q.isEmpty() || label.lowercase(Locale.US).contains(q)

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = if (selectedEntry == null) canvasBg else Color.White,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = {
                            if (selectedEntry != null) {
                                activeSection = null
                                searchOpen = false
                                searchQuery = ""
                            } else onBack()
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextDark, fontSize = 15.5.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search settings...", color = TextMuted, fontSize = 15.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                selectedEntry?.title ?: "Settings",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.5.sp,
                                letterSpacing = (-0.2).sp,
                                color = TextDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = ""
                            else searchOpen = !searchOpen
                        }) {
                            Icon(
                                if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Search Settings",
                                tint = TextDark
                            )
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        if (selectedEntry == null) {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize().background(canvasBg),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onOpenFeatureHub != null && searchQuery.isBlank()) {
                    item(key = "features_hub_shortcut") {
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().clickable { onOpenFeatureHub() }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(CardWhite),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.GridView, contentDescription = null, tint = primaryTone, modifier = Modifier.size(21.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Features & Modules", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    Text("Presets • Full-freedom ON/OFF switches", fontSize = 11.5.sp, color = TextMuted)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = primaryTone, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
                if (filteredItems.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            Text("Koi setting \"$searchQuery\" se match nahi hui.", color = TextMuted, fontSize = 14.sp)
                        }
                    }
                } else {
                    items(filteredItems, key = { it.key }) { entry ->
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { activeSection = entry.key; searchOpen = false; searchQuery = "" }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(primarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(entry.icon, contentDescription = null, tint = primaryTone, modifier = Modifier.size(21.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Text(entry.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.padding(padding).imePadding().fillMaxSize().background(CardWhite).verticalScroll(rememberScrollState()).padding(bottom = 28.dp)
            ) {
                when (selectedEntry.key) {
                    "general" -> {
                        SettingsSectionHeader("Application")
                        if (matches("App Language Regional Hindi Gujarati Marathi")) {
                            SettingsDropdownRow(
                                AppStrings.tr("App Language", "App Bhasha"),
                                AppStrings.languageDisplayLabel(gen.appLanguage),
                                AppStrings.SUPPORTED_LANGUAGES.map { AppStrings.languageDisplayLabel(it) }
                            ) { chosen ->
                                val key = AppStrings.SUPPORTED_LANGUAGES.find { AppStrings.languageDisplayLabel(it) == chosen } ?: "English"
                                AppStrings.setLanguage(key)
                                updGen(gen.copy(appLanguage = key))
                            }
                        }
                        if (matches("Business Currency")) SettingsDropdownRow("Business Currency", gen.businessCurrency, listOf("₹", "Rs.", "$", "€", "£", "AED")) { updGen(gen.copy(businessCurrency = it)) }
                        if (matches("Decimal Places")) SettingsStepperRow("Decimal Places", gen.decimalPlaces, 0, 4) { updGen(gen.copy(decimalPlaces = it)) }
                        if (matches("Date Format")) SettingsDropdownRow("Date Format", gen.dateFormat, listOf("dd/MM/yyyy", "dd-MM-yyyy", "dd-MMM-yy", "yyyy-MM-dd")) { updGen(gen.copy(dateFormat = it)) }
                        if (matches("Show warning for unsaved changes")) SettingsSwitchRow("Show warning for unsaved changes", gen.warnUnsavedChanges) { updGen(gen.copy(warnUnsavedChanges = it)) }
                        if (matches("App Theme")) SettingsDropdownRow("App Theme", gen.appTheme, APP_THEME_OPTIONS) { updGen(gen.copy(appTheme = it)); onThemeChanged(it) }
                        SettingsSectionHeader("WhatsApp Reminders")
                        if (matches("WhatsApp Bill Reminders Templates")) {
                            SettingsSwitchRow("WhatsApp Bill & Reminders", waEnabled) {
                                waEnabled = it
                                WhatsAppPrefs.setEnabled(context, it)
                            }
                            SettingsDropdownRow(
                                "Default Message Language",
                                waLang.label,
                                MsgLanguage.values().map { it.label }
                            ) { chosen ->
                                val next = MsgLanguage.values().find { it.label == chosen } ?: MsgLanguage.HINGLISH
                                waLang = next
                                WhatsAppPrefs.setLanguage(context, next)
                            }
                        }

                        SettingsSectionHeader("Security")
                        if (matches("App Lock 4-Digit PIN Passcode Security")) {
                            SettingsSwitchRow(
                                label = "App Lock (4-Digit PIN)",
                                checked = pinEnabled,
                                onCheckedChange = {
                                    if (gen.fingerprintEnabled) updGen(gen.copy(fingerprintEnabled = false))
                                    onPinSettings()
                                }
                            )
                            SettingsNavRow("Manage 4-Digit PIN Lock", if (pinEnabled) "PIN Lock ON" else "PIN Lock OFF", onPinSettings)
                            SettingsSwitchRow("Biometric / Fingerprint Unlock", bioEnabled) { on ->
                                if (on && !pinEnabled) {
                                    Toast.makeText(context, "Pehle 4-digit Owner PIN set karein", Toast.LENGTH_SHORT).show()
                                    onPinSettings()
                                } else if (on && !bioAvail) {
                                    Toast.makeText(context, BiometricHelper.availabilityLabel(context), Toast.LENGTH_LONG).show()
                                } else {
                                    bioEnabled = on
                                    BiometricPrefs.setEnabled(context, on)
                                }
                            }
                            if (onOpenStaffPin != null) {
                                SettingsNavRow(
                                    "Staff PIN & Hide Profit Mode",
                                    if (staffPinActive) "Staff PIN ON (restricted view)" else "Configure separate staff PIN",
                                    onOpenStaffPin
                                )
                            }
                        }

                        SettingsSectionHeader("Multifirm")
                        if (matches("Multifirm Settings Firm Logo Sign")) {
                            SettingsNavRow("Multifirm Settings", "${firms.size} firm(s) configured", onManageCompanies)
                            SettingsNavRow("Firm Settings & Logo/Sign", "Edit Logo, Signature, Bank & UPI", onFirmSettings)
                        }

                        SettingsSectionHeader("Stock Transfer Between Godowns")
                        if (matches("Godown management Stock transfer")) {
                            SettingsSwitchRow("Godown management & Stock transfer", gen.godownManagement) { updGen(gen.copy(godownManagement = it)) }
                        }

                        SettingsSectionHeader("Backup")
                        if (matches("Backup Settings Auto Backup")) {
                            SettingsNavRow("Backup Settings", AppPrefs.getAutoBackupLabel(context), onBackupSettings)
                            if (onOpenDriveBackup != null) {
                                SettingsNavRow(
                                    "Encrypted & Cloud Folder Sync",
                                    DriveBackupPrefs.getLastSyncLabel(context),
                                    onOpenDriveBackup
                                )
                            }
                        }

                        SettingsSectionHeader("More Transactions")
                        if (matches("Estimate Quotation")) SettingsSwitchRow("Estimate/Quotation", gen.enableEstimate) { updGen(gen.copy(enableEstimate = it)) }
                        if (matches("Proforma Invoice")) SettingsSwitchRow("Proforma Invoice", gen.enableProformaInvoice) { updGen(gen.copy(enableProformaInvoice = it)) }
                        if (matches("Other Income")) SettingsSwitchRow("Other Income", gen.enableOtherIncome) { updGen(gen.copy(enableOtherIncome = it)) }
                        if (matches("Sale Purchase Order")) SettingsSwitchRow("Sale/Purchase Order", gen.enableSalePurchaseOrder) { updGen(gen.copy(enableSalePurchaseOrder = it)) }
                        if (matches("Fixed Assets FA")) SettingsSwitchRow("Fixed Assets (FA)", gen.enableFixedAssets) { updGen(gen.copy(enableFixedAssets = it)) }
                        if (matches("Delivery Challan")) SettingsSwitchRow("Delivery Challan", gen.enableDeliveryChallan) { updGen(gen.copy(enableDeliveryChallan = it)) }
                        if (matches("Goods Return on Delivery Challan")) SettingsSwitchRow("Goods Return on Delivery Challan", gen.enableGoodsReturnOnChallan) { updGen(gen.copy(enableGoodsReturnOnChallan = it)) }
                        if (matches("Print Amount on Challan")) SettingsSwitchRow("Print Amount on Challan", gen.printAmountOnChallan) { updGen(gen.copy(printAmountOnChallan = it)) }
                    }

                    "transaction" -> {
                        SettingsSectionHeader("Transaction Header")
                        if (matches("Invoice Bill Number")) SettingsSwitchRow("Invoice/Bill Number", txn.showInvoiceNumber) { updTxn(txn.copy(showInvoiceNumber = it)) }
                        if (matches("Cash Sale by default")) SettingsSwitchRow("Cash Sale by default", txn.cashSaleByDefault) { updTxn(txn.copy(cashSaleByDefault = it)) }
                        if (matches("Billing name of Parties")) SettingsSwitchRow("Billing name of Parties", txn.billingNameOfParties) { updTxn(txn.copy(billingNameOfParties = it)) }
                        if (matches("PO Details of customer")) SettingsSwitchRow("PO Details (of customer)", txn.poDetailsOfCustomer) { updTxn(txn.copy(poDetailsOfCustomer = it)) }
                        if (matches("Add Time On Transactions")) SettingsSwitchRow("Add Time On Transactions", txn.addTimeOnTransactions) { updTxn(txn.copy(addTimeOnTransactions = it)) }

                        SettingsSectionHeader("Items Table")
                        if (matches("Allow Inclusive Exclusive tax on Rate")) SettingsSwitchRow("Allow Inclusive/Exclusive tax on Rate (Price/unit)", txn.allowInclusiveTaxToggle) { updTxn(txn.copy(allowInclusiveTaxToggle = it)) }
                        if (matches("Display Purchase Price")) SettingsSwitchRow("Display Purchase Price", txn.displayPurchasePrice) { updTxn(txn.copy(displayPurchasePrice = it)) }
                        if (matches("Show Last 5 Sale Price of Items")) SettingsSwitchRow("Show Last 5 Sale Price of Items", txn.showLast5SalePrices) { updTxn(txn.copy(showLast5SalePrices = it)) }
                        if (matches("Free Item quantity")) SettingsSwitchRow("Free Item quantity", txn.freeItemQty) { updTxn(txn.copy(freeItemQty = it)) }
                        if (matches("Count")) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(txn.countLabel.ifBlank { "Count" }, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f))
                                IconButton(onClick = { showCountLabelDialog = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename Count", tint = TextMuted, modifier = Modifier.size(19.dp))
                                }
                                Switch(checked = txn.enableCountColumn, onCheckedChange = { updTxn(txn.copy(enableCountColumn = it)) })
                            }
                            HorizontalDivider(color = BorderSubtle)
                        }
                        if (matches("Barcode scanning for items")) SettingsSwitchRow("Barcode scanning for items", txn.barcodeScanning) { updTxn(txn.copy(barcodeScanning = it)) }

                        SettingsSectionHeader("Taxes, Discount & Total")
                        if (matches("Transaction wise Tax")) SettingsSwitchRow("Transaction wise Tax", txn.transactionWiseTax) { updTxn(txn.copy(transactionWiseTax = it)) }
                        if (matches("Transaction wise Discount")) SettingsSwitchRow("Transaction wise Discount", txn.transactionWiseDiscount) { updTxn(txn.copy(transactionWiseDiscount = it)) }
                        if (matches("Round Off Transaction amount")) {
                            SettingsSwitchRow("Round Off Transaction amount", txn.roundOffEnabled) { updTxn(txn.copy(roundOffEnabled = it)) }
                            if (txn.roundOffEnabled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(Color(0xFFF8FAFC)).padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CompactInlineDropdown(txn.roundOffMethod, listOf("Nearest", "Upward", "Downward"), Modifier.weight(1f)) { updTxn(txn.copy(roundOffMethod = it)) }
                                    Text("To", fontSize = 14.sp, color = TextMuted)
                                    CompactInlineDropdown(txn.roundOffTo.toString(), listOf("1", "10", "50", "100"), Modifier.weight(0.75f)) { updTxn(txn.copy(roundOffTo = it.toIntOrNull() ?: 1)) }
                                }
                                HorizontalDivider(color = Color(0xFFE5E7EB))
                            }
                        }

                        SettingsSectionHeader("More Transaction Features")
                        if (matches("Share Transaction as")) SettingsDropdownRow("Share Transaction as", txn.shareTxnAs, listOf("Share as PDF", "Share as Text Summary", "Ask Every Time")) { updTxn(txn.copy(shareTxnAs = it)) }
                        if (matches("Passcode for edit delete")) {
                            SettingsSwitchRow("Passcode for edit/delete", txn.passcodeForEditDelete) { on ->
                                if (on && !pinEnabled) {
                                    Toast.makeText(context, "Pehle 4-digit PIN set karein", Toast.LENGTH_SHORT).show()
                                    onPinSettings()
                                }
                                updTxn(txn.copy(passcodeForEditDelete = on))
                            }
                        }
                        if (matches("Discount during Payment")) SettingsSwitchRow("Discount during Payment", txn.discountDuringPayment) { updTxn(txn.copy(discountDuringPayment = it)) }
                        if (matches("Link Payments to Invoices")) SettingsSwitchRow("Link Payments to Invoices", txn.linkPaymentsToInvoices) { updTxn(txn.copy(linkPaymentsToInvoices = it)) }
                        if (matches("Credit Limit Overdue Guard Mode")) {
                            SettingsDropdownRow(
                                "Credit Limit & Overdue Guard",
                                creditGuardMode.label,
                                CreditGuardMode.values().map { it.label }
                            ) { chosen ->
                                val next = CreditGuardMode.values().find { it.label == chosen } ?: CreditGuardMode.WARN
                                creditGuardMode = next
                                BillingPackPrefs.setCreditGuardMode(context, next)
                            }
                            SettingsDropdownRow(
                                "Max Overdue Bill Days",
                                if (maxOverdueDays == 0) "OFF" else "$maxOverdueDays days",
                                listOf("OFF", "15 days", "30 days", "45 days", "60 days", "90 days")
                            ) { chosen ->
                                val days = chosen.substringBefore(" ").toIntOrNull() ?: 0
                                maxOverdueDays = days
                                BillingPackPrefs.setMaxOverdueDays(context, days)
                            }
                        }
                        if (matches("Recurring Repeat Bills")) {
                            SettingsSwitchRow("Recurring / Repeat Bills", recurringEnabled) {
                                recurringEnabled = it
                                BillingPackPrefs.setRecurringEnabled(context, it)
                            }
                        }
                        if (matches("Quick Retail POS Counter Mode")) {
                            SettingsSwitchRow("Quick Retail POS Mode", quickPosEnabled) {
                                quickPosEnabled = it
                                PosPrefs.setEnabled(context, it)
                            }
                        }
                        if (matches("Due Dates and Payment terms")) SettingsNavRow("Due Dates and Payment terms", if (txn.defaultPaymentTermsDays > 0) "Default: ${txn.defaultPaymentTermsDays} days" else "None") { showPayTermsDialog = true }
                        if (matches("Enable Invoice Preview")) SettingsSwitchRow("Enable Invoice Preview", txn.enableInvoicePreview) { updTxn(txn.copy(enableInvoicePreview = it)) }
                        if (matches("Terms & Conditions")) SettingsSwitchRow("Terms & Conditions", txn.termsAndConditionsEnabled) { updTxn(txn.copy(termsAndConditionsEnabled = it)) }
                        if (matches("Set Terms & Conditions")) SettingsNavRow("Set Terms & Conditions", txn.termsText.lines().firstOrNull().orEmpty().take(34)) { showTermsDialog = true }
                        if (matches("Additional Fields")) SettingsNavRow("Additional Fields", if (txn.additionalFieldsEnabled) "${txn.additionalField1Label}, ${txn.additionalField2Label}" else "OFF") { showAddFieldsDialog = true }
                        if (matches("Transportation Details")) SettingsSwitchRow("Transportation Details", txn.transportationDetailsEnabled) { updTxn(txn.copy(transportationDetailsEnabled = it)) }
                        if (matches("Additional Charges")) SettingsNavRow("Additional Charges", if (txn.additionalChargesEnabled) txn.additionalChargeLabel else "OFF") { showAddChargeDialog = true }
                        if (matches("Show Profit while making Sale Invoice")) SettingsSwitchRow("Show Profit while making Sale Invoice", txn.showProfitWhileMakingSale) { updTxn(txn.copy(showProfitWhileMakingSale = it)) }
                        if (matches("Bilty Bill Photo Attach Attachments")) {
                            SettingsSwitchRow("Bilty & Bill Photo Attachments", attEnabled) {
                                attEnabled = it
                                AttachmentPrefs.setEnabled(context, it)
                            }
                            if (attCountTotal > 0) {
                                SettingsNavRow(
                                    "Offline Photo Storage",
                                    "$attCountTotal photo(s) • ${TxnAttachmentCodec.formatStorageSize(attBytesTotal)}"
                                ) {
                                    Toast.makeText(context, "$attCountTotal photos offline saved (${TxnAttachmentCodec.formatStorageSize(attBytesTotal)})", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }

                        SettingsSectionHeader("GST")
                        if (matches("Reverse Charge")) SettingsSwitchRow("Reverse Charge", txn.reverseCharge) { updTxn(txn.copy(reverseCharge = it)) }
                        if (matches("State of Supply")) SettingsSwitchRow("State of Supply", txn.stateOfSupplyEnabled) { updTxn(txn.copy(stateOfSupplyEnabled = it)) }
                        if (matches("E-Way Bill No.")) SettingsSwitchRow("E-Way Bill No.", txn.ewayBillNoEnabled) { updTxn(txn.copy(ewayBillNoEnabled = it)) }

                        if (firms.isNotEmpty()) {
                            SettingsSectionHeader("Transaction Prefixes")
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                var firmExp by remember { mutableStateOf(false) }
                                val selFirmName = firms.find { it.id == prefixFirmId }?.name ?: firms.first().name
                                ExposedDropdownMenuBox(expanded = firmExp, onExpandedChange = { firmExp = !firmExp }) {
                                    OutlinedTextField(
                                        value = selFirmName,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Firm") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = firmExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = firmExp, onDismissRequest = { firmExp = false }) {
                                        firms.forEach { f ->
                                            DropdownMenuItem(text = { Text(f.name) }, onClick = { prefixFirmId = f.id; firmExp = false })
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.saleInvoice, onValueChange = { updPfx(prefixes.copy(saleInvoice = it)) }, label = { Text("Sale invoices") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.creditNote, onValueChange = { updPfx(prefixes.copy(creditNote = it)) }, label = { Text("Credit Note") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.saleOrder, onValueChange = { updPfx(prefixes.copy(saleOrder = it)) }, label = { Text("Sale Order") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.purchaseOrder, onValueChange = { updPfx(prefixes.copy(purchaseOrder = it)) }, label = { Text("Purchase Order") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.estimate, onValueChange = { updPfx(prefixes.copy(estimate = it)) }, label = { Text("Estimate") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.deliveryChallan, onValueChange = { updPfx(prefixes.copy(deliveryChallan = it)) }, label = { Text("Delivery Challan") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.paymentIn, onValueChange = { updPfx(prefixes.copy(paymentIn = it)) }, label = { Text("Payment-In") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.saleFa, onValueChange = { updPfx(prefixes.copy(saleFa = it)) }, label = { Text("Sale FA") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.proformaInvoice, onValueChange = { updPfx(prefixes.copy(proformaInvoice = it)) }, label = { Text("Proforma Inv") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.purchase, onValueChange = { updPfx(prefixes.copy(purchase = it)) }, label = { Text("Purchase Bill") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    "invoice_print" -> {
                        var printerTab by remember { mutableStateOf(prn.defaultPrinter) }
                        // Regular | Thermal segmented toggle
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, primaryTone, RoundedCornerShape(10.dp))
                        ) {
                            listOf("Regular", "Thermal").forEach { tab ->
                                val active = printerTab == tab
                                Box(
                                    modifier = Modifier.weight(1f).background(if (active) primaryTone else Color.White).clickable { printerTab = tab }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(tab, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = if (active) Color.White else primaryTone)
                                }
                            }
                        }

                        if (printerTab == "Regular") {
                            SettingsSwitchRow("Make Regular Printer Default", prn.defaultPrinter == "Regular") {
                                updPrn(prn.copy(defaultPrinter = if (it) "Regular" else "Thermal"))
                            }

                            SettingsSectionHeader("Themes")
                            if (matches("Change Theme and Colors Invoice Theme B&W")) SettingsNavRow("Invoice Theme (Print-Ready B&W)", "${prn.template} • Pure-Black Monochrome") { showThemeColorDialog = true }
                            if (matches("Alternate Invoice Language")) SettingsDropdownRow("Alternate Invoice Language", prn.alternateLanguage, listOf("None", "Hindi")) { updPrn(prn.copy(alternateLanguage = it)) }
                            if (matches("Print text size")) SettingsDropdownRow("Print text size", prn.printTextSize, listOf("Small", "Normal", "Large", "Extra Large")) { updPrn(prn.copy(printTextSize = it)) }
                            if (matches("Page size")) SettingsDropdownRow("Page size", prn.pageSize, listOf("A4", "A5", "Letter")) { updPrn(prn.copy(pageSize = it)) }
                            if (matches("Orientation")) SettingsDropdownRow("Orientation", prn.orientation, listOf("Portrait", "Landscape")) { updPrn(prn.copy(orientation = it)) }

                            SettingsSectionHeader("Print Company Info/Header", trailingEdit = onFirmSettings)
                            if (matches("Print repeat header in all pages")) SettingsSwitchRow("Print repeat header in all pages", prn.repeatHeaderAllPages) { updPrn(prn.copy(repeatHeaderAllPages = it)) }
                            if (matches("Print Company Name")) SettingsSwitchRow("Print Company Name", prn.printCompanyName) { updPrn(prn.copy(printCompanyName = it)) }
                            if (matches("Company Name Text Size")) SettingsDropdownRow("Company Name Text Size", prn.companyNameTextSize, listOf("Small", "Normal", "Large", "Extra Large")) { updPrn(prn.copy(companyNameTextSize = it)) }
                            if (matches("Company logo")) SettingsSwitchRow("Company logo", prn.printCompanyLogo) { updPrn(prn.copy(printCompanyLogo = it)) }
                            if (matches("Address")) SettingsSwitchRow("Address", prn.printAddress) { updPrn(prn.copy(printAddress = it)) }
                            if (matches("Email")) SettingsSwitchRow("Email", prn.printEmail) { updPrn(prn.copy(printEmail = it)) }
                            if (matches("Phone number")) SettingsSwitchRow("Phone number", prn.printPhone) { updPrn(prn.copy(printPhone = it)) }
                            if (matches("GSTIN on Sale")) SettingsSwitchRow("GSTIN on Sale", prn.printGstinOnSale) { updPrn(prn.copy(printGstinOnSale = it)) }
                            if (matches("Print Bill of Supply for non tax invoices")) SettingsSwitchRow("Print Bill of Supply for non tax invoices", prn.printBillOfSupplyForNonTax) { updPrn(prn.copy(printBillOfSupplyForNonTax = it)) }
                            if (matches("Extra spaces on top of PDF")) SettingsStepperRow("Extra spaces on top of PDF", prn.extraTopSpace, 0, 10) { updPrn(prn.copy(extraTopSpace = it)) }
                            if (matches("Print Original Duplicate")) SettingsSwitchRow("Print Original/Duplicate", prn.printOriginalDuplicate) { updPrn(prn.copy(printOriginalDuplicate = it)) }
                            if (matches("Default no. of copies")) SettingsNavRow("Default no. of copies", prn.defaultCopies) { showDefaultCopiesDialog = true }
                            if (matches("Change Transaction Names")) SettingsNavRow("Change Transaction Names", prn.titleSale) { showTxnNamesDialog = true }

                            SettingsSectionHeader("Totals & Taxes")
                            if (matches("Expand table to print on whole page")) SettingsSwitchRow("Expand table to print on whole page", prn.expandTableFullPage) { updPrn(prn.copy(expandTableFullPage = it)) }
                            if (matches("Item Table Customization")) SettingsNavRow("Item Table Customization", "Toggle HSN, Unit, GST, Free Qty, Batch") { showTableColsDialog = true }
                            if (matches("Total Item Quantity")) SettingsSwitchRow("Total Item Quantity", prn.showTotalItemQty) { updPrn(prn.copy(showTotalItemQty = it)) }
                            if (matches("Amount with Decimal")) SettingsSwitchRow("Amount with Decimal (eg 0.00)", prn.amountWithDecimal) { updPrn(prn.copy(amountWithDecimal = it)) }
                            if (matches("Received amount")) SettingsSwitchRow("Received amount", prn.showReceivedAmount) { updPrn(prn.copy(showReceivedAmount = it)) }
                            if (matches("Balance amount")) SettingsSwitchRow("Balance amount", prn.showBalanceAmount) { updPrn(prn.copy(showBalanceAmount = it)) }
                            if (matches("Print Current Balance of Party")) SettingsSwitchRow("Print Current Balance of Party", prn.showPartyCurrentBalance) { updPrn(prn.copy(showPartyCurrentBalance = it)) }
                            if (matches("Tax details")) SettingsSwitchRow("Tax details", prn.showTaxDetails) { updPrn(prn.copy(showTaxDetails = it)) }
                            if (matches("Amount Grouping")) SettingsSwitchRow("Amount Grouping", prn.amountGrouping) { updPrn(prn.copy(amountGrouping = it)) }
                            if (matches("Amount in words format")) SettingsDropdownRow("Amount in words format", prn.amountInWordsFormat, listOf("Indian", "International")) { updPrn(prn.copy(amountInWordsFormat = it)) }
                            if (matches("You Saved")) SettingsSwitchRow("You Saved", prn.showYouSaved) { updPrn(prn.copy(showYouSaved = it)) }

                            SettingsSectionHeader("Footer")
                            if (matches("Print description")) SettingsSwitchRow("Print description", prn.printDescription) { updPrn(prn.copy(printDescription = it)) }
                            if (matches("Terms & Conditions")) SettingsSwitchRow("Terms & Conditions", prn.printTermsAndConditions) { updPrn(prn.copy(printTermsAndConditions = it)) }
                            if (matches("Set Terms & Conditions")) SettingsNavRow("Set Terms & Conditions", txn.termsText.lines().firstOrNull().orEmpty().take(34)) { showTermsDialog = true }
                            if (matches("Print Received by details")) SettingsSwitchRow("Print Received by details", prn.printReceivedBy) { updPrn(prn.copy(printReceivedBy = it)) }
                            if (matches("Print Delivered by details")) SettingsSwitchRow("Print Delivered by details", prn.printDeliveredBy) { updPrn(prn.copy(printDeliveredBy = it)) }
                            if (matches("Print Signature Text")) SettingsSwitchRow("Print Signature Text", prn.printSignatureText) { updPrn(prn.copy(printSignatureText = it)) }
                            if (matches("Set Custom Signature Text")) SettingsNavRow("Set Custom Signature Text", prn.customSignatureText) { showSignTextDialog = true }
                            if (matches("Payment mode")) SettingsSwitchRow("Payment mode", prn.printPaymentMode) { updPrn(prn.copy(printPaymentMode = it)) }
                            if (matches("Print Acknowledgement")) SettingsSwitchRow("Print Acknowledgement", prn.printAcknowledgement) { updPrn(prn.copy(printAcknowledgement = it)) }
                            if (matches("Print Page Numbers")) SettingsSwitchRow("Print Page Numbers", prn.printPageNumbers) { updPrn(prn.copy(printPageNumbers = it)) }
                            if (matches("Show Bank & Signature by Default")) SettingsSwitchRow("Show Bank & Signature by Default", prn.includeBankAndSign) { updPrn(prn.copy(includeBankAndSign = it)) }
                            if (matches("Auto-Fit 1 A4 Page")) SettingsSwitchRow("Auto-Fit Full A4 Page (All Formats)", prn.fitSinglePage) { updPrn(prn.copy(fitSinglePage = it)) }
                            SettingsSectionHeader("UPI Dynamic QR Code")
                            if (matches("UPI QR Code Invoice Scan Pay")) {
                                SettingsSwitchRow("Show UPI QR on Invoice", upiQrEnabled) {
                                    upiQrEnabled = it
                                    UpiQrPrefs.setEnabled(context, it)
                                }
                                SettingsSwitchRow("Use Balance Due for QR Amount", upiQrUseBalDue) {
                                    upiQrUseBalDue = it
                                    UpiQrPrefs.setUseBalanceDueForQr(context, it)
                                }
                                SettingsSwitchRow("Show QR on Fully Paid Bills", upiQrPaidBills) {
                                    upiQrPaidBills = it
                                    UpiQrPrefs.setShowOnPaidBills(context, it)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Invoice App Branding Footer", fontSize = 14.5.sp, color = TextDark)
                                    Text("Abhi OFF hai — Play Store launch par enable hoga", fontSize = 11.sp, color = TextMuted)
                                }
                                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(6.dp)) {
                                    Text("OFF", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SuccessGreen, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }
                        } else {
                            SettingsSwitchRow("Make Thermal Printer Default", prn.defaultPrinter == "Thermal") {
                                updPrn(prn.copy(defaultPrinter = if (it) "Thermal" else "Regular"))
                            }
                            SettingsSectionHeader("Thermal Receipt Settings")
                            SettingsDropdownRow("Paper Width", prn.thermalPaperWidth, listOf("80mm", "58mm")) { updPrn(prn.copy(thermalPaperWidth = it)) }
                            SettingsDropdownRow("Text Size", prn.thermalTextSize, listOf("Normal", "Large")) { updPrn(prn.copy(thermalTextSize = it)) }
                            SettingsSwitchRow("Print Company Logo", prn.thermalPrintLogo) { updPrn(prn.copy(thermalPrintLogo = it)) }
                            SettingsSwitchRow("Print Address", prn.thermalPrintAddress) { updPrn(prn.copy(thermalPrintAddress = it)) }
                            SettingsSwitchRow("Print Phone Number", prn.thermalPrintPhone) { updPrn(prn.copy(thermalPrintPhone = it)) }
                            SettingsSwitchRow("Print GSTIN", prn.thermalPrintGstin) { updPrn(prn.copy(thermalPrintGstin = it)) }
                            SettingsSwitchRow("Print Bank Details", prn.thermalPrintBank) { updPrn(prn.copy(thermalPrintBank = it)) }
                            SettingsSwitchRow("Print Signature", prn.thermalPrintSign) { updPrn(prn.copy(thermalPrintSign = it)) }
                            SettingsSwitchRow("Print Terms & Conditions", prn.thermalPrintTerms) { updPrn(prn.copy(thermalPrintTerms = it)) }
                            SettingsNavRow("Receipt Footer Greeting", prn.thermalFooterText) { showThermalFooterDialog = true }
                            SettingsSectionHeader("Direct Bluetooth Printer (ESC/POS)")
                            SettingsSwitchRow("Enable Direct Bluetooth Print", btThermalEnabled) {
                                btThermalEnabled = it
                                ThermalPrintPrefs.setFeatureEnabled(context, it)
                            }
                            if (onOpenBtPrinter != null) {
                                val savedPrnName = ThermalPrintPrefs.getSavedName(context)
                                SettingsNavRow(
                                    "Bluetooth Thermal Printer Setup",
                                    if (savedPrnName.isNotBlank()) "Paired: $savedPrnName (${ThermalPrintPrefs.getPaperWidth(context).id})" else "Tap to select paired 58mm/80mm printer",
                                    onOpenBtPrinter
                                )
                            }
                        }
                    }

                    "taxes_gst" -> {
                        if (matches("Tax List GST Slab")) {
                            val slabsLabel = taxGst.taxSlabs.joinToString(", ") {
                                AccountingEngine.formatGstPct(it)
                            }
                            SettingsNavRow("Tax List", slabsLabel) { showTaxListDialog = true }
                        }
                        if (matches("Bulk Update Tax Slab")) {
                            SettingsNavRow("Bulk Update Tax Slab", "Sabhi items ka GST % ek saath update karein", onBulkTaxUpdate)
                        }
                        if (matches("GST")) SettingsSwitchRow("GST", taxGst.gstEnabled) { updTax(taxGst.copy(gstEnabled = it)) }
                        if (matches("HSN SAC Code")) SettingsSwitchRow("HSN/SAC Code", taxGst.hsnSacEnabled) { updTax(taxGst.copy(hsnSacEnabled = it)) }
                        if (matches("Reverse Charge")) SettingsSwitchRow("Reverse Charge", txn.reverseCharge) { updTxn(txn.copy(reverseCharge = it)) }
                        if (matches("State of Supply")) SettingsSwitchRow("State of Supply", txn.stateOfSupplyEnabled) { updTxn(txn.copy(stateOfSupplyEnabled = it)) }
                        if (matches("E-Way Bill No.")) SettingsSwitchRow("E-Way Bill No.", txn.ewayBillNoEnabled) { updTxn(txn.copy(ewayBillNoEnabled = it)) }
                        if (matches("Composite Scheme")) SettingsSwitchRow("Composite Scheme", taxGst.compositeScheme) { updTax(taxGst.copy(compositeScheme = it)) }
                        if (matches("Enable TCS")) {
                            SettingsSwitchRow("Enable TCS", taxGst.tcsEnabled) { updTax(taxGst.copy(tcsEnabled = it)) }
                            if (taxGst.tcsEnabled) {
                                SettingsNavRow("Default TCS Rate", "${taxGst.tcsDefaultPct}% (tap to edit)") { showTcsTdsDialog = "TCS" }
                            }
                        }
                        if (matches("Enable TDS")) {
                            SettingsSwitchRow("Enable TDS", taxGst.tdsEnabled) { updTax(taxGst.copy(tdsEnabled = it)) }
                            if (taxGst.tdsEnabled) {
                                SettingsNavRow("Default TDS Rate", "${taxGst.tdsDefaultPct}% (tap to edit)") { showTcsTdsDialog = "TDS" }
                            }
                        }
                        SettingsSectionHeader("Offline Portal JSON Exports")
                        if (matches("GST Portal JSON GSTR-1 e-Way e-Invoice TDS RCM SAC")) {
                            SettingsSwitchRow("Enable Portal JSON Exports", gstPortalEnabled) {
                                gstPortalEnabled = it
                                GstPortalPrefs.setEnabled(context, it)
                            }
                            if (onOpenGstCompliance != null) {
                                SettingsNavRow(
                                    "GST Portal JSON & TDS/RCM Hub",
                                    "GSTR-1, e-Way Bill, e-Invoice JSON & SAC summary",
                                    onOpenGstCompliance
                                )
                            }
                        }
                    }

                    "party" -> {
                        if (matches("GSTIN Number")) SettingsSwitchRow("GSTIN Number", ptyCfg.gstinEnabled) { updPty(ptyCfg.copy(gstinEnabled = it)) }
                        if (matches("Party Grouping")) SettingsSwitchRow("Party Grouping", ptyCfg.partyGroupingEnabled) { updPty(ptyCfg.copy(partyGroupingEnabled = it)) }
                        if (matches("Party Additional Fields")) {
                            val activeLabels = listOfNotNull(
                                if (ptyCfg.field1Enabled) ptyCfg.field1Label else null,
                                if (ptyCfg.field2Enabled) ptyCfg.field2Label else null,
                                if (ptyCfg.field3Enabled) ptyCfg.field3Label else null,
                                if (ptyCfg.dateFieldEnabled) ptyCfg.dateFieldLabel else null
                            ).joinToString(", ").ifBlank { "None" }
                            SettingsNavRow("Party Additional Fields", activeLabels) { showPartyAddFieldsDialog = true }
                        }
                        if (matches("Party Shipping Address")) SettingsSwitchRow("Party Shipping Address", ptyCfg.shippingAddressEnabled) { updPty(ptyCfg.copy(shippingAddressEnabled = it)) }
                        if (matches("Loyalty Points")) {
                            SettingsSwitchRow("Loyalty Points", ptyCfg.loyaltyPointsEnabled) { updPty(ptyCfg.copy(loyaltyPointsEnabled = it)) }
                            if (ptyCfg.loyaltyPointsEnabled) {
                                SettingsNavRow("Loyalty Earn Rate", "${ptyCfg.loyaltyPointsPer100} pts per ₹100 Sale (tap to edit)") { showLoyaltyRateDialog = true }
                            }
                        }
                    }

                    "item" -> {
                        if (matches("Enable Item")) SettingsSwitchRow("Enable Item", itmCfg.enableItem) { updItm(itmCfg.copy(enableItem = it)) }
                        if (matches("Item Type")) {
                            SettingsDropdownRow("Item Type", itmCfg.itemType, listOf("Products and Services", "Products Only", "Services Only")) {
                                updItm(itmCfg.copy(itemType = it))
                            }
                        }
                        if (matches("Barcode scanning for items")) SettingsSwitchRow("Barcode scanning for items", txn.barcodeScanning) { updTxn(txn.copy(barcodeScanning = it)) }
                        if (matches("Stock maintenance")) SettingsSwitchRow("Stock maintenance", itmCfg.stockMaintenance) { updItm(itmCfg.copy(stockMaintenance = it)) }
                        if (matches("Manufacturing")) SettingsSwitchRow("Manufacturing", itmCfg.manufacturingEnabled) { updItm(itmCfg.copy(manufacturingEnabled = it)) }
                        if (matches("Item Units")) SettingsSwitchRow("Item Units", itmCfg.itemUnitsEnabled) { updItm(itmCfg.copy(itemUnitsEnabled = it)) }
                        if (matches("Default Unit")) {
                            SettingsSwitchRow("Default Unit", itmCfg.defaultUnitEnabled) { updItm(itmCfg.copy(defaultUnitEnabled = it)) }
                            if (itmCfg.defaultUnitEnabled) {
                                SettingsDropdownRow("Select Default Unit", itmCfg.defaultUnit, COMMON_UNITS) { updItm(itmCfg.copy(defaultUnit = it)) }
                            }
                        }
                        if (matches("Item Category")) SettingsSwitchRow("Item Category", itmCfg.itemCategoryEnabled) { updItm(itmCfg.copy(itemCategoryEnabled = it)) }
                        if (matches("Party wise item rate")) SettingsSwitchRow("Party wise item rate", itmCfg.partyWiseItemRate) { updItm(itmCfg.copy(partyWiseItemRate = it)) }
                        if (matches("Wholesale Price")) SettingsSwitchRow("Wholesale Price", itmCfg.wholesalePriceEnabled) { updItm(itmCfg.copy(wholesalePriceEnabled = it)) }
                        if (matches("Quantity Decimal places")) SettingsStepperRow("Quantity (Upto Decimal places)", itmCfg.qtyDecimalPlaces, 0, 4) { updItm(itmCfg.copy(qtyDecimalPlaces = it)) }
                        if (matches("Item wise tax")) SettingsSwitchRow("Item wise tax", itmCfg.itemWiseTax) { updItm(itmCfg.copy(itemWiseTax = it)) }
                        if (matches("Calculate Tax based on MRP")) SettingsSwitchRow("Calculate Tax based on MRP", itmCfg.calculateTaxOnMrp) { updItm(itmCfg.copy(calculateTaxOnMrp = it)) }
                        if (matches("Item wise discount")) SettingsSwitchRow("Item wise discount", itmCfg.itemWiseDiscount) { updItm(itmCfg.copy(itemWiseDiscount = it)) }
                        if (matches("Update Sale Price from TXN")) SettingsSwitchRow("Update Sale Price from TXN", itmCfg.updateSalePriceFromTxn) { updItm(itmCfg.copy(updateSalePriceFromTxn = it)) }
                        if (matches("Additional Item Fields")) {
                            val activeExtras = listOfNotNull(
                                if (itmCfg.showMrpField) "MRP" else null,
                                if (itmCfg.showBatchField) "Batch/Mfg" else null,
                                if (itmCfg.showPackingField) "Packing" else null
                            ).joinToString(", ").ifBlank { "None" }
                            SettingsNavRow("Additional Item Fields", activeExtras) { showAddItemFieldsDialog = true }
                        }
                        if (matches("Item Custom Fields")) {
                            SettingsNavRow(
                                "Item Custom Fields",
                                if (itmCfg.customFieldsEnabled) "${itmCfg.customField1Label}, ${itmCfg.customField2Label}" else "OFF"
                            ) { showItemCustomFieldsDialog = true }
                        }
                        if (matches("Description")) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(itmCfg.descriptionLabel.ifBlank { "Description" }, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f))
                                IconButton(onClick = { showDescLabelDialog = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename Description", tint = TextMuted, modifier = Modifier.size(19.dp))
                                }
                                Switch(checked = itmCfg.descriptionEnabled, onCheckedChange = { updItm(itmCfg.copy(descriptionEnabled = it)) })
                            }
                            HorizontalDivider(color = BorderSubtle)
                        }

                        SettingsSectionHeader("GST")
                        if (matches("HSN SAC Code")) SettingsSwitchRow("HSN/SAC Code", taxGst.hsnSacEnabled) { updTax(taxGst.copy(hsnSacEnabled = it)) }
                    }

                    else -> {
                        Box(modifier = Modifier.padding(14.dp)) {
                            SettingsComingSoonCard(selectedEntry.title)
                        }
                    }
                }
            }
        }
    }

    // ---------- SUB-DIALOGS ----------

    if (showTermsDialog) {
        var tDraft by remember { mutableStateOf(txn.termsText) }
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text("Set Terms & Conditions", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = tDraft, onValueChange = { tDraft = it }, label = { Text("Terms (printed on invoices)") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(termsText = tDraft.trim())); showTermsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showTermsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddFieldsDialog) {
        var en by remember { mutableStateOf(txn.additionalFieldsEnabled) }
        var l1 by remember { mutableStateOf(txn.additionalField1Label) }
        var l2 by remember { mutableStateOf(txn.additionalField2Label) }
        AlertDialog(
            onDismissRequest = { showAddFieldsDialog = false },
            title = { Text("Additional Invoice Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Enable Additional Fields") }
                    OutlinedTextField(value = l1, onValueChange = { l1 = it }, label = { Text("Field 1 Name") }, singleLine = true)
                    OutlinedTextField(value = l2, onValueChange = { l2 = it }, label = { Text("Field 2 Name") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = { updTxn(txn.copy(additionalFieldsEnabled = en, additionalField1Label = l1.trim().ifBlank { "Field 1" }, additionalField2Label = l2.trim().ifBlank { "Field 2" })); showAddFieldsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddFieldsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddChargeDialog) {
        var en by remember { mutableStateOf(txn.additionalChargesEnabled) }
        var lbl by remember { mutableStateOf(txn.additionalChargeLabel) }
        AlertDialog(
            onDismissRequest = { showAddChargeDialog = false },
            title = { Text("Additional Charges", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Show Charge Field on Bills") }
                    OutlinedTextField(value = lbl, onValueChange = { lbl = it }, label = { Text("Label (e.g. Packing / Freight)") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = { updTxn(txn.copy(additionalChargesEnabled = en, additionalChargeLabel = lbl.trim().ifBlank { "Packing / Freight" })); showAddChargeDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddChargeDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCountLabelDialog) {
        var cLbl by remember { mutableStateOf(txn.countLabel) }
        AlertDialog(
            onDismissRequest = { showCountLabelDialog = false },
            title = { Text("Rename Count Field", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = cLbl, onValueChange = { cLbl = it }, label = { Text("Custom Name (e.g. Rolls, Bundles)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(countLabel = cLbl.trim().ifBlank { "Count" })); showCountLabelDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showCountLabelDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPayTermsDialog) {
        var daysStr by remember { mutableStateOf(txn.defaultPaymentTermsDays.toString()) }
        AlertDialog(
            onDismissRequest = { showPayTermsDialog = false },
            title = { Text("Default Payment Terms", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = daysStr, onValueChange = { daysStr = it.filter { ch -> ch.isDigit() } }, label = { Text("Default Due Days (0 = None)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(defaultPaymentTermsDays = daysStr.toIntOrNull() ?: 0)); showPayTermsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showPayTermsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showThemeColorDialog) {
        AlertDialog(
            onDismissRequest = { showThemeColorDialog = false },
            title = { Text("Invoice Theme (Print-Ready B&W)", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Boxed" to "Bordered GST Tax Invoice (B&W)",
                        "Traditional" to "Shree Ganeshay Namah Royal Traditional (B&W)",
                        "Tally" to "Tally Grid Tax Invoice (B&W)",
                        "Classic" to "Classic Modern Invoice (B&W)",
                        "Compact" to "Compact Invoice (B&W)"
                    ).forEach { (k, desc) ->
                        val sel = prn.template == k
                        Surface(
                            color = if (sel) BrandBlueLight else BgLight,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(template = k)) }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = sel, onClick = { updPrn(prn.copy(template = k)) })
                                Column {
                                    Text(k, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text(desc, fontSize = 11.sp, color = TextMuted)
                                }
                            }
                        }
                    }
                    if (prn.template == "Traditional") {
                        var tradHdrDraft by remember(prn.traditionalHeaderText) { mutableStateOf(prn.traditionalHeaderText) }
                        OutlinedTextField(
                            value = tradHdrDraft,
                            onValueChange = {
                                tradHdrDraft = it
                                updPrn(prn.copy(traditionalHeaderText = it))
                            },
                            label = { Text("Top Invocation Header") },
                            placeholder = { Text("|| श्री गणेशाय नमः ||") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(showTraditionalSymbols = !prn.showTraditionalSymbols)) }
                        ) {
                            Checkbox(
                                checked = prn.showTraditionalSymbols,
                                onCheckedChange = { updPrn(prn.copy(showTraditionalSymbols = it)) }
                            )
                            Text("Show Om & Swastika Emblems", fontSize = 12.sp, color = TextDark)
                        }
                    }
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Sabhi invoice formats crisp pure-black B&W print styling use karte hain taaki laser/inkjet print sharp aaye. Theme option layout & borders badalta hai.",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeColorDialog = false }) { Text("Done") } }
        )
    }

    if (showDefaultCopiesDialog) {
        AlertDialog(
            onDismissRequest = { showDefaultCopiesDialog = false },
            title = { Text("Default No. of Copies (1 Multi-Page PDF)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    COPY_OPTIONS.forEach { cp ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(defaultCopies = cp)); showDefaultCopiesDialog = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = prn.defaultCopies == cp, onClick = { updPrn(prn.copy(defaultCopies = cp)); showDefaultCopiesDialog = false })
                            Text(cp, fontSize = 13.5.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDefaultCopiesDialog = false }) { Text("Close") } }
        )
    }

    if (showTxnNamesDialog) {
        var sSale by remember { mutableStateOf(prn.titleSale) }
        var sPur by remember { mutableStateOf(prn.titlePurchase) }
        var sEst by remember { mutableStateOf(prn.titleEstimate) }
        var sPro by remember { mutableStateOf(prn.titleProforma) }
        var sDc by remember { mutableStateOf(prn.titleDeliveryChallan) }
        var sCn by remember { mutableStateOf(prn.titleCreditNote) }
        var sDn by remember { mutableStateOf(prn.titleDebitNote) }
        AlertDialog(
            onDismissRequest = { showTxnNamesDialog = false },
            title = { Text("Change Transaction Names", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = sSale, onValueChange = { sSale = it }, label = { Text("Sale Invoice Title") }, singleLine = true)
                    OutlinedTextField(value = sPur, onValueChange = { sPur = it }, label = { Text("Purchase Title") }, singleLine = true)
                    OutlinedTextField(value = sEst, onValueChange = { sEst = it }, label = { Text("Estimate Title") }, singleLine = true)
                    OutlinedTextField(value = sPro, onValueChange = { sPro = it }, label = { Text("Proforma Title") }, singleLine = true)
                    OutlinedTextField(value = sDc, onValueChange = { sDc = it }, label = { Text("Delivery Challan Title") }, singleLine = true)
                    OutlinedTextField(value = sCn, onValueChange = { sCn = it }, label = { Text("Credit Note Title") }, singleLine = true)
                    OutlinedTextField(value = sDn, onValueChange = { sDn = it }, label = { Text("Debit Note Title") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updPrn(prn.copy(titleSale = sSale.trim(), titlePurchase = sPur.trim(), titleEstimate = sEst.trim(), titleProforma = sPro.trim(), titleDeliveryChallan = sDc.trim(), titleCreditNote = sCn.trim(), titleDebitNote = sDn.trim()))
                    showTxnNamesDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTxnNamesDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTableColsDialog) {
        AlertDialog(
            onDismissRequest = { showTableColsDialog = false },
            title = { Text("Item Table Customization", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSwitchRow("Show HSN / SAC", prn.showColHsn) { updPrn(prn.copy(showColHsn = it)) }
                    SettingsSwitchRow("Show Unit", prn.showColUnit) { updPrn(prn.copy(showColUnit = it)) }
                    SettingsSwitchRow("Show GST %", prn.showColGst) { updPrn(prn.copy(showColGst = it)) }
                    SettingsSwitchRow("Show Discount", prn.showColDiscount) { updPrn(prn.copy(showColDiscount = it)) }
                    SettingsSwitchRow("Show Free Quantity", prn.showColFreeQty) { updPrn(prn.copy(showColFreeQty = it)) }
                    SettingsSwitchRow("Show ${txn.countLabel.ifBlank { "Count" }}", prn.showColCount) { updPrn(prn.copy(showColCount = it)) }
                    SettingsSwitchRow("Show Description / Sizes", prn.showColItemDesc) { updPrn(prn.copy(showColItemDesc = it)) }
                    SettingsSwitchRow("Show Batch / Mfg Date", prn.showColBatchMfg) { updPrn(prn.copy(showColBatchMfg = it)) }
                }
            },
            confirmButton = { TextButton(onClick = { showTableColsDialog = false }) { Text("Done") } }
        )
    }

    if (showSignTextDialog) {
        var sDraft by remember { mutableStateOf(prn.customSignatureText) }
        AlertDialog(
            onDismissRequest = { showSignTextDialog = false },
            title = { Text("Custom Signature Text", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = sDraft, onValueChange = { sDraft = it }, label = { Text("Signature Caption") }, singleLine = true) },
            confirmButton = { Button(onClick = { updPrn(prn.copy(customSignatureText = sDraft.trim().ifBlank { "Authorized Signatory" })); showSignTextDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showSignTextDialog = false }) { Text("Cancel") } }
        )
    }

    if (showThermalFooterDialog) {
        var fDraft by remember { mutableStateOf(prn.thermalFooterText) }
        AlertDialog(
            onDismissRequest = { showThermalFooterDialog = false },
            title = { Text("Thermal Footer Text", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = fDraft, onValueChange = { fDraft = it }, label = { Text("Greeting Text") }, singleLine = true) },
            confirmButton = { Button(onClick = { updPrn(prn.copy(thermalFooterText = fDraft.trim().ifBlank { "Thank You! Visit Again" })); showThermalFooterDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showThermalFooterDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTaxListDialog) {
        var newSlabText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTaxListDialog = false },
            title = { Text("GST Tax Slabs List", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Custom GST % add ya remove karein:", fontSize = 12.sp, color = TextMuted)
                    taxGst.taxSlabs.forEach { slab ->
                        val sLbl = "GST@${AccountingEngine.formatGstPct(slab)}"
                        Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(sLbl, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = TextDark)
                                if (taxGst.taxSlabs.size > 1) {
                                    IconButton(modifier = Modifier.size(40.dp), onClick = {
                                        updTax(taxGst.copy(taxSlabs = taxGst.taxSlabs.filterNot { it == slab }))
                                    }) { Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SaleRed, modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newSlabText,
                            onValueChange = { newSlabText = it },
                            label = { Text("Add Rate %") },
                            placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            val raw = AccountingEngine.parseFiniteDoubleOrNull(newSlabText)
                            val v = raw?.let { AccountingEngine.round2(it) }
                            when {
                                v == null || v !in 0.0..100.0 -> Toast.makeText(context, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                                taxGst.taxSlabs.any { kotlin.math.abs(it - v) < 0.005 } -> Toast.makeText(context, "${AccountingEngine.formatGstPct(v)} pehle se list me hai", Toast.LENGTH_SHORT).show()
                                else -> {
                                    updTax(taxGst.copy(taxSlabs = (taxGst.taxSlabs + v).distinct().sorted()))
                                    newSlabText = ""
                                    Toast.makeText(context, "GST@${AccountingEngine.formatGstPct(v)} added!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { Text("+ Add") }
                    }
                    TextButton(
                        onClick = {
                            updTax(taxGst.copy(taxSlabs = listOf(0.0, 5.0, 12.0, 18.0, 28.0)))
                            Toast.makeText(context, "Default slabs restored", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Reset Default Slabs (0, 5, 12, 18, 28%)", fontSize = 11.5.sp, color = TextMuted)
                    }
                    OutlinedButton(onClick = { showTaxListDialog = false; onBulkTaxUpdate() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Bulk Update Items GST %", fontWeight = FontWeight.Bold, color = BrandBlue)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTaxListDialog = false }) { Text("Done") } }
        )
    }

    showTcsTdsDialog?.let { kind ->
        val isTcs = kind == "TCS"
        var rateStr by remember(kind) { mutableStateOf((if (isTcs) taxGst.tcsDefaultPct else taxGst.tdsDefaultPct).toString()) }
        AlertDialog(
            onDismissRequest = { showTcsTdsDialog = null },
            title = { Text("Default $kind Rate (%)", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = rateStr,
                    onValueChange = { rateStr = it },
                    label = { Text("$kind % (e.g. 0.1 or 1 or 2)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = (AccountingEngine.parseFiniteDoubleOrNull(rateStr) ?: 0.0).coerceIn(0.0, 50.0)
                    updTax(if (isTcs) taxGst.copy(tcsDefaultPct = v) else taxGst.copy(tdsDefaultPct = v))
                    showTcsTdsDialog = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTcsTdsDialog = null }) { Text("Cancel") } }
        )
    }

    if (showAddItemFieldsDialog) {
        AlertDialog(
            onDismissRequest = { showAddItemFieldsDialog = false },
            title = { Text("Additional Item Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSwitchRow("MRP Field", itmCfg.showMrpField) { updItm(itmCfg.copy(showMrpField = it)) }
                    SettingsSwitchRow("Batch No. / Mfg. Date", itmCfg.showBatchField) { updItm(itmCfg.copy(showBatchField = it)) }
                    SettingsSwitchRow("Packing Label", itmCfg.showPackingField) { updItm(itmCfg.copy(showPackingField = it)) }
                }
            },
            confirmButton = { TextButton(onClick = { showAddItemFieldsDialog = false }) { Text("Done") } }
        )
    }

    if (showItemCustomFieldsDialog) {
        var en by remember { mutableStateOf(itmCfg.customFieldsEnabled) }
        var l1 by remember { mutableStateOf(itmCfg.customField1Label) }
        var l2 by remember { mutableStateOf(itmCfg.customField2Label) }
        AlertDialog(
            onDismissRequest = { showItemCustomFieldsDialog = false },
            title = { Text("Item Custom Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Enable Custom Fields on Items") }
                    OutlinedTextField(value = l1, onValueChange = { l1 = it }, label = { Text("Custom Field 1 Name") }, singleLine = true)
                    OutlinedTextField(value = l2, onValueChange = { l2 = it }, label = { Text("Custom Field 2 Name") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updItm(itmCfg.copy(customFieldsEnabled = en, customField1Label = l1.trim().ifBlank { "Brand" }, customField2Label = l2.trim().ifBlank { "Material" }))
                    showItemCustomFieldsDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showItemCustomFieldsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDescLabelDialog) {
        var dLbl by remember { mutableStateOf(itmCfg.descriptionLabel) }
        AlertDialog(
            onDismissRequest = { showDescLabelDialog = false },
            title = { Text("Rename Description Field", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = dLbl, onValueChange = { dLbl = it }, label = { Text("Custom Name (e.g. Specifications)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updItm(itmCfg.copy(descriptionLabel = dLbl.trim().ifBlank { "Description" })); showDescLabelDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showDescLabelDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPartyAddFieldsDialog) {
        var f1En by remember { mutableStateOf(ptyCfg.field1Enabled) }
        var f1Lbl by remember { mutableStateOf(ptyCfg.field1Label) }
        var f1Prn by remember { mutableStateOf(ptyCfg.field1ShowInPrint) }
        var f2En by remember { mutableStateOf(ptyCfg.field2Enabled) }
        var f2Lbl by remember { mutableStateOf(ptyCfg.field2Label) }
        var f2Prn by remember { mutableStateOf(ptyCfg.field2ShowInPrint) }
        var f3En by remember { mutableStateOf(ptyCfg.field3Enabled) }
        var f3Lbl by remember { mutableStateOf(ptyCfg.field3Label) }
        var f3Prn by remember { mutableStateOf(ptyCfg.field3ShowInPrint) }
        var dtEn by remember { mutableStateOf(ptyCfg.dateFieldEnabled) }
        var dtLbl by remember { mutableStateOf(ptyCfg.dateFieldLabel) }
        var dtPrn by remember { mutableStateOf(ptyCfg.dateFieldShowInPrint) }

        AlertDialog(
            onDismissRequest = { showPartyAddFieldsDialog = false },
            title = { Text("Party Additional Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f1En = !f1En }) {
                        Checkbox(checked = f1En, onCheckedChange = { f1En = it })
                        Text("Additional Field 1", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f1En) {
                        OutlinedTextField(value = f1Lbl, onValueChange = { f1Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f1Prn, onCheckedChange = { f1Prn = it })
                        }
                    }

                    HorizontalDivider(color = BorderSubtle)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f2En = !f2En }) {
                        Checkbox(checked = f2En, onCheckedChange = { f2En = it })
                        Text("Additional Field 2", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f2En) {
                        OutlinedTextField(value = f2Lbl, onValueChange = { f2Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f2Prn, onCheckedChange = { f2Prn = it })
                        }
                    }

                    HorizontalDivider(color = BorderSubtle)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f3En = !f3En }) {
                        Checkbox(checked = f3En, onCheckedChange = { f3En = it })
                        Text("Additional Field 3", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f3En) {
                        OutlinedTextField(value = f3Lbl, onValueChange = { f3Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f3Prn, onCheckedChange = { f3Prn = it })
                        }
                    }

                    HorizontalDivider(color = BorderSubtle)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dtEn = !dtEn }) {
                        Checkbox(checked = dtEn, onCheckedChange = { dtEn = it })
                        Text("Date Field", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (dtEn) {
                        OutlinedTextField(value = dtLbl, onValueChange = { dtLbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = dtPrn, onCheckedChange = { dtPrn = it })
                        }
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), onClick = {
                    updPty(
                        ptyCfg.copy(
                            field1Enabled = f1En, field1Label = f1Lbl.trim().ifBlank { "Aadhaar Number" }, field1ShowInPrint = f1Prn,
                            field2Enabled = f2En, field2Label = f2Lbl.trim().ifBlank { "PAN Number" }, field2ShowInPrint = f2Prn,
                            field3Enabled = f3En, field3Label = f3Lbl.trim().ifBlank { "Additional Field 3" }, field3ShowInPrint = f3Prn,
                            dateFieldEnabled = dtEn, dateFieldLabel = dtLbl.trim().ifBlank { "Date Field" }, dateFieldShowInPrint = dtPrn
                        )
                    )
                    showPartyAddFieldsDialog = false
                }) { Text("SAVE") }
            },
            dismissButton = { TextButton(onClick = { showPartyAddFieldsDialog = false }) { Text("CANCEL") } }
        )
    }

    if (showLoyaltyRateDialog) {
        var rText by remember { mutableStateOf(ptyCfg.loyaltyPointsPer100.toString()) }
        AlertDialog(
            onDismissRequest = { showLoyaltyRateDialog = false },
            title = { Text("Loyalty Points Earn Rate", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = rText,
                        onValueChange = { rText = it },
                        label = { Text("Points per ₹100 Sale") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    updPty(ptyCfg.copy(loyaltyPointsPer100 = (AccountingEngine.parseFiniteDoubleOrNull(rText) ?: 1.0).coerceIn(0.0, 100.0)))
                    showLoyaltyRateDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showLoyaltyRateDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String, trailingEdit: (() -> Unit)? = null) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Row(
        modifier = Modifier.fillMaxWidth().background(primarySoft.copy(alpha = 0.55f)).padding(horizontal = 18.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title.uppercase(Locale.US), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, color = primaryTone)
        if (trailingEdit != null) {
            Icon(Icons.Default.Edit, contentDescription = "Edit Firm", tint = primaryTone, modifier = Modifier.size(18.dp).clickable { trailingEdit() })
        }
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f).padding(end = 10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    HorizontalDivider(color = BorderSubtle)
}

@Composable
private fun SettingsNavRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, fontSize = 15.sp, color = TextDark)
            if (value.isNotBlank()) Text(value, fontSize = 11.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(20.dp))
    }
    HorizontalDivider(color = BorderSubtle)
}

@Composable
private fun SettingsDropdownRow(label: String, current: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current, fontSize = 14.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { opt ->
                    DropdownMenuItem(text = { Text(opt, fontWeight = if (opt == current) FontWeight.Bold else FontWeight.Normal) }, onClick = { expanded = false; onSelect(opt) })
                }
            }
        }
    }
    HorizontalDivider(color = BorderSubtle)
}

@Composable
private fun CompactInlineDropdown(current: String, options: List<String>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var exp by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SurfaceTonal).clickable { exp = true }.border(1.dp, BorderSubtle, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(current, fontSize = 13.5.sp, color = TextDark)
            Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = exp, onDismissRequest = { exp = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { exp = false; onSelect(o) }) }
        }
    }
}

@Composable
private fun SettingsStepperRow(label: String, value: Int, minVal: Int, maxVal: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { if (value > minVal) onChange(value - 1) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = TextDark, modifier = Modifier.size(18.dp))
                }
            }
            Text(value.toString(), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, modifier = Modifier.width(26.dp), textAlign = TextAlign.Center)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { if (value < maxVal) onChange(value + 1) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "Increase", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    HorizontalDivider(color = BorderSubtle)
}

@Composable
private fun SettingsComingSoonCard(sectionTitle: String) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Info, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
            Text("$sectionTitle ke andar ke baaki options aapke agle update me add kar diye jayenge.", fontSize = 12.5.sp, color = TextMuted, lineHeight = 17.sp)
        }
    }
}

@Composable
fun SettingsHubDialog(
    pinEnabled: Boolean,
    onFirmSettings: () -> Unit,
    onPinSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onFirmSettings() }) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Business, null, tint = BrandBlue)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Firm Settings & Logo/Sign", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Edit, Delete Firm, Logo, Signature, Bank, UPI", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onPinSettings() }) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, tint = if (pinEnabled) SuccessGreen else TextMuted)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Lock (4-Digit PIN)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(if (pinEnabled) "PIN Lock ON" else "PIN Lock OFF", fontSize = 11.sp, color = if (pinEnabled) SuccessGreen else TextMuted)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
