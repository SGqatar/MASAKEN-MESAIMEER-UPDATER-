package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Database(
    entities = [
        KeyRegisterEntity::class,
        VisitorDayEntity::class,
        MaintenanceRequestEntity::class,
        SportsBookingEntity::class,
        OpsReminderEntity::class,
        InspectionReportEntity::class,
        ReportDispatchEntity::class,
        AuditLogEntity::class,
        SpareKeyInventoryEntity::class,
        KahramaaAccountEntity::class,
        KahramaaReadingEntity::class,
        WorkOrderEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class MasakenDatabase : RoomDatabase() {
    abstract fun keyRegisterDao(): KeyRegisterDao
    abstract fun visitorDayDao(): VisitorDayDao
    abstract fun maintenanceRequestDao(): MaintenanceRequestDao
    abstract fun sportsBookingDao(): SportsBookingDao
    abstract fun opsReminderDao(): OpsReminderDao
    abstract fun inspectionReportDao(): InspectionReportDao
    abstract fun reportDispatchDao(): ReportDispatchDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun spareKeyDao(): SpareKeyDao
    abstract fun kahramaaDao(): KahramaaDao
    abstract fun kahramaaReadingDao(): KahramaaReadingDao
    abstract fun workOrderDao(): WorkOrderDao

    companion object {
        const val DB_NAME = "masaken_mesaimeer_ops.db"

        @Volatile
        private var INSTANCE: MasakenDatabase? = null

        private val seedMutex = Mutex()
        @Volatile
        private var seedVerifiedThisProcess = false

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE key_register ADD COLUMN issuedBy TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS inspection_reports (
                        id TEXT NOT NULL PRIMARY KEY,
                        buildingName TEXT NOT NULL,
                        inspectionDate TEXT NOT NULL,
                        inspectorName TEXT NOT NULL,
                        itemCount INTEGER NOT NULL,
                        summaryNote TEXT NOT NULL,
                        localFilePath TEXT NOT NULL,
                        driveFileId TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS report_dispatches (
                        id TEXT NOT NULL PRIMARY KEY,
                        reportType TEXT NOT NULL,
                        subject TEXT NOT NULL,
                        periodLabel TEXT NOT NULL,
                        recipientsTo TEXT NOT NULL,
                        recipientsCc TEXT NOT NULL,
                        attachmentNames TEXT NOT NULL,
                        localPaths TEXT NOT NULL,
                        driveStatus TEXT NOT NULL,
                        dispatchChannel TEXT NOT NULL,
                        sentAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE key_register ADD COLUMN dateNeedsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE visitor_days ADD COLUMN dateNeedsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE maintenance_requests ADD COLUMN dateNeedsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sports_bookings ADD COLUMN dateNeedsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE inspection_reports ADD COLUMN dateNeedsReview INTEGER NOT NULL DEFAULT 0")

                db.query("SELECT si, dateOut, timeOut, dateIn, timeIn FROM key_register").use { cursor ->
                    while (cursor.moveToNext()) {
                        val si = cursor.getInt(0)
                        val outRes = com.example.data.OpsDateTime.normalizeLegacyDate(cursor.getString(1).orEmpty())
                        val timeOut = com.example.data.OpsDateTime.normalizeTime24h(cursor.getString(2).orEmpty())
                        val inRes = com.example.data.OpsDateTime.normalizeLegacyDate(cursor.getString(3).orEmpty())
                        val timeIn = com.example.data.OpsDateTime.normalizeTime24h(cursor.getString(4).orEmpty())
                        val review = if (outRes.needsReview || inRes.needsReview) 1 else 0
                        db.execSQL(
                            "UPDATE key_register SET dateOut = ?, timeOut = ?, dateIn = ?, timeIn = ?, dateNeedsReview = ? WHERE si = ?",
                            arrayOf<Any>(outRes.value, timeOut, inRes.value, timeIn, review, si)
                        )
                    }
                }

                db.query("SELECT dateIso, displayDate, monthKey FROM visitor_days").use { cursor ->
                    while (cursor.moveToNext()) {
                        val dateIsoRaw = cursor.getString(0).orEmpty()
                        val dispRaw = cursor.getString(1).orEmpty()
                        val mkRaw = cursor.getString(2).orEmpty()
                        val isoRes = com.example.data.OpsDateTime.normalizeLegacyDate(dateIsoRaw)
                        val display = if (isoRes.isIso) {
                            com.example.data.OpsDateTime.formatForDisplay(isoRes.value)
                        } else {
                            dispRaw
                        }
                        val monthKey = com.example.data.OpsDateTime.monthKeyOf(isoRes.value) ?: mkRaw
                        val review = if (isoRes.needsReview || !isoRes.isIso) 1 else 0
                        db.execSQL(
                            "UPDATE visitor_days SET displayDate = ?, monthKey = ?, dateNeedsReview = ? WHERE dateIso = ?",
                            arrayOf<Any>(display, monthKey, review, dateIsoRaw)
                        )
                    }
                }

                db.query("SELECT sn, date FROM maintenance_requests").use { cursor ->
                    while (cursor.moveToNext()) {
                        val sn = cursor.getInt(0)
                        val res = com.example.data.OpsDateTime.normalizeLegacyDate(cursor.getString(1).orEmpty())
                        val review = if (res.needsReview) 1 else 0
                        db.execSQL(
                            "UPDATE maintenance_requests SET date = ?, dateNeedsReview = ? WHERE sn = ?",
                            arrayOf<Any>(res.value, review, sn)
                        )
                    }
                }

                db.query("SELECT sn, date FROM sports_bookings").use { cursor ->
                    while (cursor.moveToNext()) {
                        val sn = cursor.getInt(0)
                        val res = com.example.data.OpsDateTime.normalizeLegacyDate(cursor.getString(1).orEmpty())
                        val review = if (res.needsReview) 1 else 0
                        db.execSQL(
                            "UPDATE sports_bookings SET date = ?, dateNeedsReview = ? WHERE sn = ?",
                            arrayOf<Any>(res.value, review, sn)
                        )
                    }
                }

                db.query("SELECT id, inspectionDate FROM inspection_reports").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0).orEmpty()
                        val res = com.example.data.OpsDateTime.normalizeLegacyDate(cursor.getString(1).orEmpty())
                        val review = if (res.needsReview) 1 else 0
                        db.execSQL(
                            "UPDATE inspection_reports SET inspectionDate = ?, dateNeedsReview = ? WHERE id = ?",
                            arrayOf<Any>(res.value, review, id)
                        )
                    }
                }

                db.execSQL(
                    "UPDATE OR IGNORE ops_reminders SET id = 'sat_audit_weekly_0900', scheduledAtMillis = ? WHERE id = 'sat_audit_2026_11_28'",
                    arrayOf<Any>(com.example.data.OpsDateTime.nextWeeklySaturday(9, 0))
                )
                db.execSQL("DELETE FROM ops_reminders WHERE id = 'sat_audit_2026_11_28'")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE key_register ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE visitor_days ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE maintenance_requests ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sports_bookings ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE inspection_reports ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                fun addAuditAndSyncCols(
                    table: String,
                    hasCreatedAt: Boolean = false,
                    hasUpdatedAt: Boolean = false,
                    hasAttachmentCloudPath: Boolean = false
                ) {
                    if (!hasCreatedAt) {
                        db.execSQL("ALTER TABLE $table ADD COLUMN createdAtMillis INTEGER NOT NULL DEFAULT 0")
                    }
                    if (!hasUpdatedAt) {
                        db.execSQL("ALTER TABLE $table ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0")
                    }
                    db.execSQL("ALTER TABLE $table ADD COLUMN updatedBy TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE $table ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE $table ADD COLUMN deletedAtMillis INTEGER")
                    db.execSQL("ALTER TABLE $table ADD COLUMN deletedBy TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE $table ADD COLUMN syncStatus TEXT NOT NULL DEFAULT 'PENDING'")
                    db.execSQL("ALTER TABLE $table ADD COLUMN syncError TEXT NOT NULL DEFAULT ''")
                    if (hasAttachmentCloudPath) {
                        db.execSQL("ALTER TABLE $table ADD COLUMN attachmentCloudPath TEXT NOT NULL DEFAULT ''")
                    }
                }

                addAuditAndSyncCols("key_register", hasCreatedAt = false, hasUpdatedAt = true, hasAttachmentCloudPath = false)
                addAuditAndSyncCols("visitor_days", hasCreatedAt = false, hasUpdatedAt = false, hasAttachmentCloudPath = false)
                addAuditAndSyncCols("maintenance_requests", hasCreatedAt = false, hasUpdatedAt = false, hasAttachmentCloudPath = false)
                addAuditAndSyncCols("sports_bookings", hasCreatedAt = false, hasUpdatedAt = false, hasAttachmentCloudPath = true)
                addAuditAndSyncCols("ops_reminders", hasCreatedAt = false, hasUpdatedAt = false, hasAttachmentCloudPath = false)
                addAuditAndSyncCols("inspection_reports", hasCreatedAt = true, hasUpdatedAt = false, hasAttachmentCloudPath = true)
                addAuditAndSyncCols("report_dispatches", hasCreatedAt = false, hasUpdatedAt = false, hasAttachmentCloudPath = true)

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS audit_log (
                        id TEXT NOT NULL PRIMARY KEY,
                        entityType TEXT NOT NULL,
                        entityKey TEXT NOT NULL,
                        action TEXT NOT NULL,
                        actorUid TEXT NOT NULL,
                        actorLabel TEXT NOT NULL,
                        timestampMillis INTEGER NOT NULL,
                        oldValueJson TEXT NOT NULL,
                        newValueJson TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        syncStatus TEXT NOT NULL DEFAULT 'PENDING',
                        syncError TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spare_key_inventory (
                        unitCode TEXT NOT NULL PRIMARY KEY,
                        officeKeyCount INTEGER NOT NULL,
                        lastMovementType TEXT NOT NULL,
                        lastKeyDelta INTEGER NOT NULL,
                        lastRelatedKeySi INTEGER,
                        notes TEXT NOT NULL,
                        dateNeedsReview INTEGER NOT NULL,
                        needsReview INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        updatedBy TEXT NOT NULL,
                        isDeleted INTEGER NOT NULL,
                        deletedAtMillis INTEGER,
                        deletedBy TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        syncError TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS kahramaa_accounts (
                        unitCode TEXT NOT NULL PRIMARY KEY,
                        kahramaaNumber TEXT NOT NULL,
                        electricityMeterNumber TEXT NOT NULL,
                        waterMeterNumber TEXT NOT NULL,
                        accountHolderName TEXT NOT NULL,
                        status TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        dateNeedsReview INTEGER NOT NULL,
                        needsReview INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        updatedBy TEXT NOT NULL,
                        isDeleted INTEGER NOT NULL,
                        deletedAtMillis INTEGER,
                        deletedBy TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        syncError TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS kahramaa_readings (
                        id TEXT NOT NULL PRIMARY KEY,
                        unitCode TEXT NOT NULL,
                        page2UnitLabel TEXT NOT NULL,
                        clusterArea TEXT NOT NULL,
                        buildingNo TEXT NOT NULL,
                        apartmentNo TEXT NOT NULL,
                        movementType TEXT NOT NULL,
                        readingDateIso TEXT NOT NULL,
                        readingDateOrdinal TEXT NOT NULL,
                        parentMeterNumber TEXT NOT NULL,
                        electricMeterNumber TEXT NOT NULL,
                        electricReadingKwh TEXT NOT NULL,
                        waterMeterNumber TEXT NOT NULL,
                        waterReadingM3 TEXT NOT NULL,
                        electricPhotoPath TEXT NOT NULL,
                        waterPhotoPath TEXT NOT NULL,
                        electricPhotoCloudPath TEXT NOT NULL,
                        waterPhotoCloudPath TEXT NOT NULL,
                        pdfLocalPath TEXT NOT NULL,
                        pdfCloudPath TEXT NOT NULL,
                        representativeName TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        dateNeedsReview INTEGER NOT NULL,
                        needsReview INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        updatedBy TEXT NOT NULL,
                        isDeleted INTEGER NOT NULL,
                        deletedAtMillis INTEGER,
                        deletedBy TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        syncError TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS work_orders (
                        sn INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        workOrderNumber TEXT NOT NULL,
                        requestDate TEXT NOT NULL,
                        category TEXT NOT NULL,
                        flatUnitLocation TEXT NOT NULL,
                        tenantName TEXT NOT NULL,
                        phoneNumber TEXT NOT NULL,
                        qidNumber TEXT NOT NULL,
                        description TEXT NOT NULL,
                        requestedVia TEXT NOT NULL,
                        pmRepName TEXT NOT NULL,
                        pmSigned INTEGER NOT NULL,
                        pmSignedDate TEXT NOT NULL,
                        tenantSigned INTEGER NOT NULL,
                        tenantSignedDate TEXT NOT NULL,
                        handedToName TEXT NOT NULL,
                        handedOver INTEGER NOT NULL,
                        handedOverDate TEXT NOT NULL,
                        remarks TEXT NOT NULL,
                        dateNeedsReview INTEGER NOT NULL,
                        needsReview INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        updatedBy TEXT NOT NULL,
                        isDeleted INTEGER NOT NULL,
                        deletedAtMillis INTEGER,
                        deletedBy TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        syncError TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE key_register ADD COLUMN workOrderNumber TEXT NOT NULL DEFAULT ''")
            }
        }

        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9
        )

        fun getInstance(context: Context): MasakenDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(appContext: Context): MasakenDatabase {
            val builder = Room.databaseBuilder(
                appContext,
                MasakenDatabase::class.java,
                DB_NAME
            ).addMigrations(*ALL_MIGRATIONS)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            seedIfEmpty(getInstance(appContext))
                        }
                    }
                })

            if (!com.example.security.DbKeyManager.isRobolectricRuntime() && tryLoadSqlCipherNative()) {
                val passphrase = com.example.security.DbKeyManager.getOrCreateDatabasePassphrase(appContext)
                val keyWasRegenerated = com.example.security.DbKeyManager.consumeKeyRegeneratedFlag()
                val dbFile = appContext.getDatabasePath(DB_NAME)
                if (keyWasRegenerated && dbFile.exists() && !isPlaintextSqliteHeader(dbFile)) {
                    android.util.Log.w("MasakenDatabase", "Clearing undecryptable encrypted DB cache after KeyStore reset; cloud sync will restore records.")
                    java.io.File("${dbFile.absolutePath}-wal").delete()
                    java.io.File("${dbFile.absolutePath}-shm").delete()
                    java.io.File("${dbFile.absolutePath}-journal").delete()
                    dbFile.delete()
                } else {
                    migratePlaintextToSqlCipherIfNeeded(dbFile, passphrase)
                }
                builder.openHelperFactory(net.zetetic.database.sqlcipher.SupportOpenHelperFactory(passphrase))
            }

            return builder.build()
        }

        private fun tryLoadSqlCipherNative(): Boolean = try {
            System.loadLibrary("sqlcipher")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }

        /**
         * Losslessly migrates an existing unencrypted SQLite file (`SQLite format 3\0`) to SQLCipher
         * using `sqlcipher_export` while preserving `PRAGMA user_version` so Room migrations stay intact.
         */
        internal fun migratePlaintextToSqlCipherIfNeeded(dbFile: java.io.File, passphrase: ByteArray) {
            if (!dbFile.exists() || dbFile.length() < 16L) return
            if (!isPlaintextSqliteHeader(dbFile)) return

            val tempFile = java.io.File(dbFile.parentFile, "${dbFile.name}.sqlcipher.tmp")
            if (tempFile.exists()) tempFile.delete()

            val hexKey = passphrase.joinToString("") { "%02x".format(it) }
            val escapedTemp = tempFile.absolutePath.replace("'", "''")

            var plainDb: net.zetetic.database.sqlcipher.SQLiteDatabase? = null
            try {
                plainDb = net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
                    dbFile.absolutePath,
                    ByteArray(0),
                    null,
                    net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READWRITE,
                    null
                )
                val existingVersion = plainDb.version
                plainDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
                plainDb.execSQL("ATTACH DATABASE '$escapedTemp' AS encrypted KEY \"x'$hexKey'\";")
                plainDb.rawQuery("SELECT sqlcipher_export('encrypted')", null).use { it.moveToFirst() }
                plainDb.execSQL("PRAGMA encrypted.user_version = $existingVersion;")
                plainDb.execSQL("DETACH DATABASE encrypted;")
                plainDb.close()
                plainDb = null

                require(tempFile.exists() && tempFile.length() > 0L) {
                    "Encrypted DB export was empty"
                }
                require(!isPlaintextSqliteHeader(tempFile)) {
                    "Encrypted DB still has plaintext header"
                }

                java.io.File("${dbFile.absolutePath}-wal").delete()
                java.io.File("${dbFile.absolutePath}-shm").delete()
                java.io.File("${dbFile.absolutePath}-journal").delete()
                dbFile.delete()
                if (!tempFile.renameTo(dbFile)) {
                    tempFile.copyTo(dbFile, overwrite = true)
                    tempFile.delete()
                }
            } catch (t: Throwable) {
                runCatching { plainDb?.close() }
                tempFile.delete()
                throw IllegalStateException("Failed lossless SQLCipher upgrade for ${dbFile.name}", t)
            }
        }

        private fun isPlaintextSqliteHeader(file: java.io.File): Boolean {
            val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
            if (!file.exists() || file.length() < magic.size) return false
            val header = ByteArray(magic.size)
            java.io.FileInputStream(file).use { fis ->
                var read = 0
                while (read < header.size) {
                    val n = fis.read(header, read, header.size - read)
                    if (n <= 0) return false
                    read += n
                }
            }
            return header.contentEquals(magic)
        }

        suspend fun seedIfEmpty(database: MasakenDatabase) = withContext(Dispatchers.IO) {
            if (seedVerifiedThisProcess) return@withContext
            seedMutex.withLock {
                if (seedVerifiedThisProcess) return@withLock
                if (database.keyRegisterDao().getAllIncludingDeletedOnce().isEmpty()) {
                    val seedKeys = SeedDataProvider.buildKeyRegisterSeed()
                    if (seedKeys.isNotEmpty()) {
                        database.keyRegisterDao().upsertAllSafe(seedKeys)
                    }
                }
                if (database.visitorDayDao().getAllIncludingDeletedOnce().isEmpty()) {
                    val todayIso = com.example.data.OpsDateTime.todayIso()
                    val seedVisitors = SeedDataProvider.buildVisitorDaysSeed()
                        .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
                    if (seedVisitors.isNotEmpty()) {
                        database.visitorDayDao().upsertAllSafe(seedVisitors)
                    }
                }
                if (database.maintenanceRequestDao().getAllIncludingDeletedOnce().isEmpty()) {
                    val seedMaint = SeedDataProvider.buildMaintenanceSeed()
                    if (seedMaint.isNotEmpty()) {
                        database.maintenanceRequestDao().upsertAllSafe(seedMaint)
                    }
                }
                if (database.sportsBookingDao().getAllIncludingDeletedOnce().isEmpty()) {
                    val seedSports = SeedDataProvider.buildSportsBookingsSeed()
                    if (seedSports.isNotEmpty()) {
                        database.sportsBookingDao().upsertAllSafe(seedSports)
                    }
                }
                if (database.opsReminderDao().getAllIncludingDeletedOnce().isEmpty()) {
                    val currentKeys = database.keyRegisterDao().getAllOnce()
                    database.opsReminderDao().upsertAllSafe(SeedDataProvider.buildInitialRemindersSeed(currentKeys))
                }
                seedVerifiedThisProcess = true
            }
        }

        suspend fun resetForWipe() = withContext(Dispatchers.IO) {
            seedVerifiedThisProcess = false
            INSTANCE?.clearAllTables()
        }
    }
}
