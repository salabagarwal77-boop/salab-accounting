package com.salab.accounting.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FirmEntity::class,
        PartyEntity::class,
        ItemEntity::class,
        TxnEntity::class,
        BomEntity::class,
        BankEntity::class,
        ProductionEntity::class,
        ChequeEntity::class,
        LoanEntity::class,
        AssetEntity::class,
        GodownEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "SalabAccountingDB"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
