package com.salab.accounting.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.salab.accounting.data.AssetEntity
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.BomEntity
import com.salab.accounting.data.ChequeEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.GodownEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.JsonBackupImporter
import com.salab.accounting.data.LoanEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.data.AccountingEngine

internal class MainScreenState(
    initialSavedPin: String,
    initialActiveFirmId: Long?
) {
    var savedPin by mutableStateOf(initialSavedPin)
    var isUnlocked by mutableStateOf(initialSavedPin.isBlank())
    var showPinDialog by mutableStateOf(false)
    var dismissBackupBanner by mutableStateOf(false)
    var activeFirmId by mutableStateOf<Long?>(initialActiveFirmId)
    var selectedTab by mutableStateOf("parties")
    var searchQuery by mutableStateOf("")
    var isSearchFocused by mutableStateOf(false)
    var partyFilter by mutableStateOf("all") // all, recv, pay
    var partyGroupFilter by mutableStateOf("All")
    var txnTypeFilter by mutableStateOf("All")
    var txnDateFilter by mutableStateOf("All") // All, Today, Month
    var sortByAZ by mutableStateOf(false) // Default: Latest entry first
    var itemCategoryFilter by mutableStateOf("All")
    var groupItemsByCategory by mutableStateOf(false)
    var showAddFirmDialog by mutableStateOf(false)
    var showPartyDialog by mutableStateOf(false)
    var editingParty by mutableStateOf<PartyEntity?>(null)
    var viewingParty by mutableStateOf<PartyEntity?>(null)
    var showItemDialog by mutableStateOf(false)
    var showItemEditor by mutableStateOf(false)
    var viewingItem by mutableStateOf<ItemEntity?>(null)
    var editingItem by mutableStateOf<ItemEntity?>(null)
    var adjustingItem by mutableStateOf<ItemEntity?>(null)
    var adjustingVariantName by mutableStateOf("")
    var itemFilter by mutableStateOf("All")
    var mfgDirectFgId by mutableStateOf<Long?>(null)
    var mfgDirectVariant by mutableStateOf("")
    var mfgStartInProduce by mutableStateOf(false)
    var mfgStartInBomEditor by mutableStateOf(false)
    var mfgEditingProd by mutableStateOf<ProductionEntity?>(null)
    var paymentDialogType by mutableStateOf<String?>(null)
    var invoiceSheetType by mutableStateOf<String?>(null)
    var showManufacturing by mutableStateOf(false)
    var showReports by mutableStateOf(false)
    var reportsInitialId by mutableStateOf<String?>(null)
    var showRateCardEditor by mutableStateOf(false)
    var showFirmSettings by mutableStateOf(false)
    var editingTxn by mutableStateOf<TxnEntity?>(null)
    var showDeskCrud by mutableStateOf(false)
    var matrixItem by mutableStateOf<ItemEntity?>(null)
    var justSavedTxn by mutableStateOf<TxnEntity?>(null)
    var editingInvoiceTxn by mutableStateOf<TxnEntity?>(null)
    var startInvoiceInViewMode by mutableStateOf(false)
    var initialPartyForVoucher by mutableStateOf<PartyEntity?>(null)
    var historyItem by mutableStateOf<ItemEntity?>(null)
    var showQuickAddSheet by mutableStateOf(false)
    var showTxnFilterSheet by mutableStateOf(false)
    var showDashboard by mutableStateOf(false)
    var showPartyPerformance by mutableStateOf(false)
    var showItemPerformance by mutableStateOf(false)
    var showBankAccounts by mutableStateOf(false)
    var openAddBankOnStart by mutableStateOf(false)
    var showCashInHand by mutableStateOf(false)
    var openCashAdjustOnStart by mutableStateOf(false)
    var deskInitialSection by mutableStateOf("cheques")
    var deskOpenAddOnStart by mutableStateOf(false)
    var showCompanySwitcher by mutableStateOf(false)
    var showSettingsHub by mutableStateOf(false)
    var showCalculator by mutableStateOf(false)
    var showVerifyData by mutableStateOf(false)
    var showRecycleBin by mutableStateOf(false)
    var showAuditTrail by mutableStateOf(false)
    var pendingGstrExportKind by mutableStateOf<String?>(null)
    var showBulkTax by mutableStateOf(false)
    var showCloseFY by mutableStateOf(false)
    var showDateLock by mutableStateOf(false)
    var showOpeningAdj by mutableStateOf(false)
    var editingFirmTarget by mutableStateOf<FirmEntity?>(null)
    var backupPickerDest by mutableStateOf<String?>(null)
    var showAutoBackupDialog by mutableStateOf(false)
    var pendingRestoreJson by mutableStateOf<String?>(null)
    var pendingRestorePreview by mutableStateOf<JsonBackupImporter.BackupPreview?>(null)
    var returnToMoneySheet by mutableStateOf<String?>(null)
    var autoBackupRefreshTick by mutableStateOf(0)
    var fyClosedResult by mutableStateOf<Pair<FirmEntity, JsonBackupImporter.CloseFyResult>?>(null)
}

internal data class MainScreenData(
    val isFirmsLoading: Boolean,
    val firms: List<FirmEntity>,
    val activeFirm: FirmEntity?,
    val itemCfgMain: ItemSettings,
    val parties: List<PartyEntity>,
    val items: List<ItemEntity>,
    val txns: List<TxnEntity>,
    val boms: List<BomEntity>,
    val productions: List<ProductionEntity>,
    val banks: List<BankEntity>,
    val cheques: List<ChequeEntity>,
    val loans: List<LoanEntity>,
    val assets: List<AssetEntity>,
    val godowns: List<GodownEntity>,
    val liveRmRates: Map<Long, AccountingEngine.LiveRmRate>
)
