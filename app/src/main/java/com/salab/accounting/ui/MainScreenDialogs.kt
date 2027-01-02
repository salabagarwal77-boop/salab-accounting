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
import com.salab.accounting.features.flags.FeatureHubScreen
import com.salab.accounting.features.drivebackup.BackupDecryptPasswordDialog
import com.salab.accounting.features.drivebackup.DriveBackupDialog
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.BackupCrypto
import com.salab.accounting.features.security.BiometricHelper
import com.salab.accounting.features.security.BiometricPrefs
import com.salab.accounting.features.security.StaffPinSettingsDialog
import com.salab.accounting.features.security.StaffSwitchToOwnerDialog
import com.salab.accounting.features.thermalprint.BluetoothPrinterPickerDialog
import com.salab.accounting.features.barcode.BarcodeLabelDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

import kotlinx.coroutines.CoroutineScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreenDialogs(
    db: AppDatabase,
    dao: AppDao,
    st: MainScreenState,
    data: MainScreenData,
    scope: CoroutineScope,
    onThemeChanged: (String) -> Unit,
    onLaunchRestorePicker: () -> Unit = {}
) {
    val context = LocalContext.current
    val firms = data.firms
    val activeFirm = data.activeFirm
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

    if (st.showQuickAddSheet && activeFirm != null) {
        QuickAddBottomSheet(
            onDismiss = { st.showQuickAddSheet = false },
            onEditFeatures = {
                st.showQuickAddSheet = false
                st.showFeatureHub = true
            },
            onAction = { action ->
                st.showQuickAddSheet = false
                when (action) {
                    "sale" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale" }
                    "pay_in" -> st.paymentDialogType = "Payment-In"
                    "sale_ret" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Sale Return" }
                    "challan" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Delivery Challan" }
                    "rate_card" -> st.showRateCardEditor = true
                    "purchase" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Purchase" }
                    "pay_out" -> st.paymentDialogType = "Payment-Out"
                    "purch_ret" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Purchase Return" }
                    "expense" -> st.paymentDialogType = "Expense"
                    "add_party" -> { st.editingParty = null; st.showPartyDialog = true }
                    "add_item" -> { st.editingItem = null; st.showItemEditor = true }
                    "bom" -> { st.mfgDirectFgId = null; st.mfgDirectVariant = ""; st.mfgStartInProduce = false; st.mfgStartInBomEditor = false; st.mfgEditingProd = null; st.showManufacturing = true }
                    "bank" -> { st.openAddBankOnStart = false; st.showBankAccounts = true }
                    "cash" -> { st.openCashAdjustOnStart = false; st.showCashInHand = true }
                    "cash_adjust" -> { st.openCashAdjustOnStart = true; st.showCashInHand = true }
                    "quotation" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Quotation" }
                    "proforma" -> { st.editingInvoiceTxn = null; st.startInvoiceInViewMode = false; st.initialPartyForVoucher = null; st.invoiceSheetType = "Proforma Invoice" }
                    "other_income" -> st.paymentDialogType = "Other Income"
                    "dashboard" -> st.showDashboard = true
                    "party_performance" -> st.showPartyPerformance = true
                    "item_performance" -> st.showItemPerformance = true
                    "godown" -> st.showDeskCrud = true
                    "auto_reorder" -> st.showAutoReorderSheet = true
                    "barcode_labels" -> if (items.isNotEmpty()) st.showBarcodeLabelDialog = true else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
                    "quick_pos" -> st.showQuickPos = true
                    "recurring_bills" -> st.showRecurringBillsSheet = true
                    "batch_expiry" -> st.showBatchExpirySheet = true
                    "serial_imei" -> st.showSerialWarrantySheet = true
                    "job_work" -> st.showJobWorkSheet = true
                    "project_pnl" -> st.showProjectPnlSheet = true
                    "rental_ledger" -> st.showRentalLedgerSheet = true
                    "route_beat" -> st.showRouteBeatSheet = true
                    "mfg_yield" -> st.showMfgYieldSheet = true
                    "bulk_import" -> st.showBulkImport = true
                    "reports" -> { st.reportsInitialId = null; st.showReports = true }
                }
            }
        )
    }


    if (st.showTxnFilterSheet) {
        TxnTypeFilterBottomSheet(
            selectedType = st.txnTypeFilter,
            onSelect = { chosen ->
                st.txnTypeFilter = chosen
                st.showTxnFilterSheet = false
            },
            onDismiss = { st.showTxnFilterSheet = false }
        )
    }

    if (st.showCompanySwitcher) {
        CompanySwitcherDialog(
            firms = firms,
            activeFirmId = st.activeFirmId,
            onSelect = { id ->
                st.activeFirmId = id
                AppPrefs.setActiveFirmId(context, id)
                st.showCompanySwitcher = false
            },
            onAddNew = { st.showCompanySwitcher = false; st.showAddFirmDialog = true },
            onEditActive = {
                st.showCompanySwitcher = false
                if (activeFirm != null) { st.editingFirmTarget = activeFirm; st.showFirmSettings = true }
            },
            onEditFirm = { f ->
                st.showCompanySwitcher = false
                st.editingFirmTarget = f
                st.showFirmSettings = true
            },
            onBackupFirm = { f ->
                st.showCompanySwitcher = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, listOf(f), destination = "phone")
                    }
                    st.autoBackupRefreshTick += 1
                }
            },
            onBackupAllFirms = {
                st.showCompanySwitcher = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, firms, destination = "phone")
                    }
                    st.autoBackupRefreshTick += 1
                }
            },
            onDeleteFirm = { f ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        JsonBackupImporter.deleteFirmCompletely(f, dao, context, db = db)
                    }
                    if (st.activeFirmId == f.id) st.activeFirmId = null
                    Toast.makeText(context, "Firm \"${f.name}\" Deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { st.showCompanySwitcher = false }
        )
    }
    st.backupPickerDest?.let { dest ->
        BackupFirmPickerDialog(
            firms = firms,
            activeFirmId = st.activeFirmId,
            destination = dest,
            onConfirm = { chosen ->
                st.backupPickerDest = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        NativeExportUtils.exportMultiFirmBackup(context, dao, chosen, destination = dest)
                    }
                    st.autoBackupRefreshTick += 1
                }
            },
            onDismiss = { st.backupPickerDest = null }
        )
    }

    if (st.showAutoBackupDialog) {
        AutoBackupSettingsDialog(
            currentMode = AppPrefs.getAutoBackupMode(context),
            lastBackupLabel = AppPrefs.getAutoBackupLabel(context),
            onSaveMode = { newMode ->
                AppPrefs.setAutoBackupMode(context, newMode)
                st.autoBackupRefreshTick += 1
                st.showAutoBackupDialog = false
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
                        st.autoBackupRefreshTick += 1
                        Toast.makeText(context, if (ok) "Auto backup saved to Downloads/SalabAccounting!" else "Auto backup failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { st.showAutoBackupDialog = false }
        )
    }

    val previewToShow = st.pendingRestorePreview
    val jsonToRestore = st.pendingRestoreJson
    if (previewToShow != null && jsonToRestore != null) {
        RestorePreviewDialog(
            preview = previewToShow,
            onConfirmRestore = {
                st.pendingRestorePreview = null
                st.pendingRestoreJson = null
                scope.launch {
                    try {
                        val sum = withContext(Dispatchers.IO) {
                            JsonBackupImporter.importAsNewFirms(jsonToRestore, dao, context, db = db)
                        }
                        if (sum.firstFirmId != null) {
                            st.activeFirmId = sum.firstFirmId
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
                st.pendingRestorePreview = null
                st.pendingRestoreJson = null
            }
        )
    }

    if (st.showFeatureHub) {
        FeatureHubScreen(
            onBack = { st.showFeatureHub = false },
            onOpenSettingsSection = { sectionKey ->
                st.showFeatureHub = false
                st.settingsInitialSection = sectionKey
                st.showSettingsHub = true
            }
        )
    }

    if (st.showSettingsHub) {
        SettingsHubScreen(
            firms = firms,
            activeFirmId = st.activeFirmId,
            pinEnabled = st.savedPin.isNotBlank(),
            initialSection = st.settingsInitialSection,
            onOpenFeatureHub = {
                st.showSettingsHub = false
                st.settingsInitialSection = null
                st.showFeatureHub = true
            },
            onOpenDriveBackup = {
                st.showDriveBackupDialog = true
            },
            onOpenStaffPin = {
                st.showStaffPinDialog = true
            },
            onOpenBtPrinter = {
                st.showBtPrinterDialog = true
            },
            onOpenGstCompliance = {
                if (activeFirm != null) {
                    st.showSettingsHub = false
                    st.settingsInitialSection = null
                    st.showGstComplianceSheet = true
                } else {
                    Toast.makeText(context, "Pehle ek firm add karein", Toast.LENGTH_SHORT).show()
                }
            },
            onBack = { st.showSettingsHub = false; st.settingsInitialSection = null },
            onFirmSettings = {
                if (activeFirm != null) { st.editingFirmTarget = activeFirm; st.showFirmSettings = true }
                else { st.showSettingsHub = false; st.showAddFirmDialog = true }
            },
            onManageCompanies = { st.showCompanySwitcher = true },
            onBackupSettings = { st.showAutoBackupDialog = true },
            onPinSettings = { st.showPinDialog = true },
            onBulkTaxUpdate = {
                if (items.isNotEmpty()) st.showBulkTax = true
                else Toast.makeText(context, "Pehle items add karein", Toast.LENGTH_SHORT).show()
            },
            onThemeChanged = onThemeChanged
        )
    }
    st.pendingGstrExportKind?.let { kind ->
        val firmForExport = activeFirm
        if (firmForExport != null) {
            GstrPeriodPickerDialog(
                exportKind = kind,
                onDismiss = { st.pendingGstrExportKind = null },
                onConfirm = { gstrFilter, saveToDownloads ->
                    st.pendingGstrExportKind = null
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

    if (st.showAuditTrail && activeFirm != null) {
        AuditTrailDialog(
            firm = activeFirm,
            onDismiss = { st.showAuditTrail = false }
        )
    }

    val curTrashFirmId = st.activeFirmId
    if (st.showRecycleBin && curTrashFirmId != null) {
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
            onDismiss = { st.showRecycleBin = false }
        )
    }
    if (st.showCalculator) {
        CalculatorDialog(onDismiss = { st.showCalculator = false })
    }
    if (st.showVerifyData) {
        val verifyFyStart = activeFirm?.let { AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, it.id)) }.orEmpty()
        VerifyDataDialog(
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            loans = loans,
            assets = assets,
            productions = productions,
            activeFyStartDate = verifyFyStart,
            onOpenItem = { target ->
                st.showVerifyData = false
                st.viewingItem = target
            },
            onAutoFix = { defBank ->
                val fid = st.activeFirmId
                if (fid != null) {
                    scope.launch {
                        val fixedCount = withContext(Dispatchers.IO) {
                            AccountingEngine.autoFixSafeIssues(db, fid, defBank)
                        }
                        Toast.makeText(context, "Auto-fixed $fixedCount accounting entries!", Toast.LENGTH_LONG).show()
                    }
                }
                st.showVerifyData = false
            },
            onDismiss = { st.showVerifyData = false }
        )
    }
    if (st.showBulkTax) {
        BulkTaxUpdateDialog(
            items = items,
            onApply = { newGst ->
                val targetItems = items.map { it.copy(gst = newGst) }
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertItems(targetItems)
                        withContext(Dispatchers.Main) {
                            st.showBulkTax = false
                            Toast.makeText(context, "All ${targetItems.size} items set to ${AccountingEngine.formatGstPct(newGst)} GST", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bulk GST update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDismiss = { st.showBulkTax = false }
        )
    }
    if (st.showDateLock && activeFirm != null) {
        val targetFirm = activeFirm
        DateLockSettingsDialog(
            firm = targetFirm,
            currentLockDate = AppPrefs.getFirmLockDate(context, targetFirm.id),
            onSaveLockDate = { newLock ->
                AppPrefs.setFirmLockDate(context, targetFirm.id, newLock)
                st.showDateLock = false
                Toast.makeText(
                    context,
                    if (newLock.isBlank()) "Date Lock cleared" else "Dates locked up to $newLock",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { st.showDateLock = false }
        )
    }
    if (st.showOpeningAdj && activeFirm != null) {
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
            onDismiss = { st.showOpeningAdj = false }
        )
    }
    if (st.showCloseFY && activeFirm != null) {
        val targetFirm = activeFirm
        CloseFinancialYearDialog(
            firm = targetFirm,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            productions = productions,
            onConfirmCloseFy = { closingFy, nextFy, newStartDate, keepArchive, clearProds, clearSettledChq, autoLockClosed, preservePending ->
                st.showCloseFY = false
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
                    st.autoBackupRefreshTick += 1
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
                        st.fyClosedResult = targetFirm to res
                    } else {
                        Toast.makeText(context, "FY Close Aborted: ${res.error}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { st.showCloseFY = false }
        )
    }

    st.fyClosedResult?.let { (closedFirm, res) ->
        AlertDialog(
            onDismissRequest = { st.fyClosedResult = null },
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
                        st.fyClosedResult = null
                    }
                ) { Text("Share / Email Backup") }
            },
            dismissButton = {
                TextButton(onClick = { st.fyClosedResult = null }) { Text("Done") }
            }
        )
    }

    if (st.showBarcodeLabelDialog && activeFirm != null) {
        BarcodeLabelDialog(
            firm = activeFirm,
            items = items,
            onDismiss = { st.showBarcodeLabelDialog = false },
            onPersistAutoCodes = { updated -> dao.insertItems(updated) }
        )
    }

    if (st.showBtPrinterDialog) {
        BluetoothPrinterPickerDialog(
            firmName = activeFirm?.name ?: "Salab Accounting",
            onDismiss = { st.showBtPrinterDialog = false }
        )
    }

    if (st.showDriveBackupDialog) {
        DriveBackupDialog(
            hasFirms = firms.isNotEmpty(),
            buildBackupJson = { NativeExportUtils.buildMultiFirmBackupJson(context, dao, firms) },
            onSyncCompleted = { st.autoBackupRefreshTick += 1 },
            onLaunchRestorePicker = onLaunchRestorePicker,
            onDismiss = { st.showDriveBackupDialog = false }
        )
    }

    st.pendingEncryptedRestoreJson?.let { encJson ->
        BackupDecryptPasswordDialog(
            onDecryptAttempt = { password ->
                try {
                    val pair = withContext(Dispatchers.IO) {
                        val plain = BackupCrypto.decryptJson(encJson, password)
                        val prev = JsonBackupImporter.previewBackup(plain)
                        plain to prev
                    }
                    if (pair.second.firms.isEmpty()) {
                        "Backup file me koi firm nahi mili."
                    } else {
                        st.pendingEncryptedRestoreJson = null
                        st.pendingRestoreJson = pair.first
                        st.pendingRestorePreview = pair.second
                        null
                    }
                } catch (e: Exception) {
                    e.message ?: "Galat password"
                }
            },
            onDismiss = { st.pendingEncryptedRestoreJson = null }
        )
    }

    if (st.showStaffPinDialog) {
        StaffPinSettingsDialog(
            ownerPinHash = st.savedPin,
            onOpenOwnerPinSetup = {
                st.showStaffPinDialog = false
                st.showPinDialog = true
            },
            onDismiss = { st.showStaffPinDialog = false },
            onSaved = {
                st.showStaffPinDialog = false
                st.featureRefreshTick += 1
            }
        )
    }

    if (st.showOwnerUnlockDialog) {
        val bioReadyOv = remember(st.savedPin) {
            BiometricPrefs.isEnabled(context) && BiometricHelper.isDeviceBiometricAvailable(context)
        }
        StaffSwitchToOwnerDialog(
            verifyOwnerPin = { candidate ->
                val res = AppPrefs.verifyPinWithLockout(context, candidate, st.savedPin)
                res.ok to res.remainingLockoutSeconds
            },
            showBiometric = bioReadyOv,
            onBiometricClick = {
                BiometricHelper.authenticate(
                    context = context,
                    title = "Owner Mode Unlock",
                    subtitle = "Owner fingerprint/face scan karein",
                    onSuccess = {
                        st.activeRole = AccessRole.OWNER
                        st.showOwnerUnlockDialog = false
                    },
                    onFallbackPin = {},
                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                )
            },
            onUnlockedOwner = {
                st.activeRole = AccessRole.OWNER
                st.showOwnerUnlockDialog = false
                Toast.makeText(context, "Owner Mode unlocked!", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { st.showOwnerUnlockDialog = false }
        )
    }

    if (st.showPinDialog) {
        AppPinSettingsDialog(
            currentPin = st.savedPin,
            onDismiss = { st.showPinDialog = false },
            onSaved = { newPin ->
                st.savedPin = newPin
                st.showPinDialog = false
            }
        )
    }
    val firmSettingsTarget = st.editingFirmTarget ?: activeFirm
    if (st.showFirmSettings && firmSettingsTarget != null) {
        val targetFirm = firmSettingsTarget
        FirmSettingsDialog(
            firm = targetFirm,
            onDismiss = { st.showFirmSettings = false; st.editingFirmTarget = null },
            onDelete = {
                st.showFirmSettings = false
                st.editingFirmTarget = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        JsonBackupImporter.deleteFirmCompletely(targetFirm, dao, context, db = db)
                    }
                    if (st.activeFirmId == targetFirm.id) st.activeFirmId = null
                    Toast.makeText(context, "Firm \"${targetFirm.name}\" Deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onSave = { upd ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertFirm(upd)
                        withContext(Dispatchers.Main) {
                            st.showFirmSettings = false
                            st.editingFirmTarget = null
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
    if (st.showAddFirmDialog) {
        var name by remember { mutableStateOf("") }
        var gstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { st.showAddFirmDialog = false },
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
                                    st.activeFirmId = newId
                                    st.showAddFirmDialog = false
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
                TextButton(onClick = { st.showAddFirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    val partyDlgFirmId = st.activeFirmId
    if (st.showPartyDialog && partyDlgFirmId != null) {
        AddEditPartyDialog(
            firmId = partyDlgFirmId,
            existing = st.editingParty,
            defaultState = activeFirm?.state?.ifBlank { "09-Uttar Pradesh" } ?: "09-Uttar Pradesh",
            firmGstin = activeFirm?.gstin.orEmpty(),
            onDismiss = { st.showPartyDialog = false },
            onSave = { party ->
                val oldPartyName = st.editingParty?.name
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.savePartyWithRenameSync(db, party, oldPartyName)
                        withContext(Dispatchers.Main) {
                            st.showPartyDialog = false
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

    val itemDlgFirmId = st.activeFirmId
    if (st.showItemDialog && itemDlgFirmId != null) {
        AddEditItemDialog(
            firmId = itemDlgFirmId,
            existing = st.editingItem,
            onDismiss = { st.showItemDialog = false },
            onSave = { item ->
                val oldItemName = st.editingItem?.name
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveItemWithRenameSync(db, item, oldItemName)
                        withContext(Dispatchers.Main) {
                            st.showItemDialog = false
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

    st.matrixItem?.let { item ->
        SizeStockMatrixDialog(
            item = item,
            onDismiss = { st.matrixItem = null },
            onSaveVariants = { newVars ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val fid = st.activeFirmId
                if (fid != null) {
                    if (AppPrefs.isDateLocked(context, fid, dt)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}). Matrix adjust blocked.", Toast.LENGTH_LONG).show()
                        return@SizeStockMatrixDialog
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.saveSizeMatrixWithAudit(db, fid, item, newVars, dt)
                            withContext(Dispatchers.Main) {
                                st.matrixItem = null
                                Toast.makeText(context, "Size matrix saved!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Matrix save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    st.matrixItem = null
                }
            }
        )
    }
    st.historyItem?.let { item ->
        ItemStockHistoryDialog(
            item = item,
            txns = txns,
            productions = productions,
            onDismiss = { st.historyItem = null }
        )
    }
    st.adjustingItem?.let { item ->
        StockAdjustDialog(
            item = item,
            initialVariantName = st.adjustingVariantName,
            godowns = godowns,
            onDismiss = { st.adjustingItem = null; st.adjustingVariantName = "" },
            onAdjustVariantGodown = { vName, signedDelta, reason, gdnName ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val fid = st.activeFirmId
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
                                st.adjustingItem = null
                                st.adjustingVariantName = ""
                                Toast.makeText(context, "Stock Adjusted${if (tag.isNotBlank()) " ($tag)" else ""}!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Stock adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    st.adjustingItem = null
                    st.adjustingVariantName = ""
                }
            },
            onAdjust = { updated ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val delta = updated.stock - item.stock
                val fid = st.activeFirmId
                val vName = st.adjustingVariantName
                if (fid != null && kotlin.math.abs(delta) > 0.0001) {
                    if (AppPrefs.isDateLocked(context, fid, dt)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}). Stock adjust blocked.", Toast.LENGTH_LONG).show()
                        return@StockAdjustDialog
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.applyManualStockAdjust(db, fid, item, vName, delta, dt, "Manual Stock Adjust")
                            withContext(Dispatchers.Main) {
                                st.adjustingItem = null
                                st.adjustingVariantName = ""
                                Toast.makeText(context, "Stock Adjusted!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Stock adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                } else {
                    st.adjustingItem = null
                    st.adjustingVariantName = ""
                }
            }
        )
    }

    st.justSavedTxn?.let { saved ->
        if (activeFirm != null) {
            AlertDialog(
                onDismissRequest = { st.justSavedTxn = null },
                title = { Text("${saved.type} #${saved.no} Saved!", fontWeight = FontWeight.Bold) },
                text = { Text("Total: ₹ %.2f | Party: ${saved.partyName}\nAbhi invoice share karna chahte hain?".format(saved.total)) },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            NativeExportUtils.generateThermalReceiptPdf(context, activeFirm, saved, banks.find { it.id == AppPrefs.getPrintingBankId(context, activeFirm.id) }, parties.find { it.id == saved.partyId } ?: parties.find { saved.partyName.isNotBlank() && it.name.equals(saved.partyName, ignoreCase = true) })
                            st.justSavedTxn = null
                        }) { Text("80mm") }
                        Button(onClick = {
                            NativeExportUtils.shareOrPrintInvoice(context, activeFirm, saved, parties.find { it.id == saved.partyId } ?: parties.find { saved.partyName.isNotBlank() && it.name.equals(saved.partyName, ignoreCase = true) }, banks.find { it.id == AppPrefs.getPrintingBankId(context, activeFirm.id) })
                            st.justSavedTxn = null
                        }) { Text("A4 PDF") }
                    }
                },
                dismissButton = { TextButton(onClick = { st.justSavedTxn = null }) { Text("Done") } }
            )
        }
    }

    val payDlgType = st.paymentDialogType
    val payDlgFirmId = st.activeFirmId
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
            initialParty = st.initialPartyForVoucher,
            nextVoucherNo = nextPayNo,
            onDismiss = { st.paymentDialogType = null; st.initialPartyForVoucher = null },
            onSave = { txn, _ ->
                if (AppPrefs.isDateLocked(context, txn.firmId, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, txn.firmId)}).", Toast.LENGTH_LONG).show()
                    return@PaymentEntryDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            st.paymentDialogType = null
                            st.initialPartyForVoucher = null
                            if (st.viewingParty == null) st.selectedTab = "txns"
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
