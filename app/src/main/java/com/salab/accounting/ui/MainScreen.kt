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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(db: AppDatabase, onThemeChanged: (String) -> Unit = {}) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val dao = db.dao()

    var savedPin by remember { mutableStateOf(AppPrefs.getPin(context)) }
    var isUnlocked by remember { mutableStateOf(savedPin.isBlank()) }
    var showPinDialog by remember { mutableStateOf(false) }
    var dismissBackupBanner by remember { mutableStateOf(false) }

    if (!isUnlocked && savedPin.isNotBlank()) {
        PinLockScreen(expectedPin = savedPin, onUnlocked = { isUnlocked = true })
        return
    }

    val firmsOrNull by dao.observeFirms().collectAsState(initial = null)
    val isFirmsLoading = firmsOrNull == null
    val firms = firmsOrNull ?: emptyList()
    var activeFirmId by remember { mutableStateOf<Long?>(AppPrefs.getActiveFirmId(context).takeIf { it != 0L }) }

    LaunchedEffect(firmsOrNull) {
        val loaded = firmsOrNull ?: return@LaunchedEffect
        if (loaded.isEmpty()) {
            activeFirmId = null
        } else if (activeFirmId == null || loaded.none { it.id == activeFirmId }) {
            val savedId = AppPrefs.getActiveFirmId(context)
            val chosen = loaded.find { it.id == savedId }?.id ?: loaded.first().id
            activeFirmId = chosen
            AppPrefs.setActiveFirmId(context, chosen)
        }
    }

    LaunchedEffect(activeFirmId) {
        activeFirmId?.let { AppPrefs.setActiveFirmId(context, it) }
    }

    // Silent Auto Backup trigger on app launch when interval elapsed
    LaunchedEffect(firms.size) {
        if (firms.isNotEmpty() && AppPrefs.isAutoBackupIntervalDue(context)) {
            withContext(Dispatchers.IO) {
                NativeExportUtils.exportMultiFirmBackup(context, dao, firms, destination = "auto", autoSilent = true)
            }
        }
    }

    val activeFirm = firms.find { it.id == activeFirmId } ?: firms.firstOrNull()
    val itemCfgMain = AppPrefs.getItemSettings(context)
    val parties by (activeFirmId?.let { dao.observeParties(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val items by (activeFirmId?.let { dao.observeItems(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val txns by (activeFirmId?.let { dao.observeTxns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val boms by (activeFirmId?.let { dao.observeBoms(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val productions by (activeFirmId?.let { dao.observeProductions(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val banks by (activeFirmId?.let { dao.observeBanks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val cheques by (activeFirmId?.let { dao.observeCheques(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val loans by (activeFirmId?.let { dao.observeLoans(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val assets by (activeFirmId?.let { dao.observeAssets(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val godowns by (activeFirmId?.let { dao.observeGodowns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val openingPurchRates = remember(items) {
        AppPrefs.getOpeningPurchRatesMap(context, items)
    }
    val liveRmRates = remember(items, txns, productions, openingPurchRates, boms) {
        AccountingEngine.computeRawMaterialCostRates(items, txns, productions, openingPurchRates, boms)
    }

    // Automatic Ind AS 2 Moving Weighted Average catch-up for existing items & saved BOM formulas
    LaunchedEffect(activeFirmId, items.isNotEmpty(), txns.size, productions.size) {
        val fid = activeFirmId ?: return@LaunchedEffect
        if (items.isEmpty() || (txns.isEmpty() && productions.isEmpty())) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val allIds = items.map { it.id }.toSet()
            val opRates = AppPrefs.captureMissingOpeningPurchRates(context, items, allIds)
            AccountingEngine.syncAllItemsAndBomsMovingAvg(db, fid, opRates)
        }
    }

    var selectedTab by remember { mutableStateOf("parties") }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchFocused by remember { mutableStateOf(false) }
    var partyFilter by remember { mutableStateOf("all") } // all, recv, pay
    var partyGroupFilter by remember { mutableStateOf("All") }
    var txnTypeFilter by remember { mutableStateOf("All") }
    var txnDateFilter by remember { mutableStateOf("All") } // All, Today, Month
    var sortByAZ by remember { mutableStateOf(false) } // Default: Latest entry first
    var itemCategoryFilter by remember { mutableStateOf("All") }
    var groupItemsByCategory by remember { mutableStateOf(false) }

    fun clearSearchAndKeyboard() {
        searchQuery = ""
        isSearchFocused = false
        focusManager.clearFocus()
    }

    LaunchedEffect(activeFirmId) {
        partyGroupFilter = "All"
        itemCategoryFilter = "All"
        clearSearchAndKeyboard()
    }

    var showAddFirmDialog by remember { mutableStateOf(false) }
    var showPartyDialog by remember { mutableStateOf(false) }
    var editingParty by remember { mutableStateOf<PartyEntity?>(null) }
    var viewingParty by remember { mutableStateOf<PartyEntity?>(null) }

    var showItemDialog by remember { mutableStateOf(false) }
    var showItemEditor by remember { mutableStateOf(false) }
    var viewingItem by remember { mutableStateOf<ItemEntity?>(null) }
    var editingItem by remember { mutableStateOf<ItemEntity?>(null) }
    var adjustingItem by remember { mutableStateOf<ItemEntity?>(null) }
    var adjustingVariantName by remember { mutableStateOf("") }
    var itemFilter by remember { mutableStateOf("All") }
    var mfgDirectFgId by remember { mutableStateOf<Long?>(null) }
    var mfgDirectVariant by remember { mutableStateOf("") }
    var mfgStartInProduce by remember { mutableStateOf(false) }
    var mfgStartInBomEditor by remember { mutableStateOf(false) }
    var mfgEditingProd by remember { mutableStateOf<ProductionEntity?>(null) }

    var paymentDialogType by remember { mutableStateOf<String?>(null) }
    var invoiceSheetType by remember { mutableStateOf<String?>(null) }
    var showManufacturing by remember { mutableStateOf(false) }
    var showReports by remember { mutableStateOf(false) }
    var reportsInitialId by remember { mutableStateOf<String?>(null) }
    var showRateCardEditor by remember { mutableStateOf(false) }
    var showFirmSettings by remember { mutableStateOf(false) }
    var editingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var showDeskCrud by remember { mutableStateOf(false) }
    var matrixItem by remember { mutableStateOf<ItemEntity?>(null) }
    var justSavedTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var editingInvoiceTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var startInvoiceInViewMode by remember { mutableStateOf(false) }
    var initialPartyForVoucher by remember { mutableStateOf<PartyEntity?>(null) }
    var historyItem by remember { mutableStateOf<ItemEntity?>(null) }
    var showQuickAddSheet by remember { mutableStateOf(false) }
    var showTxnFilterSheet by remember { mutableStateOf(false) }
    var showDashboard by remember { mutableStateOf(false) }
    var showPartyPerformance by remember { mutableStateOf(false) }
    var showItemPerformance by remember { mutableStateOf(false) }
    var showBankAccounts by remember { mutableStateOf(false) }
    var openAddBankOnStart by remember { mutableStateOf(false) }
    var showCashInHand by remember { mutableStateOf(false) }
    var openCashAdjustOnStart by remember { mutableStateOf(false) }
    var deskInitialSection by remember { mutableStateOf("cheques") }
    var deskOpenAddOnStart by remember { mutableStateOf(false) }
    var showCompanySwitcher by remember { mutableStateOf(false) }
    var showSettingsHub by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab) {
        searchQuery = ""
        isSearchFocused = false
        focusManager.clearFocus()
    }
    LaunchedEffect(selectedTab, showSettingsHub) {
        if (!showSettingsHub && selectedTab == "items" && !AppPrefs.getItemSettings(context).enableItem) {
            selectedTab = "parties"
        }
    }
    var showCalculator by remember { mutableStateOf(false) }
    var showVerifyData by remember { mutableStateOf(false) }
    var showRecycleBin by remember { mutableStateOf(false) }
    var showAuditTrail by remember { mutableStateOf(false) }
    var pendingGstrExportKind by remember { mutableStateOf<String?>(null) }
    var showBulkTax by remember { mutableStateOf(false) }
    var showCloseFY by remember { mutableStateOf(false) }
    var showDateLock by remember { mutableStateOf(false) }
    var showOpeningAdj by remember { mutableStateOf(false) }
    var editingFirmTarget by remember { mutableStateOf<FirmEntity?>(null) }
    var backupPickerDest by remember { mutableStateOf<String?>(null) }
    var showAutoBackupDialog by remember { mutableStateOf(false) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }
    var pendingRestorePreview by remember { mutableStateOf<JsonBackupImporter.BackupPreview?>(null) }
    var returnToMoneySheet by remember { mutableStateOf<String?>(null) }
    var autoBackupRefreshTick by remember { mutableStateOf(0) }
    var fyClosedResult by remember { mutableStateOf<Pair<FirmEntity, JsonBackupImporter.CloseFyResult>?>(null) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    // Layered Hardware/Gesture Back Button Handler: closes topmost overlay / drawer / screen before exiting app
    val hasActiveOverlay = drawerState.isOpen ||
        invoiceSheetType != null ||
        editingTxn != null ||
        showManufacturing ||
        showItemEditor ||
        viewingItem != null ||
        viewingParty != null ||
        showSettingsHub ||
        showReports ||
        showRateCardEditor ||
        showBankAccounts ||
        showCashInHand ||
        showDeskCrud ||
        showDashboard ||
        showPartyPerformance ||
        showItemPerformance ||
        showRecycleBin ||
        showAuditTrail ||
        pendingGstrExportKind != null ||
        showVerifyData ||
        showCalculator ||
        showBulkTax ||
        showCloseFY ||
        showDateLock ||
        showOpeningAdj ||
        showCompanySwitcher ||
        showQuickAddSheet ||
        showTxnFilterSheet ||
        showAutoBackupDialog ||
        showPartyDialog ||
        showFirmSettings ||
        showAddFirmDialog ||
        showPinDialog ||
        paymentDialogType != null ||
        adjustingItem != null ||
        historyItem != null ||
        searchQuery.isNotEmpty() ||
        isSearchFocused ||
        selectedTab != "parties"

    BackHandler(enabled = hasActiveOverlay) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            showQuickAddSheet -> showQuickAddSheet = false
            showTxnFilterSheet -> showTxnFilterSheet = false
            showPinDialog -> showPinDialog = false
            showRecycleBin -> showRecycleBin = false
            showAuditTrail -> showAuditTrail = false
            pendingGstrExportKind != null -> pendingGstrExportKind = null
            showVerifyData -> showVerifyData = false
            showCalculator -> showCalculator = false
            showBulkTax -> showBulkTax = false
            showCloseFY -> showCloseFY = false
            showDateLock -> showDateLock = false
            showOpeningAdj -> showOpeningAdj = false
            showAutoBackupDialog -> showAutoBackupDialog = false
            showCompanySwitcher -> showCompanySwitcher = false
            showPartyDialog -> { showPartyDialog = false; editingParty = null }
            showFirmSettings -> { showFirmSettings = false; editingFirmTarget = null }
            showAddFirmDialog -> showAddFirmDialog = false
            paymentDialogType != null -> paymentDialogType = null
            adjustingItem != null -> { adjustingItem = null; adjustingVariantName = "" }
            historyItem != null -> historyItem = null
            invoiceSheetType != null -> {
                invoiceSheetType = null
                editingInvoiceTxn = null
                startInvoiceInViewMode = false
                initialPartyForVoucher = null
            }
            editingTxn != null -> editingTxn = null
            showManufacturing -> {
                showManufacturing = false
                mfgDirectFgId = null
                mfgDirectVariant = ""
                mfgStartInProduce = false
                mfgStartInBomEditor = false
                mfgEditingProd = null
            }
            showItemEditor -> { showItemEditor = false; editingItem = null }
            viewingItem != null -> viewingItem = null
            viewingParty != null -> viewingParty = null
            showSettingsHub -> showSettingsHub = false
            showReports -> { showReports = false; reportsInitialId = null }
            showRateCardEditor -> showRateCardEditor = false
            showBankAccounts -> showBankAccounts = false
            showCashInHand -> showCashInHand = false
            showDeskCrud -> showDeskCrud = false
            showPartyPerformance -> showPartyPerformance = false
            showItemPerformance -> showItemPerformance = false
            showDashboard -> showDashboard = false
            searchQuery.isNotEmpty() || isSearchFocused -> clearSearchAndKeyboard()
            selectedTab != "parties" -> selectedTab = "parties"
        }
    }


    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val pair = withContext(Dispatchers.IO) {
                        val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        val prev = JsonBackupImporter.previewBackup(json)
                        json to prev
                    }
                    if (pair.second.firms.isEmpty()) {
                        Toast.makeText(context, "Backup file me koi firm nahi mili", Toast.LENGTH_LONG).show()
                    } else {
                        pendingRestoreJson = pair.first
                        pendingRestorePreview = pair.second
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Backup read error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // If viewing Party Details full screen (hide temporarily while creating/viewing an invoice)
    val curViewingParty = viewingParty
    if (curViewingParty != null && invoiceSheetType == null && editingTxn == null) {
        val p = curViewingParty
        val latestParty = parties.find { it.id == p.id } ?: p
        PartyDetailsSheet(
            firm = activeFirm,
            party = latestParty,
            banks = banks,
            partyTxns = txns.filter { AccountingEngine.txnTouchesParty(it, latestParty) },
            onBack = { viewingParty = null },
            onEdit = {
                editingParty = latestParty
                showPartyDialog = true
            },
            onDelete = {
                val hasLockedPartyTxn = txns.any { t ->
                    AccountingEngine.txnTouchesParty(t, latestParty) && AppPrefs.isDateLocked(context, latestParty.firmId, t.date)
                }
                if (hasLockedPartyTxn) {
                    Toast.makeText(context, "Party delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, latestParty.firmId)}) ki entries maujood hain.", Toast.LENGTH_LONG).show()
                    return@PartyDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                val partyMetaSnapshot = Gson().toJson(AppPrefs.getPartyMeta(context, latestParty.id))
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.deleteParty(latestParty)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = latestParty.id,
                                firmId = latestParty.firmId,
                                kind = "PARTY",
                                title = latestParty.name,
                                subtitle = latestParty.phone.ifBlank { latestParty.groupName },
                                amount = latestParty.bal,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(latestParty),
                                metaJson = partyMetaSnapshot
                            )
                        )
                        AppPrefs.clearPartyMeta(context, latestParty.id)
                        withContext(Dispatchers.Main) {
                            viewingParty = null
                            Toast.makeText(context, "Party moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onTakePayment = {
                initialPartyForVoucher = latestParty
                paymentDialogType = "Payment-In"
            },
            onAddSale = {
                initialPartyForVoucher = latestParty
                editingInvoiceTxn = null
                startInvoiceInViewMode = false
                invoiceSheetType = "Sale"
            },
            onQuickVoucher = { vType ->
                initialPartyForVoucher = latestParty
                if (vType == "Payment-Out" || vType == "Payment-In") {
                    paymentDialogType = vType
                } else {
                    editingInvoiceTxn = null
                    startInvoiceInViewMode = false
                    invoiceSheetType = vType
                }
            },
            onOpenTxn = { t ->
                if (t.type in INVOICE_VOUCHER_TYPES) {
                    editingInvoiceTxn = t
                    startInvoiceInViewMode = true
                    invoiceSheetType = t.type
                } else {
                    editingTxn = t
                }
            },
            onDeleteTxn = { t ->
                if (AppPrefs.isDateLocked(context, t.firmId, t.date)) {
                    Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, t.firmId)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                    return@PartyDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(t.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(t.firmId), affIds)
                        AccountingEngine.deleteTransaction(db, t, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = t.id,
                                firmId = t.firmId,
                                kind = "TXN",
                                title = "${t.type} #${t.no.ifBlank { "-" }}",
                                subtitle = t.partyName.ifBlank { t.date },
                                amount = t.total,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(t)
                            )
                        )
                        AppPrefs.removeReconciledTxnId(context, t.firmId, t.id)
                        AppPrefs.recordAuditLog(context, t.firmId, "DELETE", t.type, t.no, t.partyName, t.total, 0.0, "Date: ${t.date}")
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "${t.type} moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val curInvType = invoiceSheetType
    if (curInvType != null && activeFirm != null) {
        val curPfx = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor(curInvType).trim().ifBlank { if (curInvType == "Sale") activeFirm.invPrefix else "" }
        val curFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
        val nextNo = AccountingEngine.nextVoucherNumber(txns, curInvType, activeFirm.invStart, prefix = curPfx, fyStartDate = curFyStart)
        val prevEdit = editingInvoiceTxn
        InvoiceEntrySheet(
            firm = activeFirm,
            type = curInvType,
            nextNo = nextNo,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            godowns = godowns,
            editingTxn = prevEdit,
            initialParty = initialPartyForVoucher,
            startInViewMode = startInvoiceInViewMode,
            onBack = {
                invoiceSheetType = null
                editingInvoiceTxn = null
                startInvoiceInViewMode = false
                initialPartyForVoucher = null
            },
            onQuickAddParty = { newP ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertParty(newP)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party Added: ${newP.name}", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party add failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDeleteTxn = { target ->
                if (AppPrefs.isDateLocked(context, target.firmId, target.date)) {
                    Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, target.firmId)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                    return@InvoiceEntrySheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(target.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(target.firmId), affIds)
                        AccountingEngine.deleteTransaction(db, target, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = target.id,
                                firmId = target.firmId,
                                kind = "TXN",
                                title = "${target.type} #${target.no.ifBlank { "-" }}",
                                subtitle = target.partyName.ifBlank { target.date },
                                amount = target.total,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(target)
                            )
                        )
                        AppPrefs.removeReconciledTxnId(context, target.firmId, target.id)
                        AppPrefs.recordAuditLog(context, target.firmId, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, "Date: ${target.date}")
                        withContext(Dispatchers.Main) {
                            invoiceSheetType = null
                            editingInvoiceTxn = null
                            startInvoiceInViewMode = false
                            initialPartyForVoucher = null
                            Toast.makeText(context, "${target.type} #${target.no} moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onConvertTxn = { target, destType ->
                val convDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                if (AppPrefs.isDateLocked(context, activeFirm.id, convDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, activeFirm.id)}).", Toast.LENGTH_LONG).show()
                    return@InvoiceEntrySheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(target.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(activeFirm.id), affIds)
                        val convFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
                        val converted = AccountingEngine.convertTransaction(
                            db = db,
                            firm = activeFirm,
                            target = target,
                            destType = destType,
                            newDate = convDate,
                            customPrefix = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor(destType),
                            openingRates = opRates,
                            keepOriginalDoc = true,
                            fyStartDate = convFyStart
                        )
                        withContext(Dispatchers.Main) {
                            invoiceSheetType = null
                            editingInvoiceTxn = null
                            startInvoiceInViewMode = false
                            initialPartyForVoucher = null
                            val keptMsg = if (target.type in AccountingEngine.NON_POSTING_TYPES) " (original kept)" else ""
                            Toast.makeText(context, "Converted to $destType #${converted.no}$keptMsg!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Convert failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onSave = { txn, _, _ ->
                if (AppPrefs.isDateLocked(context, txn.firmId, txn.date) || (prevEdit != null && AppPrefs.isDateLocked(context, prevEdit.firmId, prevEdit.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, txn.firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@InvoiceEntrySheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            prevEdit?.let { pe -> AccountingEngine.safeParseBillLines(pe.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) } }
                            AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(txn.firmId), affIds)
                        if (prevEdit != null) {
                            AccountingEngine.replaceTransaction(db, prevEdit, txn, opRates)
                            val diffNote = buildString {
                                if (prevEdit.date != txn.date) append("Date ${prevEdit.date}→${txn.date} ")
                                if (prevEdit.partyName != txn.partyName) append("Party ${prevEdit.partyName}→${txn.partyName} ")
                                if (isEmpty()) append("Date: ${txn.date}")
                            }.trim()
                            AppPrefs.recordAuditLog(context, txn.firmId, "EDIT", txn.type, txn.no, txn.partyName, prevEdit.total, txn.total, diffNote)
                        } else {
                            AccountingEngine.saveNewTransaction(db, txn, opRates)
                        }
                        if (prevEdit == null && txn.type == "Sale" && itemCfgMain.updateSalePriceFromTxn) {
                            AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { line ->
                                val isPrimaryUnit = line.baseQty <= 0.0 || kotlin.math.abs(line.baseQty - line.qty) < 0.001
                                if (isPrimaryUnit && line.itemId != 0L && line.rate > 0.0) {
                                    dao.getItemById(line.itemId)?.let { curItem ->
                                        if (line.variantName.isNotBlank()) {
                                            val updVars = parseVariants(curItem.variantsJson).map { v ->
                                                if (v.name.equals(line.variantName, true)) {
                                                    if (itemCfgMain.wholesalePriceEnabled && v.wholeRate > 0.0) v.copy(wholeRate = line.rate) else v.copy(rate = line.rate)
                                                } else v
                                            }
                                            dao.insertItem(curItem.copy(variantsJson = variantsToJson(updVars)))
                                        } else {
                                            val upd = if (itemCfgMain.wholesalePriceEnabled && curItem.wholeRate > 0.0) curItem.copy(wholeRate = line.rate) else curItem.copy(saleRate = line.rate)
                                            dao.insertItem(upd)
                                        }
                                    }
                                }
                            }
                        }
                        withContext(Dispatchers.Main) {
                            invoiceSheetType = null
                            editingInvoiceTxn = null
                            startInvoiceInViewMode = false
                            initialPartyForVoucher = null
                            if (viewingParty == null) selectedTab = "txns"
                            justSavedTxn = txn
                            Toast.makeText(context, "${txn.type} #${txn.no} Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val curViewItem = viewingItem
    if (curViewItem != null && activeFirm != null && !showItemEditor && !showManufacturing && invoiceSheetType == null && editingTxn == null) {
        val latestItem = items.find { it.id == curViewItem.id } ?: curViewItem
        ItemDetailsSheet(
            firm = activeFirm,
            item = latestItem,
            boms = boms,
            txns = txns,
            productions = productions,
            liveRmRates = liveRmRates,
            onBack = { viewingItem = null },
            onEditItem = {
                editingItem = latestItem
                showItemEditor = true
            },
            onOpenSizeMatrix = {
                matrixItem = latestItem
            },
            onAdjustStock = { vName ->
                adjustingVariantName = vName
                adjustingItem = latestItem
            },
            onManufacture = { vName ->
                mfgDirectFgId = latestItem.id
                mfgDirectVariant = vName
                mfgStartInProduce = true
                mfgStartInBomEditor = false
                mfgEditingProd = null
                showManufacturing = true
            },
            onOpenTxn = { t ->
                if (t.type in INVOICE_VOUCHER_TYPES) {
                    editingInvoiceTxn = t
                    startInvoiceInViewMode = true
                    initialPartyForVoucher = null
                    invoiceSheetType = t.type
                } else {
                    editingTxn = t
                }
            },
            onEditProduction = { p ->
                mfgDirectFgId = p.fgId
                mfgDirectVariant = AccountingEngine.parseProdVariant(p)
                mfgStartInProduce = false
                mfgStartInBomEditor = false
                mfgEditingProd = p
                showManufacturing = true
            },
            onDeleteItem = {
                val hasLockedItemRef = txns.any { t ->
                    AppPrefs.isDateLocked(context, latestItem.firmId, t.date) &&
                        (AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == latestItem.id } ||
                            AccountingEngine.parseStockAdjLink(t.note)?.itemId == latestItem.id)
                } || productions.any { p ->
                    AppPrefs.isDateLocked(context, latestItem.firmId, p.date) &&
                        (p.fgId == latestItem.id || AccountingEngine.parseProdUsedList(p.note).any { it.itemId == latestItem.id })
                }
                if (hasLockedItemRef) {
                    Toast.makeText(context, "Item delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, latestItem.firmId)}) ke bills/batches me use hua hai.", Toast.LENGTH_LONG).show()
                    return@ItemDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                val itemMetaSnapshot = Gson().toJson(AppPrefs.getItemMeta(context, latestItem.id))
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.deleteItem(latestItem)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = latestItem.id,
                                firmId = latestItem.firmId,
                                kind = "ITEM",
                                title = latestItem.name,
                                subtitle = "Stock: ${latestItem.stock} ${latestItem.unit}",
                                amount = latestItem.saleRate,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(latestItem),
                                metaJson = itemMetaSnapshot
                            )
                        )
                        AppPrefs.clearItemMeta(context, latestItem.id)
                        withContext(Dispatchers.Main) {
                            viewingItem = null
                            Toast.makeText(context, "Item moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Item delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val itemEditorFirmId = activeFirmId
    if (showItemEditor && itemEditorFirmId != null && !showManufacturing) {
        ItemEditorScreen(
            firmId = itemEditorFirmId,
            existing = editingItem,
            boms = boms,
            onBack = {
                showItemEditor = false
                editingItem = null
            },
            onOpenBomEditor = { savedItm, vName ->
                showItemEditor = false
                editingItem = savedItm
                viewingItem = savedItm
                mfgDirectFgId = savedItm.id
                mfgDirectVariant = vName
                mfgStartInProduce = false
                mfgStartInBomEditor = true
                mfgEditingProd = null
                showManufacturing = true
            },
            onDelete = editingItem?.let { delItm ->
                {
                    val hasLockedItemRef = txns.any { t ->
                        AppPrefs.isDateLocked(context, delItm.firmId, t.date) &&
                            (AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == delItm.id } ||
                                AccountingEngine.parseStockAdjLink(t.note)?.itemId == delItm.id)
                    } || productions.any { p ->
                        AppPrefs.isDateLocked(context, delItm.firmId, p.date) &&
                            (p.fgId == delItm.id || AccountingEngine.parseProdUsedList(p.note).any { it.itemId == delItm.id })
                    }
                    if (hasLockedItemRef) {
                        Toast.makeText(context, "Item delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, delItm.firmId)}) ke bills/batches me use hua hai.", Toast.LENGTH_LONG).show()
                    } else {
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        val itemMetaSnapshot = Gson().toJson(AppPrefs.getItemMeta(context, delItm.id))
                        scope.launch(Dispatchers.IO) {
                            try {
                                dao.deleteItem(delItm)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = delItm.id,
                                        firmId = delItm.firmId,
                                        kind = "ITEM",
                                        title = delItm.name,
                                        subtitle = "Stock: ${delItm.stock} ${delItm.unit}",
                                        amount = delItm.saleRate,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(delItm),
                                        metaJson = itemMetaSnapshot
                                    )
                                )
                                AppPrefs.clearItemMeta(context, delItm.id)
                                withContext(Dispatchers.Main) {
                                    showItemEditor = false
                                    editingItem = null
                                    if (viewingItem?.id == delItm.id) viewingItem = null
                                    Toast.makeText(context, "Item moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Item delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            },
            onSave = { updatedItem, renamedVariantMap ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                val orig = editingItem
                val fid = activeFirmId ?: return@ItemEditorScreen
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveItemWithVariantAudit(db, fid, orig, updatedItem, dt, renamedVariantMap)
                        withContext(Dispatchers.Main) {
                            if (viewingItem?.id == updatedItem.id) viewingItem = updatedItem
                            showItemEditor = false
                            editingItem = null
                            Toast.makeText(context, if (orig == null) "Item Added!" else "Item Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Item save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val mfgFirmId = activeFirmId
    if (showManufacturing && mfgFirmId != null) {
        ManufacturingSheet(
            firmId = mfgFirmId,
            firm = activeFirm,
            items = items,
            boms = boms,
            productions = productions,
            banks = banks,
            godowns = godowns,
            txns = txns,
            initialFgItemId = mfgDirectFgId,
            initialVariantName = mfgDirectVariant,
            startInProduce = mfgStartInProduce,
            startInBomEditor = mfgStartInBomEditor,
            initialEditingProd = mfgEditingProd,
            onBack = {
                showManufacturing = false
                mfgDirectFgId = null
                mfgDirectVariant = ""
                mfgStartInProduce = false
                mfgStartInBomEditor = false
                mfgEditingProd = null
            },
            onSaveBom = { bom ->
                val fid = activeFirmId ?: return@ManufacturingSheet
                scope.launch(Dispatchers.IO) {
                    try {
                        val oldBom = dao.getBomById(bom.id)
                        val (savedBom, mergedDups) = AccountingEngine.saveBomUnique(db, bom)
                        if (oldBom != null || mergedDups > 0) {
                            val diff = buildString {
                                if (oldBom != null && oldBom.fgName != savedBom.fgName) append("FG ${oldBom.fgName}→${savedBom.fgName} ")
                                if (oldBom != null && oldBom.variantName != savedBom.variantName) append("Var ${oldBom.variantName.ifBlank { "Common" }}→${savedBom.variantName.ifBlank { "Common" }} ")
                                if (oldBom != null && kotlin.math.abs(oldBom.outQty - savedBom.outQty) > 0.0001) append("OutQty ${oldBom.outQty}→${savedBom.outQty} ")
                                if (mergedDups > 0) append("Merged $mergedDups duplicate BOM(s) ")
                                if (isEmpty()) append("OutQty: ${savedBom.outQty}")
                            }.trim()
                            AppPrefs.recordAuditLog(
                                context, fid, "EDIT", "BOM Formula",
                                savedBom.variantName.ifBlank { "Common" }, savedBom.fgName,
                                oldBom?.let { bomBatchCost(it) } ?: 0.0, bomBatchCost(savedBom), diff
                            )
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, if (oldBom != null) "BOM Formula Updated!" else "New BOM Formula Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDeleteBom = { bom ->
                scope.launch(Dispatchers.IO) {
                    try {
                        val oldCost = bomBatchCost(bom)
                        dao.deleteBom(bom)
                        AppPrefs.recordAuditLog(
                            context, bom.firmId, "DELETE", "BOM Formula",
                            bom.variantName.ifBlank { "Common" }, bom.fgName,
                            oldCost, 0.0, "OutQty: ${bom.outQty}"
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM Formula Deleted", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDeduplicateBoms = {
                val fid = mfgFirmId
                scope.launch(Dispatchers.IO) {
                    val removed = AccountingEngine.deduplicateBomsForFirm(db, fid)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            if (removed > 0) "$removed duplicate BOM formula hata diye gaye!" else "Koi duplicate BOM nahi mila",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onProduceBatch = { bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoUpdateBom, gdnName, onResult ->
                val fid = mfgFirmId
                if (AppPrefs.isDateLocked(context, fid, dt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}).", Toast.LENGTH_LONG).show()
                    onResult(false)
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            if (bom.fgId > 0L) add(bom.fgId)
                            matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                        AccountingEngine.applyBomProduction(
                            db = db,
                            firmId = fid,
                            bom = bom,
                            qtyToProduce = qty,
                            mats = matsBatch,
                            extraOverheadBatch = extrasBatch.sumOf { it.amount },
                            date = dt,
                            variantNameOverride = vName,
                            extraCosts = extrasBatch,
                            alreadyScaledForBatch = true,
                            payMode = payMode,
                            bankName = bankName,
                            userNote = note,
                            openingRates = opRates,
                            godownName = gdnName
                        )
                        var bomSyncErr: String? = null
                        if (alsoUpdateBom && bom.id != 0L) {
                            try {
                                val oldBom = dao.getBomById(bom.id)
                                if (oldBom != null && oldBom.fgId == bom.fgId && oldBom.variantName.trim().equals(vName.trim(), ignoreCase = true)) {
                                    val (targetOutQty, f) = AccountingEngine.computeSafeBomSyncFactor(oldBom.outQty, qty)
                                    val normMats = matsBatch.map { m -> m.copy(qty = m.qty * f) }
                                    val normExtras = extrasBatch.map { e -> e.copy(amount = e.amount * f) }
                                    val updatedBom = oldBom.copy(
                                        fgName = bom.fgName,
                                        variantName = vName.trim(),
                                        outQty = targetOutQty,
                                        materialsJson = Gson().toJson(normMats),
                                        extraListJson = Gson().toJson(normExtras)
                                    )
                                    val (savedBom, _) = AccountingEngine.saveBomUnique(db, updatedBom)
                                    AppPrefs.recordAuditLog(
                                        context, fid, "EDIT", "BOM Formula",
                                        savedBom.variantName.ifBlank { "Common" }, savedBom.fgName,
                                        bomBatchCost(oldBom), bomBatchCost(savedBom),
                                        "Updated from Production Batch ($dt)"
                                    )
                                }
                            } catch (be: Exception) {
                                bomSyncErr = be.message ?: "BOM update error"
                            }
                        }
                        withContext(Dispatchers.Main) {
                            val vSuffix = if (vName.isNotBlank()) " ($vName)" else ""
                            if (bomSyncErr != null) {
                                Toast.makeText(context, "Produced $qty ${bom.fgName}$vSuffix, par BOM update fail hua: $bomSyncErr", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Produced $qty ${bom.fgName}$vSuffix!", Toast.LENGTH_SHORT).show()
                            }
                            onResult(true)
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Production failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            onResult(false)
                        }
                    }
                }
            },
            onUpdateProduction = { oldProd, bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, gdnName, onResult ->
                val fid = mfgFirmId
                if (AppPrefs.isDateLocked(context, fid, oldProd.date) || AppPrefs.isDateLocked(context, fid, dt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}).", Toast.LENGTH_LONG).show()
                    onResult(false)
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            if (oldProd.fgId > 0L) add(oldProd.fgId)
                            AccountingEngine.parseProdUsedList(oldProd.note).forEach { if (it.itemId > 0L) add(it.itemId) }
                            if (bom.fgId > 0L) add(bom.fgId)
                            matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                        AccountingEngine.replaceProductionBatch(
                            db = db,
                            oldProd = oldProd,
                            firmId = fid,
                            bom = bom,
                            qtyToProduce = qty,
                            matsBatch = matsBatch,
                            extrasBatch = extrasBatch,
                            date = dt,
                            variantName = vName,
                            payMode = payMode,
                            bankName = bankName,
                            userNote = note,
                            openingRates = opRates,
                            godownName = gdnName
                        )
                        val newCost = AccountingEngine.round2(
                            matsBatch.sumOf { it.qty * it.rate } + extrasBatch.sumOf { it.amount }
                        )
                        val oldVar = AccountingEngine.parseProdVariant(oldProd)
                        val oldPay = AccountingEngine.parseProdPayMode(oldProd)
                        val newPaySummary = AccountingEngine.summarizeExtraPayMode(extrasBatch, payMode, bankName).first
                        val diff = buildString {
                            if (oldProd.date != dt) append("Date ${oldProd.date}→$dt ")
                            if (kotlin.math.abs(oldProd.qtyProduced - qty) > 0.0001) append("Qty ${oldProd.qtyProduced}→$qty ")
                            if (oldVar != vName) append("Var ${oldVar.ifBlank { "Common" }}→${vName.ifBlank { "Common" }} ")
                            if (oldPay != newPaySummary) append("Pay $oldPay→$newPaySummary ")
                            if (isEmpty()) append("Date: $dt • Qty: $qty")
                        }.trim()
                        AppPrefs.recordAuditLog(
                            context, fid, "EDIT", "Manufacturing",
                            vName.ifBlank { "Batch" }, bom.fgName,
                            oldProd.totalCost, newCost, diff
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Manufacturing Batch Updated!", Toast.LENGTH_SHORT).show()
                            onResult(true)
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Batch update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            onResult(false)
                        }
                    }
                }
            },
            onDeleteProduction = { prod ->
                if (AppPrefs.isDateLocked(context, prod.firmId, prod.date)) {
                    Toast.makeText(context, "Locked batch (<= ${AppPrefs.getFirmLockDate(context, prod.firmId)}) delete nahi ho sakta.", Toast.LENGTH_LONG).show()
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val pVar = AccountingEngine.parseProdVariant(prod)
                        val linkedOh = dao.getTxnsForFirm(prod.firmId).filter { AccountingEngine.parseProdId(it.note) == prod.id }
                        val gTrash = Gson()
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        val affIds = buildSet {
                            if (prod.fgId > 0L) add(prod.fgId)
                            AccountingEngine.parseProdUsedList(prod.note).forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(prod.firmId), affIds)
                        AccountingEngine.rollbackAndDeleteProduction(db, prod, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = prod.id,
                                firmId = prod.firmId,
                                kind = "PRODUCTION",
                                title = "${prod.fgName}${if (pVar.isNotBlank()) " ($pVar)" else ""} (+${prod.qtyProduced})",
                                subtitle = "Date: ${prod.date}${if (linkedOh.isNotEmpty()) " • ${linkedOh.size} OH entry" else ""}",
                                amount = prod.totalCost,
                                deletedAt = delTime,
                                payloadJson = gTrash.toJson(prod),
                                metaJson = if (linkedOh.isNotEmpty()) gTrash.toJson(linkedOh) else ""
                            )
                        )
                        AppPrefs.recordAuditLog(
                            context, prod.firmId, "DELETE", "Manufacturing",
                            pVar.ifBlank { "Batch" }, prod.fgName,
                            prod.totalCost, 0.0, "Date: ${prod.date} • Qty: ${prod.qtyProduced}"
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Production moved to Recycle Bin & stock restored!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Rollback failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    if (showReports && activeFirm != null) {
        ReportsAndExportsSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            initialReportId = reportsInitialId,
            onBack = { showReports = false; reportsInitialId = null }
        )
    }

    editingTxn?.let { t ->
        if (activeFirm != null) {
            val pObj = parties.find { it.id == t.partyId } ?: parties.find { t.partyName.isNotBlank() && it.name.equals(t.partyName, ignoreCase = true) }
            val pShip = pObj?.shipAddr ?: ""
            TransactionDetailEditSheet(
                firm = activeFirm,
                txn = t,
                dao = dao,
                banks = banks,
                partyShipAddr = pShip,
                party = pObj,
                onEditFullItems = {
                    editingInvoiceTxn = t
                    startInvoiceInViewMode = false
                    initialPartyForVoucher = null
                    invoiceSheetType = t.type
                    editingTxn = null
                },
                onBack = {
                    editingTxn = null
                    when (returnToMoneySheet) {
                        "cash" -> { showCashInHand = true; returnToMoneySheet = null }
                        "bank" -> { showBankAccounts = true; returnToMoneySheet = null }
                    }
                }
            )
        }
    }
    if (showRateCardEditor && activeFirm != null) {
        RateCardEditorSheet(
            firm = activeFirm,
            items = items,
            onBack = { showRateCardEditor = false },
            onSaveItem = { upd ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertItem(upd)
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Rate update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }
    val deskFirmId = activeFirmId
    if (showDeskCrud && deskFirmId != null) {
        DeskCrudManagerSheet(
            firmId = deskFirmId,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            items = items,
            parties = parties,
            dao = dao,
            initialSection = deskInitialSection,
            openAddOnStart = deskOpenAddOnStart,
            onBack = { showDeskCrud = false; deskOpenAddOnStart = false }
        )
    }
    if (showDashboard && activeFirm != null) {
        BusinessDashboardSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            productions = productions,
            onBack = { showDashboard = false },
            onOpenCash = { showDashboard = false; openCashAdjustOnStart = false; showCashInHand = true },
            onOpenBanks = { showDashboard = false; openAddBankOnStart = false; showBankAccounts = true },
            onOpenReports = { showDashboard = false; reportsInitialId = null; showReports = true },
            onOpenBom = { showDashboard = false; mfgDirectFgId = null; mfgDirectVariant = ""; mfgStartInProduce = false; mfgStartInBomEditor = false; mfgEditingProd = null; showManufacturing = true },
            onOpenPartyPerformance = { showDashboard = false; showPartyPerformance = true },
            onOpenItemPerformance = { showDashboard = false; showItemPerformance = true }
        )
    }
    if (showPartyPerformance && activeFirm != null) {
        PartyPerformanceSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            onOpenParty = { p -> showPartyPerformance = false; viewingParty = p },
            onBack = { showPartyPerformance = false }
        )
    }
    if (showItemPerformance && activeFirm != null) {
        ItemPerformanceSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            onOpenItem = { itm -> showItemPerformance = false; viewingItem = itm },
            onBack = { showItemPerformance = false }
        )
    }
    if (showCashInHand && activeFirm != null) {
        CashInHandSheet(
            firm = activeFirm,
            txns = txns,
            banks = banks,
            dao = dao,
            openAdjustOnStart = openCashAdjustOnStart,
            onBack = { showCashInHand = false; openCashAdjustOnStart = false },
            onEditNormalTxn = { t -> returnToMoneySheet = "cash"; showCashInHand = false; editingTxn = t }
        )
    }
    if (showBankAccounts && activeFirm != null) {
        BankAccountsSheet(
            firm = activeFirm,
            banks = banks,
            txns = txns,
            dao = dao,
            openAddOnStart = openAddBankOnStart,
            onBack = { showBankAccounts = false; openAddBankOnStart = false },
            onEditNormalTxn = { t -> returnToMoneySheet = "bank"; showBankAccounts = false; editingTxn = t }
        )
    }

    if (viewingParty == null && viewingItem == null && !showItemEditor && invoiceSheetType == null && !showManufacturing && !showReports && !showRateCardEditor && !showDeskCrud && !showDashboard && !showCashInHand && !showBankAccounts && !showSettingsHub && editingTxn == null) {
        val totGet = parties.filter { it.bal > 0 }.sumOf { it.bal }
        val totGive = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
        val curSymMain = remember(showSettingsHub) { AppPrefs.currencySymbol(context) }
        val curMonth = remember { SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date()) }
        val todayDateStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
        val monthSale = txns.filter { it.type == "Sale" && it.date.startsWith(curMonth) }.sumOf { it.total }
        val todaySale = txns.filter { it.type == "Sale" && it.date == todayDateStr }.sumOf { it.total }
        val allSale = txns.filter { it.type == "Sale" }.sumOf { it.total }
        val pendingRecvCount = parties.count { it.bal > 0 }
        val isSearching = isSearchFocused || searchQuery.isNotBlank()
        val ptyCfgMain = remember(showSettingsHub) { AppPrefs.getPartySettings(context) }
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
        val partyMetaMap = remember(parties, ptyCfgMain.loyaltyPointsEnabled, showPartyDialog, showSettingsHub) {
            if (!ptyCfgMain.loyaltyPointsEnabled) emptyMap()
            else parties.associate { it.id to AppPrefs.getPartyMeta(context, it.id) }
        }
        val itemCategoriesMap = remember(items, showItemEditor, showRateCardEditor, showSettingsHub) {
            items.associate { it.id to AppPrefs.getItemMeta(context, it.id).rateRangeGroup?.trim()?.uppercase(Locale.US).orEmpty() }
        }
        val itemCategories = remember(itemCategoriesMap) {
            val cats = itemCategoriesMap.values.filter { it.isNotEmpty() }.distinct().sorted()
            val hasUncat = itemCategoriesMap.values.any { it.isEmpty() }
            if (cats.isNotEmpty() && hasUncat) cats + "Uncategorized" else cats
        }
        LaunchedEffect(itemCategories) {
            if (itemCategoryFilter != "All" && itemCategoryFilter !in itemCategories) {
                itemCategoryFilter = "All"
            }
        }
        LaunchedEffect(partyGroups) {
            if (partyGroupFilter != "All" && partyGroupFilter !in partyGroups) {
                partyGroupFilter = "All"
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
                val lastBackupLabel = remember(autoBackupRefreshTick, txns.size) {
                    AppPrefs.getAutoBackupLabel(context)
                }

                SalabSideDrawerContent(
                    activeFirm = activeFirm,
                    firmsCount = firms.size,
                    lastBackupLabel = lastBackupLabel,
                    onClose = { scope.launch { drawerState.close() } },
                    onChangeCompany = { showCompanySwitcher = true },
                    onAction = { act ->
                        when (act) {
                            "parties_all" -> { selectedTab = "parties"; partyFilter = "all" }
                            "parties_get" -> { selectedTab = "parties"; partyFilter = "recv" }
                            "parties_give" -> { selectedTab = "parties"; partyFilter = "pay" }
                            "add_party" -> if (activeFirmId != null) { editingParty = null; showPartyDialog = true } else showAddFirmDialog = true
                            "items_all" -> { selectedTab = "items" }
                            "add_item" -> if (activeFirmId != null) { editingItem = null; showItemEditor = true } else showAddFirmDialog = true
                            "dashboard" -> if (activeFirm != null) showDashboard = true else showAddFirmDialog = true
                            "party_performance" -> if (activeFirm != null) showPartyPerformance = true else showAddFirmDialog = true
                            "item_performance" -> if (activeFirm != null) showItemPerformance = true else showAddFirmDialog = true
                            "reports" -> if (activeFirm != null) { reportsInitialId = null; showReports = true } else showAddFirmDialog = true
                            "low_stock_report" -> if (activeFirm != null) { reportsInitialId = "low_stock_summary"; showReports = true } else showAddFirmDialog = true
                            "sale" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale" } else showAddFirmDialog = true
                            "txns_sale" -> { selectedTab = "txns"; txnTypeFilter = "Sale" }
                            "pay_in" -> if (activeFirmId != null) paymentDialogType = "Payment-In" else showAddFirmDialog = true
                            "txns_pay_in" -> { selectedTab = "txns"; txnTypeFilter = "Payment-In" }
                            "sale_ret" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale Return" } else showAddFirmDialog = true
                            "txns_sale_ret" -> { selectedTab = "txns"; txnTypeFilter = "Sale Return" }
                            "quotation" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Quotation" } else showAddFirmDialog = true
                            "proforma" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Proforma Invoice" } else showAddFirmDialog = true
                            "txns_proforma" -> { selectedTab = "txns"; txnTypeFilter = "Proforma Invoice" }
                            "other_income" -> if (activeFirmId != null) paymentDialogType = "Other Income" else showAddFirmDialog = true
                            "txns_other_income" -> { selectedTab = "txns"; txnTypeFilter = "Other Income" }
                            "txns_quote" -> { selectedTab = "txns"; txnTypeFilter = "Quotation" }
                            "sale_order" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale Order" } else showAddFirmDialog = true
                            "txns_sale_order" -> { selectedTab = "txns"; txnTypeFilter = "Sale Order" }
                            "challan" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Delivery Challan" } else showAddFirmDialog = true
                            "txns_challan" -> { selectedTab = "txns"; txnTypeFilter = "Delivery Challan" }
                            "purchase" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Purchase" } else showAddFirmDialog = true
                            "txns_purchase" -> { selectedTab = "txns"; txnTypeFilter = "Purchase" }
                            "pay_out" -> if (activeFirmId != null) paymentDialogType = "Payment-Out" else showAddFirmDialog = true
                            "txns_pay_out" -> { selectedTab = "txns"; txnTypeFilter = "Payment-Out" }
                            "purch_ret" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Purchase Return" } else showAddFirmDialog = true
                            "txns_purch_ret" -> { selectedTab = "txns"; txnTypeFilter = "Purchase Return" }
                            "purch_order" -> if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Purchase Order" } else showAddFirmDialog = true
                            "txns_purch_order" -> { selectedTab = "txns"; txnTypeFilter = "Purchase Order" }
                            "expense" -> if (activeFirmId != null) paymentDialogType = "Expense" else showAddFirmDialog = true
                            "txns_expense" -> { selectedTab = "txns"; txnTypeFilter = "Expense" }
                            "bom" -> if (activeFirmId != null) { mfgDirectFgId = null; mfgDirectVariant = ""; mfgStartInProduce = false; mfgStartInBomEditor = false; mfgEditingProd = null; showManufacturing = true } else showAddFirmDialog = true
                            "banks" -> if (activeFirm != null) { openAddBankOnStart = false; showBankAccounts = true } else showAddFirmDialog = true
                            "add_bank" -> if (activeFirm != null) { openAddBankOnStart = true; showBankAccounts = true } else showAddFirmDialog = true
                            "cash" -> if (activeFirm != null) { openCashAdjustOnStart = false; showCashInHand = true } else showAddFirmDialog = true
                            "cash_adjust" -> if (activeFirm != null) { openCashAdjustOnStart = true; showCashInHand = true } else showAddFirmDialog = true
                            "cheques" -> if (activeFirmId != null) { deskInitialSection = "cheques"; deskOpenAddOnStart = false; showDeskCrud = true } else showAddFirmDialog = true
                            "add_cheque" -> if (activeFirmId != null) { deskInitialSection = "cheques"; deskOpenAddOnStart = true; showDeskCrud = true } else showAddFirmDialog = true
                            "loans" -> if (activeFirmId != null) { deskInitialSection = "loans"; deskOpenAddOnStart = false; showDeskCrud = true } else showAddFirmDialog = true
                            "add_loan" -> if (activeFirmId != null) { deskInitialSection = "loans"; deskOpenAddOnStart = true; showDeskCrud = true } else showAddFirmDialog = true
                            "assets" -> if (activeFirmId != null) { deskInitialSection = "assets"; deskOpenAddOnStart = false; showDeskCrud = true } else showAddFirmDialog = true
                            "add_asset" -> if (activeFirmId != null) { deskInitialSection = "assets"; deskOpenAddOnStart = true; showDeskCrud = true } else showAddFirmDialog = true
                            "godowns" -> if (activeFirmId != null) { deskInitialSection = "godowns"; deskOpenAddOnStart = false; showDeskCrud = true } else showAddFirmDialog = true
                            "add_godown" -> if (activeFirmId != null) { deskInitialSection = "godowns"; deskOpenAddOnStart = true; showDeskCrud = true } else showAddFirmDialog = true
                            "rate_card" -> if (activeFirm != null) showRateCardEditor = true else showAddFirmDialog = true
                            "pdf_rate_whole" -> if (activeFirm != null) NativeExportUtils.generateRateCardPdf(context, activeFirm, items, true)
                            "pdf_rate_retail" -> if (activeFirm != null) NativeExportUtils.generateRateCardPdf(context, activeFirm, items, false)
                            "settings_hub" -> showSettingsHub = true
                            "auto_backup" -> showAutoBackupDialog = true
                            "backup_phone" -> if (firms.isNotEmpty()) backupPickerDest = "phone" else showAddFirmDialog = true
                            "backup_email" -> if (firms.isNotEmpty()) backupPickerDest = "email" else showAddFirmDialog = true
                            "export_json" -> if (firms.isNotEmpty()) backupPickerDest = "phone" else showAddFirmDialog = true
                            "import_json" -> backupPicker.launch("*/*")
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
                                if (activeFirm != null) pendingGstrExportKind = act else showAddFirmDialog = true
                            }
                            "verify_data" -> showVerifyData = true
                            "opening_adj" -> if (activeFirm != null) showOpeningAdj = true else showAddFirmDialog = true
                            "date_lock" -> if (activeFirm != null) showDateLock = true else showAddFirmDialog = true
                            "recycle_bin" -> if (activeFirmId != null) showRecycleBin = true else showAddFirmDialog = true
                                "audit_trail" -> if (activeFirm != null) showAuditTrail = true else showAddFirmDialog = true
                            "calculator" -> showCalculator = true
                            "bulk_tax" -> if (items.isNotEmpty()) showBulkTax = true else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
                            "close_fy" -> if (activeFirm != null) showCloseFY = true else showAddFirmDialog = true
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
                    if (!isSearching) Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.White,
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
                                    modifier = Modifier.clickable { if (firms.isNotEmpty()) showCompanySwitcher = true else showAddFirmDialog = true }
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
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .padding(end = 10.dp)
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { backupPicker.launch("*/*") }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.UploadFile, contentDescription = "Import Backup", tint = primaryTone, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        )
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    }
                },
                bottomBar = {
                    if (!isSearching) Surface(color = Color.White, shadowElevation = 10.dp) {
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
                                    onClick = { if (activeFirmId != null) paymentDialogType = "Payment-In" else showAddFirmDialog = true },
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
                                    Text("Take Payment", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            if (activeFirmId == null) {
                                                showAddFirmDialog = true
                                            } else {
                                                showQuickAddSheet = true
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
                                    onClick = { if (activeFirmId != null) { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale" } else showAddFirmDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 1.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).height(46.dp)
                                ) {
                                    Icon(Icons.Default.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Add Sale", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Column(modifier = Modifier.padding(padding).imePadding().fillMaxSize()) {
                    // Compact Tabs + Search pinned; collapses TopAppBar/cards/bottomBar while searching so results stay above keyboard
                    if (activeFirm != null) {
                        Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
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
                                            TabPill("Parties", selectedTab == "parties", Modifier.weight(1f)) { selectedTab = "parties" }
                                            TabPill("Transactions", selectedTab == "txns", Modifier.weight(1f)) { selectedTab = "txns" }
                                            if (itemCfgMain.enableItem) {
                                                TabPill("Items", selectedTab == "items", Modifier.weight(1f)) { selectedTab = "items" }
                                            }
                                        }
                                    }
                                }
                                val searchPlaceholder = when (selectedTab) {
                                    "parties" -> "Search party, phone, group..."
                                    "items" -> if (itemCfgMain.itemCategoryEnabled) "Search item, HSN, code, category..." else "Search item, HSN, code..."
                                    else -> "Search party, bill no..."
                                }
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text(searchPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.5.sp, color = TextMuted) },
                                    leadingIcon = {
                                        if (isSearching) {
                                            IconButton(onClick = { clearSearchAndKeyboard() }) {
                                                Icon(Icons.Default.ArrowBack, contentDescription = "Close Search", tint = TextDark)
                                            }
                                        } else {
                                            Icon(Icons.Default.Search, contentDescription = "Search", tint = primaryTone, modifier = Modifier.size(20.dp))
                                        }
                                    },
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { searchQuery = "" }) {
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
                                        .onFocusChanged { isSearchFocused = it.isFocused }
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
                                Button(onClick = { showAddFirmDialog = true }) {
                                    Text("+ Add Your Firm")
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { backupPicker.launch("*/*") }) {
                                    Text("Import Existing JSON Backup")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = if (isSearching) 6.dp else 8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (!isSearching) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SummaryCard(
                                            title = "You'll Get",
                                            value = "$curSymMain %.0f".format(totGet),
                                            sub = "You'll Give: $curSymMain %.0f".format(totGive),
                                            subColor = WarningOrange,
                                            modifier = Modifier.weight(1f).clickable { selectedTab = "parties" }
                                        )
                                        SummaryCard(
                                            title = "Sale (This Month)",
                                            value = "$curSymMain %.0f".format(monthSale),
                                            sub = "Total: $curSymMain %.0f".format(allSale),
                                            subColor = TextMuted,
                                            modifier = Modifier.weight(1f).clickable { selectedTab = "txns" }
                                        )
                                    }
                                }

                                if (!dismissBackupBanner && AppPrefs.isBackupDue(context, txns.size)) {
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
                                                        dismissBackupBanner = true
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
                                                                autoBackupRefreshTick += 1
                                                            } catch (e: Exception) {
                                                                Toast.makeText(context, "Backup failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    }
                                                ) { Text("Backup", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = primaryTone) }
                                                IconButton(onClick = { dismissBackupBanner = true }, modifier = Modifier.size(40.dp)) {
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
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Today's Sale", fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text("$curSymMain %.0f".format(todaySale), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = SuccessGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Box(modifier = Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(BorderSubtle))
                                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("Pending Parties", fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text("$pendingRecvCount Due", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = WarningOrange, maxLines = 1)
                                            }
                                            Box(modifier = Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(BorderSubtle))
                                            Column(
                                                modifier = Modifier.weight(1f).clickable { if (activeFirm != null) showItemPerformance = true },
                                                horizontalAlignment = Alignment.End
                                            ) {
                                                Text("Top Item ↗", fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Medium, maxLines = 1)
                                                Spacer(Modifier.height(1.dp))
                                                Text(topItemName, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }

                            if (selectedTab == "parties" && !isSearching) {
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
                                                FilterChip(selected = partyFilter == "all", onClick = { partyFilter = "all" }, label = { Text("All", fontSize = 11.sp) })
                                                FilterChip(selected = partyFilter == "recv", onClick = { partyFilter = "recv" }, label = { Text("Get", fontSize = 11.sp) })
                                                FilterChip(selected = partyFilter == "pay", onClick = { partyFilter = "pay" }, label = { Text("Give", fontSize = 11.sp) })
                                                AssistChip(
                                                    onClick = { if (activeFirm != null) showPartyPerformance = true },
                                                    leadingIcon = { Icon(Icons.Default.EmojiEvents, null, tint = Color(0xFFB45309), modifier = Modifier.size(14.dp)) },
                                                    label = { Text("Perf", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                                )
                                            }
                                            TextButton(
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                onClick = { sortByAZ = !sortByAZ }
                                            ) {
                                                Icon(Icons.Default.SwapVert, contentDescription = "Sort", tint = BrandBlue, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(2.dp))
                                                Text(if (sortByAZ) "A-Z" else "Latest", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        if (ptyCfgMain.partyGroupingEnabled && partyGroups.size > 1) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                FilterChip(
                                                    selected = partyGroupFilter == "All",
                                                    onClick = { partyGroupFilter = "All" },
                                                    label = { Text("All Groups", fontSize = 10.5.sp) }
                                                )
                                                partyGroups.forEach { grp ->
                                                    FilterChip(
                                                        selected = partyGroupFilter == grp,
                                                        onClick = { partyGroupFilter = grp },
                                                        label = { Text(grp, fontSize = 10.5.sp) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (selectedTab == "txns" && !isSearching) {
                                item {
                                    val coreTxnFilters = listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Expense")
                                    val quickRowFilters = if (txnTypeFilter !in coreTxnFilters) {
                                        listOf("All", txnTypeFilter) + coreTxnFilters.drop(1)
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
                                                    selected = txnTypeFilter == tf,
                                                    onClick = { txnTypeFilter = tf },
                                                    label = { Text(txnFilterShortLabel(tf), fontSize = 11.sp, maxLines = 1) }
                                                )
                                            }
                                            Surface(
                                                color = if (txnTypeFilter !in coreTxnFilters) primarySoft else CardWhite,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, if (txnTypeFilter !in coreTxnFilters) primaryTone else BorderSubtle),
                                                modifier = Modifier
                                                    .align(Alignment.CenterVertically)
                                                    .clickable { showTxnFilterSheet = true }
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
                                            color = if (txnDateFilter == "All") CardWhite else primarySoft,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, if (txnDateFilter == "All") BorderSubtle else primaryTone.copy(alpha = 0.4f)),
                                            modifier = Modifier.clickable {
                                                txnDateFilter = when (txnDateFilter) {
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
                                                Text(txnDateFilter, fontSize = 11.sp, color = primaryTone, fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            when (selectedTab) {
                                "parties" -> {
                                    val qTrim = searchQuery.trim()
                                    val filtered = parties
                                        .filter { p ->
                                            qTrim.isEmpty() ||
                                                p.name.contains(qTrim, ignoreCase = true) ||
                                                p.phone.contains(qTrim, ignoreCase = true) ||
                                                p.groupName.contains(qTrim, ignoreCase = true)
                                        }
                                        .filter { p ->
                                            if (isSearching) true else when (partyFilter) {
                                                "recv" -> p.bal > 0
                                                "pay" -> p.bal < 0
                                                else -> true
                                            }
                                        }
                                        .filter { p ->
                                            isSearching || !ptyCfgMain.partyGroupingEnabled || partyGroupFilter == "All" ||
                                                p.groupName.trim().equals(partyGroupFilter, ignoreCase = true)
                                        }
                                        .let { list ->
                                            if (sortByAZ) list.sortedBy { it.name.lowercase(Locale.US) }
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
                                            Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
                                            if (!sortByAZ && lastTxnDt.isNotBlank()) add(formatDisplayDateSlash(lastTxnDt))
                                            if (ptyCfgMain.loyaltyPointsEnabled && pts > 0.0) add("${"%.0f".format(pts)} pts")
                                        }.joinToString(" • ")
                                        Box(modifier = Modifier.clickable {
                                            clearSearchAndKeyboard()
                                            viewingParty = p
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
                                                                selected = itemFilter == f,
                                                                onClick = { itemFilter = f },
                                                                label = { Text(f, fontSize = 11.sp) }
                                                            )
                                                        }
                                                        AssistChip(
                                                            onClick = { if (activeFirm != null) showItemPerformance = true },
                                                            leadingIcon = { Icon(Icons.Default.TrendingUp, null, tint = SuccessGreen, modifier = Modifier.size(14.dp)) },
                                                            label = { Text("Perf", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                                        )
                                                    }
                                                    Surface(
                                                        color = BrandBlueLight,
                                                        shape = RoundedCornerShape(20.dp),
                                                        modifier = Modifier.clickable {
                                                            editingItem = null
                                                            showItemEditor = true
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
                                                                selected = itemCategoryFilter == "All",
                                                                onClick = { itemCategoryFilter = "All" },
                                                                label = { Text("All Categories", fontSize = 10.5.sp) }
                                                            )
                                                            itemCategories.forEach { cat ->
                                                                FilterChip(
                                                                    selected = itemCategoryFilter == cat,
                                                                    onClick = { itemCategoryFilter = cat },
                                                                    label = { Text(cat, fontSize = 10.5.sp) }
                                                                )
                                                            }
                                                        }
                                                        FilterChip(
                                                            selected = groupItemsByCategory,
                                                            onClick = { groupItemsByCategory = !groupItemsByCategory },
                                                            leadingIcon = { Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                                            label = { Text(if (groupItemsByCategory) "Grouped" else "Group", fontSize = 10.5.sp) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    val qTrim = searchQuery.trim()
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
                                            if (isSearching) true else when (itemFilter) {
                                                "Variants" -> parseVariants(itm.variantsJson).isNotEmpty()
                                                "Low Stock" -> itm.stock <= 0.0 || (itm.minStock > 0.0 && itm.stock <= itm.minStock)
                                                "Goods" -> itm.type != "Service"
                                                "Services" -> itm.type == "Service"
                                                else -> true
                                            }
                                        }
                                        .filter { itm ->
                                            if (isSearching || !itemCfgMain.itemCategoryEnabled || itemCategoryFilter == "All") true
                                            else {
                                                val cat = itemCategoriesMap[itm.id].orEmpty()
                                                if (itemCategoryFilter == "Uncategorized") cat.isEmpty() else cat == itemCategoryFilter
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
                                            Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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

                                    val groupedEntries: List<Pair<String, List<ItemEntity>>> = if (!isSearching && itemCfgMain.itemCategoryEnabled && groupItemsByCategory && itemCategories.isNotEmpty()) {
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
                                                    viewingItem = itm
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
                                                                    editingItem = itm
                                                                    showItemEditor = true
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
                                                            Text("$curSymMain %.0f".format(itm.purchRate), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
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
                                                                Text("$curSymMain %.2f".format(mfgCost), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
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
                                    val qTrim = searchQuery.trim()
                                    val todayStr = todayDateStr
                                    val filtered = txns
                                        .filter {
                                            qTrim.isEmpty() ||
                                                it.partyName.contains(qTrim, ignoreCase = true) ||
                                                it.no.contains(qTrim, ignoreCase = true) ||
                                                it.type.contains(qTrim, ignoreCase = true)
                                        }
                                        .filter { isSearching || txnTypeFilter == "All" || it.type == txnTypeFilter }
                                        .filter {
                                            if (isSearching) true else when (txnDateFilter) {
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
                                            Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
                                                editingInvoiceTxn = t
                                                startInvoiceInViewMode = true
                                                initialPartyForVoucher = null
                                                invoiceSheetType = t.type
                                            } else {
                                                editingTxn = t
                                            }
                                        }) {
                                            ListCard(
                                                title = t.partyName.ifBlank { t.type },
                                                sub = "${t.type} ${if (t.no.isNotBlank()) "#${t.no}" else ""} • ${t.date}",
                                                amount = "$curSymMain %.2f".format(t.total),
                                                tag = "Edit / PDF",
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


    if (showQuickAddSheet && activeFirm != null) {
        QuickAddBottomSheet(
            onDismiss = { showQuickAddSheet = false },
            onAction = { action ->
                showQuickAddSheet = false
                when (action) {
                    "sale" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale" }
                    "pay_in" -> paymentDialogType = "Payment-In"
                    "sale_ret" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Sale Return" }
                    "challan" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Delivery Challan" }
                    "rate_card" -> showRateCardEditor = true
                    "purchase" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Purchase" }
                    "pay_out" -> paymentDialogType = "Payment-Out"
                    "purch_ret" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Purchase Return" }
                    "expense" -> paymentDialogType = "Expense"
                    "add_party" -> { editingParty = null; showPartyDialog = true }
                    "add_item" -> { editingItem = null; showItemEditor = true }
                    "bom" -> { mfgDirectFgId = null; mfgDirectVariant = ""; mfgStartInProduce = false; mfgStartInBomEditor = false; mfgEditingProd = null; showManufacturing = true }
                    "bank" -> { openAddBankOnStart = false; showBankAccounts = true }
                    "cash" -> { openCashAdjustOnStart = false; showCashInHand = true }
                    "cash_adjust" -> { openCashAdjustOnStart = true; showCashInHand = true }
                    "quotation" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Quotation" }
                    "proforma" -> { editingInvoiceTxn = null; startInvoiceInViewMode = false; initialPartyForVoucher = null; invoiceSheetType = "Proforma Invoice" }
                    "other_income" -> paymentDialogType = "Other Income"
                    "dashboard" -> showDashboard = true
                    "party_performance" -> showPartyPerformance = true
                    "item_performance" -> showItemPerformance = true
                    "godown" -> showDeskCrud = true
                    "reports" -> { reportsInitialId = null; showReports = true }
                }
            }
        )
    }


    if (showTxnFilterSheet) {
        TxnTypeFilterBottomSheet(
            selectedType = txnTypeFilter,
            onSelect = { chosen ->
                txnTypeFilter = chosen
                showTxnFilterSheet = false
            },
            onDismiss = { showTxnFilterSheet = false }
        )
    }

    if (showCompanySwitcher) {
        CompanySwitcherDialog(
            firms = firms,
            activeFirmId = activeFirmId,
            onSelect = { id ->
                activeFirmId = id
                AppPrefs.setActiveFirmId(context, id)
                showCompanySwitcher = false
            },
            onAddNew = { showCompanySwitcher = false; showAddFirmDialog = true },
            onEditActive = {
                showCompanySwitcher = false
                if (activeFirm != null) { editingFirmTarget = activeFirm; showFirmSettings = true }
            },
            onEditFirm = { f ->
                showCompanySwitcher = false
                editingFirmTarget = f
                showFirmSettings = true
            },
            onBackupFirm = { f ->
                showCompanySwitcher = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, listOf(f), destination = "phone")
                    }
                    autoBackupRefreshTick += 1
                }
            },
            onBackupAllFirms = {
                showCompanySwitcher = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, firms, destination = "phone")
                    }
                    autoBackupRefreshTick += 1
                }
            },
            onDeleteFirm = { f ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        JsonBackupImporter.deleteFirmCompletely(f, dao, context, db = db)
                    }
                    if (activeFirmId == f.id) activeFirmId = null
                    Toast.makeText(context, "Firm \"${f.name}\" Deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showCompanySwitcher = false }
        )
    }
    backupPickerDest?.let { dest ->
        BackupFirmPickerDialog(
            firms = firms,
            activeFirmId = activeFirmId,
            destination = dest,
            onConfirm = { chosen ->
                backupPickerDest = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, chosen, destination = dest)
                    }
                    autoBackupRefreshTick += 1
                }
            },
            onDismiss = { backupPickerDest = null }
        )
    }

    if (showAutoBackupDialog) {
        AutoBackupSettingsDialog(
            currentMode = AppPrefs.getAutoBackupMode(context),
            lastBackupLabel = AppPrefs.getAutoBackupLabel(context),
            onSaveMode = { newMode ->
                AppPrefs.setAutoBackupMode(context, newMode)
                autoBackupRefreshTick += 1
                showAutoBackupDialog = false
                Toast.makeText(context, if (newMode == "off") "Auto Backup OFF" else "Auto Backup: ${newMode.uppercase()}", Toast.LENGTH_SHORT).show()
            },
            onRunNow = {
                if (firms.isEmpty()) {
                    Toast.makeText(context, "Pehle ek firm add karein", Toast.LENGTH_SHORT).show()
                } else {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            NativeExportUtils.exportMultiFirmBackup(context, dao, firms, destination = "auto", autoSilent = true)
                        }
                        autoBackupRefreshTick += 1
                        Toast.makeText(context, if (ok) "Auto backup saved to Downloads/SalabAccounting!" else "Auto backup failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { showAutoBackupDialog = false }
        )
    }

    val previewToShow = pendingRestorePreview
    val jsonToRestore = pendingRestoreJson
    if (previewToShow != null && jsonToRestore != null) {
        RestorePreviewDialog(
            preview = previewToShow,
            onConfirmRestore = {
                pendingRestorePreview = null
                pendingRestoreJson = null
                scope.launch {
                    try {
                        val sum = withContext(Dispatchers.IO) {
                            JsonBackupImporter.importAsNewFirms(jsonToRestore, dao, context, db = db)
                        }
                        if (sum.firstFirmId != null) {
                            activeFirmId = sum.firstFirmId
                            AppPrefs.setActiveFirmId(context, sum.firstFirmId)
                        }
                        val namesMsg = sum.restoredFirmNames.joinToString(", ")
                        Toast.makeText(
                            context,
                            "Restored as new firm: $namesMsg (${sum.parties} Parties, ${sum.items} Items, ${sum.txns} Bills)!",
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Restore error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = {
                pendingRestorePreview = null
                pendingRestoreJson = null
            }
        )
    }

    if (showSettingsHub) {
        SettingsHubScreen(
            firms = firms,
            activeFirmId = activeFirmId,
            pinEnabled = savedPin.isNotBlank(),
            onBack = { showSettingsHub = false },
            onFirmSettings = {
                if (activeFirm != null) { editingFirmTarget = activeFirm; showFirmSettings = true }
                else { showSettingsHub = false; showAddFirmDialog = true }
            },
            onManageCompanies = { showCompanySwitcher = true },
            onBackupSettings = { showAutoBackupDialog = true },
            onPinSettings = { showPinDialog = true },
            onBulkTaxUpdate = {
                if (items.isNotEmpty()) showBulkTax = true
                else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
            },
            onThemeChanged = onThemeChanged
        )
    }
    pendingGstrExportKind?.let { kind ->
        val firmForExport = activeFirm
        if (firmForExport != null) {
            GstrPeriodPickerDialog(
                exportKind = kind,
                onDismiss = { pendingGstrExportKind = null },
                onConfirm = { gstrFilter, saveToDownloads ->
                    pendingGstrExportKind = null
                    val fFrom = gstrFilter.fromDate
                    val fTo = gstrFilter.toDate
                    val periodLabel = if (fFrom.isBlank() && fTo.isBlank()) {
                        "All Time"
                    } else {
                        "${if (fFrom.isNotBlank()) formatDisplayDateSlash(fFrom) else "Start"} TO ${if (fTo.isNotBlank()) formatDisplayDateSlash(fTo) else "Today"}"
                    }
                    val fileSlugPeriod = if (fFrom.isBlank() && fTo.isBlank()) "All_Time" else "${fFrom.ifBlank { "Start" }}_to_${fTo.ifBlank { "Today" }}"
                    fun matchesPeriod(dt: String): Boolean {
                        if (fFrom.isNotBlank() && dt.isNotBlank() && dt < fFrom) return false
                        if (fTo.isNotBlank() && dt.isNotBlank() && dt > fTo) return false
                        return true
                    }
                    val gstrPartiesById = parties.associateBy { it.id }
                    val gstrPartiesByName = parties.filter { it.name.isNotBlank() }.associateBy { it.name.trim().lowercase(Locale.US) }
                    when (kind) {
                        "export_gstr1" -> {
                            val h = listOf("Type", "GSTIN", "Party", "Bill No", "Date", "HSN", "Place of Supply", "Taxable", "IGST", "CGST", "SGST", "Total Tax", "Extra Charge", "Round-Off", "Grand Total")
                            val r = txns.filter { (it.type == "Sale" || it.type == "Sale Return") && matchesPeriod(it.date) }.map { t ->
                                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                                val sgn = if (t.type == "Sale Return") -1.0 else 1.0
                                val hsns = AccountingEngine.safeParseBillLines(t.itemsJson).mapNotNull { it.hsn.trim().takeIf { x -> x.isNotEmpty() } }.distinct().joinToString(";")
                                val pObj = gstrPartiesById[t.partyId] ?: gstrPartiesByName[t.partyName.trim().lowercase(Locale.US)]
                                val resolvedGstin = AccountingEngine.resolvePartyGstinForTxn(t, gstrPartiesById, gstrPartiesByName)
                                val pos = parseTxnMeta(t.note, "").stateOfSupply.ifBlank { pObj?.state ?: AccountingEngine.resolveGstStateFromGstin(resolvedGstin).orEmpty() }
                                listOf(
                                    t.type,
                                    resolvedGstin,
                                    t.partyName,
                                    t.no,
                                    t.date,
                                    hsns,
                                    pos,
                                    "%.2f".format(Locale.US, sgn * bd.netTaxable),
                                    "%.2f".format(Locale.US, sgn * bd.igst),
                                    "%.2f".format(Locale.US, sgn * bd.cgst),
                                    "%.2f".format(Locale.US, sgn * bd.sgst),
                                    "%.2f".format(Locale.US, sgn * bd.netTax),
                                    "%.2f".format(Locale.US, sgn * bd.extraCharge),
                                    "%.2f".format(Locale.US, sgn * bd.roundOff),
                                    "%.2f".format(Locale.US, sgn * bd.grandTotal)
                                )
                            }
                            NativeExportUtils.exportCsvReport(context, "Salab_GSTR1_$fileSlugPeriod.csv", h, r, saveToDownloads = saveToDownloads)
                        }
                        "export_gstr1_xlsx" -> {
                            val sheets = buildGstr1ExcelSheets(
                                firm = firmForExport,
                                parties = parties,
                                items = items,
                                txns = txns,
                                boms = boms,
                                banks = banks,
                                productions = productions,
                                cheques = cheques,
                                loans = loans,
                                assets = assets,
                                godowns = godowns,
                                filter = gstrFilter
                            )
                            NativeExportUtils.exportMultiSheetXlsxReport(
                                context = context,
                                firm = firmForExport,
                                sheets = sheets,
                                fileNameTitle = "GSTR1_Bundle_${gstrFilter.preset}",
                                dateRangeLabel = periodLabel,
                                saveToDownloads = saveToDownloads
                            )
                        }
                        "export_gstr2" -> {
                            val h = listOf("Type", "GSTIN", "Supplier", "Bill No", "Date", "HSN", "Mode", "Taxable", "IGST", "CGST", "SGST", "Total Tax", "Extra Charge", "Round-Off", "Grand Total")
                            val r = txns.filter { (it.type == "Purchase" || it.type == "Purchase Return") && matchesPeriod(it.date) }.map { t ->
                                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                                val sgn = if (t.type == "Purchase Return") -1.0 else 1.0
                                val hsns = AccountingEngine.safeParseBillLines(t.itemsJson).mapNotNull { it.hsn.trim().takeIf { x -> x.isNotEmpty() } }.distinct().joinToString(";")
                                val resolvedGstin = AccountingEngine.resolvePartyGstinForTxn(t, gstrPartiesById, gstrPartiesByName)
                                listOf(
                                    t.type,
                                    resolvedGstin,
                                    t.partyName,
                                    t.no,
                                    t.date,
                                    hsns,
                                    t.payMode,
                                    "%.2f".format(Locale.US, sgn * bd.netTaxable),
                                    "%.2f".format(Locale.US, sgn * bd.igst),
                                    "%.2f".format(Locale.US, sgn * bd.cgst),
                                    "%.2f".format(Locale.US, sgn * bd.sgst),
                                    "%.2f".format(Locale.US, sgn * bd.netTax),
                                    "%.2f".format(Locale.US, sgn * bd.extraCharge),
                                    "%.2f".format(Locale.US, sgn * bd.roundOff),
                                    "%.2f".format(Locale.US, sgn * bd.grandTotal)
                                )
                            }
                            NativeExportUtils.exportCsvReport(context, "Salab_GSTR2_$fileSlugPeriod.csv", h, r, saveToDownloads = saveToDownloads)
                        }
                        "export_gstr2_xlsx" -> {
                            val sheets = buildGstr2ExcelSheets(
                                firm = firmForExport,
                                parties = parties,
                                items = items,
                                txns = txns,
                                boms = boms,
                                banks = banks,
                                productions = productions,
                                cheques = cheques,
                                loans = loans,
                                assets = assets,
                                godowns = godowns,
                                filter = gstrFilter
                            )
                            NativeExportUtils.exportMultiSheetXlsxReport(
                                context = context,
                                firm = firmForExport,
                                sheets = sheets,
                                fileNameTitle = "GSTR2_Bundle_${gstrFilter.preset}",
                                dateRangeLabel = periodLabel,
                                saveToDownloads = saveToDownloads
                            )
                        }
                    }
                }
            )
        }
    }

    if (showAuditTrail && activeFirm != null) {
        AuditTrailDialog(
            firm = activeFirm,
            onDismiss = { showAuditTrail = false }
        )
    }

    val curTrashFirmId = activeFirmId
    if (showRecycleBin && curTrashFirmId != null) {
        RecycleBinDialog(
            firmId = curTrashFirmId,
            onRestore = { entry, onFinished ->
                val fid = curTrashFirmId
                scope.launch(Dispatchers.IO) {
                    var removeFromBin = true
                    var isError = false
                    var statusMsg = "Restored: ${entry.title}"
                    try {
                        val g = Gson()
                        when (entry.kind) {
                            "TXN" -> {
                                val rawT = g.fromJson(entry.payloadJson, TxnEntity::class.java)
                                val firmParties = dao.getPartiesForFirm(fid)
                                val matchedParty = firmParties.find { it.id == rawT.partyId }
                                    ?: firmParties.find { it.name.trim().equals(rawT.partyName.trim(), true) }
                                val relinkedT = if (matchedParty != null) {
                                    rawT.copy(firmId = fid, partyId = matchedParty.id, partyName = matchedParty.name)
                                } else {
                                    rawT.copy(firmId = fid)
                                }
                                val alreadyExists = if (relinkedT.id != 0L) dao.getTxnById(relinkedT.id) != null else false
                                when {
                                    alreadyExists -> {
                                        statusMsg = "Already in ledger — cleared duplicate from Recycle Bin"
                                    }
                                    AppPrefs.isDateLocked(context, fid, relinkedT.date) -> {
                                        removeFromBin = false
                                        isError = true
                                        statusMsg = "Locked date (<= ${AppPrefs.getFirmLockDate(context, fid)}) entry restore nahi ho sakti."
                                    }
                                    else -> {
                                        val affIds = AccountingEngine.safeParseBillLines(relinkedT.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                                        AccountingEngine.saveNewTransaction(db, relinkedT, opRates)
                                        AppPrefs.recordAuditLog(context, fid, "RESTORE", relinkedT.type, relinkedT.no, relinkedT.partyName, 0.0, relinkedT.total, "Restored from Recycle Bin")
                                    }
                                }
                            }
                            "PARTY" -> {
                                val p = g.fromJson(entry.payloadJson, PartyEntity::class.java).copy(firmId = fid)
                                val dupParty = dao.getPartyById(p.id)
                                if (dupParty != null) {
                                    statusMsg = "Party already exists — cleared from Recycle Bin"
                                } else {
                                    dao.insertParty(p)
                                    if (entry.metaJson.isNotBlank()) {
                                        try {
                                            val pm = g.fromJson(entry.metaJson, PartyExtraMeta::class.java)
                                            if (pm != null) AppPrefs.setPartyMeta(context, p.id, pm)
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                            "ITEM" -> {
                                val itm = g.fromJson(entry.payloadJson, ItemEntity::class.java).copy(firmId = fid)
                                val dupItem = dao.getItemById(itm.id)
                                if (dupItem != null) {
                                    statusMsg = "Item already exists — cleared from Recycle Bin"
                                } else {
                                    dao.insertItem(itm)
                                    if (entry.metaJson.isNotBlank()) {
                                        try {
                                            val im = g.fromJson(entry.metaJson, ItemExtraMeta::class.java)
                                            if (im != null) AppPrefs.setItemMeta(context, itm.id, im)
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                            "PRODUCTION" -> {
                                val prod = g.fromJson(entry.payloadJson, ProductionEntity::class.java).copy(firmId = fid)
                                val alreadyExists = prod.id != 0L && dao.getProductionById(prod.id) != null
                                when {
                                    alreadyExists -> {
                                        statusMsg = "Batch already in history — cleared duplicate from Recycle Bin"
                                    }
                                    AppPrefs.isDateLocked(context, fid, prod.date) -> {
                                        removeFromBin = false
                                        isError = true
                                        statusMsg = "Locked date (<= ${AppPrefs.getFirmLockDate(context, fid)}) batch restore nahi ho sakta."
                                    }
                                    else -> {
                                        val linkedOh: List<TxnEntity> = if (entry.metaJson.isNotBlank()) {
                                            try {
                                                val listType = object : com.google.gson.reflect.TypeToken<List<TxnEntity>>() {}.type
                                                g.fromJson<List<TxnEntity>>(entry.metaJson, listType) ?: emptyList()
                                            } catch (_: Exception) { emptyList() }
                                        } else emptyList()
                                        val affIds = buildSet {
                                            if (prod.fgId > 0L) add(prod.fgId)
                                            AccountingEngine.parseProdUsedList(prod.note).forEach { if (it.itemId > 0L) add(it.itemId) }
                                        }
                                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                                        val didRestore = AccountingEngine.restoreProductionBatch(db, prod, linkedOh, opRates)
                                        if (didRestore) {
                                            val pVar = AccountingEngine.parseProdVariant(prod)
                                            AppPrefs.recordAuditLog(
                                                context, fid, "RESTORE", "Manufacturing",
                                                pVar.ifBlank { "Batch" }, prod.fgName,
                                                0.0, prod.totalCost, "Restored from Recycle Bin • Date: ${prod.date}"
                                            )
                                        } else {
                                            statusMsg = "Batch already in history — cleared duplicate from Recycle Bin"
                                        }
                                    }
                                }
                            }
                            else -> {
                                removeFromBin = false
                                isError = true
                                statusMsg = "Unsupported entry type: ${entry.kind}"
                            }
                        }
                    } catch (_: Exception) {
                        removeFromBin = false
                        isError = true
                        statusMsg = "Restore failed: ${entry.title}"
                    }
                    withContext(Dispatchers.Main) {
                        if (removeFromBin) {
                            AppPrefs.removeTrashEntry(context, fid, entry.id, entry.kind)
                        }
                        Toast.makeText(context, statusMsg, if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                        onFinished()
                    }
                }
            },
            onPermanentDelete = { entry ->
                AppPrefs.removeTrashEntry(context, curTrashFirmId, entry.id, entry.kind)
                Toast.makeText(context, "Permanently Deleted", Toast.LENGTH_SHORT).show()
            },
            onEmptyAll = {
                AppPrefs.clearTrash(context, curTrashFirmId)
                Toast.makeText(context, "Recycle Bin Emptied", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showRecycleBin = false }
        )
    }
    if (showCalculator) {
        CalculatorDialog(onDismiss = { showCalculator = false })
    }
    if (showVerifyData) {
        VerifyDataDialog(
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            loans = loans,
            assets = assets,
            productions = productions,
            onOpenItem = { target ->
                showVerifyData = false
                viewingItem = target
            },
            onAutoFix = { defBank ->
                val fid = activeFirmId
                if (fid != null) {
                    scope.launch {
                        val fixedCount = withContext(Dispatchers.IO) {
                            AccountingEngine.autoFixSafeIssues(db, fid, defBank)
                        }
                        Toast.makeText(context, "Auto-fixed $fixedCount accounting entries!", Toast.LENGTH_LONG).show()
                    }
                }
                showVerifyData = false
            },
            onDismiss = { showVerifyData = false }
        )
    }
    if (showBulkTax) {
        BulkTaxUpdateDialog(
            items = items,
            onApply = { newGst ->
                val targetItems = items.map { it.copy(gst = newGst) }
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertItems(targetItems)
                        withContext(Dispatchers.Main) {
                            showBulkTax = false
                            Toast.makeText(context, "All ${targetItems.size} items set to ${AccountingEngine.formatGstPct(newGst)} GST", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bulk GST update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDismiss = { showBulkTax = false }
        )
    }
    if (showDateLock && activeFirm != null) {
        val targetFirm = activeFirm
        DateLockSettingsDialog(
            firm = targetFirm,
            currentLockDate = AppPrefs.getFirmLockDate(context, targetFirm.id),
            onSaveLockDate = { newLock ->
                AppPrefs.setFirmLockDate(context, targetFirm.id, newLock)
                showDateLock = false
                Toast.makeText(
                    context,
                    if (newLock.isBlank()) "Date Lock cleared" else "Dates locked up to $newLock",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showDateLock = false }
        )
    }
    if (showOpeningAdj && activeFirm != null) {
        val targetFirm = activeFirm
        OpeningAdjVoucherDialog(
            firm = targetFirm,
            parties = parties,
            items = items,
            onApplyPartyOpeningAdj = { party, signedDelta, dt, reason ->
                val tsNow = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val fresh = dao.getPartyById(party.id) ?: party
                        val prevBal = fresh.bal
                        AccountingEngine.applyOpeningPartyAdjust(db, targetFirm.id, fresh, signedDelta, dt, reason)
                        AppPrefs.addOpeningAuditEntry(
                            context,
                            OpeningAuditEntry(
                                id = AccountingEngine.nextId(),
                                firmId = targetFirm.id,
                                kind = "PARTY",
                                targetId = fresh.id,
                                targetName = fresh.name,
                                date = dt,
                                prevValue = prevBal,
                                newValue = prevBal + signedDelta,
                                delta = signedDelta,
                                unitOrLabel = "₹",
                                reason = reason,
                                createdAt = tsNow
                            )
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Opening Adj posted for ${party.name}", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Opening Adj failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onApplyItemOpeningAdj = { item, vName, signedDelta, dt, reason ->
                val tsNow = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val fresh = dao.getItemById(item.id) ?: item
                        val prevQty = fresh.stock
                        AccountingEngine.applyManualStockAdjust(db, targetFirm.id, fresh, vName, signedDelta, dt, "Opening Adj: $reason")
                        AppPrefs.addOpeningAuditEntry(
                            context,
                            OpeningAuditEntry(
                                id = AccountingEngine.nextId(),
                                firmId = targetFirm.id,
                                kind = "ITEM",
                                targetId = fresh.id,
                                targetName = if (vName.isNotBlank()) "${fresh.name} ($vName)" else fresh.name,
                                date = dt,
                                prevValue = prevQty,
                                newValue = prevQty + signedDelta,
                                delta = signedDelta,
                                unitOrLabel = fresh.unit,
                                reason = reason,
                                createdAt = tsNow
                            )
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Opening Stock Adj posted for ${item.name}", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Opening Stock Adj failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDismiss = { showOpeningAdj = false }
        )
    }
    if (showCloseFY && activeFirm != null) {
        val targetFirm = activeFirm
        CloseFinancialYearDialog(
            firm = targetFirm,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            productions = productions,
            onConfirmCloseFy = { closingFy, nextFy, newStartDate, keepArchive, clearProds, clearSettledChq, autoLockClosed, preservePending ->
                showCloseFY = false
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        JsonBackupImporter.closeFinancialYearForFirm(
                            firm = targetFirm,
                            closingFyLabel = closingFy,
                            nextFyLabel = nextFy,
                            newFyStartDate = newStartDate,
                            keepArchiveCopy = keepArchive,
                            clearProductions = clearProds,
                            clearSettledCheques = clearSettledChq,
                            dao = dao,
                            context = context,
                            db = db,
                            preservePendingDocs = preservePending
                        )
                    }
                    autoBackupRefreshTick += 1
                    if (res.ok) {
                        if (autoLockClosed && newStartDate.length == 10) {
                            try {
                                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                                val d = sdf.parse(newStartDate)
                                if (d != null) {
                                    val c = Calendar.getInstance().apply { time = d; add(Calendar.DAY_OF_YEAR, -1) }
                                    AppPrefs.setFirmLockDate(context, targetFirm.id, sdf.format(c.time))
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Warning: Auto date-lock set nahi ho saka (${e.message ?: "error"})", Toast.LENGTH_LONG).show()
                            }
                        }
                        if (res.warnings.isNotEmpty()) {
                            Toast.makeText(context, "FY closed with warnings: ${res.warnings.joinToString("; ")}", Toast.LENGTH_LONG).show()
                        }
                        fyClosedResult = targetFirm to res
                    } else {
                        Toast.makeText(context, "FY Close Aborted: ${res.error}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { showCloseFY = false }
        )
    }

    fyClosedResult?.let { (closedFirm, res) ->
        AlertDialog(
            onDismissRequest = { fyClosedResult = null },
            title = { Text("New FY ${res.nextFyLabel} Started!", fontWeight = FontWeight.Bold, color = SuccessGreen) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Backup saved: ${res.backupPath}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
                    ReportRow("Cash B/F", "₹ %.2f".format(res.closingCash), if (res.closingCash >= 0) SuccessGreen else SaleRed)
                    ReportRow("Banks B/F", "₹ %.2f".format(res.openingBanksTotal), BrandBlue)
                    ReportRow("Cleared Old Bills", "${res.clearedTxnsCount}", TextDark)
                    if (res.preservedDocsCount > 0) {
                        ReportRow("Pending Docs Kept", "${res.preservedDocsCount}", SuccessGreen)
                    }
                    if (res.clearedPaidChallanCount > 0) {
                        Text("Note: ${res.clearedPaidChallanCount} paid Delivery Challan(s) cleared to avoid double-counting Cash/Bank (saved in backup).", fontSize = 11.sp, color = WarningOrange)
                    }
                    if (res.warnings.isNotEmpty()) {
                        Text("Warnings: ${res.warnings.joinToString("; ")}", fontSize = 11.sp, color = WarningOrange)
                    }
                    if (res.archivedFirmName.isNotBlank()) {
                        Text("Archive firm created: \"${res.archivedFirmName}\"", fontSize = 11.5.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Invoice numbering #1 se fresh start ho gayi hai. Parties & Stock carry forward ho chuke hain.", fontSize = 11.sp, color = TextMuted)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        res.backupFile?.let { f ->
                            NativeExportUtils.shareSavedFyBackup(context, f, closedFirm.name, res.fileName.removeSuffix(".json"))
                        }
                        fyClosedResult = null
                    }
                ) { Text("Share / Email Backup") }
            },
            dismissButton = {
                TextButton(onClick = { fyClosedResult = null }) { Text("Done") }
            }
        )
    }

    if (showPinDialog) {
        AppPinSettingsDialog(
            currentPin = savedPin,
            onDismiss = { showPinDialog = false },
            onSaved = { newPin ->
                savedPin = newPin
                showPinDialog = false
            }
        )
    }
    val firmSettingsTarget = editingFirmTarget ?: activeFirm
    if (showFirmSettings && firmSettingsTarget != null) {
        val targetFirm = firmSettingsTarget
        FirmSettingsDialog(
            firm = targetFirm,
            onDismiss = { showFirmSettings = false; editingFirmTarget = null },
            onDelete = {
                showFirmSettings = false
                editingFirmTarget = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        JsonBackupImporter.deleteFirmCompletely(targetFirm, dao, context, db = db)
                    }
                    if (activeFirmId == targetFirm.id) activeFirmId = null
                    Toast.makeText(context, "Firm \"${targetFirm.name}\" Deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onSave = { upd ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertFirm(upd)
                        withContext(Dispatchers.Main) {
                            showFirmSettings = false
                            editingFirmTarget = null
                            Toast.makeText(context, "Firm Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Firm save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }
    if (showAddFirmDialog) {
        var name by remember { mutableStateOf("") }
        var gstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFirmDialog = false },
            title = { Text("Add New Firm") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Firm Name *") })
                    OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN (Optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            try {
                                val newId = AccountingEngine.nextId()
                                dao.insertFirm(FirmEntity(id = newId, name = name.trim(), gstin = gstin.trim().uppercase()))
                                withContext(Dispatchers.Main) {
                                    activeFirmId = newId
                                    showAddFirmDialog = false
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Firm save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    val partyDlgFirmId = activeFirmId
    if (showPartyDialog && partyDlgFirmId != null) {
        AddEditPartyDialog(
            firmId = partyDlgFirmId,
            existing = editingParty,
            defaultState = activeFirm?.state?.ifBlank { "09-Uttar Pradesh" } ?: "09-Uttar Pradesh",
            firmGstin = activeFirm?.gstin.orEmpty(),
            onDismiss = { showPartyDialog = false },
            onSave = { party ->
                val oldPartyName = editingParty?.name
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.savePartyWithRenameSync(db, party, oldPartyName)
                        withContext(Dispatchers.Main) {
                            showPartyDialog = false
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val itemDlgFirmId = activeFirmId
    if (showItemDialog && itemDlgFirmId != null) {
        AddEditItemDialog(
            firmId = itemDlgFirmId,
            existing = editingItem,
            onDismiss = { showItemDialog = false },
            onSave = { item ->
                val oldItemName = editingItem?.name
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveItemWithRenameSync(db, item, oldItemName)
                        withContext(Dispatchers.Main) {
                            showItemDialog = false
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Item save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    matrixItem?.let { item ->
        SizeStockMatrixDialog(
            item = item,
            onDismiss = { matrixItem = null },
            onSaveVariants = { newVars ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                val fid = activeFirmId
                if (fid != null) {
                    if (AppPrefs.isDateLocked(context, fid, dt)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}). Matrix adjust blocked.", Toast.LENGTH_LONG).show()
                        return@SizeStockMatrixDialog
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.saveSizeMatrixWithAudit(db, fid, item, newVars, dt)
                            withContext(Dispatchers.Main) {
                                matrixItem = null
                                Toast.makeText(context, "Size matrix saved!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Matrix save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    matrixItem = null
                }
            }
        )
    }
    historyItem?.let { item ->
        ItemStockHistoryDialog(
            item = item,
            txns = txns,
            productions = productions,
            onDismiss = { historyItem = null }
        )
    }
    adjustingItem?.let { item ->
        StockAdjustDialog(
            item = item,
            initialVariantName = adjustingVariantName,
            godowns = godowns,
            onDismiss = { adjustingItem = null; adjustingVariantName = "" },
            onAdjustVariantGodown = { vName, signedDelta, reason, gdnName ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                val fid = activeFirmId
                if (fid != null && kotlin.math.abs(signedDelta) > 0.0001) {
                    if (AppPrefs.isDateLocked(context, fid, dt)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}). Stock adjust blocked.", Toast.LENGTH_LONG).show()
                        return@StockAdjustDialog
                    }
                    val tag = listOf(vName, gdnName).filter { it.isNotBlank() }.joinToString(" • ")
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.applyManualStockAdjust(db, fid, item, vName, signedDelta, dt, reason, godownName = gdnName)
                            withContext(Dispatchers.Main) {
                                adjustingItem = null
                                adjustingVariantName = ""
                                Toast.makeText(context, "Stock Adjusted${if (tag.isNotBlank()) " ($tag)" else ""}!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Stock adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    adjustingItem = null
                    adjustingVariantName = ""
                }
            },
            onAdjust = { updated ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                val delta = updated.stock - item.stock
                val fid = activeFirmId
                val vName = adjustingVariantName
                if (fid != null && kotlin.math.abs(delta) > 0.0001) {
                    if (AppPrefs.isDateLocked(context, fid, dt)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}). Stock adjust blocked.", Toast.LENGTH_LONG).show()
                        return@StockAdjustDialog
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.applyManualStockAdjust(db, fid, item, vName, delta, dt, "Manual Stock Adjust")
                            withContext(Dispatchers.Main) {
                                adjustingItem = null
                                adjustingVariantName = ""
                                Toast.makeText(context, "Stock Adjusted!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Stock adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    adjustingItem = null
                    adjustingVariantName = ""
                }
            }
        )
    }

    justSavedTxn?.let { saved ->
        if (activeFirm != null) {
            AlertDialog(
                onDismissRequest = { justSavedTxn = null },
                title = { Text("${saved.type} #${saved.no} Saved!", fontWeight = FontWeight.Bold) },
                text = { Text("Total: ₹ %.2f | Party: ${saved.partyName}\nAbhi invoice share karna chahte hain?".format(saved.total)) },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            NativeExportUtils.generateThermalReceiptPdf(context, activeFirm, saved, banks.find { it.id == AppPrefs.getPrintingBankId(context, activeFirm.id) }, parties.find { it.id == saved.partyId } ?: parties.find { saved.partyName.isNotBlank() && it.name.equals(saved.partyName, ignoreCase = true) })
                            justSavedTxn = null
                        }) { Text("80mm") }
                        Button(onClick = {
                            NativeExportUtils.shareOrPrintInvoice(context, activeFirm, saved, parties.find { it.id == saved.partyId } ?: parties.find { saved.partyName.isNotBlank() && it.name.equals(saved.partyName, ignoreCase = true) }, banks.find { it.id == AppPrefs.getPrintingBankId(context, activeFirm.id) })
                            justSavedTxn = null
                        }) { Text("A4 PDF") }
                    }
                },
                dismissButton = { TextButton(onClick = { justSavedTxn = null }) { Text("Done") } }
            )
        }
    }

    val payDlgType = paymentDialogType
    val payDlgFirmId = activeFirmId
    if (payDlgType != null && payDlgFirmId != null) {
        val nextPayNo = if (payDlgType == "Payment-In" || payDlgType == "Payment-Out") {
            val payPfx = activeFirm?.let { AppPrefs.getFirmPrefixes(context, it.id).prefixFor(payDlgType).trim() }.orEmpty()
            val payFyStart = activeFirm?.let { AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, it.id)) }.orEmpty()
            AccountingEngine.nextVoucherNumber(txns, payDlgType, activeFirm?.invStart ?: 1, prefix = payPfx, fyStartDate = payFyStart)
        } else ""
        PaymentEntryDialog(
            firmId = payDlgFirmId,
            type = payDlgType,
            parties = parties,
            banks = banks,
            txns = txns,
            initialParty = initialPartyForVoucher,
            nextVoucherNo = nextPayNo,
            onDismiss = { paymentDialogType = null; initialPartyForVoucher = null },
            onSave = { txn, _ ->
                if (AppPrefs.isDateLocked(context, txn.firmId, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, txn.firmId)}).", Toast.LENGTH_LONG).show()
                    return@PaymentEntryDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            paymentDialogType = null
                            initialPartyForVoucher = null
                            if (viewingParty == null) selectedTab = "txns"
                            Toast.makeText(context, "${txn.type}${if (txn.no.isNotBlank()) " #${txn.no}" else ""} Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }
}

@Composable
fun SummaryCard(title: String, value: String, sub: String, subColor: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = CardWhite,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, BorderSubtle),
        shadowElevation = 0.5.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(subColor.copy(alpha = 0.85f))
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                value,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = TextDark,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                color = subColor.copy(alpha = 0.09f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    sub,
                    fontSize = 10.sp,
                    color = subColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun TabPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.clip(RoundedCornerShape(11.dp)).clickable(onClick = onClick),
        color = if (active) Color.White else Color.Transparent,
        shape = RoundedCornerShape(11.dp),
        border = if (active) BorderStroke(1.dp, primaryTone.copy(alpha = 0.18f)) else null,
        shadowElevation = if (active) 1.5.dp else 0.dp
    ) {
        Box(modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 12.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) primaryTone else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ListCard(title: String, sub: String, amount: String, tag: String, amtColor: Color) {
    val monogram = remember(title) {
        val parts = title.trim().split(Regex("\\s+")).mapNotNull { w ->
            w.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
        }
        when {
            parts.size >= 2 -> parts[0] + parts[1]
            parts.size == 1 -> parts[0]
            else -> "•"
        }
    }
    Surface(
        color = CardWhite,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(amtColor.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    monogram,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = amtColor,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(amount, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = amtColor, letterSpacing = (-0.2).sp, maxLines = 1, softWrap = false)
                Surface(
                    color = SurfaceTonal,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.6.dp, BorderSubtle)
                ) {
                    Text(
                        tag,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextMuted,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

private fun txnFilterShortLabel(tf: String): String = when (tf) {
    "Payment-In" -> "Pay-In"
    "Payment-Out" -> "Pay-Out"
    "Sale Return" -> "S-Ret"
    "Purchase Return" -> "P-Ret"
    "Proforma Invoice" -> "Proforma"
    "Delivery Challan" -> "Challan"
    "Cash Adjust" -> "Cash Adj"
    "Bank Adjust" -> "Bank Adj"
    "Bank Transfer" -> "B-Xfer"
    "Transfer" -> "P-Xfer"
    "Loan Receipt" -> "Loan In"
    "Asset Purchase" -> "Asset Buy"
    "Asset Sale" -> "Asset Sell"
    "Opening Adj" -> "Op Adj"
    "Stock Adjust" -> "Stk Adj"
    "Godown Transfer" -> "Gdn Xfer"
    "Mfg Overhead" -> "Mfg OH"
    else -> tf
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TxnTypeFilterBottomSheet(
    selectedType: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val groups = listOf(
        "SALES & RECEIVABLES" to listOf("All", "Sale", "Payment-In", "Sale Return", "Quotation", "Proforma Invoice", "Sale Order", "Delivery Challan"),
        "PURCHASES & PAYABLES" to listOf("Purchase", "Payment-Out", "Purchase Return", "Purchase Order"),
        "INCOME & EXPENSE" to listOf("Expense", "Other Income"),
        "CASH, BANK & TRANSFERS" to listOf("Cash Adjust", "Bank Adjust", "Bank Transfer", "Transfer"),
        "LOANS, ASSETS & STOCK" to listOf("Loan Receipt", "Loan EMI", "Asset Purchase", "Asset Sale", "Opening Adj", "Stock Adjust", "Godown Transfer", "Mfg Overhead")
    )
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filter by Voucher Type", fontSize = 16.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }
            groups.forEach { (hdr, types) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hdr, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TextMuted, letterSpacing = 0.3.sp)
                    types.chunked(3).forEach { rowItems ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowItems.forEach { tf ->
                                val isSel = selectedType == tf
                                Surface(
                                    color = if (isSel) primarySoft else SurfaceTonal,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(if (isSel) 1.3.dp else 1.dp, if (isSel) primaryTone else BorderSubtle),
                                    modifier = Modifier.weight(1f).clickable { onSelect(tf) }
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            txnFilterShortLabel(tf),
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSel) primaryTone else TextDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}


private data class QuickAction(val key: String, val label: String, val icon: ImageVector, val tint: Color)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddBottomSheet(
    onDismiss: () -> Unit,
    onAction: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Quick Add — Daily Actions", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }

            val qCtx = LocalContext.current
            val gsQuick = AppPrefs.getGeneralSettings(qCtx)
            val salesActions = buildList {
                add(QuickAction("sale", "Add Sale", Icons.Default.Receipt, SaleRed))
                add(QuickAction("pay_in", "Payment-In", Icons.Default.ArrowDownward, SuccessGreen))
                add(QuickAction("sale_ret", "Sale Return", Icons.Default.AssignmentReturn, WarningOrange))
                if (gsQuick.enableEstimate || gsQuick.enableDeliveryChallan) add(QuickAction("challan", "Quotation / Challan", Icons.Default.Description, BrandBlue))
                if (gsQuick.enableProformaInvoice) add(QuickAction("proforma", "Proforma Invoice", Icons.Default.RequestQuote, BrandBlue))
                if (gsQuick.enableOtherIncome) add(QuickAction("other_income", "Other Income", Icons.Default.TrendingUp, SuccessGreen))
                add(QuickAction("rate_card", "Rate Card Editor", Icons.Default.PriceChange, BrandBlue))
            }
            QuickActionSection(title = "SALES & INCOME", actions = salesActions, onAction = onAction)

            QuickActionSection(
                title = "PURCHASE & EXPENSE",
                actions = listOf(
                    QuickAction("purchase", "Add Purchase", Icons.Default.ShoppingCart, BrandBlue),
                    QuickAction("pay_out", "Payment-Out", Icons.Default.ArrowUpward, SaleRed),
                    QuickAction("purch_ret", "Purchase Return", Icons.Default.Undo, WarningOrange),
                    QuickAction("expense", "Add Expense", Icons.Default.ReceiptLong, WarningOrange)
                ),
                onAction = onAction
            )

            val itmQuick = AppPrefs.getItemSettings(qCtx)
            QuickActionSection(
                title = "MASTERS, STOCK & DESK",
                actions = buildList {
                    add(QuickAction("add_party", "Add Party", Icons.Default.PersonAdd, BrandBlue))
                    if (itmQuick.enableItem) add(QuickAction("add_item", "Add Item", Icons.Default.Add, SuccessGreen))
                    if (itmQuick.manufacturingEnabled) add(QuickAction("bom", "Mfg / BOM", Icons.Default.PrecisionManufacturing, BrandBlue))
                    add(QuickAction("bank", "Bank Accounts", Icons.Default.AccountBalance, BrandBlue))
                    add(QuickAction("cash_adjust", "Cash Adjust", Icons.Default.Payments, SuccessGreen))
                    add(QuickAction("godown", "Cheques / Godown", Icons.Default.Warehouse, BrandBlue))
                    add(QuickAction("party_performance", "Party Perf.", Icons.Default.EmojiEvents, WarningOrange))
                    add(QuickAction("item_performance", "Item Perf.", Icons.Default.TrendingUp, SuccessGreen))
                    add(QuickAction("reports", "Reports / PDF", Icons.Default.Assessment, BrandBlue))
                },
                onAction = onAction
            )
        }
    }
}

@Composable
private fun QuickActionSection(
    title: String,
    actions: List<QuickAction>,
    onAction: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        actions.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { act ->
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.weight(1f).clickable { onAction(act.key) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(act.tint.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(act.icon, contentDescription = act.label, tint = act.tint, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                act.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                lineHeight = 13.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun bomBatchCost(bom: BomEntity): Double = AccountingEngine.round2(
    parseBomMaterials(bom.materialsJson).sumOf { it.qty * it.rate } +
        parseBomExtras(bom.extraListJson).sumOf { it.amount }
)
