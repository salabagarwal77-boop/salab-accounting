package com.salab.accounting.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.flags.OnboardingPrefs
import com.salab.accounting.features.flags.OnboardingPresetCard
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.StaffModePrefs
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.pos.PosPrefs
import com.salab.accounting.features.barcode.ReorderPrefs
import com.salab.accounting.features.tracking.BatchExpiryAnalyzer
import com.salab.accounting.features.tracking.BatchInput
import com.salab.accounting.features.tracking.TrackingPrefs
import com.salab.accounting.features.fieldops.FieldOpsPrefs
import com.salab.accounting.features.fieldops.JobWorkBalanceCalculator
import com.salab.accounting.features.fieldops.JobWorkChallanInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

import androidx.compose.ui.focus.FocusManager
import kotlinx.coroutines.CoroutineScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreenHome(
    st: MainScreenState,
    data: MainScreenData,
    drawerState: DrawerState,
    focusManager: FocusManager,
    scope: CoroutineScope,
    clearSearchAndKeyboard: () -> Unit,
    onLaunchRestorePicker: () -> Unit
) {
    val context = LocalContext.current
    val isFirmsLoading = data.isFirmsLoading
    val firms = data.firms
    val activeFirm = data.activeFirm
    val itemCfgMain = data.itemCfgMain
    val parties = data.parties
    val items = data.items
    val txns = data.txns
    val boms = data.boms
    val productions = data.productions
    val banks = data.banks
    val cheques = data.cheques
    val loans = data.loans
    val assets = data.assets
    val godowns = data.godowns
    val liveRmRates = data.liveRmRates

    if (st.viewingParty == null && st.viewingItem == null && !st.showItemEditor && st.invoiceSheetType == null && !st.showManufacturing && !st.showReports && !st.showRateCardEditor && !st.showDeskCrud && !st.showDashboard && !st.showPartyPerformance && !st.showItemPerformance && !st.showCashInHand && !st.showBankAccounts && !st.showSettingsHub && !st.showFeatureHub && !st.showRecurringBillsSheet && !st.showQuickPos && !st.showAutoReorderSheet && !st.showGlobalSearch && !st.showBulkImport && !st.showGstComplianceSheet && !st.showBatchExpirySheet && !st.showSerialWarrantySheet && !st.showMfgYieldSheet && !st.showJobWorkSheet && !st.showRouteBeatSheet && !st.showProjectPnlSheet && !st.showRentalLedgerSheet && st.editingTxn == null) {
        val totGet = parties.filter { it.bal > 0 }.sumOf { it.bal }
        val totGive = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
        var onboardingDone by remember { mutableStateOf(OnboardingPrefs.isDone(context)) }
        val isStaffMode = st.activeRole == AccessRole.STAFF
        val staffPerms = remember(st.activeRole, st.showStaffPinDialog, st.featureRefreshTick) { StaffModePrefs.getPermissions(context) }
        val hideSettingsAndBackup = staffPerms.effectiveLockSettingsAndBackup(st.activeRole)
        val hideBankCash = staffPerms.effectiveHideBankBalances(st.activeRole)
        val hideCostMain = staffPerms.effectiveHidePurchaseCost(st.activeRole)
        val hideProfitMain = staffPerms.effectiveHideProfit(st.activeRole)
        val curSymMain = remember(st.showSettingsHub, st.showFeatureHub, st.featureRefreshTick) { AppPrefs.currencySymbol(context) }
        val curMonth = remember { SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date()) }
        val todayDateStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
        val monthSale = txns.filter { it.type == "Sale" && it.date.startsWith(curMonth) }.sumOf { it.total }
        val todaySale = txns.filter { it.type == "Sale" && it.date == todayDateStr }.sumOf { it.total }
        val allSale = txns.filter { it.type == "Sale" }.sumOf { it.total }
        val pendingRecvCount = parties.count { it.bal > 0 }
        val isSearching = st.isSearchFocused || st.searchQuery.isNotBlank()
        val ptyCfgMain = remember(st.showSettingsHub, st.showFeatureHub, st.featureRefreshTick) { AppPrefs.getPartySettings(context) }
        val partyLatestMap = remember(parties, txns) {
            val byId = HashMap<Long, Pair<String, Long>>()
            val nameToId = HashMap<String, Long>()
            parties.forEach { p ->
                val k = p.name.trim().lowercase(Locale.US)
                if (k.isNotEmpty() && k !in nameToId) nameToId[k] = p.id
            }
            fun bump(pid: Long, dt: String, tid: Long) {
                if (pid == 0L) return
                val cur = byId[pid]
                if (cur == null || dt > cur.first || (dt == cur.first && tid > cur.second)) {
                    byId[pid] = dt to tid
                }
            }
            txns.forEach { t ->
                if (t.type == "Expense" || t.type == "Cash Adjust" || t.type == "Bank Adjust" || t.type == "Bank Transfer" || t.type == "Mfg Overhead") {
                    return@forEach
                }
                val dt = t.date.trim()
                if (t.partyId != 0L) bump(t.partyId, dt, t.id)
                if (t.type == "Transfer") {
                    val link = AccountingEngine.parsePartyXferLink(t.note)
                    if (link != null) {
                        bump(link.fromPartyId, dt, t.id)
                        bump(link.toPartyId, dt, t.id)
                    } else {
                        val parts = t.partyName.split(" → ")
                        if (parts.size == 2) {
                            nameToId[parts[0].trim().lowercase(Locale.US)]?.let { bump(it, dt, t.id) }
                            nameToId[parts[1].trim().lowercase(Locale.US)]?.let { bump(it, dt, t.id) }
                        }
                    }
                } else if (t.partyId == 0L && t.partyName.isNotBlank()) {
                    nameToId[t.partyName.trim().lowercase(Locale.US)]?.let { bump(it, dt, t.id) }
                }
            }
            byId
        }
        val partyGroups = remember(parties) {
            parties.map { it.groupName.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        }
        val partyMetaMap = remember(parties, ptyCfgMain.loyaltyPointsEnabled, st.showPartyDialog, st.showSettingsHub, st.showFeatureHub, st.featureRefreshTick) {
            if (!ptyCfgMain.loyaltyPointsEnabled) emptyMap()
            else parties.associate { it.id to AppPrefs.getPartyMeta(context, it.id) }
        }
        val itemCategoriesMap = remember(items, st.showItemEditor, st.showRateCardEditor, st.showSettingsHub, st.showFeatureHub, st.featureRefreshTick) {
            items.associate { it.id to AppPrefs.getItemMeta(context, it.id).rateRangeGroup?.trim()?.uppercase(Locale.US).orEmpty() }
        }
        val itemCategories = remember(itemCategoriesMap) {
            val cats = itemCategoriesMap.values.filter { it.isNotEmpty() }.distinct().sorted()
            val hasUncat = itemCategoriesMap.values.any { it.isEmpty() }
            if (cats.isNotEmpty() && hasUncat) cats + "Uncategorized" else cats
        }
        LaunchedEffect(itemCategories) {
            if (st.itemCategoryFilter != "All" && st.itemCategoryFilter !in itemCategories) {
                st.itemCategoryFilter = "All"
            }
        }
        LaunchedEffect(partyGroups) {
            if (st.partyGroupFilter != "All" && st.partyGroupFilter !in partyGroups) {
                st.partyGroupFilter = "All"
            }
        }
        val topItemName = remember(items, txns, todayDateStr) {
            val fyRange = computeDatePresetRange("This FY")
            val fyRows = AccountingEngine.computeItemPerformance(
                items = items, txns = txns,
                fromDate = fyRange.first, toDate = fyRange.second,
                asOnIso = todayDateStr, includeZeroSale = false
            )
            val best = fyRows.firstOrNull()
                ?: AccountingEngine.computeItemPerformance(
                    items = items, txns = txns,
                    fromDate = "", toDate = "",
                    asOnIso = todayDateStr, includeZeroSale = false
                ).firstOrNull()
            best?.itemName?.take(16) ?: "-"
        }

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                val lastBackupLabel = remember(st.autoBackupRefreshTick, txns.size) {
                    AppPrefs.getAutoBackupLabel(context)
                }

                SalabSideDrawerContent(
                    activeFirm = activeFirm,
                    firmsCount = firms.size,
                    lastBackupLabel = lastBackupLabel,
                    isStaffMode = isStaffMode,
                    staffLockSettings = staffPerms.lockSettingsAndBackup,
                    staffHideBanks = staffPerms.hideBankBalances,
                    hasOwnerPin = st.savedPin.isNotBlank(),
                    onClose = { scope.launch { drawerState.close() } },
                    onChangeCompany = { st.showCompanySwitcher = true },
                    onAction = { act ->
                        if (hideSettingsAndBackup && act in setOf("features_hub", "settings_hub", "drive_backup", "auto_backup", "backup_phone", "backup_email", "export_json", "import_json", "recycle_bin", "close_fy", "date_lock", "opening_adj", "bulk_tax", "bulk_import", "gst_compliance")) {
                            Toast.makeText(context, "Staff Mode me yeh option locked hai (Owner PIN chahiye)", Toast.LENGTH_SHORT).show()
                            return@SalabSideDrawerContent
                        }
                        if (hideBankCash && act in setOf("banks", "add_bank", "cash", "cash_adjust")) {
                            Toast.makeText(context, "Staff Mode me Bank/Cash balance hidden hai", Toast.LENGTH_SHORT).show()
                            return@SalabSideDrawerContent
                        }
                        if (hideProfitMain && act in setOf("dashboard", "party_performance", "item_performance", "project_pnl")) {
                            Toast.makeText(context, "Staff Mode me Profit/Analytics hidden hai", Toast.LENGTH_SHORT).show()
                            return@SalabSideDrawerContent
                        }
                        when (act) {
                            "parties_all" -> { st.selectedTab = "parties"; st.partyFilter = "all" }
                            "parties_get" -> { st.selectedTab = "parties"; st.partyFilter = "recv" }
                            "parties_give" -> { st.selectedTab = "parties"; st.partyFilter = "pay" }
                            "add_party" -> if (st.activeFirmId != null) { st.editingParty = null; st.showPartyDialog = true } else st.showAddFirmDialog = true
                            "items_all" -> { st.selectedTab = "items" }
                            "add_item" -> if (st.activeFirmId != null) { st.editingItem = null; st.showItemEditor = true } else st.showAddFirmDialog = true
                            "dashboard" -> if (activeFirm != null) st.showDashboard = true else st.showAddFirmDialog = true
                            "party_performance" -> if (activeFirm != null) st.showPartyPerformance = true else st.showAddFirmDialog = true
                            "item_performance" -> if (activeFirm != null) st.showItemPerformance = true else st.showAddFirmDialog = true
                            "reports" -> if (activeFirm != null) { st.reportsInitialId = null; st.showReports = true } else st.showAddFirmDialog = true
                            "low_stock_report" -> if (activeFirm != null) { st.reportsInitialId = "low_stock_summary"; st.showReports = true } else st.showAddFirmDialog = true
                            "sale" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale" } else st.showAddFirmDialog = true
                            "txns_sale" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Sale" }
                            "pay_in" -> if (st.activeFirmId != null) st.paymentDialogType = "Payment-In" else st.showAddFirmDialog = true
                            "txns_pay_in" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Payment-In" }
                            "sale_ret" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale Return" } else st.showAddFirmDialog = true
                            "txns_sale_ret" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Sale Return" }
                            "quotation" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Quotation" } else st.showAddFirmDialog = true
                            "proforma" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Proforma Invoice" } else st.showAddFirmDialog = true
                            "txns_proforma" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Proforma Invoice" }
                            "other_income" -> if (st.activeFirmId != null) st.paymentDialogType = "Other Income" else st.showAddFirmDialog = true
                            "txns_other_income" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Other Income" }
                            "txns_quote" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Quotation" }
                            "sale_order" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale Order" } else st.showAddFirmDialog = true
                            "txns_sale_order" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Sale Order" }
                            "challan" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Delivery Challan" } else st.showAddFirmDialog = true
                            "txns_challan" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Delivery Challan" }
                            "purchase" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Purchase" } else st.showAddFirmDialog = true
                            "txns_purchase" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Purchase" }
                            "pay_out" -> if (st.activeFirmId != null) st.paymentDialogType = "Payment-Out" else st.showAddFirmDialog = true
                            "txns_pay_out" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Payment-Out" }
                            "purch_ret" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Purchase Return" } else st.showAddFirmDialog = true
                            "txns_purch_ret" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Purchase Return" }
                            "purch_order" -> if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Purchase Order" } else st.showAddFirmDialog = true
                            "txns_purch_order" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Purchase Order" }
                            "expense" -> if (st.activeFirmId != null) st.paymentDialogType = "Expense" else st.showAddFirmDialog = true
                            "txns_expense" -> { st.selectedTab = "txns"; st.txnTypeFilter = "Expense" }
                            "bom" -> if (st.activeFirmId != null) { st.mfgDirectFgId = null; st.mfgDirectVariant = ""; st.mfgStartInProduce = false; st.mfgStartInBomEditor = false; st.mfgEditingProd = null; st.showManufacturing = true } else st.showAddFirmDialog = true
                            "banks" -> if (activeFirm != null) { st.openAddBankOnStart = false; st.showBankAccounts = true } else st.showAddFirmDialog = true
                            "add_bank" -> if (activeFirm != null) { st.openAddBankOnStart = true; st.showBankAccounts = true } else st.showAddFirmDialog = true
                            "cash" -> if (activeFirm != null) { st.openCashAdjustOnStart = false; st.showCashInHand = true } else st.showAddFirmDialog = true
                            "cash_adjust" -> if (activeFirm != null) { st.openCashAdjustOnStart = true; st.showCashInHand = true } else st.showAddFirmDialog = true
                            "cheques" -> if (st.activeFirmId != null) { st.deskInitialSection = "cheques"; st.deskOpenAddOnStart = false; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "add_cheque" -> if (st.activeFirmId != null) { st.deskInitialSection = "cheques"; st.deskOpenAddOnStart = true; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "loans" -> if (st.activeFirmId != null) { st.deskInitialSection = "loans"; st.deskOpenAddOnStart = false; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "add_loan" -> if (st.activeFirmId != null) { st.deskInitialSection = "loans"; st.deskOpenAddOnStart = true; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "assets" -> if (st.activeFirmId != null) { st.deskInitialSection = "assets"; st.deskOpenAddOnStart = false; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "add_asset" -> if (st.activeFirmId != null) { st.deskInitialSection = "assets"; st.deskOpenAddOnStart = true; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "godowns" -> if (st.activeFirmId != null) { st.deskInitialSection = "godowns"; st.deskOpenAddOnStart = false; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "add_godown" -> if (st.activeFirmId != null) { st.deskInitialSection = "godowns"; st.deskOpenAddOnStart = true; st.showDeskCrud = true } else st.showAddFirmDialog = true
                            "rate_card" -> if (activeFirm != null) st.showRateCardEditor = true else st.showAddFirmDialog = true
                            "pdf_rate_whole" -> if (activeFirm != null) NativeExportUtils.generateRateCardPdf(context, activeFirm, items, true)
                            "pdf_rate_retail" -> if (activeFirm != null) NativeExportUtils.generateRateCardPdf(context, activeFirm, items, false)
                            "switch_owner" -> st.showOwnerUnlockDialog = true
                            "lock_app" -> { st.isUnlocked = false; st.activeRole = AccessRole.OWNER }
                            "global_search" -> if (activeFirm != null) st.showGlobalSearch = true else st.showAddFirmDialog = true
                            "batch_expiry" -> if (activeFirm != null) st.showBatchExpirySheet = true else st.showAddFirmDialog = true
                            "serial_imei" -> if (activeFirm != null) st.showSerialWarrantySheet = true else st.showAddFirmDialog = true
                            "job_work" -> if (activeFirm != null) st.showJobWorkSheet = true else st.showAddFirmDialog = true
                            "project_pnl" -> if (activeFirm != null) st.showProjectPnlSheet = true else st.showAddFirmDialog = true
                            "rental_ledger" -> if (activeFirm != null) st.showRentalLedgerSheet = true else st.showAddFirmDialog = true
                            "route_beat" -> if (activeFirm != null) st.showRouteBeatSheet = true else st.showAddFirmDialog = true
                            "mfg_yield" -> if (activeFirm != null) st.showMfgYieldSheet = true else st.showAddFirmDialog = true
                            "gst_compliance" -> if (activeFirm != null) st.showGstComplianceSheet = true else st.showAddFirmDialog = true
                            "bulk_import" -> if (activeFirm != null) st.showBulkImport = true else st.showAddFirmDialog = true
                            "auto_reorder" -> if (activeFirm != null) st.showAutoReorderSheet = true else st.showAddFirmDialog = true
                            "barcode_labels" -> if (activeFirm != null && items.isNotEmpty()) st.showBarcodeLabelDialog = true else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
                            "quick_pos" -> if (activeFirm != null) st.showQuickPos = true else st.showAddFirmDialog = true
                            "bt_printer" -> st.showBtPrinterDialog = true
                            "recurring_bills" -> if (activeFirm != null) st.showRecurringBillsSheet = true else st.showAddFirmDialog = true
                            "drive_backup" -> st.showDriveBackupDialog = true
                            "features_hub" -> st.showFeatureHub = true
                            "settings_hub" -> st.showSettingsHub = true
                            "auto_backup" -> st.showAutoBackupDialog = true
                            "backup_phone" -> if (firms.isNotEmpty()) st.backupPickerDest = "phone" else st.showAddFirmDialog = true
                            "backup_email" -> if (firms.isNotEmpty()) st.backupPickerDest = "email" else st.showAddFirmDialog = true
                            "export_json" -> if (firms.isNotEmpty()) st.backupPickerDest = "phone" else st.showAddFirmDialog = true
                            "import_json" -> onLaunchRestorePicker()
                            "export_txns_csv" -> {
                                val h = listOf("Bill No", "Date", "Type", "Party", "Mode", "Bank", "Total", "Paid", "Due", "Note")
                                val r = txns.map { listOf(it.no, it.date, it.type, it.partyName, AccountingEngine.formatPayModeDisplay(it, "Rs."), it.bankName, "%.2f".format(Locale.US, it.total), "%.2f".format(Locale.US, it.paidAmt), "%.2f".format(Locale.US, it.balDue), AccountingEngine.stripInternalTags(it.note)) }
                                NativeExportUtils.exportCsvReport(context, "Salab_Transactions.csv", h, r)
                            }
                            "export_items_csv" -> {
                                val h = listOf("Name", "HSN", "Unit", "GST%", "Sale Rate", "Wholesale", "Cost", "Stock")
                                val r = items.map { listOf(it.name, it.hsn, it.unit, it.gst.toString(), it.saleRate.toString(), it.wholeRate.toString(), it.purchRate.toString(), it.stock.toString()) }
                                NativeExportUtils.exportCsvReport(context, "Salab_Items_Stock.csv", h, r)
                            }
                            "export_gstr1", "export_gstr1_xlsx", "export_gstr2", "export_gstr2_xlsx" -> {
                                if (activeFirm != null) st.pendingGstrExportKind = act else st.showAddFirmDialog = true
                            }
                            "verify_data" -> st.showVerifyData = true
                            "opening_adj" -> if (activeFirm != null) st.showOpeningAdj = true else st.showAddFirmDialog = true
                            "date_lock" -> if (activeFirm != null) st.showDateLock = true else st.showAddFirmDialog = true
                            "recycle_bin" -> if (st.activeFirmId != null) st.showRecycleBin = true else st.showAddFirmDialog = true
                                "audit_trail" -> if (activeFirm != null) st.showAuditTrail = true else st.showAddFirmDialog = true
                            "calculator" -> st.showCalculator = true
                            "bulk_tax" -> if (items.isNotEmpty()) st.showBulkTax = true else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
                            "close_fy" -> if (activeFirm != null) st.showCloseFY = true else st.showAddFirmDialog = true
                        }
                    }
                )
            }
        ) {
            val primaryTone = MaterialTheme.colorScheme.primary
            val primarySoft = MaterialTheme.colorScheme.primaryContainer
            val canvasBg = MaterialTheme.colorScheme.background
            val firmBadgeInitials = remember(activeFirm?.name) {
                activeFirm?.name?.trim()?.split(" ")
                    ?.filter { it.isNotBlank() }
                    ?.take(2)
                    ?.joinToString("") { it.first().uppercase() }
                    ?.ifBlank { "SA" } ?: "SA"
            }
            Scaffold(
                containerColor = canvasBg,
                topBar = {
                    if (!isSearching) Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = CardWhite,
                                titleContentColor = TextDark
                            ),
                            navigationIcon = {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Default.Menu, contentDescription = "Menu", tint = TextDark)
                                }
                            },
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.clickable { if (firms.isNotEmpty()) st.showCompanySwitcher = true else st.showAddFirmDialog = true }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(primarySoft),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = firmBadgeInitials,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = primaryTone,
                                            maxLines = 1
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f, fill = false)) {
                                        Text(
                                            text = when {
                                                activeFirm != null -> activeFirm.name
                                                isFirmsLoading -> "Salab Accounting"
                                                else -> "ADD YOUR FIRM"
                                            },
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.2).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = activeFirm?.let { f ->
                                                val base = f.gstin.ifBlank { f.state }
                                                val fy = AppPrefs.getFirmActiveFy(context, f.id)
                                                if (fy.isNotBlank()) "$base • $fy" else base
                                            } ?: "Salab Accounting: GST & BOM",
                                            fontSize = 11.sp,
                                            color = TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (isStaffMode) {
                                    Surface(
                                        color = WarningLight,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(0.8.dp, WarningOrange.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .padding(end = 10.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { st.showOwnerUnlockDialog = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Default.Lock, contentDescription = "Switch to Owner", tint = WarningOrange, modifier = Modifier.size(14.dp))
                                            Text("STAFF", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = WarningOrange)
                                        }
                                    }
                                } else {
                                    val posTopOn = remember(st.showFeatureHub, st.showSettingsHub, st.featureRefreshTick) { PosPrefs.isEnabled(context) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                                        if (activeFirm != null) {
                                            Surface(
                                                color = SurfaceTonal,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(0.7.dp, BorderSubtle),
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { st.showGlobalSearch = true }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Icons.Default.Search, contentDescription = AppStrings.drawerGlobalSearch, tint = TextDark, modifier = Modifier.size(19.dp))
                                                }
                                            }
                                        }
                                        if (posTopOn && activeFirm != null) {
                                            Surface(
                                                color = SuccessLight,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { st.showQuickPos = true }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Icons.Default.PointOfSale, contentDescription = "Quick POS", tint = SuccessGreen, modifier = Modifier.size(19.dp))
                                                }
                                            }
                                        }
                                        Surface(
                                            color = primarySoft,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { st.showFeatureHub = true }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(Icons.Default.GridView, contentDescription = "Features & Modules", tint = primaryTone, modifier = Modifier.size(19.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        )
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    }
                },
                bottomBar = {
                    if (!isSearching) Surface(color = CardWhite, shadowElevation = 10.dp) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { if (st.activeFirmId != null) st.paymentDialogType = "Payment-In" else st.showAddFirmDialog = true },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = primarySoft,
                                        contentColor = primaryTone
                                    ),
                                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.24f)),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).height(46.dp)
                                ) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(AppStrings.takePayment, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            if (st.activeFirmId == null) {
                                                st.showAddFirmDialog = true
                                            } else {
                                                st.showQuickAddSheet = true
                                            }
                                        },
                                    color = primaryTone,
                                    shape = RoundedCornerShape(16.dp),
                                    shadowElevation = 4.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Add, contentDescription = "Quick Add Menu", tint = Color.White, modifier = Modifier.size(26.dp))
                                    }
                                }
                                Button(
                                    onClick = { if (st.activeFirmId != null) { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale" } else st.showAddFirmDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 1.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).height(46.dp)
                                ) {
                                    Icon(Icons.Default.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(AppStrings.addSale, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Column(modifier = Modifier.padding(padding).imePadding().fillMaxSize()) {
                    // Compact Tabs + Search pinned; collapses TopAppBar/cards/bottomBar while searching so results stay above keyboard
                    if (activeFirm != null) {
                        Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (isSearching) 6.dp else 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!isSearching) {
                                    Surface(
                                        color = SurfaceTonal,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(3.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            TabPill(AppStrings.tabParties, st.selectedTab == "parties", Modifier.weight(1f)) { st.selectedTab = "parties" }
                                            TabPill(AppStrings.tabTransactions, st.selectedTab == "txns", Modifier.weight(1f)) { st.selectedTab = "txns" }
                                            if (itemCfgMain.enableItem) {
                                                TabPill(AppStrings.tabItems, st.selectedTab == "items", Modifier.weight(1f)) { st.selectedTab = "items" }
                                            }
                                        }
                                    }
                                }
                                val searchPlaceholder = when (st.selectedTab) {
                                    "parties" -> AppStrings.searchPartyHint
                                    "items" -> if (itemCfgMain.itemCategoryEnabled) "Search item, HSN, code, category..." else "Search item, HSN, code..."
                                    else -> "Search party, bill no..."
                                }
                                OutlinedTextField(
                                    value = st.searchQuery,
                                    onValueChange = { st.searchQuery = it },
                                    placeholder = { Text(searchPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.5.sp, color = TextMuted) },
                                    leadingIcon = {
                                        if (isSearching) {
                                            IconButton(onClick = { clearSearchAndKeyboard() }, modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)) {
                                                Icon(Icons.Default.ArrowBack, contentDescription = "Close Search", tint = TextDark)
                                            }
                                        } else {
                                            Icon(Icons.Default.Search, contentDescription = "Search", tint = primaryTone, modifier = Modifier.size(20.dp))
                                        }
                                    },
                                    trailingIcon = {
                                        if (st.searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { st.searchQuery = "" }, modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = "Clear Search", tint = TextMuted, modifier = Modifier.size(19.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color.White,
                                        unfocusedContainerColor = SurfaceTonal,
                                        focusedBorderColor = primaryTone,
                                        unfocusedBorderColor = BorderSubtle
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { st.isSearchFocused = it.isFocused }
                                )
                            }
                            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        }
                    }

                    // Main scrollable screen (Summary Cards + Banner + Analytics + Filters + List all slide smoothly up/down)
                    if (isFirmsLoading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = BrandBlue, strokeWidth = 2.5.dp)
                        }
                    } else if (activeFirm == null) {
                        Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Abhi koi firm add nahi hai", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = { st.showAddFirmDialog = true }) {
                                    Text("+ Add Your Firm")
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { onLaunchRestorePicker() }) {
                                    Text("Import Existing JSON Backup")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = if (isSearching) 6.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            if (!isSearching) {
                                if (!onboardingDone) {
                                    item(key = "onboarding_preset_card") {
                                        OnboardingPresetCard(
                                            onApplied = { preset ->
                                                onboardingDone = true
                                                st.featureRefreshTick += 1
                                                Toast.makeText(context, "${preset.label} preset apply ho gaya", Toast.LENGTH_SHORT).show()
                                            },
                                            onSkip = { onboardingDone = true },
                                            onCustomize = {
                                                onboardingDone = true
                                                st.showFeatureHub = true
                                            }
                                        )
                                    }
                                }
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        SummaryCard(
                                            title = AppStrings.youllGet,
                                            value = "$curSymMain %.0f".format(totGet),
                                            sub = "You'll Give: $curSymMain %.0f".format(totGive),
                                            subColor = WarningOrange,
                                            modifier = Modifier.weight(1f).clickable { st.selectedTab = "parties" }
                                        )
                                        SummaryCard(
                                            title = AppStrings.saleThisMonth,
                                            value = "$curSymMain %.0f".format(monthSale),
                                            sub = "Total: $curSymMain %.0f".format(allSale),
                                            subColor = TextMuted,
                                            modifier = Modifier.weight(1f).clickable { st.selectedTab = "txns" }
                                        )
                                    }
                                }

                                val jobWorkOverdueCount = remember(data.jobWorkChallans, todayDateStr, st.featureRefreshTick) {
                                    if (itemCfgMain.enableItem && FieldOpsPrefs.isJobWorkEnabled(context) && data.jobWorkChallans.isNotEmpty()) {
                                        val jInputs = data.jobWorkChallans.map { c ->
                                            JobWorkChallanInput(c.id, c.challanNo, c.karigarId, c.karigarName, c.karigarGstin, c.direction, c.natureOfWork, c.itemId, c.itemName, c.hsn, c.unit, c.qty, c.wastageQty, c.itemValue, c.pieceRate, c.jobCharges, c.challanDate, c.dueDate, c.assetType, c.linkedIssueId)
                                        }
                                        JobWorkBalanceCalculator.computeItc04Summary(jInputs, todayDateStr).overdueIssues.size
                                    } else 0
                                }
                                if (jobWorkOverdueCount > 0) {
                                    item(key = "job_work_itc04_overdue_banner") {
                                        Surface(
                                            color = WarningLight,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(0.9.dp, WarningOrange.copy(alpha = 0.45f)),
                                            modifier = Modifier.fillMaxWidth().clickable { st.showJobWorkSheet = true }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Default.Build, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(17.dp))
                                                Text(
                                                    "$jobWorkOverdueCount job-work challan(s) ITC-04 overdue — tap to check",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = WarningOrange,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }

                                val expiryAlertSum = remember(data.itemBatches, todayDateStr, st.featureRefreshTick) {
                                    if (itemCfgMain.enableItem && TrackingPrefs.isBatchExpiryEnabled(context) && data.itemBatches.isNotEmpty()) {
                                        val list = BatchExpiryAnalyzer.analyzeBatches(
                                            data.itemBatches.map { BatchInput(it.id, it.itemId, it.itemName, it.batchNo, it.mfgDate, it.expiryDate, it.qty, it.mrp, it.purchRate, it.supplierName) },
                                            todayDateStr
                                        )
                                        BatchExpiryAnalyzer.summarize(list)
                                    } else null
                                }
                                if (expiryAlertSum != null && expiryAlertSum.alertCount > 0) {
                                    item(key = "expiry_alert_banner") {
                                        Surface(
                                            color = if (expiryAlertSum.expiredCount > 0) SaleRedLight else WarningLight,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(0.9.dp, (if (expiryAlertSum.expiredCount > 0) SaleRed else WarningOrange).copy(alpha = 0.4f)),
                                            modifier = Modifier.fillMaxWidth().clickable { st.showBatchExpirySheet = true }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Default.EventBusy, contentDescription = null, tint = if (expiryAlertSum.expiredCount > 0) SaleRed else WarningOrange, modifier = Modifier.size(17.dp))
                                                Text(
                                                    "${expiryAlertSum.expiredCount} expired, ${expiryAlertSum.d30Count} expiring ≤30d — tap to inspect",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (expiryAlertSum.expiredCount > 0) SaleRed else WarningOrange,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = if (expiryAlertSum.expiredCount > 0) SaleRed else WarningOrange, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }

                                val lowStockBannerCount = remember(items, st.featureRefreshTick) {
                                    if (itemCfgMain.enableItem && ReorderPrefs.isEnabled(context)) {
                                        items.count { itm ->
                                            !itm.type.equals("Service", true) &&
                                                itm.minStock > 0.0 &&
                                                itm.stock <= itm.minStock
                                        }
                                    } else 0
                                }
                                if (lowStockBannerCount > 0) {
                                    item(key = "low_stock_alert_banner") {
                                        Surface(
                                            color = SaleRedLight,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(0.9.dp, SaleRed.copy(alpha = 0.35f)),
                                            modifier = Modifier.fillMaxWidth().clickable { st.showAutoReorderSheet = true }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Default.Warning, contentDescription = null, tint = SaleRed, modifier = Modifier.size(17.dp))
                                                Text(
                                                    "$lowStockBannerCount item(s) below min stock — tap for Reorder List",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SaleRed,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = SaleRed, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }

                                val dueRecCount = remember(activeFirm.id, st.featureRefreshTick, todayDateStr) {
                                    if (BillingPackPrefs.isRecurringEnabled(context)) BillingPackPrefs.getDueCountForFirm(context, activeFirm.id, todayDateStr) else 0
                                }
                                if (dueRecCount > 0) {
                                    item(key = "recurring_due_banner") {
                                        Surface(
                                            color = WarningLight,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(0.9.dp, WarningOrange.copy(alpha = 0.4f)),
                                            modifier = Modifier.fillMaxWidth().clickable { st.showRecurringBillsSheet = true }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Default.Repeat, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(17.dp))
                                                Text(
                                                    "$dueRecCount recurring bill(s) due — tap to generate",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = WarningOrange,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }

                                if (!hideSettingsAndBackup && !st.dismissBackupBanner && AppPrefs.isBackupDue(context, txns.size)) {
                                    item {
                                        Surface(
                                            color = primarySoft,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.CloudUpload, contentDescription = null, tint = primaryTone, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text("Backup pending • Save local JSON", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = primaryTone, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                TextButton(
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    onClick = {
                                                        st.dismissBackupBanner = true
                                                        val snapFirm = activeFirm
                                                        val snapParties = parties
                                                        val snapItems = items
                                                        val snapTxns = txns
                                                        val snapBoms = boms
                                                        val snapBanks = banks
                                                        val snapProds = productions
                                                        val snapChq = cheques
                                                        val snapLoans = loans
                                                        val snapAssets = assets
                                                        val snapGodowns = godowns
                                                        scope.launch {
                                                            try {
                                                                withContext(Dispatchers.IO) {
                                                                    NativeExportUtils.exportJsonBackup(context, listOf(snapFirm), snapParties, snapItems, snapTxns, snapBoms, snapBanks, snapProds, snapChq, snapLoans, snapAssets, snapGodowns)
                                                                }
                                                                st.autoBackupRefreshTick += 1
                                                            } catch (e: Exception) {
                                                                Toast.makeText(context, "Backup failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    }
                                                ) { Text("Backup", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = primaryTone) }
                                                IconButton(onClick = { st.dismissBackupBanner = true }, modifier = Modifier.size(40.dp)) {
                                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    Surface(
                                        color = CardWhite,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(0.8.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(AppStrings.todaysSale, fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text("$curSymMain %.0f".format(todaySale), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = SuccessGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Box(modifier = Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(BorderSubtle))
                                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(AppStrings.pendingParties, fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text("$pendingRecvCount Due", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = WarningOrange, maxLines = 1)
                                            }
                                            Box(modifier = Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(BorderSubtle))
                                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                                Text(AppStrings.topItem, fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text(topItemName, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }

                            if (st.selectedTab == "parties" && !isSearching) {
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                FilterChip(selected = st.partyFilter == "all", onClick = { st.partyFilter = "all" }, label = { Text("All", fontSize = 11.sp) })
                                                FilterChip(selected = st.partyFilter == "recv", onClick = { st.partyFilter = "recv" }, label = { Text("Get", fontSize = 11.sp) })
                                                FilterChip(selected = st.partyFilter == "pay", onClick = { st.partyFilter = "pay" }, label = { Text("Give", fontSize = 11.sp) })
                                            }
                                            TextButton(
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                onClick = { st.sortByAZ = !st.sortByAZ }
                                            ) {
                                                Icon(Icons.Default.SwapVert, contentDescription = "Sort", tint = BrandBlue, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(2.dp))
                                                Text(if (st.sortByAZ) "A-Z" else "Latest", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        if (ptyCfgMain.partyGroupingEnabled && partyGroups.size > 1) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                FilterChip(
                                                    selected = st.partyGroupFilter == "All",
                                                    onClick = { st.partyGroupFilter = "All" },
                                                    label = { Text("All Groups", fontSize = 10.5.sp) }
                                                )
                                                partyGroups.forEach { grp ->
                                                    FilterChip(
                                                        selected = st.partyGroupFilter == grp,
                                                        onClick = { st.partyGroupFilter = grp },
                                                        label = { Text(grp, fontSize = 10.5.sp) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (st.selectedTab == "txns" && !isSearching) {
                                item {
                                    val coreTxnFilters = listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Expense")
                                    val quickRowFilters = if (st.txnTypeFilter !in coreTxnFilters) {
                                        listOf("All", st.txnTypeFilter) + coreTxnFilters.drop(1)
                                    } else coreTxnFilters
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            quickRowFilters.forEach { tf ->
                                                FilterChip(
                                                    selected = st.txnTypeFilter == tf,
                                                    onClick = { st.txnTypeFilter = tf },
                                                    label = { Text(txnFilterShortLabel(tf), fontSize = 11.sp, maxLines = 1) }
                                                )
                                            }
                                            Surface(
                                                color = if (st.txnTypeFilter !in coreTxnFilters) primarySoft else CardWhite,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, if (st.txnTypeFilter !in coreTxnFilters) primaryTone else BorderSubtle),
                                                modifier = Modifier
                                                    .align(Alignment.CenterVertically)
                                                    .clickable { st.showTxnFilterSheet = true }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Default.Tune, contentDescription = "More Filters", tint = primaryTone, modifier = Modifier.size(14.dp))
                                                    Text("More", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = primaryTone, maxLines = 1)
                                                }
                                            }
                                        }
                                        Surface(
                                            color = if (st.txnDateFilter == "All") CardWhite else primarySoft,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, if (st.txnDateFilter == "All") BorderSubtle else primaryTone.copy(alpha = 0.4f)),
                                            modifier = Modifier.clickable {
                                                st.txnDateFilter = when (st.txnDateFilter) {
                                                    "All" -> "Month"
                                                    "Month" -> "Today"
                                                    else -> "All"
                                                }
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(Icons.Default.CalendarToday, contentDescription = "Date Filter", tint = primaryTone, modifier = Modifier.size(12.dp))
                                                Text(st.txnDateFilter, fontSize = 11.sp, color = primaryTone, fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            when (st.selectedTab) {
                                "parties" -> {
                                    val qTrim = st.searchQuery.trim()
                                    val filtered = parties
                                        .filter { p ->
                                            qTrim.isEmpty() ||
                                                p.name.contains(qTrim, ignoreCase = true) ||
                                                p.phone.contains(qTrim, ignoreCase = true) ||
                                                p.groupName.contains(qTrim, ignoreCase = true)
                                        }
                                        .filter { p ->
                                            if (isSearching) true else when (st.partyFilter) {
                                                "recv" -> p.bal > 0
                                                "pay" -> p.bal < 0
                                                else -> true
                                            }
                                        }
                                        .filter { p ->
                                            isSearching || !ptyCfgMain.partyGroupingEnabled || st.partyGroupFilter == "All" ||
                                                p.groupName.trim().equals(st.partyGroupFilter, ignoreCase = true)
                                        }
                                        .let { list ->
                                            if (st.sortByAZ) list.sortedBy { it.name.lowercase(Locale.US) }
                                            else list.sortedWith(
                                                compareByDescending<PartyEntity> { p -> partyLatestMap[p.id]?.first.orEmpty() }
                                                    .thenByDescending { p -> partyLatestMap[p.id]?.second ?: 0L }
                                                    .thenByDescending { it.id }
                                            )
                                        }
                                    if (isSearching) {
                                        item(key = "search_party_hdr") {
                                            Text(
                                                "${filtered.size} ${if (filtered.size == 1) "party" else "parties"} found",
                                                fontSize = 11.5.sp,
                                                color = TextMuted,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (filtered.isEmpty()) {
                                        item(key = "empty_parties") {
                                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                                Column(
                                                    modifier = Modifier.padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(if (qTrim.isNotEmpty()) "\"$qTrim\" ke naam se koi party nahi mili." else "Is filter me koi party nahi hai.", fontSize = 13.sp, color = TextMuted)
                                                    if (qTrim.isNotEmpty()) {
                                                        OutlinedButton(onClick = { clearSearchAndKeyboard() }) { Text("Clear Search") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    items(filtered, key = { it.id }) { p ->
                                        val pMetaRow = if (ptyCfgMain.loyaltyPointsEnabled) partyMetaMap[p.id] else null
                                        val pts = if (pMetaRow != null) AccountingEngine.computePartyLoyaltyPoints(p.id, pMetaRow.openingLoyaltyPoints, ptyCfgMain.loyaltyPointsPer100, txns) else 0.0
                                        val lastTxnDt = partyLatestMap[p.id]?.first.orEmpty()
                                        val subParts = buildList {
                                            if (ptyCfgMain.partyGroupingEnabled && p.groupName.isNotBlank()) add(p.groupName)
                                            add(p.phone.ifBlank { p.state })
                                            if (!st.sortByAZ && lastTxnDt.isNotBlank()) add(formatDisplayDateSlash(lastTxnDt))
                                            if (ptyCfgMain.loyaltyPointsEnabled && pts > 0.0) add("${"%.0f".format(pts)} pts")
                                        }.joinToString(" • ")
                                        Box(modifier = Modifier.clickable {
                                            clearSearchAndKeyboard()
                                            st.viewingParty = p
                                        }) {
                                            ListCard(
                                                title = p.name.uppercase(),
                                                sub = subParts,
                                                amount = "$curSymMain %.2f".format(kotlin.math.abs(p.bal)),
                                                tag = if (p.bal >= 0) "You'll Get" else "You'll Give",
                                                amtColor = if (p.bal >= 0) SuccessGreen else WarningOrange
                                            )
                                        }
                                    }
                                }
                                "items" -> {
                                    if (!isSearching) {
                                        item {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        listOf("All", "Variants", "Low Stock", "Goods", "Services").forEach { f ->
                                                            FilterChip(
                                                                selected = st.itemFilter == f,
                                                                onClick = { st.itemFilter = f },
                                                                label = { Text(f, fontSize = 11.sp) }
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        color = BrandBlueLight,
                                                        shape = RoundedCornerShape(20.dp),
                                                        modifier = Modifier.clickable {
                                                            st.editingItem = null
                                                            st.showItemEditor = true
                                                        }
                                                    ) {
                                                        Text(
                                                            "+ New Item",
                                                            color = BrandBlue,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 11.5.sp,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                                        )
                                                    }
                                                }
                                                if (itemCfgMain.itemCategoryEnabled && itemCategories.isNotEmpty()) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            FilterChip(
                                                                selected = st.itemCategoryFilter == "All",
                                                                onClick = { st.itemCategoryFilter = "All" },
                                                                label = { Text("All Categories", fontSize = 10.5.sp) }
                                                            )
                                                            itemCategories.forEach { cat ->
                                                                FilterChip(
                                                                    selected = st.itemCategoryFilter == cat,
                                                                    onClick = { st.itemCategoryFilter = cat },
                                                                    label = { Text(cat, fontSize = 10.5.sp) }
                                                                )
                                                            }
                                                        }
                                                        FilterChip(
                                                            selected = st.groupItemsByCategory,
                                                            onClick = { st.groupItemsByCategory = !st.groupItemsByCategory },
                                                            leadingIcon = { Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                                            label = { Text(if (st.groupItemsByCategory) "Grouped" else "Group", fontSize = 10.5.sp) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    val qTrim = st.searchQuery.trim()
                                    val filtered = items
                                        .filter { itm ->
                                            val cat = itemCategoriesMap[itm.id].orEmpty()
                                            qTrim.isEmpty() ||
                                                itm.name.contains(qTrim, ignoreCase = true) ||
                                                itm.hsn.contains(qTrim, ignoreCase = true) ||
                                                itm.code.contains(qTrim, ignoreCase = true) ||
                                                (itemCfgMain.itemCategoryEnabled && cat.contains(qTrim, ignoreCase = true))
                                        }
                                        .filter { itm ->
                                            if (isSearching) true else when (st.itemFilter) {
                                                "Variants" -> parseVariants(itm.variantsJson).isNotEmpty()
                                                "Low Stock" -> itm.stock <= 0.0 || (itm.minStock > 0.0 && itm.stock <= itm.minStock)
                                                "Goods" -> itm.type != "Service"
                                                "Services" -> itm.type == "Service"
                                                else -> true
                                            }
                                        }
                                        .filter { itm ->
                                            if (isSearching || !itemCfgMain.itemCategoryEnabled || st.itemCategoryFilter == "All") true
                                            else {
                                                val cat = itemCategoriesMap[itm.id].orEmpty()
                                                if (st.itemCategoryFilter == "Uncategorized") cat.isEmpty() else cat == st.itemCategoryFilter
                                            }
                                        }
                                    if (isSearching) {
                                        item(key = "search_item_hdr") {
                                            Text(
                                                "${filtered.size} ${if (filtered.size == 1) "item" else "items"} found",
                                                fontSize = 11.5.sp,
                                                color = TextMuted,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (filtered.isEmpty()) {
                                        item(key = "empty_items") {
                                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                                Column(
                                                    modifier = Modifier.padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(if (qTrim.isNotEmpty()) "\"$qTrim\" se koi item nahi mila." else "Is category / filter me koi item nahi hai.", fontSize = 13.sp, color = TextMuted)
                                                    if (qTrim.isNotEmpty()) {
                                                        OutlinedButton(onClick = { clearSearchAndKeyboard() }) { Text("Clear Search") }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    val groupedEntries: List<Pair<String, List<ItemEntity>>> = if (!isSearching && itemCfgMain.itemCategoryEnabled && st.groupItemsByCategory && itemCategories.isNotEmpty()) {
                                        filtered.groupBy { itemCategoriesMap[it.id].orEmpty().ifBlank { "UNCATEGORIZED" } }
                                            .entries
                                            .sortedWith(compareBy<Map.Entry<String, List<ItemEntity>>> { if (it.key == "UNCATEGORIZED") 1 else 0 }.thenBy { it.key })
                                            .map { it.key to it.value.sortedBy { x -> x.name.lowercase(Locale.US) } }
                                    } else {
                                        listOf("" to filtered)
                                    }

                                    groupedEntries.forEach { (catTitle, catItems) ->
                                        if (catTitle.isNotEmpty()) {
                                            item(key = "cat_hdr_$catTitle") {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(catTitle, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                                    Text("${catItems.size} items", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                        items(catItems, key = { it.id }) { itm ->
                                            val vars = remember(itm.variantsJson) { parseVariants(itm.variantsJson) }
                                            val mfgCost = remember(itm.id, itm.purchRate, boms, liveRmRates) {
                                                AccountingEngine.computeItemBomMfgCost(itm, boms, "", liveRmRates)
                                            }
                                            val catBadge = if (itemCfgMain.itemCategoryEnabled) itemCategoriesMap[itm.id].orEmpty() else ""
                                            val isLow = itm.stock <= 0.0 || (itm.minStock > 0.0 && itm.stock <= itm.minStock)
                                            Surface(
                                                color = CardWhite,
                                                shape = RoundedCornerShape(14.dp),
                                                border = BorderStroke(1.dp, BorderSubtle),
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    clearSearchAndKeyboard()
                                                    st.viewingItem = itm
                                                }
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                                ) {
                                                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                            ) {
                                                                if (vars.isNotEmpty()) {
                                                                    Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                                                        Text(
                                                                            "${vars.size} Sizes",
                                                                            fontSize = 10.sp,
                                                                            fontWeight = FontWeight.Bold,
                                                                            color = BrandBlue,
                                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                        )
                                                                    }
                                                                }
                                                                Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(6.dp)) {
                                                                    Text(
                                                                        itm.type.uppercase(),
                                                                        fontSize = 10.sp,
                                                                        fontWeight = FontWeight.Bold,
                                                                        color = Color(0xFF475569),
                                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                                    )
                                                                }
                                                                if (catBadge.isNotEmpty() && catTitle.isEmpty()) {
                                                                    Text(catBadge, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                                }
                                                            }
                                                            IconButton(
                                                                modifier = Modifier.size(40.dp),
                                                                onClick = {
                                                                    clearSearchAndKeyboard()
                                                                    st.editingItem = itm
                                                                    st.showItemEditor = true
                                                                }
                                                            ) {
                                                                Icon(Icons.Default.Edit, contentDescription = "Edit Item", tint = BrandBlue, modifier = Modifier.size(18.dp))
                                                            }
                                                        }
                                                        Text(
                                                            itm.name.uppercase(),
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = TextDark,
                                                            lineHeight = 19.sp,
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text("Sale Price", fontSize = 11.sp, color = TextMuted)
                                                            Text("$curSymMain %.0f".format(itm.saleRate), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text("Purchase Price", fontSize = 11.sp, color = TextMuted)
                                                            Text(if (hideCostMain) "•••" else "$curSymMain %.0f".format(itm.purchRate), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                                        }
                                                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                                            Text("In Stock", fontSize = 11.sp, color = TextMuted)
                                                            Text(
                                                                "%.1f".format(itm.stock),
                                                                fontSize = 14.5.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                color = if (isLow) SaleRed else SuccessGreen
                                                            )
                                                        }
                                                    }
                                                    if (mfgCost > 0.0) {
                                                        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f), thickness = 0.8.dp)
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Column {
                                                                Text("MFG. Cost", fontSize = 10.5.sp, color = TextMuted)
                                                                Text(if (hideCostMain) "•••" else "$curSymMain %.2f".format(mfgCost), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                                            }
                                                            if (vars.isNotEmpty()) {
                                                                Text(
                                                                    "Tap for variants & history →",
                                                                    fontSize = 10.5.sp,
                                                                    color = BrandBlue,
                                                                    fontWeight = FontWeight.Medium
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val qTrim = st.searchQuery.trim()
                                    val todayStr = todayDateStr
                                    val filtered = txns
                                        .filter {
                                            qTrim.isEmpty() ||
                                                it.partyName.contains(qTrim, ignoreCase = true) ||
                                                it.no.contains(qTrim, ignoreCase = true) ||
                                                it.type.contains(qTrim, ignoreCase = true)
                                        }
                                        .filter { isSearching || st.txnTypeFilter == "All" || it.type == st.txnTypeFilter }
                                        .filter {
                                            if (isSearching) true else when (st.txnDateFilter) {
                                                "Today" -> it.date == todayStr
                                                "Month" -> it.date.startsWith(curMonth)
                                                else -> true
                                            }
                                        }
                                    if (isSearching) {
                                        item(key = "search_txn_hdr") {
                                            Text(
                                                "${filtered.size} ${if (filtered.size == 1) "entry" else "entries"} found",
                                                fontSize = 11.5.sp,
                                                color = TextMuted,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (filtered.isEmpty()) {
                                        item(key = "empty_txns") {
                                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                                Column(
                                                    modifier = Modifier.padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(if (qTrim.isNotEmpty()) "\"$qTrim\" se koi transaction nahi mila." else "Is filter me koi transaction nahi hai.", fontSize = 13.sp, color = TextMuted)
                                                    if (qTrim.isNotEmpty()) {
                                                        OutlinedButton(onClick = { clearSearchAndKeyboard() }) { Text("Clear Search") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    items(filtered, key = { it.id }) { t ->
                                        Box(modifier = Modifier.clickable {
                                            clearSearchAndKeyboard()
                                            if (t.type in INVOICE_VOUCHER_TYPES) {
                                                st.editingInvoiceTxn = t
                                                st.startInvoiceInViewMode = true
                                                st.initialPartyForVoucher = null
                                                st.invoiceSheetType = t.type
                                            } else {
                                                st.editingTxn = t
                                            }
                                        }) {
                                            val attCount = TxnAttachmentCodec.parseAttachmentNames(t.note).size
                                            ListCard(
                                                title = t.partyName.ifBlank { t.type },
                                                sub = "${t.type} ${if (t.no.isNotBlank()) "#${t.no}" else ""} • ${t.date}",
                                                amount = "$curSymMain %.2f".format(t.total),
                                                tag = if (attCount > 0) "$attCount Photo${if (attCount > 1) "s" else ""}" else "Edit / PDF",
                                                amtColor = BrandBlue
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }


}
