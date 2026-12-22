package com.salab.accounting.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Firms
    @Query("SELECT * FROM firms ORDER BY id ASC")
    fun observeFirms(): Flow<List<FirmEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFirm(firm: FirmEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFirms(firms: List<FirmEntity>)

    // Parties
    @Query("SELECT * FROM parties WHERE firmId = :firmId ORDER BY name ASC")
    fun observeParties(firmId: Long): Flow<List<PartyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParty(party: PartyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertParties(parties: List<PartyEntity>)

    @Delete
    suspend fun deleteParty(party: PartyEntity)

    // Items
    @Query("SELECT * FROM items WHERE firmId = :firmId ORDER BY name ASC")
    fun observeItems(firmId: Long): Flow<List<ItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: ItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<ItemEntity>)

    @Delete
    suspend fun deleteItem(item: ItemEntity)

    // Transactions
    @Query("SELECT * FROM transactions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    fun observeTxns(firmId: Long): Flow<List<TxnEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxn(txn: TxnEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxns(txns: List<TxnEntity>)

    @Delete
    suspend fun deleteTxn(txn: TxnEntity)

    // Banks
    @Query("SELECT * FROM banks WHERE firmId = :firmId ORDER BY name ASC")
    fun observeBanks(firmId: Long): Flow<List<BankEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBank(bank: BankEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBanks(banks: List<BankEntity>)

    // BOMs
    @Query("SELECT * FROM boms WHERE firmId = :firmId")
    fun observeBoms(firmId: Long): Flow<List<BomEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBoms(boms: List<BomEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBom(bom: BomEntity)

    @Delete
    suspend fun deleteBom(bom: BomEntity)

    @Query("SELECT * FROM productions WHERE firmId = :firmId ORDER BY date DESC, id DESC")
    fun observeProductions(firmId: Long): Flow<List<ProductionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProduction(prod: ProductionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProductions(prods: List<ProductionEntity>)

    // Cheques
    @Query("SELECT * FROM cheques WHERE firmId = :firmId ORDER BY id DESC")
    fun observeCheques(firmId: Long): Flow<List<ChequeEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCheque(c: ChequeEntity)
    @Delete suspend fun deleteCheque(c: ChequeEntity)

    // Loans
    @Query("SELECT * FROM loans WHERE firmId = :firmId ORDER BY id DESC")
    fun observeLoans(firmId: Long): Flow<List<LoanEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertLoan(l: LoanEntity)
    @Delete suspend fun deleteLoan(l: LoanEntity)

    // Assets
    @Query("SELECT * FROM assets WHERE firmId = :firmId ORDER BY id DESC")
    fun observeAssets(firmId: Long): Flow<List<AssetEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAsset(a: AssetEntity)
    @Delete suspend fun deleteAsset(a: AssetEntity)

    // Godowns
    @Query("SELECT * FROM godowns WHERE firmId = :firmId ORDER BY name ASC")
    fun observeGodowns(firmId: Long): Flow<List<GodownEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertGodown(g: GodownEntity)
    @Delete suspend fun deleteGodown(g: GodownEntity)

    // Firm delete/update helpers
    @Delete suspend fun deleteBank(b: BankEntity)
    @Query("SELECT * FROM parties WHERE id = :partyId LIMIT 1")
    suspend fun getPartyById(partyId: Long): PartyEntity?
    @Query("SELECT * FROM items WHERE id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: Long): ItemEntity?
}
