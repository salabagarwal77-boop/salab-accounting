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
import com.salab.accounting.features.drivebackup.DriveBackupHelper
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.BackupCrypto
import com.salab.accounting.features.security.BiometricHelper
import com.salab.accounting.features.security.BiometricPrefs
import com.salab.accounting.features.security.StaffModePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import android.provider.OpenableColumns
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(db: AppDatabase, onThemeChanged: (String) -> Unit = {}) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val dao = db.dao()

    val st = remember {
        MainScreenState(
            initialSavedPin = AppPrefs.getPin(context),
            initialActiveFirmId = AppPrefs.getActiveFirmId(context).takeIf { it != 0L }
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, st.savedPin) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (st.savedPin.isNotBlank() && st.isUnlocked) {
                        st.lastBackgroundAtMs = System.currentTimeMillis()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    val stoppedAt = st.lastBackgroundAtMs
                    if (st.savedPin.isNotBlank() && stoppedAt > 0L) {
                        val elapsed = System.currentTimeMillis() - stoppedAt
                        st.lastBackgroundAtMs = 0L
                        // 30s grace avoids instant re-lock during brief camera/file-picker/share intents
                        if (elapsed >= 30_000L) {
                            st.isUnlocked = false
                            st.activeRole = AccessRole.OWNER
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!st.isUnlocked && st.savedPin.isNotBlank()) {
        val bioReady = remember(st.savedPin) {
            BiometricPrefs.isEnabled(context) && BiometricHelper.isDeviceBiometricAvailable(context)
        }
        val staffReady = remember(st.featureRefreshTick) {
            StaffModePrefs.isFeatureEnabled(context) && StaffModePrefs.hasStaffPin(context)
        }
        val triggerBio = {
            BiometricHelper.authenticate(
                context = context,
                title = "Unlock Salab Accounting",
                subtitle = "Owner fingerprint ya face scan karein",
                onSuccess = {
                    st.activeRole = AccessRole.OWNER
                    st.isUnlocked = true
                },
                onFallbackPin = {},
                onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
            )
        }
        LaunchedEffect(bioReady) {
            if (bioReady) triggerBio()
        }
        PinLockScreen(
            expectedPin = st.savedPin,
            onUnlocked = {
                st.activeRole = AccessRole.OWNER
                st.isUnlocked = true
            },
            allowStaffPin = staffReady,
            showBiometricButton = bioReady,
            onBiometricClick = if (bioReady) ({ triggerBio() }) else null,
            onUnlockedRole = { role ->
                st.activeRole = role
                st.isUnlocked = true
            }
        )
        return
    }

    val firmsOrNull by dao.observeFirms().collectAsState(initial = null)
    val isFirmsLoading = firmsOrNull == null
    val firms = firmsOrNull ?: emptyList()

    LaunchedEffect(firmsOrNull) {
        val loaded = firmsOrNull ?: return@LaunchedEffect
        if (loaded.isEmpty()) {
            st.activeFirmId = null
        } else if (st.activeFirmId == null || loaded.none { it.id == st.activeFirmId }) {
            val savedId = AppPrefs.getActiveFirmId(context)
            val chosen = loaded.find { it.id == savedId }?.id ?: loaded.first().id
            st.activeFirmId = chosen
            AppPrefs.setActiveFirmId(context, chosen)
        }
    }

    LaunchedEffect(st.activeFirmId) {
        st.activeFirmId?.let { AppPrefs.setActiveFirmId(context, it) }
    }

    // Silent Auto Backup + Cloud/SAF folder sync trigger on app launch when interval elapsed
    LaunchedEffect(firms.size) {
        if (firms.isNotEmpty() && AppPrefs.isAutoBackupIntervalDue(context)) {
            withContext(Dispatchers.IO) {
                NativeExportUtils.exportMultiFirmBackup(context, dao, firms, destination = "auto", autoSilent = true)
            }
        }
        if (firms.isNotEmpty()) {
            val synced = withContext(Dispatchers.IO) {
                DriveBackupHelper.syncBackupIfDue(context) {
                    NativeExportUtils.buildMultiFirmBackupJson(context, dao, firms)
                }
            }
            if (synced) st.autoBackupRefreshTick += 1
        }
    }

    val activeFirm = firms.find { it.id == st.activeFirmId } ?: firms.firstOrNull()
    val itemCfgMain = remember(st.showFeatureHub, st.showSettingsHub, st.featureRefreshTick) { AppPrefs.getItemSettings(context) }
    val parties by (st.activeFirmId?.let { dao.observeParties(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val items by (st.activeFirmId?.let { dao.observeItems(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val txns by (st.activeFirmId?.let { dao.observeTxns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val boms by (st.activeFirmId?.let { dao.observeBoms(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val productions by (st.activeFirmId?.let { dao.observeProductions(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val banks by (st.activeFirmId?.let { dao.observeBanks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val cheques by (st.activeFirmId?.let { dao.observeCheques(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val loans by (st.activeFirmId?.let { dao.observeLoans(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val assets by (st.activeFirmId?.let { dao.observeAssets(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val godowns by (st.activeFirmId?.let { dao.observeGodowns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val itemBatches by (st.activeFirmId?.let { dao.observeItemBatches(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val itemSerials by (st.activeFirmId?.let { dao.observeItemSerials(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val mfgYieldLogs by (st.activeFirmId?.let { dao.observeMfgYieldLogs(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val jobWorkChallans by (st.activeFirmId?.let { dao.observeJobWorkChallans(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val routeAssignments by (st.activeFirmId?.let { dao.observeRouteAssignments(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val beatOrders by (st.activeFirmId?.let { dao.observeBeatOrders(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val projectSites by (st.activeFirmId?.let { dao.observeProjectSites(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val projectEntries by (st.activeFirmId?.let { dao.observeProjectEntries(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val rentalLedgers by (st.activeFirmId?.let { dao.observeRentalLedgers(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val openingPurchRates = remember(items) {
        AppPrefs.getOpeningPurchRatesMap(context, items)
    }
    val liveRmRates = remember(items, txns, productions, openingPurchRates, boms) {
        AccountingEngine.computeRawMaterialCostRates(items, txns, productions, openingPurchRates, boms)
    }

    val costSyncSignature = remember(st.activeFirmId, items.size, txns, productions) {
        var h = 17L
        txns.forEach { t ->
            if (t.type in AccountingEngine.COST_AFFECTING_TXN_TYPES) {
                h = h * 31L + t.id
                h = h * 31L + kotlin.math.round(t.total * 100.0).toLong()
                h = h * 31L + t.date.hashCode().toLong()
            }
        }
        productions.forEach { p ->
            h = h * 31L + p.id
            h = h * 31L + kotlin.math.round(p.totalCost * 100.0).toLong()
            h = h * 31L + kotlin.math.round(p.qtyProduced * 100.0).toLong()
        }
        Triple(st.activeFirmId ?: 0L, items.size, h)
    }
    LaunchedEffect(costSyncSignature) {
        val fid = st.activeFirmId ?: return@LaunchedEffect
        if (items.isEmpty() || (txns.isEmpty() && productions.isEmpty())) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val allIds = items.map { it.id }.toSet()
            val opRates = AppPrefs.captureMissingOpeningPurchRates(context, items, allIds)
            AccountingEngine.syncAllItemsAndBomsMovingAvg(db, fid, opRates)
        }
    }


    fun clearSearchAndKeyboard() {
        st.searchQuery = ""
        st.isSearchFocused = false
        focusManager.clearFocus()
    }

    LaunchedEffect(st.activeFirmId) {
        st.partyGroupFilter = "All"
        st.itemCategoryFilter = "All"
        clearSearchAndKeyboard()
    }




    LaunchedEffect(st.selectedTab) {
        st.searchQuery = ""
        st.isSearchFocused = false
        focusManager.clearFocus()
    }
    LaunchedEffect(st.selectedTab, st.showSettingsHub, st.showFeatureHub) {
        if (!st.showSettingsHub && !st.showFeatureHub && st.selectedTab == "items" && !AppPrefs.getItemSettings(context).enableItem) {
            st.selectedTab = "parties"
        }
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    // Layered Hardware/Gesture Back Button Handler: closes topmost overlay / drawer / screen before exiting app
    val hasActiveOverlay = drawerState.isOpen ||
        st.invoiceSheetType != null ||
        st.editingTxn != null ||
        st.showManufacturing ||
        st.showItemEditor ||
        st.viewingItem != null ||
        st.viewingParty != null ||
        st.showFeatureHub ||
        st.showSettingsHub ||
        st.showReports ||
        st.showRateCardEditor ||
        st.showBankAccounts ||
        st.showCashInHand ||
        st.showDeskCrud ||
        st.showDashboard ||
        st.showPartyPerformance ||
        st.showItemPerformance ||
        st.showRecycleBin ||
        st.showAuditTrail ||
        st.pendingGstrExportKind != null ||
        st.showVerifyData ||
        st.showCalculator ||
        st.showBulkTax ||
        st.showCloseFY ||
        st.showDateLock ||
        st.showOpeningAdj ||
        st.showCompanySwitcher ||
        st.showQuickAddSheet ||
        st.showTxnFilterSheet ||
        st.showAutoBackupDialog ||
        st.showGlobalSearch ||
        st.showBatchExpirySheet ||
        st.showSerialWarrantySheet ||
        st.showJobWorkSheet ||
        st.showProjectPnlSheet ||
        st.showRentalLedgerSheet ||
        st.showRouteBeatSheet ||
        st.showMfgYieldSheet ||
        st.showGstComplianceSheet ||
        st.showBulkImport ||
        st.showAutoReorderSheet ||
        st.showBarcodeLabelDialog ||
        st.showQuickPos ||
        st.showBtPrinterDialog ||
        st.showRecurringBillsSheet ||
        st.showDriveBackupDialog ||
        st.showStaffPinDialog ||
        st.showOwnerUnlockDialog ||
        st.pendingEncryptedRestoreJson != null ||
        st.showPartyDialog ||
        st.showItemDialog ||
        st.showFirmSettings ||
        st.showAddFirmDialog ||
        st.showPinDialog ||
        st.paymentDialogType != null ||
        st.adjustingItem != null ||
        st.historyItem != null ||
        st.searchQuery.isNotEmpty() ||
        st.isSearchFocused ||
        st.selectedTab != "parties"

    BackHandler(enabled = hasActiveOverlay) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            st.showQuickAddSheet -> st.showQuickAddSheet = false
            st.showTxnFilterSheet -> st.showTxnFilterSheet = false
            st.showPinDialog -> st.showPinDialog = false
            st.showRecycleBin -> st.showRecycleBin = false
            st.showAuditTrail -> st.showAuditTrail = false
            st.pendingGstrExportKind != null -> st.pendingGstrExportKind = null
            st.showVerifyData -> st.showVerifyData = false
            st.showCalculator -> st.showCalculator = false
            st.showBulkTax -> st.showBulkTax = false
            st.showCloseFY -> st.showCloseFY = false
            st.showDateLock -> st.showDateLock = false
            st.showOpeningAdj -> st.showOpeningAdj = false
            st.pendingEncryptedRestoreJson != null -> st.pendingEncryptedRestoreJson = null
            st.showOwnerUnlockDialog -> st.showOwnerUnlockDialog = false
            st.showStaffPinDialog -> st.showStaffPinDialog = false
            st.showGlobalSearch -> st.showGlobalSearch = false
            st.showRentalLedgerSheet -> st.showRentalLedgerSheet = false
            st.showProjectPnlSheet -> st.showProjectPnlSheet = false
            st.showRouteBeatSheet -> st.showRouteBeatSheet = false
            st.showJobWorkSheet -> st.showJobWorkSheet = false
            st.showMfgYieldSheet -> st.showMfgYieldSheet = false
            st.showSerialWarrantySheet -> st.showSerialWarrantySheet = false
            st.showBatchExpirySheet -> st.showBatchExpirySheet = false
            st.showGstComplianceSheet -> st.showGstComplianceSheet = false
            st.showBulkImport -> st.showBulkImport = false
            st.showBarcodeLabelDialog -> st.showBarcodeLabelDialog = false
            st.showAutoReorderSheet -> st.showAutoReorderSheet = false
            st.showBtPrinterDialog -> st.showBtPrinterDialog = false
            st.showQuickPos -> st.showQuickPos = false
            st.showRecurringBillsSheet -> st.showRecurringBillsSheet = false
            st.showDriveBackupDialog -> st.showDriveBackupDialog = false
            st.showAutoBackupDialog -> st.showAutoBackupDialog = false
            st.showCompanySwitcher -> st.showCompanySwitcher = false
            st.showPartyDialog -> { st.showPartyDialog = false; st.editingParty = null }
            st.showItemDialog -> { st.showItemDialog = false; st.editingItem = null }
            st.showFirmSettings -> { st.showFirmSettings = false; st.editingFirmTarget = null }
            st.showAddFirmDialog -> st.showAddFirmDialog = false
            st.paymentDialogType != null -> st.paymentDialogType = null
            st.adjustingItem != null -> { st.adjustingItem = null; st.adjustingVariantName = "" }
            st.historyItem != null -> st.historyItem = null
            st.invoiceSheetType != null -> {
                st.invoiceSheetType = null
                st.editingInvoiceTxn = null
                st.prefillInvoiceTxn = null
                st.activeRecurringTemplate = null
                st.activeBeatOrderToConvert = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = null
            }
            st.editingTxn != null -> st.editingTxn = null
            st.showManufacturing -> {
                st.showManufacturing = false
                st.mfgDirectFgId = null
                st.mfgDirectVariant = ""
                st.mfgStartInProduce = false
                st.mfgStartInBomEditor = false
                st.mfgEditingProd = null
            }
            st.showItemEditor -> { st.showItemEditor = false; st.editingItem = null }
            st.viewingItem != null -> st.viewingItem = null
            st.viewingParty != null -> st.viewingParty = null
            st.showFeatureHub -> st.showFeatureHub = false
            st.showSettingsHub -> { st.showSettingsHub = false; st.settingsInitialSection = null }
            st.showReports -> { st.showReports = false; st.reportsInitialId = null }
            st.showRateCardEditor -> st.showRateCardEditor = false
            st.showBankAccounts -> st.showBankAccounts = false
            st.showCashInHand -> st.showCashInHand = false
            st.showDeskCrud -> st.showDeskCrud = false
            st.showPartyPerformance -> st.showPartyPerformance = false
            st.showItemPerformance -> st.showItemPerformance = false
            st.showDashboard -> st.showDashboard = false
            st.searchQuery.isNotEmpty() || st.isSearchFocused -> clearSearchAndKeyboard()
            st.selectedTab != "parties" -> st.selectedTab = "parties"
        }
    }


    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val maxBackupBytes = 50L * 1024L * 1024L
                    val reportedSize = try {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getLong(0) else -1L
                        } ?: -1L
                    } catch (_: Exception) { -1L }
                    if (reportedSize > maxBackupBytes) {
                        Toast.makeText(context, "Backup file bahut badi hai (>50 MB).", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val rawText = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { ins ->
                            val buf = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val r = ins.read(chunk)
                                if (r <= 0) break
                                total += r
                                if (total > maxBackupBytes) throw IllegalStateException("Backup file 50 MB se badi hai.")
                                buf.write(chunk, 0, r)
                            }
                            String(buf.toByteArray(), Charsets.UTF_8)
                        } ?: ""
                    }
                    if (BackupCrypto.isEncryptedBackup(rawText)) {
                        st.pendingEncryptedRestoreJson = rawText
                    } else {
                        val prev = withContext(Dispatchers.IO) { JsonBackupImporter.previewBackup(rawText) }
                        if (prev.firms.isEmpty()) {
                            Toast.makeText(context, "Backup file me koi firm nahi mili", Toast.LENGTH_LONG).show()
                        } else {
                            st.pendingRestoreJson = rawText
                            st.pendingRestorePreview = prev
                        }
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Backup read error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }


    val mainData = MainScreenData(
        isFirmsLoading = isFirmsLoading,
        firms = firms,
        activeFirm = activeFirm,
        itemCfgMain = itemCfgMain,
        parties = parties,
        items = items,
        txns = txns,
        boms = boms,
        productions = productions,
        banks = banks,
        cheques = cheques,
        loans = loans,
        assets = assets,
        godowns = godowns,
        liveRmRates = liveRmRates,
        itemBatches = itemBatches,
        itemSerials = itemSerials,
        mfgYieldLogs = mfgYieldLogs,
        jobWorkChallans = jobWorkChallans,
        routeAssignments = routeAssignments,
        beatOrders = beatOrders,
        projectSites = projectSites,
        projectEntries = projectEntries,
        rentalLedgers = rentalLedgers
    )

    MainScreenOverlays(
        db = db,
        dao = dao,
        st = st,
        data = mainData,
        scope = scope
    )

    MainScreenHome(
        st = st,
        data = mainData,
        drawerState = drawerState,
        focusManager = focusManager,
        scope = scope,
        clearSearchAndKeyboard = { clearSearchAndKeyboard() },
        onLaunchRestorePicker = { backupPicker.launch("*/*") }
    )

    MainScreenDialogs(
        db = db,
        dao = dao,
        st = st,
        data = mainData,
        scope = scope,
        onThemeChanged = onThemeChanged,
        onLaunchRestorePicker = { backupPicker.launch("*/*") }
    )
}
