package com.salab.accounting.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        GodownEntity::class,
        ItemBatchEntity::class,
        ItemSerialEntity::class,
        MfgYieldLogEntity::class,
        JobWorkChallanEntity::class,
        RouteAssignmentEntity::class,
        BeatOrderEntity::class,
        ProjectSiteEntity::class,
        ProjectEntryEntity::class,
        RentalLedgerEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        const val DB_NAME = "SalabAccountingDB"
        const val CURRENT_SCHEMA_VERSION = 9
        private const val MIGRATION_BACKUP_DIR = "db_migration_backups"
        private const val MAX_MIGRATION_BACKUPS = 3
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        // Add explicit Migration(oldVer, newVer) entries here before bumping @Database(version = ...)
        // Example for future v6 -> v7 upgrade:
        // private val MIGRATION_6_7 = object : Migration(6, 7) {
        //     override fun migrate(db: SupportSQLiteDatabase) {
        //         db.execSQL("ALTER TABLE transactions ADD COLUMN exampleCol TEXT NOT NULL DEFAULT ''")
        //     }
        // }
        // Room Migration 1 (v6 -> v7): Adds item_batches, item_serials & mfg_yield_logs without touching existing tables.
        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `item_batches` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `itemId` INTEGER NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `batchNo` TEXT NOT NULL,
                        `mfgDate` TEXT NOT NULL,
                        `expiryDate` TEXT NOT NULL,
                        `qty` REAL NOT NULL,
                        `mrp` REAL NOT NULL,
                        `purchRate` REAL NOT NULL,
                        `supplierName` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `item_serials` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `itemId` INTEGER NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `serialNo` TEXT NOT NULL,
                        `imei2` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `warrantyMonths` INTEGER NOT NULL,
                        `warrantyExpiry` TEXT NOT NULL,
                        `partyName` TEXT NOT NULL,
                        `billNo` TEXT NOT NULL,
                        `purchaseDate` TEXT NOT NULL,
                        `saleDate` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mfg_yield_logs` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `productionId` INTEGER NOT NULL,
                        `fgId` INTEGER NOT NULL,
                        `fgName` TEXT NOT NULL,
                        `batchDate` TEXT NOT NULL,
                        `expectedQty` REAL NOT NULL,
                        `actualGoodQty` REAL NOT NULL,
                        `wastageQty` REAL NOT NULL,
                        `scrapQty` REAL NOT NULL,
                        `scrapValue` REAL NOT NULL,
                        `byProductName` TEXT NOT NULL,
                        `byProductQty` REAL NOT NULL,
                        `byProductValue` REAL NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        // Room Migration 2 (v7 -> v8): Adds job_work_challans, route_assignments & beat_orders without touching existing tables.
        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `job_work_challans` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `challanNo` TEXT NOT NULL,
                        `karigarId` INTEGER NOT NULL,
                        `karigarName` TEXT NOT NULL,
                        `karigarGstin` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `natureOfWork` TEXT NOT NULL,
                        `itemId` INTEGER NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `hsn` TEXT NOT NULL,
                        `unit` TEXT NOT NULL,
                        `qty` REAL NOT NULL,
                        `wastageQty` REAL NOT NULL,
                        `itemValue` REAL NOT NULL,
                        `pieceRate` REAL NOT NULL,
                        `jobCharges` REAL NOT NULL,
                        `challanDate` TEXT NOT NULL,
                        `dueDate` TEXT NOT NULL,
                        `assetType` TEXT NOT NULL,
                        `linkedIssueId` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `route_assignments` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `partyId` INTEGER NOT NULL,
                        `partyName` TEXT NOT NULL,
                        `areaRoute` TEXT NOT NULL,
                        `salesmanName` TEXT NOT NULL,
                        `visitDay` TEXT NOT NULL,
                        `targetCollection` REAL NOT NULL,
                        `visitSeq` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `beat_orders` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `orderNo` TEXT NOT NULL,
                        `orderDate` TEXT NOT NULL,
                        `salesmanName` TEXT NOT NULL,
                        `areaRoute` TEXT NOT NULL,
                        `partyId` INTEGER NOT NULL,
                        `partyName` TEXT NOT NULL,
                        `itemsSummary` TEXT NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `totalAmount` REAL NOT NULL,
                        `collectedAmt` REAL NOT NULL,
                        `payMode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        // Room Migration 3 (v8 -> v9): Adds project_sites, project_entries & rental_ledgers without touching existing tables.
        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_sites` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `clientName` TEXT NOT NULL,
                        `location` TEXT NOT NULL,
                        `budget` REAL NOT NULL,
                        `contractValue` REAL NOT NULL,
                        `startDate` TEXT NOT NULL,
                        `endDate` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_entries` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `entryType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `partyName` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `entryDate` TEXT NOT NULL,
                        `payMode` TEXT NOT NULL,
                        `refNo` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rental_ledgers` (
                        `id` INTEGER NOT NULL,
                        `firmId` INTEGER NOT NULL,
                        `challanNo` TEXT NOT NULL,
                        `partyId` INTEGER NOT NULL,
                        `partyName` TEXT NOT NULL,
                        `itemId` INTEGER NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `unit` TEXT NOT NULL,
                        `qty` REAL NOT NULL,
                        `depositAmt` REAL NOT NULL,
                        `rentRate` REAL NOT NULL,
                        `rentPeriod` TEXT NOT NULL,
                        `issueDate` TEXT NOT NULL,
                        `dueReturnDate` TEXT NOT NULL,
                        `returnDate` TEXT NOT NULL,
                        `returnedQty` REAL NOT NULL,
                        `damagedQty` REAL NOT NULL,
                        `status` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)

        @Volatile private var INSTANCE: AppDatabase? = null

        /**
         * Reads SQLite PRAGMA user_version directly from the 100-byte database file header
         * (bytes 60..63, big-endian) without opening a SQLite connection or acquiring WAL locks.
         * Returns 0 if the file does not exist, is unreadable, or is not a valid SQLite 3 file.
         */
        fun readSqliteUserVersion(dbFile: File): Int {
            return try {
                if (!dbFile.exists() || !dbFile.isFile || dbFile.length() < 64L) return 0
                val header = ByteArray(64)
                var offset = 0
                FileInputStream(dbFile).use { fis ->
                    while (offset < header.size) {
                        val read = fis.read(header, offset, header.size - offset)
                        if (read <= 0) return 0
                        offset += read
                    }
                }
                for (i in SQLITE_MAGIC.indices) {
                    if (header[i] != SQLITE_MAGIC[i]) return 0
                }
                ((header[60].toInt() and 0xFF) shl 24) or
                    ((header[61].toInt() and 0xFF) shl 16) or
                    ((header[62].toInt() and 0xFF) shl 8) or
                    (header[63].toInt() and 0xFF)
            } catch (_: Exception) {
                0
            }
        }

        /**
         * Creates a timestamped safety copy of SalabAccountingDB (plus -wal / -shm if present)
         * before Room opens an older schema version for migration. Retains the latest 3 snapshots.
         * No-op when existing version equals targetVersion or DB does not exist yet.
         */
        fun backupDbFilesIfUpgrading(
            context: Context,
            dbName: String = DB_NAME,
            targetVersion: Int = CURRENT_SCHEMA_VERSION
        ): Boolean {
            return try {
                val dbFile = context.getDatabasePath(dbName)
                val existingVer = readSqliteUserVersion(dbFile)
                if (existingVer !in 1 until targetVersion) return false

                val backupDir = File(context.filesDir, MIGRATION_BACKUP_DIR).apply {
                    if (!exists()) mkdirs()
                }
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val baseName = "${dbName}_v${existingVer}_to_v${targetVersion}_$ts"
                val destMain = File(backupDir, "$baseName.db")
                dbFile.copyTo(destMain, overwrite = true)

                val walFile = File("${dbFile.path}-wal")
                if (walFile.exists() && walFile.length() > 0L) {
                    walFile.copyTo(File(backupDir, "$baseName.db-wal"), overwrite = true)
                }
                val shmFile = File("${dbFile.path}-shm")
                if (shmFile.exists() && shmFile.length() > 0L) {
                    shmFile.copyTo(File(backupDir, "$baseName.db-shm"), overwrite = true)
                }

                val prefixFilter = "${dbName}_v"
                val groups = backupDir.listFiles { f -> f.isFile && f.name.startsWith(prefixFilter) }
                    ?.groupBy { it.name.substringBefore(".db") }
                    .orEmpty()
                groups.keys.sortedDescending().drop(MAX_MIGRATION_BACKUPS).forEach { oldKey ->
                    groups[oldKey]?.forEach { oldFile ->
                        try { oldFile.delete() } catch (_: Exception) {}
                    }
                }
                destMain.exists() && destMain.length() == dbFile.length()
            } catch (_: Exception) {
                false
            }
        }

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val appCtx = context.applicationContext
                INSTANCE ?: run {
                    backupDbFilesIfUpgrading(appCtx)
                    // Destructive fallback intentionally removed so any future schema bump
                    // without an explicit Migration(old, new) fails loudly instead of wiping data.
                    Room.databaseBuilder(
                        appCtx,
                        AppDatabase::class.java,
                        DB_NAME
                    )
                        .addMigrations(*MIGRATIONS)
                        .build()
                        .also { INSTANCE = it }
                }
            }
        }
    }
}
