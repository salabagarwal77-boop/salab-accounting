package com.salab.accounting.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Firms
    @Query("SELECT * FROM firms ORDER BY id ASC")
    fun observeFirms(): Flow<List<FirmEntity>>

    @Query("SELECT * FROM firms ORDER BY id ASC")
    suspend fun getAllFirms(): List<FirmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFirm(firm: FirmEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFirms(firms: List<FirmEntity>)

    @Delete
    suspend fun deleteFirm(firm: FirmEntity)

    // Parties
    @Query("SELECT * FROM parties WHERE firmId = :firmId ORDER BY name ASC")
    fun observeParties(firmId: Long): Flow<List<PartyEntity>>

    @Query("SELECT * FROM parties WHERE firmId = :firmId ORDER BY name ASC")
    suspend fun getPartiesForFirm(firmId: Long): List<PartyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParty(party: PartyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParties(parties: List<PartyEntity>)

    @Delete
    suspend fun deleteParty(party: PartyEntity)

    @Query("DELETE FROM parties WHERE firmId = :firmId")
    suspend fun deletePartiesByFirm(firmId: Long)

    // Items
    @Query("SELECT * FROM items WHERE firmId = :firmId ORDER BY name ASC")
    fun observeItems(firmId: Long): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE firmId = :firmId ORDER BY name ASC")
    suspend fun getItemsForFirm(firmId: Long): List<ItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: ItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<ItemEntity>)

    @Delete
    suspend fun deleteItem(item: ItemEntity)

    @Query("DELETE FROM items WHERE firmId = :firmId")
    suspend fun deleteItemsByFirm(firmId: Long)

    // Transactions
    @Query("SELECT * FROM transactions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    fun observeTxns(firmId: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM transactions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    suspend fun getTxnsForFirm(firmId: Long): List<TxnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxn(txn: TxnEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxns(txns: List<TxnEntity>)

    @Delete
    suspend fun deleteTxn(txn: TxnEntity)

    @Query("DELETE FROM transactions WHERE firmId = :firmId")
    suspend fun deleteTxnsByFirm(firmId: Long)

    // Banks
    @Query("SELECT * FROM banks WHERE firmId = :firmId ORDER BY name ASC")
    fun observeBanks(firmId: Long): Flow<List<BankEntity>>

    @Query("SELECT * FROM banks WHERE firmId = :firmId ORDER BY name ASC")
    suspend fun getBanksForFirm(firmId: Long): List<BankEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBank(bank: BankEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBanks(banks: List<BankEntity>)

    @Delete
    suspend fun deleteBank(b: BankEntity)

    @Query("DELETE FROM banks WHERE firmId = :firmId")
    suspend fun deleteBanksByFirm(firmId: Long)

    // BOMs
    @Query("SELECT * FROM boms WHERE firmId = :firmId")
    fun observeBoms(firmId: Long): Flow<List<BomEntity>>

    @Query("SELECT * FROM boms WHERE firmId = :firmId")
    suspend fun getBomsForFirm(firmId: Long): List<BomEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBoms(boms: List<BomEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBom(bom: BomEntity)

    @Delete
    suspend fun deleteBom(bom: BomEntity)

    @Query("DELETE FROM boms WHERE firmId = :firmId")
    suspend fun deleteBomsByFirm(firmId: Long)

    // Productions
    @Query("SELECT * FROM productions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    fun observeProductions(firmId: Long): Flow<List<ProductionEntity>>

    @Query("SELECT * FROM productions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    suspend fun getProductionsForFirm(firmId: Long): List<ProductionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProduction(prod: ProductionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductions(prods: List<ProductionEntity>)

    @Query("DELETE FROM productions WHERE firmId = :firmId")
    suspend fun deleteProductionsByFirm(firmId: Long)

    // Cheques
    @Query("SELECT * FROM cheques WHERE firmId = :firmId ORDER BY id DESC")
    fun observeCheques(firmId: Long): Flow<List<ChequeEntity>>

    @Query("SELECT * FROM cheques WHERE firmId = :firmId ORDER BY id DESC")
    suspend fun getChequesForFirm(firmId: Long): List<ChequeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCheque(c: ChequeEntity)
    @Delete suspend fun deleteCheque(c: ChequeEntity)

    @Query("DELETE FROM cheques WHERE firmId = :firmId")
    suspend fun deleteChequesByFirm(firmId: Long)

    // Loans
    @Query("SELECT * FROM loans WHERE firmId = :firmId ORDER BY id DESC")
    fun observeLoans(firmId: Long): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE firmId = :firmId ORDER BY id DESC")
    suspend fun getLoansForFirm(firmId: Long): List<LoanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertLoan(l: LoanEntity)
    @Delete suspend fun deleteLoan(l: LoanEntity)

    @Query("DELETE FROM loans WHERE firmId = :firmId")
    suspend fun deleteLoansByFirm(firmId: Long)

    // Assets
    @Query("SELECT * FROM assets WHERE firmId = :firmId ORDER BY id DESC")
    fun observeAssets(firmId: Long): Flow<List<AssetEntity>>

    @Query("SELECT * FROM assets WHERE firmId = :firmId ORDER BY id DESC")
    suspend fun getAssetsForFirm(firmId: Long): List<AssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAsset(a: AssetEntity)
    @Delete suspend fun deleteAsset(a: AssetEntity)

    @Query("DELETE FROM assets WHERE firmId = :firmId")
    suspend fun deleteAssetsByFirm(firmId: Long)

    // Godowns
    @Query("SELECT * FROM godowns WHERE firmId = :firmId ORDER BY name ASC")
    fun observeGodowns(firmId: Long): Flow<List<GodownEntity>>

    @Query("SELECT * FROM godowns WHERE firmId = :firmId ORDER BY name ASC")
    suspend fun getGodownsForFirm(firmId: Long): List<GodownEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertGodown(g: GodownEntity)
    @Delete suspend fun deleteGodown(g: GodownEntity)

    @Query("DELETE FROM godowns WHERE firmId = :firmId")
    suspend fun deleteGodownsByFirm(firmId: Long)

    // Single lookups
    @Query("SELECT * FROM parties WHERE id = :partyId LIMIT 1")
    suspend fun getPartyById(partyId: Long): PartyEntity?

    @Query("SELECT * FROM items WHERE id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: Long): ItemEntity?

    @Query("SELECT * FROM transactions WHERE id = :txnId LIMIT 1")
    suspend fun getTxnById(txnId: Long): TxnEntity?

    @Query("SELECT * FROM loans WHERE id = :loanId LIMIT 1")
    suspend fun getLoanById(loanId: Long): LoanEntity?

    @Query("SELECT * FROM cheques WHERE id = :chequeId LIMIT 1")
    suspend fun getChequeById(chequeId: Long): ChequeEntity?

    @Query("SELECT * FROM assets WHERE id = :assetId LIMIT 1")
    suspend fun getAssetById(assetId: Long): AssetEntity?

    @Query("SELECT * FROM banks WHERE id = :bankId LIMIT 1")
    suspend fun getBankById(bankId: Long): BankEntity?

    @Query("SELECT * FROM boms WHERE id = :bomId LIMIT 1")
    suspend fun getBomById(bomId: Long): BomEntity?

    @Query("SELECT * FROM productions WHERE id = :prodId LIMIT 1")
    suspend fun getProductionById(prodId: Long): ProductionEntity?

    @Delete
    suspend fun deleteProduction(prod: ProductionEntity)

    // Item Batches & Expiry (v7+)
    @Query("SELECT * FROM item_batches WHERE firmId = :firmId ORDER BY expiryDate ASC, id DESC")
    fun observeItemBatches(firmId: Long): Flow<List<ItemBatchEntity>>

    @Query("SELECT * FROM item_batches WHERE firmId = :firmId ORDER BY expiryDate ASC, id DESC")
    suspend fun getItemBatchesForFirm(firmId: Long): List<ItemBatchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemBatch(batch: ItemBatchEntity)

    @Delete
    suspend fun deleteItemBatch(batch: ItemBatchEntity)

    @Query("DELETE FROM item_batches WHERE firmId = :firmId")
    suspend fun deleteItemBatchesByFirm(firmId: Long)

    // Serial / IMEI & Warranty (v7+)
    @Query("SELECT * FROM item_serials WHERE firmId = :firmId ORDER BY id DESC")
    fun observeItemSerials(firmId: Long): Flow<List<ItemSerialEntity>>

    @Query("SELECT * FROM item_serials WHERE firmId = :firmId ORDER BY id DESC")
    suspend fun getItemSerialsForFirm(firmId: Long): List<ItemSerialEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemSerial(serial: ItemSerialEntity)

    @Delete
    suspend fun deleteItemSerial(serial: ItemSerialEntity)

    @Query("DELETE FROM item_serials WHERE firmId = :firmId")
    suspend fun deleteItemSerialsByFirm(firmId: Long)

    // Manufacturing Yield, Scrap & By-Product Logs (v7+)
    @Query("SELECT * FROM mfg_yield_logs WHERE firmId = :firmId ORDER BY batchDate DESC, id DESC")
    fun observeMfgYieldLogs(firmId: Long): Flow<List<MfgYieldLogEntity>>

    @Query("SELECT * FROM mfg_yield_logs WHERE firmId = :firmId ORDER BY batchDate DESC, id DESC")
    suspend fun getMfgYieldLogsForFirm(firmId: Long): List<MfgYieldLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMfgYieldLog(log: MfgYieldLogEntity)

    @Delete
    suspend fun deleteMfgYieldLog(log: MfgYieldLogEntity)

    @Query("DELETE FROM mfg_yield_logs WHERE firmId = :firmId")
    suspend fun deleteMfgYieldLogsByFirm(firmId: Long)

    // Job-Work / Karigar Challans (v8+)
    @Query("SELECT * FROM job_work_challans WHERE firmId = :firmId ORDER BY challanDate DESC, id DESC")
    fun observeJobWorkChallans(firmId: Long): Flow<List<JobWorkChallanEntity>>

    @Query("SELECT * FROM job_work_challans WHERE firmId = :firmId ORDER BY challanDate DESC, id DESC")
    suspend fun getJobWorkChallansForFirm(firmId: Long): List<JobWorkChallanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobWorkChallan(challan: JobWorkChallanEntity)

    @Delete
    suspend fun deleteJobWorkChallan(challan: JobWorkChallanEntity)

    @Query("DELETE FROM job_work_challans WHERE firmId = :firmId")
    suspend fun deleteJobWorkChallansByFirm(firmId: Long)

    // Area / Route / Salesman Assignments (v8+)
    @Query("SELECT * FROM route_assignments WHERE firmId = :firmId ORDER BY visitSeq ASC, partyName ASC")
    fun observeRouteAssignments(firmId: Long): Flow<List<RouteAssignmentEntity>>

    @Query("SELECT * FROM route_assignments WHERE firmId = :firmId ORDER BY visitSeq ASC, partyName ASC")
    suspend fun getRouteAssignmentsForFirm(firmId: Long): List<RouteAssignmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRouteAssignment(assignment: RouteAssignmentEntity)

    @Delete
    suspend fun deleteRouteAssignment(assignment: RouteAssignmentEntity)

    @Query("DELETE FROM route_assignments WHERE firmId = :firmId")
    suspend fun deleteRouteAssignmentsByFirm(firmId: Long)

    // Offline Beat Orders & Collections (v8+)
    @Query("SELECT * FROM beat_orders WHERE firmId = :firmId ORDER BY orderDate DESC, id DESC")
    fun observeBeatOrders(firmId: Long): Flow<List<BeatOrderEntity>>

    @Query("SELECT * FROM beat_orders WHERE firmId = :firmId ORDER BY orderDate DESC, id DESC")
    suspend fun getBeatOrdersForFirm(firmId: Long): List<BeatOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBeatOrder(order: BeatOrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBeatOrders(orders: List<BeatOrderEntity>)

    @Delete
    suspend fun deleteBeatOrder(order: BeatOrderEntity)

    @Query("DELETE FROM beat_orders WHERE firmId = :firmId")
    suspend fun deleteBeatOrdersByFirm(firmId: Long)

    // Batch inserts for v7/v8 tables (used by v24 JSON backup restore)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemBatches(batches: List<ItemBatchEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItemSerials(serials: List<ItemSerialEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMfgYieldLogs(logs: List<MfgYieldLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobWorkChallans(challans: List<JobWorkChallanEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRouteAssignments(assignments: List<RouteAssignmentEntity>)

    // Project / Site / Vehicle P&L (v9+)
    @Query("SELECT * FROM project_sites WHERE firmId = :firmId ORDER BY id DESC")
    fun observeProjectSites(firmId: Long): Flow<List<ProjectSiteEntity>>

    @Query("SELECT * FROM project_sites WHERE firmId = :firmId ORDER BY id DESC")
    suspend fun getProjectSitesForFirm(firmId: Long): List<ProjectSiteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProjectSite(site: ProjectSiteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProjectSites(sites: List<ProjectSiteEntity>)

    @Delete
    suspend fun deleteProjectSite(site: ProjectSiteEntity)

    @Query("DELETE FROM project_sites WHERE firmId = :firmId")
    suspend fun deleteProjectSitesByFirm(firmId: Long)

    @Query("SELECT * FROM project_entries WHERE firmId = :firmId ORDER BY entryDate DESC, id DESC")
    fun observeProjectEntries(firmId: Long): Flow<List<ProjectEntryEntity>>

    @Query("SELECT * FROM project_entries WHERE firmId = :firmId ORDER BY entryDate DESC, id DESC")
    suspend fun getProjectEntriesForFirm(firmId: Long): List<ProjectEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProjectEntry(entry: ProjectEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProjectEntries(entries: List<ProjectEntryEntity>)

    @Delete
    suspend fun deleteProjectEntry(entry: ProjectEntryEntity)

    @Query("DELETE FROM project_entries WHERE projectId = :projectId")
    suspend fun deleteProjectEntriesByProject(projectId: Long)

    @Query("DELETE FROM project_entries WHERE firmId = :firmId")
    suspend fun deleteProjectEntriesByFirm(firmId: Long)

    // Returnable Rental Ledger (v9+)
    @Query("SELECT * FROM rental_ledgers WHERE firmId = :firmId ORDER BY issueDate DESC, id DESC")
    fun observeRentalLedgers(firmId: Long): Flow<List<RentalLedgerEntity>>

    @Query("SELECT * FROM rental_ledgers WHERE firmId = :firmId ORDER BY issueDate DESC, id DESC")
    suspend fun getRentalLedgersForFirm(firmId: Long): List<RentalLedgerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRentalLedger(record: RentalLedgerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRentalLedgers(records: List<RentalLedgerEntity>)

    @Delete
    suspend fun deleteRentalLedger(record: RentalLedgerEntity)

    @Query("DELETE FROM rental_ledgers WHERE firmId = :firmId")
    suspend fun deleteRentalLedgersByFirm(firmId: Long)
}
