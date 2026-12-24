package com.salab.accounting.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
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
        GodownEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        const val DB_NAME = "SalabAccountingDB"
        const val CURRENT_SCHEMA_VERSION = 6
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
        val MIGRATIONS: Array<Migration> = emptyArray()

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
