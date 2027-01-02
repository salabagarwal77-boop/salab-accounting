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
import com.salab.accounting.data.ItemBatchEntity
import com.salab.accounting.data.ItemSerialEntity
import com.salab.accounting.data.MfgYieldLogEntity
import com.salab.accounting.data.JobWorkChallanEntity
import com.salab.accounting.data.RouteAssignmentEntity
import com.salab.accounting.data.BeatOrderEntity
import com.salab.accounting.data.ProjectSiteEntity
import com.salab.accounting.data.ProjectEntryEntity
import com.salab.accounting.data.RentalLedgerEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.JsonBackupImporter
import com.salab.accounting.data.LoanEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.billingpack.RecurringBillTemplate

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
    var showFeatureHub by mutableStateOf(false)
    var settingsInitialSection by mutableStateOf<String?>(null)
    var featureRefreshTick by mutableStateOf(0)
    var activeRole by mutableStateOf(AccessRole.OWNER)
    var showDriveBackupDialog by mutableStateOf(false)
    var showStaffPinDialog by mutableStateOf(false)
    var showOwnerUnlockDialog by mutableStateOf(false)
    var pendingEncryptedRestoreJson by mutableStateOf<String?>(null)
    var showRecurringBillsSheet by mutableStateOf(false)
    var prefillInvoiceTxn by mutableStateOf<TxnEntity?>(null)
    var activeRecurringTemplate by mutableStateOf<RecurringBillTemplate?>(null)
    var activeBeatOrderToConvert by mutableStateOf<BeatOrderEntity?>(null)
    var pendingBeatReceiptOrder by mutableStateOf<BeatOrderEntity?>(null)
    var lastBackgroundAtMs by mutableStateOf(0L)
    var showQuickPos by mutableStateOf(false)
    var showBtPrinterDialog by mutableStateOf(false)
    var showAutoReorderSheet by mutableStateOf(false)
    var showBarcodeLabelDialog by mutableStateOf(false)
    var showGlobalSearch by mutableStateOf(false)
    var showBulkImport by mutableStateOf(false)
    var showGstComplianceSheet by mutableStateOf(false)
    var showBatchExpirySheet by mutableStateOf(false)
    var showSerialWarrantySheet by mutableStateOf(false)
    var showMfgYieldSheet by mutableStateOf(false)
    var showJobWorkSheet by mutableStateOf(false)
    var showRouteBeatSheet by mutableStateOf(false)
    var showProjectPnlSheet by mutableStateOf(false)
    var showRentalLedgerSheet by mutableStateOf(false)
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
    val liveRmRates: Map<Long, AccountingEngine.LiveRmRate>,
    val itemBatches: List<ItemBatchEntity> = emptyList(),
    val itemSerials: List<ItemSerialEntity> = emptyList(),
    val mfgYieldLogs: List<MfgYieldLogEntity> = emptyList(),
    val jobWorkChallans: List<JobWorkChallanEntity> = emptyList(),
    val routeAssignments: List<RouteAssignmentEntity> = emptyList(),
    val beatOrders: List<BeatOrderEntity> = emptyList(),
    val projectSites: List<ProjectSiteEntity> = emptyList(),
    val projectEntries: List<ProjectEntryEntity> = emptyList(),
    val rentalLedgers: List<RentalLedgerEntity> = emptyList()
)
