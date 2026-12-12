package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.ai.BookingParserService
import com.example.data.cloud.CloudAttachmentStorage
import com.example.data.cloud.CloudSyncPushGateway
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.FirestoreSyncWorker
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.cloud.RealtimeDbMirrorService
import com.example.data.db.AuditLogEntity
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SeedDataProvider
import com.example.data.db.SportsBookingEntity
import com.example.data.db.SyncStatus
import com.example.data.db.VisitorDayEntity
import com.example.data.sync.BackupRestoreManager
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.LocalFolderArchiveManager
import com.example.data.sync.WorkbookSyncManager
import com.example.data.sync.XlsxEngine
import com.example.notifications.OpsReminderScheduler
import com.example.security.AppLockManager
import com.example.security.DbKeyManager
import com.example.security.SessionWipeManager
import com.example.ui.OpsViewModel
import com.example.ui.components.SensitiveMasking
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HardeningAndSyncSuiteTest {

    private lateinit var context: Context
    private lateinit var db: MasakenDatabase
    private lateinit var scheduler: OpsReminderScheduler
    private lateinit var repository: OperationsRepository
    private lateinit var prevClock: () -> Long

    @Before
    fun setUp() {
        prevClock = OpsDateTime.clockMillisProvider
        context = ApplicationProvider.getApplicationContext()
        DbKeyManager.clearCachedPassphraseForTest()
        db = Room.inMemoryDatabaseBuilder(context, MasakenDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scheduler = OpsReminderScheduler(context)
        repository = OperationsRepository(
            db = db,
            scheduler = scheduler,
            actorProvider = { "uid-test-1" to "Test Operator" },
            onQueueCloudSync = {}
        )
    }

    @After
    fun tearDown() {
        OpsDateTime.clockMillisProvider = prevClock
        db.close()
        DbKeyManager.clearCachedPassphraseForTest()
        File(context.filesDir, "backups").deleteRecursively()
        File(context.filesDir, "inspection_photos").deleteRecursively()
        File(context.filesDir, "attachments").deleteRecursively()
        File(context.filesDir, "Masaken Mesaimeer").deleteRecursively()
        File(context.cacheDir, "exports").deleteRecursively()
        context.getSharedPreferences(SessionWipeManager.PREFS_SESSION, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE).edit().clear().commit()
    }

    // -------------------------------------------------------------------------
    // 1. Real Dates & Asia/Qatar Weekly Calendar Logic
    // -------------------------------------------------------------------------
    @Test
    fun realDatesMonthPickerAndWeeklySaturdayRecurrenceWork() {
        val cal = Calendar.getInstance(OpsDateTime.QATAR_TZ, Locale.US).apply {
            set(2027, Calendar.FEBRUARY, 18, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        OpsDateTime.clockMillisProvider = { cal.timeInMillis }

        assertEquals("2027-02", OpsDateTime.currentMonthKey())
        assertEquals(2027, OpsDateTime.currentYear())

        val months = OpsDateTime.lastTwelveMonths()
        assertEquals(12, months.size)
        assertEquals("2027-02", months.first().first)
        assertEquals("2026-03", months.last().first)
        assertEquals(12, months.map { it.first }.distinct().size)

        val nextSat = OpsDateTime.nextWeeklySaturday(9, 0)
        val nextSatCal = Calendar.getInstance(OpsDateTime.QATAR_TZ, Locale.US).apply {
            timeInMillis = nextSat
        }
        assertEquals(Calendar.SATURDAY, nextSatCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(20, nextSatCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, nextSatCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextSatCal.get(Calendar.MINUTE))

        // Calling on Saturday after 09:00 must advance 7 days to next Saturday
        val satAfterNine = Calendar.getInstance(OpsDateTime.QATAR_TZ, Locale.US).apply {
            set(2027, Calendar.FEBRUARY, 20, 9, 1, 0)
        }
        val followingSat = OpsDateTime.nextWeeklySaturday(9, 0, fromMillis = satAfterNine.timeInMillis)
        val followingCal = Calendar.getInstance(OpsDateTime.QATAR_TZ, Locale.US).apply {
            timeInMillis = followingSat
        }
        assertEquals(Calendar.SATURDAY, followingCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(27, followingCal.get(Calendar.DAY_OF_MONTH))

        // Unambiguous vs ambiguous legacy dates
        val unambiguous = OpsDateTime.normalizeLegacyDate("26/11/2026")
        assertTrue(unambiguous.isIso)
        assertFalse(unambiguous.needsReview)
        assertEquals("2026-11-26", unambiguous.value)

        val ambiguous = OpsDateTime.normalizeLegacyDate("11/05/2026")
        assertFalse(ambiguous.isIso)
        assertTrue(ambiguous.needsReview)
        assertEquals("11/05/2026", ambiguous.value)
    }

    // -------------------------------------------------------------------------
    // 2. No Silent Invention / Strict Return & Import Validation
    // -------------------------------------------------------------------------
    @Test
    fun markKeyReturnedAndParsersNeverInventDefaults() = runBlocking {
        val openKey = KeyRegisterEntity(
            si = 2001,
            dateOut = "2026-11-28",
            timeOut = "10:30",
            flatUnitLocation = "M-A04-16",
            keyCardType = "Key",
            purpose = "Maintenance",
            issuedBy = "Test Operator",
            issuedTo = "Israel",
            qidOrNote = "",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.NOT_YET_RETURNED
        )
        repository.saveKeyEntry(openKey)

        assertTrue(repository.markKeyReturned(openKey, "", "28/11/2026", "02:15 PM").isSuccess)
        assertTrue(repository.markKeyReturned(openKey, "", "", "11:45").isFailure)
        assertTrue(repository.markKeyReturned(openKey, "", "28/11/2026", "").isFailure)
        assertTrue(repository.markKeyReturned(openKey, "", "28/11/2026", "bad").isFailure)

        val ok = repository.markKeyReturned(openKey, "", "28/11/2026", "11:45")
        assertTrue(ok.isSuccess)
        val stored = db.keyRegisterDao().getBySiIncludingDeleted(2001)!!
        assertEquals(KeyStatus.RETURNED, stored.status)
        assertEquals("2026-11-28", stored.dateIn)
        assertEquals("11:45", stored.timeIn)

        // Unknown statuses preserved verbatim and never coerced to "Key issued"
        val unknown = "On Hold Security"
        assertEquals(unknown, FirestoreSyncRepository.normalizeStatus(unknown))
        assertFalse(KeyStatus.isKnownStatus(unknown))

        // Partial text parse leaves blank fields & sets needsReview=true
        val parsed = BookingParserService.parseTextOffline("Resident Tariq", null)
        assertEquals("", parsed.sport)
        assertEquals("", parsed.discount)
        assertEquals("", parsed.unitDetails)
        assertEquals(0.0, parsed.durationPlayed, 0.001)
        assertTrue(parsed.needsReview)
    }

    // -------------------------------------------------------------------------
    // 3. Offline-First Worker Sync + Permanent Failure vs Transient Retry
    // -------------------------------------------------------------------------
    @Test
    fun offlineFirstSaveQueuesPendingAndWorkerHandlesSuccessPermanentFailureAndRetry() = runBlocking {
        repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 2010,
                dateOut = "2026-11-28",
                timeOut = "12:00",
                flatUnitLocation = "M-D18-41",
                keyCardType = "Key",
                purpose = "Refurbishment",
                issuedBy = "Test Operator",
                issuedTo = "Faizan",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )

        val afterSave = db.keyRegisterDao().getBySiIncludingDeleted(2010)!!
        assertEquals(SyncStatus.PENDING, afterSave.syncStatus)
        assertTrue(db.auditLogDao().getPendingSyncOnce().any { it.entityKey == "SI 2010" && it.action == "CREATE" })

        val rejections = mutableListOf<String>()
        val successGateway = object : CloudSyncPushGateway {
            override suspend fun pushKey(entry: KeyRegisterEntity) = Result.success(Unit)
            override suspend fun pushVisitor(day: VisitorDayEntity) = Result.success(Unit)
            override suspend fun pushMaintenance(item: MaintenanceRequestEntity) = Result.success(Unit)
            override suspend fun pushSports(booking: SportsBookingEntity) = Result.success(Unit)
            override suspend fun pushReminder(reminder: OpsReminderEntity) = Result.success(Unit)
            override suspend fun pushInspection(report: InspectionReportEntity) = Result.success(Unit)
            override suspend fun pushDispatch(dispatch: ReportDispatchEntity) = Result.success(Unit)
            override suspend fun pushAudit(entry: AuditLogEntity) = Result.success(Unit)
            override fun reportRejection(message: String) {
                rejections.add(message)
            }
        }
        val successResult = FirestoreSyncWorker.syncAllPendingWithGateway(db, successGateway)
        assertEquals(ListenableWorker.Result.success(), successResult)
        assertEquals(SyncStatus.SYNCED, db.keyRegisterDao().getBySiIncludingDeleted(2010)?.syncStatus)
        assertTrue(rejections.isEmpty())

        // Re-save -> PENDING, simulate permanent rejection via IllegalArgumentException
        repository.saveKeyEntry(afterSave.copy(remarks = "Rejected test"))
        val permanentFailGateway = object : CloudSyncPushGateway {
            override suspend fun pushKey(entry: KeyRegisterEntity) =
                Result.failure<Unit>(IllegalArgumentException("Invalid payload"))
            override suspend fun pushVisitor(day: VisitorDayEntity) = Result.success(Unit)
            override suspend fun pushMaintenance(item: MaintenanceRequestEntity) = Result.success(Unit)
            override suspend fun pushSports(booking: SportsBookingEntity) = Result.success(Unit)
            override suspend fun pushReminder(reminder: OpsReminderEntity) = Result.success(Unit)
            override suspend fun pushInspection(report: InspectionReportEntity) = Result.success(Unit)
            override suspend fun pushDispatch(dispatch: ReportDispatchEntity) = Result.success(Unit)
            override suspend fun pushAudit(entry: AuditLogEntity) = Result.success(Unit)
            override fun reportRejection(message: String) {
                rejections.add(message)
            }
        }
        val permResult = FirestoreSyncWorker.syncAllPendingWithGateway(db, permanentFailGateway)
        assertEquals(ListenableWorker.Result.success(), permResult)
        val failedEntity = db.keyRegisterDao().getBySiIncludingDeleted(2010)!!
        assertEquals(SyncStatus.FAILED, failedEntity.syncStatus)
        assertTrue(failedEntity.syncError.contains("Invalid payload"))
        assertTrue(rejections.any { it.contains("Key SI 2010") })

        // Re-save -> PENDING, simulate transient network failure -> stays PENDING & returns retry()
        repository.saveKeyEntry(afterSave.copy(remarks = "Retry test"))
        val transientFailGateway = object : CloudSyncPushGateway {
            override suspend fun pushKey(entry: KeyRegisterEntity) =
                Result.failure<Unit>(IOException("Network unavailable"))
            override suspend fun pushVisitor(day: VisitorDayEntity) = Result.success(Unit)
            override suspend fun pushMaintenance(item: MaintenanceRequestEntity) = Result.success(Unit)
            override suspend fun pushSports(booking: SportsBookingEntity) = Result.success(Unit)
            override suspend fun pushReminder(reminder: OpsReminderEntity) = Result.success(Unit)
            override suspend fun pushInspection(report: InspectionReportEntity) = Result.success(Unit)
            override suspend fun pushDispatch(dispatch: ReportDispatchEntity) = Result.success(Unit)
            override suspend fun pushAudit(entry: AuditLogEntity) = Result.success(Unit)
            override fun reportRejection(message: String) {
                rejections.add(message)
            }
        }
        val retryResult = FirestoreSyncWorker.syncAllPendingWithGateway(db, transientFailGateway)
        assertEquals(ListenableWorker.Result.retry(), retryResult)
        assertEquals(SyncStatus.PENDING, db.keyRegisterDao().getBySiIncludingDeleted(2010)?.syncStatus)
    }

    // -------------------------------------------------------------------------
    // 4. Last-Write-Wins Conflict Resolution
    // -------------------------------------------------------------------------
    @Test
    fun lwwConflictResolutionPrefersNewerTimestampAndPreservesLocalNewer() {
        assertTrue(FirestoreSyncRepository.shouldApplyRemote(null, 1000L))
        assertTrue(FirestoreSyncRepository.shouldApplyRemote(1000L, 1500L))
        assertTrue(FirestoreSyncRepository.shouldApplyRemote(1000L, 1000L))
        assertFalse(FirestoreSyncRepository.shouldApplyRemote(2000L, 1500L))
    }

    // -------------------------------------------------------------------------
    // 5. Soft Delete, Undo Restore, Sequential SI Allocation, PII Reveal Audit
    // -------------------------------------------------------------------------
    @Test
    fun softDeleteUndoSequentialSiAndPiiRevealAuditWork() = runBlocking {
        val nextFirst = repository.getNextKeySi()
        assertEquals(1, nextFirst)

        repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 0, // auto-allocate transactionally
                dateOut = "2026-11-28",
                timeOut = "09:00",
                flatUnitLocation = "M-F30-18",
                keyCardType = "Key",
                purpose = "Inspection",
                issuedBy = "Test Operator",
                issuedTo = "Ali",
                qidOrNote = "29012345678",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED
            )
        )
        assertEquals(2, repository.getNextKeySi())
        assertEquals(1, db.keyRegisterDao().getAllOnce().size)

        val undo = repository.softDeleteKey(1)
        assertNotNull(undo)
        assertTrue(db.keyRegisterDao().getAllOnce().isEmpty())
        assertTrue(db.keyRegisterDao().getBySiIncludingDeleted(1)?.isDeleted == true)

        repository.restoreSoftDeleted(undo!!)
        val restored = db.keyRegisterDao().getAllOnce()
        assertEquals(1, restored.size)
        assertFalse(restored.first().isDeleted)

        repository.recordPiiReveal("KEY_REGISTER", "SI 1", "qidOrNote")
        val logs = db.auditLogDao().getAllOnce()
        assertTrue(logs.any { it.action == "SOFT_DELETE" && it.entityKey == "SI 1" })
        assertTrue(logs.any { it.action == "RESTORE" && it.entityKey == "1" })
        assertTrue(logs.any { it.action == "REVEAL_PII" && it.entityKey == "SI 1" })
    }

    // -------------------------------------------------------------------------
    // 6. Import Diff Preview + Pre-Import Snapshot + Atomic Commit + Rollback
    // -------------------------------------------------------------------------
    @Test
    fun importDiffPreviewPreImportSnapshotAndRollbackWorkAtomically() = runBlocking {
        repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 500,
                dateOut = "2026-11-28",
                timeOut = "08:00",
                flatUnitLocation = "M-A01-01",
                keyCardType = "Key",
                purpose = "Original",
                issuedBy = "Test Operator",
                issuedTo = "Ahmed",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "Initial",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )

        val syncMgr = WorkbookSyncManager(context, db)
        val bundle = ImportedWorkbookBundle(
            keys = listOf(
                // Unchanged
                db.keyRegisterDao().getBySiIncludingDeleted(500)!!,
                // New
                KeyRegisterEntity(
                    si = 501,
                    dateOut = "2026-11-28",
                    timeOut = "14:00",
                    flatUnitLocation = "M-A02-46",
                    keyCardType = "3 Keys",
                    purpose = "Move in",
                    issuedBy = "Mr. Shajith",
                    issuedTo = "T-0066198",
                    qidOrNote = "T-0066198",
                    dateIn = "",
                    timeIn = "",
                    returnedBy = "",
                    remarks = "",
                    status = KeyStatus.ISSUED_TO_TENANT
                )
            )
        )

        val preview = syncMgr.buildDiffPreview("nov28.xlsx", bundle)
        assertEquals(1, preview.newKeysCount)
        assertEquals(0, preview.updatedKeysCount)
        assertEquals(1, preview.unchangedKeysCount)

        val commitRes = syncMgr.commitBundle(bundle, repository, "nov28.xlsx")
        assertTrue(commitRes.isSuccess)
        val snapshotPath = commitRes.getOrNull()?.preImportSnapshotPath
        assertNotNull(snapshotPath)
        assertTrue(File(snapshotPath!!).exists())
        assertEquals(2, db.keyRegisterDao().getAllOnce().size)

        val backupMgr = BackupRestoreManager(context, db)
        val rollbackRes = backupMgr.restoreFromJsonFile(File(snapshotPath), repository, isRollback = true)
        assertTrue(rollbackRes.isSuccess)
        val afterRollback = db.keyRegisterDao().getAllOnce()
        assertEquals(1, afterRollback.size)
        assertEquals(500, afterRollback.first().si)
    }

    // -------------------------------------------------------------------------
    // 7. Backup Rotation (Max 30 Regular Backups) & DbKeyManager Consistency
    // -------------------------------------------------------------------------
    @Test
    fun backupRotationPrunesBeyondThirtyAndDbKeyManagerIsDeterministic() = runBlocking {
        val backupMgr = BackupRestoreManager(context, db)
        repeat(33) { idx ->
            val json = File(backupMgr.backupsDir, "backup_202611${String.format(Locale.US, "%02d", (idx % 28) + 1)}_${idx}.json")
            val xlsx = File(backupMgr.backupsDir, "backup_202611${String.format(Locale.US, "%02d", (idx % 28) + 1)}_${idx}.xlsx")
            json.writeText("{}")
            xlsx.writeBytes(byteArrayOf(0x50, 0x4B))
            val ts = 1_700_000_000_000L + (idx * 60_000L)
            json.setLastModified(ts)
            xlsx.setLastModified(ts)
        }
        backupMgr.pruneBackups(maxRegularBackups = 30, maxPreImportSnapshots = 15)
        val remainingJson = backupMgr.backupsDir.listFiles()?.count { it.extension == "json" } ?: 0
        val remainingXlsx = backupMgr.backupsDir.listFiles()?.count { it.extension == "xlsx" } ?: 0
        assertEquals(30, remainingJson)
        assertEquals(30, remainingXlsx)

        val firstKey = DbKeyManager.getOrCreateDatabasePassphrase(context)
        assertEquals(32, firstKey.size)
        DbKeyManager.clearCachedPassphraseForTest()
        val secondKey = DbKeyManager.getOrCreateDatabasePassphrase(context)
        assertArrayEquals(firstKey, secondKey)
    }

    // -------------------------------------------------------------------------
    // 8. XLSX Engine Security: XXE, ZIP-Slip, and ZIP-Bomb Rejection
    // -------------------------------------------------------------------------
    @Test
    fun xlsxEngineRejectsXxeZipSlipAndExcessiveEntries() {
        // ZIP-slip entry
        val slipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("../../evil.xml"))
                zos.write("<x/>".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        val slipErr = runCatching { XlsxEngine.readXlsx(ByteArrayInputStream(slipBytes)) }.exceptionOrNull()
        assertTrue(slipErr is IllegalArgumentException)

        // Too many ZIP entries (> 500)
        val bombBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                for (i in 0..505) {
                    zos.putNextEntry(ZipEntry("entry_$i.txt"))
                    zos.write("a".toByteArray())
                    zos.closeEntry()
                }
            }
        }.toByteArray()
        val bombErr = runCatching { XlsxEngine.readXlsx(ByteArrayInputStream(bombBytes)) }.exceptionOrNull()
        assertTrue(bombErr is IllegalArgumentException)

        // XXE DOCTYPE inside worksheet XML
        val xxeBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                    <worksheet><sheetData><row><c t="inlineStr"><is><t>&xxe;</t></is></c></row></sheetData></worksheet>
                    """.trimIndent().toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()
            }
        }.toByteArray()
        val xxeErr = runCatching { XlsxEngine.readXlsx(ByteArrayInputStream(xxeBytes)) }.exceptionOrNull()
        assertNotNull(xxeErr)
    }

    // -------------------------------------------------------------------------
    // 9. SessionWipeManager Full Local Scrub
    // -------------------------------------------------------------------------
    @Test
    fun sessionWipeClearsDatabaseBackupsPhotosAndPreferences() = runBlocking {
        repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 777,
                dateOut = "2026-11-28",
                timeOut = "10:00",
                flatUnitLocation = "M-B02-12",
                keyCardType = "Key",
                purpose = "Check",
                issuedBy = "Test Operator",
                issuedTo = "Staff",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED
            )
        )

        val backupMgr = BackupRestoreManager(context, db)
        backupMgr.createBackup(reason = "wipe_test", isPreImport = false)
        val photoFile = File(File(context.filesDir, "inspection_photos").apply { mkdirs() }, "test.jpg")
        photoFile.writeBytes(byteArrayOf(1, 2, 3))

        SessionWipeManager.setLastActiveUid(context, "uid-test-1")
        context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE)
            .edit().putLong("last_active_elapsed", 12345L).commit()

        SessionWipeManager.wipeAllLocalSessionData(
            context = context,
            database = db,
            backupManager = backupMgr,
            clearLastUid = true
        )

        assertTrue(db.keyRegisterDao().getAllIncludingDeletedOnce().isEmpty())
        assertTrue(db.auditLogDao().getAllOnce().isEmpty())
        assertFalse(photoFile.exists())
        assertEquals(0, backupMgr.backupsDir.listFiles()?.size ?: 0)
        assertEquals(null, SessionWipeManager.getLastActiveUid(context))
        assertEquals(
            0L,
            context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE)
                .getLong("last_active_elapsed", 0L)
        )
    }

    @Test
    fun appLockMarkUnlockedClearsPersistedBackgroundTimestamp() {
        AppLockManager.resetOnSignOut(context)
        AppLockManager.onAppBackgrounded(context)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(3))

        AppLockManager.onAppForegrounded(context, isSignedIn = true)
        assertTrue(AppLockManager.isLocked.value)

        AppLockManager.markUnlocked(context)
        assertFalse(AppLockManager.isLocked.value)
        assertEquals(
            0L,
            context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE)
                .getLong("backgrounded_at_elapsed_ms", 0L)
        )

        AppLockManager.onAppForegrounded(context, isSignedIn = true)
        assertFalse(AppLockManager.isLocked.value)
    }

    // -------------------------------------------------------------------------
    // 10. Security Audit PoC Verification: Injection, Traversal, Role Guards & PII Masking
    // -------------------------------------------------------------------------
    @Test
    fun googleWorkspaceSanitizersBlockHeaderAndDriveQueryInjection() {
        assertNull(GoogleWorkspaceService.sanitizeEmailAddress("op@example.com\r\nBcc: evil@attacker.com"))
        assertNull(GoogleWorkspaceService.sanitizeEmailAddress("op@example.com\u0000"))
        assertNull(GoogleWorkspaceService.sanitizeEmailAddress("not an email"))
        assertEquals("ops.lead@company.com", GoogleWorkspaceService.sanitizeEmailAddress("  ops.lead@company.com  "))

        val cleanHeader = GoogleWorkspaceService.sanitizeMimeHeaderValue("rep\";\r\nX-Evil: 1.xlsx")
        assertFalse(cleanHeader.contains("\r"))
        assertFalse(cleanHeader.contains("\n"))
        assertFalse(cleanHeader.contains("\""))
        assertFalse(cleanHeader.contains(";"))

        assertEquals(
            "application/octet-stream",
            GoogleWorkspaceService.sanitizeAttachmentMimeType("text/plain\r\nX-Injected: yes")
        )
        assertEquals(
            "application/pdf",
            GoogleWorkspaceService.sanitizeAttachmentMimeType("application/pdf")
        )

        assertEquals("a\\\\b\\'c", GoogleWorkspaceService.escapeDriveQueryLiteral("a\\b'c"))
        assertFalse(GoogleWorkspaceService.isValidDriveId("root' or '1'='1"))
        assertTrue(GoogleWorkspaceService.isValidDriveId("1AbC_def-98765"))

        val workspaceService = GoogleWorkspaceService()
        assertNull(workspaceService.getCachedToken())
        workspaceService.clearCachedToken()
        assertNull(workspaceService.getCachedToken())
    }

    @Test
    fun htmlReportEscapeNeutralizesScriptAndAttributePayloads() {
        val escaped = OpsViewModel.escapeHtml("<img src=x onerror=\"alert('1')\">&")
        assertFalse(escaped.contains("<"))
        assertFalse(escaped.contains(">"))
        assertFalse(escaped.contains("\""))
        assertFalse(escaped.contains("'"))
        assertEquals("&lt;img src=x onerror=&quot;alert(&#39;1&#39;)&quot;&gt;&amp;", escaped)
    }

    @Test
    fun pathConfinementBlocksTraversalOnExportsShareUriAndCloudPaths() {
        val sanitizedFile = LocalFolderArchiveManager.sanitizeFileName("../../etc/passwd")
        assertFalse(sanitizedFile.contains(".."))
        assertFalse(sanitizedFile.contains("/"))

        val outsideFile = File(context.cacheDir.parentFile, "outside_secret.txt").apply {
            writeText("secret")
        }
        try {
            assertFalse(LocalFolderArchiveManager.isWithinDirectory(outsideFile, context.cacheDir))
            val archiveMgr = LocalFolderArchiveManager(context)
            assertNull(archiveMgr.getShareUriForPath(outsideFile.absolutePath))
        } finally {
            outsideFile.delete()
        }

        val cloudPath = CloudAttachmentStorage.buildSafeCloudPath(
            workspaceId = "../other",
            category = "insp/../../x",
            uid = "uid-1234",
            fileName = "../../photo.jpg"
        )
        assertTrue(cloudPath.startsWith("workspaces/"))
        assertFalse(cloudPath.contains(".."))
        assertTrue(cloudPath.contains("/attachments/"))
    }

    @Test
    fun rtdbRoleGuardBlocksViewersAndSensitiveMaskingHidesPhoneDigits() {
        assertFalse(RealtimeDbMirrorService.isRoleAllowedToPush("viewer"))
        assertFalse(RealtimeDbMirrorService.isRoleAllowedToPush(""))
        assertTrue(RealtimeDbMirrorService.isRoleAllowedToPush("operator"))
        assertTrue(RealtimeDbMirrorService.isRoleAllowedToPush("admin"))

        val masked = SensitiveMasking.maskValue("55123456")
        assertFalse(masked.contains("5512"))
        assertTrue(masked.endsWith("56"))
    }

    @Test
    fun ownerExclusiveAllowlistPolicyAndStrictEmailParsingWork() {
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail("mukuriac1@gmail.com"))
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail("  CharlesMacharia9999@GMAIL.com "))
        assertFalse(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail("other.admin@gmail.com"))
        assertFalse(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail(""))

        val mixed = com.example.data.cloud.OpsAuthPolicy.parseEmailListStrict(
            "ops@company.com, bad-token, manager@company.com"
        )
        assertEquals(listOf("ops@company.com", "manager@company.com"), mixed.validEmails)
        assertEquals(listOf("bad-token"), mixed.invalidTokens)

        val validOnly = com.example.data.cloud.OpsAuthPolicy.parseEmailListStrict(
            "mukuriac1@gmail.com; charlesmacharia9999@gmail.com"
        )
        assertEquals(2, validOnly.validEmails.size)
        assertTrue(validOnly.invalidTokens.isEmpty())
    }

    @Test
    fun gmailAddressPolicyValidatesGmailDomainsOnly() {
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isAllowedGmailAddress("mukuriac1@gmail.com"))
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isAllowedGmailAddress("Staff.Ops@googlemail.com"))
        assertFalse(com.example.data.cloud.OpsAuthPolicy.isAllowedGmailAddress("staff@company.com"))
        assertFalse(com.example.data.cloud.OpsAuthPolicy.isAllowedGmailAddress("bad\r\n@gmail.com"))
        assertFalse(com.example.data.cloud.OpsAuthPolicy.isAllowedGmailAddress(""))
    }

    @Test
    fun monthlySportsPeriodScopingMatchesSelectedMonthKeyOnly() {
        val bookings = listOf(
            SportsBookingEntity(1, "FOOTBALL", "2026-11-28", "18:00", "Ali", "M-A01-01", "No", "REF1", 1.0, ""),
            SportsBookingEntity(2, "PADEL", "2026-11-29", "19:00", "Omar", "M-B02-02", "No", "REF2", 1.5, ""),
            SportsBookingEntity(3, "FOOTBALL", "2026-10-15", "18:00", "Tariq", "M-C03-03", "No", "REF3", 1.0, ""),
            SportsBookingEntity(4, "PADEL", "bad-date", "20:00", "Sam", "M-D04-04", "No", "REF4", 1.0, "")
        )
        val novOnly = bookings.filter { OpsDateTime.monthKeyOf(it.date) == "2026-11" }
        assertEquals(2, novOnly.size)
        assertEquals(2.5, novOnly.sumOf { it.durationPlayed }, 0.001)
    }

    @Test
    fun baselineSeedTimestampYieldsToNewerCloudEdits() {
        val seededKeys = SeedDataProvider.buildKeyRegisterSeed()
        val seededVisitors = SeedDataProvider.buildVisitorDaysSeed()
        val seededMaint = SeedDataProvider.buildMaintenanceSeed()
        val seededSports = SeedDataProvider.buildSportsBookingsSeed()

        assertTrue(seededKeys.isNotEmpty())
        assertTrue(seededKeys.all { it.updatedAtMillis == SeedDataProvider.BASELINE_SEED_MILLIS })
        assertTrue(seededVisitors.all { it.updatedAtMillis == SeedDataProvider.BASELINE_SEED_MILLIS })
        assertTrue(seededMaint.all { it.updatedAtMillis == SeedDataProvider.BASELINE_SEED_MILLIS })
        assertTrue(seededSports.all { it.updatedAtMillis == SeedDataProvider.BASELINE_SEED_MILLIS })

        val sampleRemoteEditMillis = 1_764_633_600_000L // 2025-12-02 UTC
        assertTrue(sampleRemoteEditMillis > SeedDataProvider.BASELINE_SEED_MILLIS)
    }

    @Test
    fun dailyChangeDigestAggregatesQatarDayChangesAndActorsAccurately() {
        val tz = java.util.TimeZone.getTimeZone("Asia/Qatar")
        val cal = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.DECEMBER, 2, 14, 15, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val todayTs = cal.timeInMillis
        val yesterdayTs = todayTs - 24L * 60L * 60L * 1000L
        val targetIso = OpsDateTime.todayIso(todayTs)

        val logs = listOf(
            AuditLogEntity(
                id = "a1",
                entityType = "KEY_REGISTER",
                entityKey = "SI 1651",
                action = "CREATE",
                actorUid = "u1",
                actorLabel = "Charles",
                timestampMillis = todayTs,
                oldValueJson = "",
                newValueJson = "{}",
                summary = "Issued M-A01-01 key"
            ),
            AuditLogEntity(
                id = "a2",
                entityType = "SPORTS_BOOKING",
                entityKey = "SN 21",
                action = "UPDATE",
                actorUid = "u2",
                actorLabel = "Mukuria",
                timestampMillis = todayTs + 60_000L,
                oldValueJson = "{}",
                newValueJson = "{}",
                summary = "Updated Padel 18:00 slot"
            ),
            AuditLogEntity(
                id = "a3",
                entityType = "KEY_REGISTER",
                entityKey = "SI 1600",
                action = "UPDATE",
                actorUid = "u1",
                actorLabel = "Charles",
                timestampMillis = yesterdayTs,
                oldValueJson = "{}",
                newValueJson = "{}",
                summary = "Yesterday change should be excluded"
            )
        )

        val report = com.example.data.sync.DailyChangeDigestManager.compileDailyDigest(
            dateIso = targetIso,
            auditLogs = logs,
            keys = emptyList(),
            visitors = emptyList(),
            maintenance = emptyList(),
            sports = emptyList()
        )

        assertEquals(2, report.totalChanges)
        assertEquals(1, report.keysChanges)
        assertEquals(1, report.sportsChanges)
        assertEquals(0, report.visitorsChanges)
        assertEquals(0, report.maintenanceChanges)
        assertEquals(1, report.actorCounts["Charles"])
        assertEquals(1, report.actorCounts["Mukuria"])
        assertTrue(report.lines.none { it.contains("Yesterday change") })
        assertTrue(report.plainBody.contains("Issued M-A01-01 key"))
    }

    @Test
    fun dailyChangeDigestEligibilityEnforces1900QatarAndDeduplication() {
        val tz = java.util.TimeZone.getTimeZone("Asia/Qatar")
        val before7pm = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.DECEMBER, 2, 18, 59, 0)
        }.timeInMillis
        val at7pm = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.DECEMBER, 2, 19, 0, 0)
        }.timeInMillis

        assertFalse(
            com.example.data.sync.DailyChangeDigestManager.isEligibleToAutoSend(
                nowMillis = before7pm,
                hourQatar = 19,
                minuteQatar = 0,
                todayIso = "2026-12-02",
                lastSentDateIso = ""
            )
        )
        assertTrue(
            com.example.data.sync.DailyChangeDigestManager.isEligibleToAutoSend(
                nowMillis = at7pm,
                hourQatar = 19,
                minuteQatar = 0,
                todayIso = "2026-12-02",
                lastSentDateIso = ""
            )
        )
        assertFalse(
            com.example.data.sync.DailyChangeDigestManager.isEligibleToAutoSend(
                nowMillis = at7pm,
                hourQatar = 19,
                minuteQatar = 0,
                todayIso = "2026-12-02",
                lastSentDateIso = "2026-12-02"
            )
        )
    }

    @Test
    fun masterXlsxWriteAndPreviewImportFromBytesRoundTripCleanly() = runBlocking {
        val syncManager = WorkbookSyncManager(context, db)
        val keys = listOf(
            KeyRegisterEntity(
                si = 2001,
                dateOut = "2026-12-02",
                timeOut = "10:00",
                flatUnitLocation = "M-A04-16",
                keyCardType = "Master Key",
                purpose = "Inspection",
                issuedBy = "Charles",
                issuedTo = "Israel",
                qidOrNote = "29000011223",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )
        val visitors = listOf(
            VisitorDayEntity(
                dateIso = "2026-12-02",
                displayDate = "02/12/2026",
                monthKey = "2026-12",
                visitorCount = 5,
                viewingCount = 2,
                flatDetails = "M-A04-16",
                notes = "Normal traffic"
            )
        )
        val maintenance = listOf(
            MaintenanceRequestEntity(
                sn = 301,
                date = "2026-12-02",
                names = "Resident A",
                phoneNumber = "55112233",
                workOrderNumber = "WO-9901",
                qidNumber = "28800011223",
                flatDetails = "M-B02-04",
                requestDetails = "AC thermostat check"
            )
        )
        val sports = listOf(
            SportsBookingEntity(
                sn = 401,
                sport = "PADEL",
                date = "2026-12-02",
                time = "19:00 - 20:00",
                name = "Mukuria",
                unitDetails = "M-C01-05",
                discount = "FREE",
                referenceNo = "PD-401",
                durationPlayed = 1.0,
                remarks = ""
            )
        )

        val baos = java.io.ByteArrayOutputStream()
        XlsxEngine.writeAllWorkbooksXlsx(baos, keys, visitors, maintenance, sports)
        val bytes = baos.toByteArray()
        assertTrue(bytes.isNotEmpty())

        val preview = syncManager.previewImportFromBytes("Master_Test.xlsx", bytes).getOrThrow()
        assertEquals(1, preview.newKeysCount)
        assertEquals(1, preview.newVisitorsCount)
        assertEquals(1, preview.newMaintenanceCount)
        assertEquals(1, preview.newSportsCount)
        assertEquals(4, preview.totalNewCount)
        assertEquals("AC thermostat check", preview.bundle.maintenance.first().requestDetails)
        assertEquals("M-B02-04", preview.bundle.maintenance.first().flatDetails)
        assertTrue(preview.diffEntries.any { it.label.contains("2001") })
    }

    @Test
    fun ownerAdminsCaseInsensitiveAndCachedDateParsingConsistent() {
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail("Charlesmacharia9999@gmail.com"))
        assertTrue(com.example.data.cloud.OpsAuthPolicy.isOwnerAdminEmail("Mukuriac1@gmail.com"))
        assertEquals("charlesmacharia9999@gmail.com", com.example.data.cloud.OpsAuthPolicy.normalizeEmail(" Charlesmacharia9999@GMAIL.COM "))
        assertEquals("mukuriac1@gmail.com", com.example.data.cloud.OpsAuthPolicy.normalizeEmail(" Mukuriac1@GMAIL.COM "))

        repeat(100) {
            assertEquals("2026-11-28", OpsDateTime.parseFormDateToIso("28/11/2026").value)
            assertEquals("14:35", OpsDateTime.normalizeTime24h("2:35 PM"))
            assertTrue(OpsDateTime.isValidTime24h("14:35"))
            assertFalse(OpsDateTime.isValidTime24h("25:99"))
        }
    }

    @Test
    fun xlsxEngineReadsSharedStringsRichTextInlineAndExcelStyleSheetWithoutParserCrash() {
        val sharedStringsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="7" uniqueCount="7">
              <si><t>SI</t></si>
              <si><t>DATE OUT</t></si>
              <si><t>FLAT / UNIT / LOCATION</t></si>
              <si><t>ISSUED TO</t></si>
              <si><t>STATUS</t></si>
              <si><r><t>M-A01-</t></r><r><t>05</t></r><rPh sb="0" eb="1"><t>IGNORED</t></rPh></si>
              <si><t>Key issued</t></si>
            </sst>""".trimIndent()
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c>
                  <c r="C1" t="s"><v>2</v></c>
                  <c r="D1" t="s"><v>3</v></c>
                  <c r="E1" t="s"><v>4</v></c>
                </row>
                <row r="2">
                  <c r="A2"><v>435</v></c>
                  <c r="B2"><v>46000</v></c>
                  <c r="C2" t="s"><v>5</v></c>
                  <c r="D2" t="inlineStr"><is><r><t>John </t></r><r><t>Doe</t></r></is></c>
                  <c r="E2" t="s"><v>6</v></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
                zos.write(sharedStringsXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/Sheet1.xml"))
                zos.write(sheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes))
        assertEquals(1, bundle.keys.size)
        val parsed = bundle.keys.first()
        assertEquals(435, parsed.si)
        assertEquals("M-A01-05", parsed.flatUnitLocation)
        assertEquals("John Doe", parsed.issuedTo)
        assertEquals(KeyStatus.ISSUED, parsed.status)
    }

    @Test
    fun xlsxEngineParsesRealWsfPmdF07LayoutWithBannerRowsWrappedHeadersAndDualDateCols() {
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>WSF-PMD-F-07 - Key / Access Card Register</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE: 07.10.2024</t></is></c>
                </row>
                <row r="2">
                  <c r="B2" t="inlineStr"><is><t>KEY OUT</t></is></c>
                  <c r="I2" t="inlineStr"><is><t>KEY IN</t></is></c>
                </row>
                <row r="3">
                  <c r="A3" t="inlineStr"><is><t>S/N</t></is></c>
                  <c r="B3" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C3" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="D3" t="inlineStr"><is><t>FLAT / UNIT /
LOCATION</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>KEY /
ACCESS CARD</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>PURPOSE</t></is></c>
                  <c r="G3" t="inlineStr"><is><t>ISSUED
TO</t></is></c>
                  <c r="H3" t="inlineStr"><is><t>SIGNATURE</t></is></c>
                  <c r="I3" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="J3" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="K3" t="inlineStr"><is><t>STATUS</t></is></c>
                </row>
                <row r="4">
                  <c r="A4"><v>501</v></c>
                  <c r="B4"><v>45572</v></c>
                  <c r="C4"><v>0.4375</v></c>
                  <c r="D4" t="inlineStr"><is><t>M-B01-09</t></is></c>
                  <c r="E4" t="inlineStr"><is><t>1 Key</t></is></c>
                  <c r="F4" t="inlineStr"><is><t>Maintenance</t></is></c>
                  <c r="G4" t="inlineStr"><is><t>Ali</t></is></c>
                  <c r="H4" t="inlineStr"><is><t>Signed</t></is></c>
                  <c r="I4"><v>45573</v></c>
                  <c r="J4"><v>0.625</v></c>
                  <c r="K4" t="inlineStr"><is><t>Key returned</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes))
        assertEquals(1, bundle.keys.size)
        val k = bundle.keys.first()
        assertEquals(501, k.si)
        assertEquals("10:30", k.timeOut)
        assertEquals("15:00", k.timeIn)
        assertEquals("M-B01-09", k.flatUnitLocation)
        assertEquals("1 Key", k.keyCardType)
        assertEquals("Ali", k.issuedTo)
        assertEquals(KeyStatus.RETURNED, k.status)
    }

    @Test
    fun xlsxEngineSkipsTemplatePlaceholderRowsAndDoesNotOverwriteSi1() {
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>S/N</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>FLAT / UNIT / LOCATION</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>KEY / ACCESS CARD</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>ISSUED TO</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="H1" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="I1" t="inlineStr"><is><t>STATUS</t></is></c>
                </row>
                <row r="2">
                  <c r="B2" t="inlineStr"><is><t>[mm/dd/yyy]</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>[time]</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>T-code/Employee Number</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>[mm/dd/yyy]</t></is></c>
                  <c r="H2" t="inlineStr"><is><t>[time]</t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>1</v></c>
                  <c r="B3"><v>45572</v></c>
                  <c r="C3"><v>0.375</v></c>
                  <c r="D3" t="inlineStr"><is><t>M-A01-01</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>2 Keys</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>T-0035439 / Mr. Rodel Cabrales</t></is></c>
                  <c r="I3" t="inlineStr"><is><t>Key returned</t></is></c>
                </row>
                <row r="4">
                  <c r="F4" t="inlineStr"><is><t>Incomplete Note Only</t></is></c>
                </row>
                <row r="5">
                  <c r="B5"><v>45573</v></c>
                  <c r="D5" t="inlineStr"><is><t>M-A01-02</t></is></c>
                  <c r="E5" t="inlineStr"><is><t>1 Key</t></is></c>
                  <c r="F5" t="inlineStr"><is><t>Tariq</t></is></c>
                  <c r="I5" t="inlineStr"><is><t>Key issued</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes))
        assertEquals(2, bundle.keys.size)
        val first = bundle.keys[0]
        val second = bundle.keys[1]
        assertEquals(1, first.si)
        assertEquals("T-0035439 / Mr. Rodel Cabrales", first.issuedTo)
        assertEquals(KeyStatus.RETURNED, first.status)
        assertEquals(2, second.si)
        assertEquals("M-A01-02", second.flatUnitLocation)
    }

    @Test
    fun xlsxEngineClassifiesBlankStatusFromRemarksAndNeverFlagsMoveInPendingAlerts() {
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>S/N</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>FLAT / UNIT / LOCATION</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>KEY / ACCESS CARD</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>PURPOSE</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>ISSUED TO</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="H1" t="inlineStr"><is><t>REMARKS</t></is></c>
                  <c r="I1" t="inlineStr"><is><t>STATUS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1685</v></c>
                  <c r="B2"><v>46355</v></c>
                  <c r="C2" t="inlineStr"><is><t>M-D20-43</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>Key</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>Move Out</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>Mr. Rodel Cabrales</t></is></c>
                  <c r="G2"><v>46356</v></c>
                  <c r="H2" t="inlineStr"><is><t>2 Keys Returned</t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>1686</v></c>
                  <c r="B3"><v>46355</v></c>
                  <c r="C3" t="inlineStr"><is><t>M-F27-26</t></is></c>
                  <c r="D3" t="inlineStr"><is><t>Key</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>Maintenance</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>Ali</t></is></c>
                  <c r="H3" t="inlineStr"><is><t>1 Key not yet returned</t></is></c>
                </row>
                <row r="4">
                  <c r="A4"><v>1687</v></c>
                  <c r="B4"><v>46355</v></c>
                  <c r="C4" t="inlineStr"><is><t>M-A01-12</t></is></c>
                  <c r="D4" t="inlineStr"><is><t>2 Keys</t></is></c>
                  <c r="E4" t="inlineStr"><is><t>Move in</t></is></c>
                  <c r="F4" t="inlineStr"><is><t>Mr. Shajith</t></is></c>
                  <c r="H4" t="inlineStr"><is><t>2 Keys issued</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes))
        assertEquals(3, bundle.keys.size)
        val returnedRow = bundle.keys.first { it.si == 1685 }
        val unreturnedRow = bundle.keys.first { it.si == 1686 }
        val moveInRow = bundle.keys.first { it.si == 1687 }

        assertEquals(KeyStatus.RETURNED, returnedRow.status)
        assertFalse(returnedRow.isUnreturnedAlert)
        assertFalse(returnedRow.isMoveInPendingTCode)

        assertEquals(KeyStatus.NOT_YET_RETURNED, unreturnedRow.status)
        assertTrue(unreturnedRow.isUnreturnedAlert)
        assertFalse(unreturnedRow.isMoveInPendingTCode)

        assertEquals(KeyStatus.ISSUED_TO_TENANT, moveInRow.status)
        assertFalse(moveInRow.isUnreturnedAlert)
        assertFalse(moveInRow.isMoveInPendingTCode)
    }

    @Test
    fun xlsxEngineParsesPmVisitorsAndMaintenanceWithBannerRowsAndPreservesExistingKeys() = runBlocking {
        repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 3001,
                dateOut = "2026-12-01",
                timeOut = "09:00",
                flatUnitLocation = "M-A01-01",
                keyCardType = "Key",
                purpose = "Maintenance",
                issuedBy = "Test Operator",
                issuedTo = "Israel",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )

        val visitorsSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>PM VISITORS 2026 LOG</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="B2" t="inlineStr"><is><t>NO. OF VISITORS</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>APARTMENT VIEWING</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>FLAT DETAILS</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>NOTES</t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>46359</v></c>
                  <c r="B3"><v>8</v></c>
                  <c r="C3"><v>3</v></c>
                  <c r="D3" t="inlineStr"><is><t>M-B04-12</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>Morning tour</t></is></c>
                </row>
                <row r="4">
                  <c r="A4" t="inlineStr"><is><t>TOTAL</t></is></c>
                  <c r="B4"><v>8</v></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val maintSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>MAINTENANCE REQUESTS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B2" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>RESIDENT</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>MOBILE</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>WO</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>UNIT</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>ISSUE</t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>12</v></c>
                  <c r="B3"><v>46359</v></c>
                  <c r="C3" t="inlineStr"><is><t>Tariq Al-Mansoor</t></is></c>
                  <c r="D3" t="inlineStr"><is><t>55001122</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>WO-7712</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>M-C10-02</t></is></c>
                  <c r="G3" t="inlineStr"><is><t>Kitchen mixer leak</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(visitorsSheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml"))
                zos.write(maintSheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val syncManager = WorkbookSyncManager(context, db)
        val preview = syncManager.previewImportFromBytes(
            sourceLabel = "PM-VISITORS-2026-AND-MAINTENANCE.xlsx",
            bytes = bytes,
            targetHint = com.example.data.sync.IngestTarget.VISITORS
        ).getOrThrow()

        assertEquals(1, preview.newVisitorsCount)
        assertEquals(1, preview.newMaintenanceCount)
        assertEquals(8, preview.bundle.visitors.first().visitorCount)
        assertEquals(3, preview.bundle.visitors.first().viewingCount)
        assertEquals("WO-7712", preview.bundle.maintenance.first().workOrderNumber)
        assertEquals("Kitchen mixer leak", preview.bundle.maintenance.first().requestDetails)

        syncManager.commitBundle(preview.bundle, repository, "PM-VISITORS-2026-AND-MAINTENANCE.xlsx").getOrThrow()
        assertEquals(1, db.keyRegisterDao().getAllOnce().size)
        assertEquals(1, db.visitorDayDao().getAllOnce().size)
        assertEquals(1, db.maintenanceRequestDao().getAllOnce().size)
    }

    @Test
    fun xlsxEngineParsesSeparatePadelAndFootballTabsAndAvoidsSnCollisions() {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Padel Court" sheetId="1" r:id="rId1"/>
                <sheet name="Football Pitch" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>""".trimIndent()

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>""".trimIndent()

        val padelXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>NAME</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>UNIT</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>HOURS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1</v></c>
                  <c r="B2"><v>46359</v></c>
                  <c r="C2" t="inlineStr"><is><t>18:00 - 19:30</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>Karim</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>M-D12-03</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>90 MINS</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val footballXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>TIME</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>NAME</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>UNIT</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>DURATION</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1</v></c>
                  <c r="B2"><v>46360</v></c>
                  <c r="C2" t="inlineStr"><is><t>20:00 - 21:00</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>Yousuf</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>M-E02-11</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>1 HR</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write(workbookXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write(relsXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(padelXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml"))
                zos.write(footballXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes), com.example.data.sync.IngestTarget.SPORTS)
        assertEquals(2, bundle.sports.size)
        val padel = bundle.sports.first { it.name == "Karim" }
        val football = bundle.sports.first { it.name == "Yousuf" }
        assertEquals("PADEL", padel.sport)
        assertEquals(1.5, padel.durationPlayed, 0.01)
        assertEquals("FOOTBALL", football.sport)
        assertEquals(1.0, football.durationPlayed, 0.01)
        assertTrue(padel.sn != football.sn)
    }

    @Test
    fun xlsxEngineCleansNonBreakingSpacesIgnoresDashStatusAndAvoidsDuplicateKeySi() {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Keys Tab 1" sheetId="1" r:id="rId1"/>
                <sheet name="Keys Tab 2" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>""".trimIndent()

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>""".trimIndent()

        val nbsp = "\u00A0"
        val sheet1Xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SI</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE OUT</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>FLAT / UNIT / LOCATION</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>PURPOSE</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>ISSUED TO</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>DATE IN</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>REMARKS</t></is></c>
                  <c r="H1" t="inlineStr"><is><t>STATUS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1685</v></c>
                  <c r="B2"><v>46355</v></c>
                  <c r="C2" t="inlineStr"><is><t>M-D20-43</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>Move Out</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>Mr. Rodel Cabrales</t></is></c>
                  <c r="F2"><v>46356</v></c>
                  <c r="G2" t="inlineStr"><is><t>2${nbsp}Keys${nbsp}Returned</t></is></c>
                  <c r="H2" t="inlineStr"><is><t>${nbsp}-${nbsp}</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val sheet2Xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SI</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE OUT</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>FLAT / UNIT / LOCATION</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>ISSUED TO</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>STATUS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1685</v></c>
                  <c r="B2"><v>46357</v></c>
                  <c r="C2" t="inlineStr"><is><t>M-A01-99</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>Tariq</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>Key${nbsp}returned</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write(workbookXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write(relsXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheet1Xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml"))
                zos.write(sheet2Xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes), com.example.data.sync.IngestTarget.KEYS)
        assertEquals(2, bundle.keys.size)
        assertEquals(2, bundle.keys.map { it.si }.distinct().size)

        val returned = bundle.keys.first { it.flatUnitLocation == "M-D20-43" }
        assertEquals(KeyStatus.RETURNED, returned.status)
        assertFalse(returned.hasReviewFlag)
        assertFalse(returned.isUnreturnedAlert)

        val second = bundle.keys.first { it.flatUnitLocation == "M-A01-99" }
        assertEquals(KeyStatus.RETURNED, second.status)
        assertTrue(second.si > 1685)
    }

    @Test
    fun operationsRepositoryClampsLongAuditFieldsToFirestoreRuleLimits() = runBlocking {
        val longName = "VERY_LONG_WORKBOOK_EXPORT_NAME_".repeat(25) + ".xlsx"
        repository.commitImportedBundleTransaction(
            bundle = com.example.data.sync.ImportedWorkbookBundle(),
            sourceLabel = longName,
            preImportSnapshotName = "snap_$longName"
        )
        repository.restoreSnapshotTransaction(
            keys = emptyList(),
            visitors = emptyList(),
            maintenance = emptyList(),
            sports = emptyList(),
            reminders = emptyList(),
            sourceLabel = longName,
            isRollback = false
        )

        val logs = db.auditLogDao().getPendingSyncOnce()
        assertTrue(logs.size >= 2)
        logs.forEach { log ->
            assertTrue(log.entityType.length in 1..60)
            assertTrue(log.entityKey.length <= 120)
            assertTrue(log.action.length in 1..40)
            assertTrue(log.actorLabel.length <= 160)
            assertTrue(log.oldValueJson.length <= 4000)
            assertTrue(log.newValueJson.length <= 4000)
            assertTrue(log.summary.length <= 500)
        }
    }

    @Test
    fun xlsxEngineReadsCombinedVisitorsAndMaintenanceWorkbookRegardlessOfVisitorsHintOrVariantHeaders() = runBlocking {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="PM Visitors 2026" sheetId="1" r:id="rId1"/>
                <sheet name="Maintenance Log" sheetId="2" r:id="rId2"/>
                <sheet name="Complaints" sheetId="3" r:id="rId3"/>
              </sheets>
            </workbook>""".trimIndent()

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="./worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="/xl/worksheets/sheet2.xml"/>
              <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet3.xml"/>
            </Relationships>""".trimIndent()

        val visitorsSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>NUMBER OF VISITORS</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>APARTMENT VIEWING</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>FLAT DETAILS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>46360</v></c>
                  <c r="B2"><v>11</v></c>
                  <c r="C2"><v>4</v></c>
                  <c r="D2" t="inlineStr"><is><t>M-F30-18</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val maintLogSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>MASAKEN MESAIMEER MAINTENANCE LOG 2026 - PLEASE ENTER ALL TENANT REQUESTS AND WORK ORDERS ACCURATELY</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>S.NO</t></is></c>
                  <c r="B2" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>RESIDENT / VISITOR</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>CONTACT NO</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>FLAT DETAILS</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>MAINTENANCE REQUEST DETAILS</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>HELPER NOTE (KEEP LOG UPDATED DAILY BEFORE END OF SHIFT AT 19:00 QATAR TIME)</t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>101</v></c>
                  <c r="B3" t="inlineStr"><is><t>04.12.2026</t></is></c>
                  <c r="C3" t="inlineStr"><is><t>Hamed Saleh</t></is></c>
                  <c r="D3" t="inlineStr"><is><t>55443322</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>M-A04-16</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>AC compressor noise</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val complaintsSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SR NO</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>CALLER</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>APT</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>REQUESTS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>101</v></c>
                  <c r="B2"><v>46361</v></c>
                  <c r="C2" t="inlineStr"><is><t>Fatima</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>M-E26-44</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>Balcony door lock jammed</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write(workbookXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write(relsXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(visitorsSheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml"))
                zos.write(maintLogSheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet3.xml"))
                zos.write(complaintsSheetXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val syncManager = WorkbookSyncManager(context, db)
        val preview = syncManager.previewImportFromBytes(
            sourceLabel = "PM_Visitors_And_Maintenance_2026.xlsx",
            bytes = bytes,
            targetHint = com.example.data.sync.IngestTarget.VISITORS
        ).getOrThrow()

        assertEquals(1, preview.newVisitorsCount)
        assertEquals(2, preview.newMaintenanceCount)
        assertEquals(11, preview.bundle.visitors.first().visitorCount)
        val logItem = preview.bundle.maintenance.first { it.flatDetails == "M-A04-16" }
        assertEquals("Hamed Saleh", logItem.names)
        assertEquals("AC compressor noise", logItem.requestDetails)
        assertEquals("04/12/2026", logItem.date)
        assertTrue(logItem.dateNeedsReview)
        val complaintItem = preview.bundle.maintenance.first { it.flatDetails == "M-E26-44" }
        assertEquals("Fatima", complaintItem.names)
        assertEquals("Balcony door lock jammed", complaintItem.requestDetails)
        assertTrue(logItem.sn != complaintItem.sn)

        syncManager.commitBundle(preview.bundle, repository, "PM_Visitors_And_Maintenance_2026.xlsx").getOrThrow()
        assertEquals(1, db.visitorDayDao().getAllOnce().size)
        val persistedMaint = db.maintenanceRequestDao().getAllOnce()
        assertEquals(2, persistedMaint.size)
        assertEquals("2026-12-04", persistedMaint.first { it.flatDetails == "M-A04-16" }.date)
    }

    @Test
    fun migration5To6CreatesSpareKeyInventoryTableCleanly() {
        val dbName = "test_mig_5_6_${System.nanoTime()}.db"
        val factory = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS key_register (si INTEGER NOT NULL PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        try {
            val supportDb = helper.writableDatabase
            MasakenDatabase.MIGRATION_5_6.migrate(supportDb)
            supportDb.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='spare_key_inventory'"
            ).use { cursor ->
                assertTrue("spare_key_inventory table must exist after MIGRATION_5_6", cursor.moveToFirst())
            }
            supportDb.execSQL(
                "INSERT INTO spare_key_inventory (unitCode, officeKeyCount, lastMovementType, lastKeyDelta, lastRelatedKeySi, notes, dateNeedsReview, needsReview, createdAtMillis, updatedAtMillis, updatedBy, isDeleted, deletedAtMillis, deletedBy, syncStatus, syncError) VALUES ('M-A01-01', 2, 'MANUAL_ADJUST', 2, NULL, 'Test', 0, 0, 1000, 1000, 'Admin', 0, NULL, '', 'PENDING', '')"
            )
            supportDb.query("SELECT officeKeyCount FROM spare_key_inventory WHERE unitCode = 'M-A01-01'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(2, c.getInt(0))
            }
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun spareKeyStockAutoCalculatesOnMoveInAndMoveOutWithZeroFloorClamp() = runBlocking {
        assertEquals(2, com.example.data.db.extractKeyCountFromCardType("2 Keys & 1 Card"))
        assertEquals(3, com.example.data.db.extractKeyCountFromCardType("3 pcs apartment keys"))
        assertEquals(1, com.example.data.db.extractKeyCountFromCardType("Master Key"))

        repository.setOrAdjustSpareKey(
            rawUnitCode = "M-A04-16",
            newCount = 3,
            movementType = com.example.data.db.SpareKeyMovementType.MANUAL_ADJUST,
            notes = "Initial office cabinet count"
        ).getOrThrow()

        // Move-In issues 2 keys -> office stock drops 3 -> 1
        val moveInEntry = KeyRegisterEntity(
            si = 2001,
            dateOut = "2026-11-28",
            timeOut = "10:00",
            flatUnitLocation = "m-a04-16",
            keyCardType = "2 Keys",
            purpose = "Move In",
            issuedTo = "T-0067001",
            qidOrNote = "28412345678",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.ISSUED_TO_TENANT,
            issuedBy = "Mr. Shajith"
        )
        assertTrue(
            repository.saveKeyEntryWithSpareUpdate(
                entry = moveInEntry,
                spareDelta = -2,
                spareMovementType = com.example.data.db.SpareKeyMovementType.MOVE_IN
            )
        )
        assertEquals(1, db.spareKeyDao().getByUnitCode("M-A04-16")?.officeKeyCount)

        // Move-Out returns 2 keys -> office stock rises 1 -> 3
        val heldForMoveOut = moveInEntry.copy(
            si = 2002,
            purpose = "Move Out Inspection",
            status = KeyStatus.ISSUED
        )
        repository.markKeyReturned(
            entry = heldForMoveOut,
            returnedBy = "Tenant Khalid",
            dateIn = "30/11/2026",
            timeIn = "15:20",
            spareReturnCount = 2
        ).getOrThrow()
        assertEquals(3, db.spareKeyDao().getByUnitCode("M-A04-16")?.officeKeyCount)

        // Clamp at zero when deduction exceeds current balance
        repository.saveKeyEntryWithSpareUpdate(
            entry = moveInEntry.copy(si = 2003),
            spareDelta = -10,
            spareMovementType = com.example.data.db.SpareKeyMovementType.MOVE_IN
        )
        assertEquals(0, db.spareKeyDao().getByUnitCode("M-A04-16")?.officeKeyCount)
    }

    @Test
    fun allInOneAutoXlsxDetectsAllFiveCategoriesIncludingSpareKeysAndMonthlyVisitorSumLabel() = runBlocking {
        val sampleKeys = listOf(
            KeyRegisterEntity(
                si = 1701,
                dateOut = "2026-11-28",
                timeOut = "09:15",
                flatUnitLocation = "M-B10-12",
                keyCardType = "2 Keys",
                purpose = "Move In",
                issuedTo = "T-0099112",
                qidOrNote = "28911223344",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT,
                issuedBy = "Desk"
            )
        )
        val sampleSpare = listOf(
            com.example.data.db.SpareKeyInventoryEntity(
                unitCode = "M-B10-12",
                officeKeyCount = 2,
                lastMovementType = com.example.data.db.SpareKeyMovementType.MOVE_OUT,
                lastKeyDelta = 2,
                lastRelatedKeySi = 1700,
                notes = "Drawer B"
            )
        )
        val sampleVisitors = listOf(
            VisitorDayEntity(
                dateIso = "2026-11-28",
                displayDate = "28/11/2026",
                monthKey = "2026-11",
                visitorCount = 7,
                viewingCount = 3,
                flatDetails = "M-B10-12"
            )
        )
        val sampleMaint = listOf(
            MaintenanceRequestEntity(
                sn = 50,
                date = "2026-11-28",
                names = "Nasser",
                phoneNumber = "55001122",
                workOrderNumber = "WO-50",
                qidNumber = "",
                flatDetails = "M-B10-12",
                requestDetails = "Water heater check"
            )
        )
        val sampleSports = listOf(
            SportsBookingEntity(
                sn = 301,
                sport = "PADEL",
                date = "2026-11-28",
                time = "18:00 - 19:00",
                name = "MR. TARIK",
                unitDetails = "M-B10-12",
                discount = "FREE",
                referenceNo = "T-0099112",
                durationPlayed = 1.0,
                remarks = ""
            )
        )

        val masterBaos = ByteArrayOutputStream()
        XlsxEngine.writeAllWorkbooksXlsx(
            output = masterBaos,
            keys = sampleKeys,
            visitors = sampleVisitors,
            maintenance = sampleMaint,
            sports = sampleSports,
            spareKeys = sampleSpare
        )

        val syncManager = WorkbookSyncManager(context, db)
        val preview = syncManager.previewImportFromBytes(
            sourceLabel = "Combined_Master.xlsx",
            bytes = masterBaos.toByteArray(),
            targetHint = com.example.data.sync.IngestTarget.AUTO
        ).getOrThrow()

        assertEquals(1, preview.bundle.keys.size)
        assertEquals(1, preview.bundle.spareKeys.size)
        assertEquals(1, preview.bundle.visitors.size)
        assertEquals(1, preview.bundle.maintenance.size)
        assertEquals(1, preview.bundle.sports.size)
        assertEquals("M-B10-12", preview.bundle.spareKeys.first().unitCode)
        assertEquals(2, preview.bundle.spareKeys.first().officeKeyCount)

        // Verify custom summaryLabel works cleanly for period-strict Visitors XLSX
        val visBaos = ByteArrayOutputStream()
        XlsxEngine.writeVisitorsXlsx(
            output = visBaos,
            visitors = sampleVisitors,
            sheetTitle = "PM VISITORS NOVEMBER 2026",
            summaryLabel = "SUM (NOVEMBER 2026)"
        )
        var sheetXml = ""
        java.util.zip.ZipInputStream(ByteArrayInputStream(visBaos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "xl/worksheets/sheet1.xml") {
                    sheetXml = zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(sheetXml.contains("SUM (NOVEMBER 2026)"))
        assertFalse(sheetXml.contains("SUM (All Months)"))
    }

    @Test
    fun weeklyAndMonthlyEmailFiltersExcludeHistoricalOutOfPeriodRecords() = runBlocking {
        val oldKey = KeyRegisterEntity(
            si = 1200,
            dateOut = "2026-10-15",
            timeOut = "09:00",
            flatUnitLocation = "M-A01-01",
            keyCardType = "Key",
            purpose = "Plumbing",
            issuedTo = "Technician",
            qidOrNote = "",
            dateIn = "2026-10-15",
            timeIn = "11:00",
            returnedBy = "Technician",
            remarks = "",
            status = KeyStatus.RETURNED
        )
        val weekOutKey = oldKey.copy(
            si = 1705,
            dateOut = "2026-11-23",
            dateIn = "",
            returnedBy = "",
            status = KeyStatus.ISSUED
        )
        val returnedInWeekKey = oldKey.copy(
            si = 1610,
            dateOut = "2026-11-02",
            dateIn = "2026-11-25",
            returnedBy = "Staff",
            status = KeyStatus.RETURNED
        )
        val allKeys = listOf(oldKey, weekOutKey, returnedInWeekKey)

        // Weekly Sat Nov 21 .. Fri Nov 27, 2026 includes 1705 (dateOut) & 1610 (dateIn), excludes Oct 1200
        val weekKeys = com.example.ui.OpsViewModel.filterKeysForPeriod(allKeys, "2026-11-21", "2026-11-27")
        assertEquals(setOf(1705, 1610), weekKeys.map { it.si }.toSet())

        // Monthly 2026-11 includes 1705 & 1610, excludes Oct 1200
        val monthKeys = com.example.ui.OpsViewModel.filterKeysForMonth(allKeys, "2026-11")
        assertEquals(setOf(1705, 1610), monthKeys.map { it.si }.toSet())

        // Visitors & Sports strictly exclude October records when generating November report
        val octVis = VisitorDayEntity("2026-10-31", "31/10/2026", "2026-10", 12, 3, "M-C13-16")
        val novVis = VisitorDayEntity("2026-11-26", "26/11/2026", "2026-11", 8, 2, "M-C15-21")
        val filteredVisitors = com.example.ui.OpsViewModel.filterVisitorsForMonth(listOf(octVis, novVis), "2026-11")
        assertEquals(listOf("2026-11-26"), filteredVisitors.map { it.dateIso })

        val octSport = SportsBookingEntity(1, "FOOTBALL", "2026-10-29", "18:00", "A", "M-A01-01", "FREE", "", 1.0, "")
        val novSport = octSport.copy(sn = 2, date = "2026-11-28")
        val filteredSports = com.example.ui.OpsViewModel.filterSportsForMonth(listOf(octSport, novSport), "2026-11")
        assertEquals(listOf(2), filteredSports.map { it.sn })

        // Verify XLSX generated using monthly predicates contains ONLY November rows
        allKeys.forEach { repository.saveKeyEntry(it) }
        repository.saveVisitorDay(octVis)
        repository.saveVisitorDay(novVis)
        val syncManager = WorkbookSyncManager(context, db)
        val novKeysXlsx = syncManager.generateKeyRegisterReportXlsxBytes(
            keysFilter = { k -> com.example.ui.OpsViewModel.isKeyInMonth(k, "2026-11") },
            sheetTitle = "NOVEMBER 2026 Keys"
        )
        val parsedNovKeys = XlsxEngine.readXlsx(ByteArrayInputStream(novKeysXlsx), com.example.data.sync.IngestTarget.KEYS).keys
        assertEquals(setOf(1705, 1610), parsedNovKeys.map { it.si }.toSet())
        val novKeyEntries = mutableSetOf<String>()
        java.util.zip.ZipInputStream(ByteArrayInputStream(novKeysXlsx)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                novKeyEntries.add(entry.name)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(novKeyEntries.contains("xl/media/sheet1_waseef_logo.jpg"))
        assertTrue(novKeyEntries.contains("xl/drawings/drawing1.xml"))

        val novVisitorsXlsx = syncManager.generateVisitorsReportXlsxBytes(
            visitorsFilter = { v -> com.example.ui.OpsViewModel.isVisitorInMonth(v, "2026-11") },
            sheetTitle = "PM VISITORS NOVEMBER 2026",
            summaryLabel = "SUM (NOVEMBER 2026)"
        )
        val parsedNovVisitors = XlsxEngine.readXlsx(ByteArrayInputStream(novVisitorsXlsx), com.example.data.sync.IngestTarget.VISITORS).visitors
        assertEquals(listOf("2026-11-26"), parsedNovVisitors.map { it.dateIso })
    }

    private fun buildRawTestXlsx(sheets: List<Pair<String, List<List<String>>>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun put(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
${sheets.indices.joinToString("\n") { i -> """  <Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" }}
</Types>"""
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
${sheets.mapIndexed { i, (name, _) -> """    <sheet name="$name" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("\n")}
  </sheets>
</workbook>"""
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
${sheets.indices.joinToString("\n") { i -> """  <Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>""" }}
</Relationships>"""
            )
            sheets.forEachIndexed { idx, (_, rows) ->
                val xml = buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                    rows.forEachIndexed { rIdx, cols ->
                        append("""<row r="${rIdx + 1}">""")
                        cols.forEachIndexed { cIdx, v ->
                            val colChar = ('A' + cIdx)
                            append("""<c r="$colChar${rIdx + 1}" t="inlineStr"><is><t>$v</t></is></c>""")
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                }
                put("xl/worksheets/sheet${idx + 1}.xml", xml)
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun spareKeyXlsxReadsVariedFormatsNilTextMultiColAndFlagsAmbiguousRows() {
        val bytes = buildRawTestXlsx(
            listOf(
                "Office Spare Inventory" to listOf(
                    listOf("Flat No", "Spare Key Status", "Qty", "Remarks"),
                    listOf("M-A01-14", "Available", "2", "Top rack"),
                    listOf("M-A01-15", "Handover", "NIL", "No keys handed over"),
                    listOf("M-A01-16", "Office", "1 main + 1 bedroom", ""),
                    listOf("M-A01-17", "", "", "Missing count cell"),
                    listOf("TOTAL", "", "4", ""),
                    listOf("", "Available", "1", "Blank unit ignored")
                ),
                "Key Breakdown" to listOf(
                    listOf("Apartment", "Main Key", "Bedroom", "Mailbox", "Access Card"),
                    listOf("M-B05-01", "Yes", "1", "NIL", "1"),
                    listOf("M-B05-02", "NIL", "NIL", "None", "0")
                )
            )
        )

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(bytes), com.example.data.sync.IngestTarget.AUTO)
        val byUnit = bundle.spareKeys.associateBy { it.unitCode }

        // Blank / TOTAL rows must never become phantom spare-key rows
        assertEquals(setOf("M-A01-14", "M-A01-15", "M-A01-16", "M-A01-17", "M-B05-01", "M-B05-02"), byUnit.keys)
        // Text status column no longer shadows Qty numeric column
        assertEquals(2, byUnit["M-A01-14"]?.officeKeyCount)
        assertFalse(byUnit["M-A01-14"]?.hasReviewFlag == true)
        // Explicit NIL resolves cleanly to 0 without review error
        assertEquals(0, byUnit["M-A01-15"]?.officeKeyCount)
        assertFalse(byUnit["M-A01-15"]?.hasReviewFlag == true)
        assertTrue(byUnit["M-A01-15"]?.notes?.contains("NIL", ignoreCase = true) == true)
        // Compound expression sums cleanly
        assertEquals(2, byUnit["M-A01-16"]?.officeKeyCount)
        // Blank/unrecognized count is flagged for review instead of silent 0
        assertEquals(0, byUnit["M-A01-17"]?.officeKeyCount)
        assertTrue(byUnit["M-A01-17"]?.hasReviewFlag == true)
        // Multi-key column summation
        assertEquals(3, byUnit["M-B05-01"]?.officeKeyCount)
        assertEquals(0, byUnit["M-B05-02"]?.officeKeyCount)
        assertFalse(byUnit["M-B05-02"]?.hasReviewFlag == true)
    }

    @Test
    fun aiWorkbookSchemaMappingGuidesCustomMultiSheetExtraction() {
        val bytes = buildRawTestXlsx(
            listOf(
                "Summary Dashboard" to listOf(
                    listOf("MASAKEN OVERVIEW"),
                    listOf("Total Flats", "992")
                ),
                "Handover Register" to listOf(
                    listOf("PROPERTY HANDOVER SHEET"),
                    listOf("CONFIDENTIAL"),
                    listOf("Unit Code", "Door Key", "Balcony", "Fob", "Comment"),
                    listOf("M-C03-09", "2", "1", "Yes", "Handover complete"),
                    listOf("M-C03-10", "NIL", "NIL", "None", "Nil at takeover")
                )
            )
        )

        val previews = XlsxEngine.inspectXlsxBytes(bytes)
        assertEquals(2, previews.size)

        val analyzer = com.example.data.ai.WorkbookAiAnalyzer(context)
        val aiJson = """
            {
              "workbookSummary": "Contains a summary cover tab and a flat-level spare key breakdown.",
              "sheets": [
                {
                  "sheetPath": "xl/worksheets/sheet1.xml",
                  "category": "IGNORE",
                  "headerRowIndex": 0,
                  "confidence": "HIGH",
                  "reasoning": "Executive summary metrics only"
                },
                {
                  "sheetPath": "xl/worksheets/sheet2.xml",
                  "category": "SPARE_KEYS",
                  "headerRowIndex": 2,
                  "confidence": "HIGH",
                  "reasoning": "Sums Door Key, Balcony, and Fob columns per unit",
                  "unitColumnIndex": 0,
                  "countColumnIndices": [1, 2, 3],
                  "notesColumnIndex": 4,
                  "spareMode": "SUM_KEY_COLUMNS"
                }
              ]
            }
        """.trimIndent()
        val outcome = analyzer.parseOutcomeJson(aiJson, previews, "gemini-4-hydrogen")
        val bundle = XlsxEngine.readXlsx(
            input = ByteArrayInputStream(bytes),
            targetHint = com.example.data.sync.IngestTarget.AUTO,
            aiMappings = outcome.mappingsByPath,
            aiInsights = outcome.insights,
            aiAnalysisUsed = true,
            aiStatusNotice = outcome.statusNotice
        )

        assertTrue(bundle.aiAnalysisUsed)
        assertTrue(bundle.aiInsights.any { it.contains("Sums Door Key") })
        val byUnit = bundle.spareKeys.associateBy { it.unitCode }
        assertEquals(2, byUnit.size)
        assertEquals(4, byUnit["M-C03-09"]?.officeKeyCount)
        assertEquals(0, byUnit["M-C03-10"]?.officeKeyCount)
        assertFalse(byUnit["M-C03-10"]?.hasReviewFlag == true)
    }

    @Test
    fun resetZeroStockXlsxSpareKeysClearsPlaceholdersWhilePreservingManualAndStockedFlats() = runBlocking {
        val now = OpsDateTime.nowMillis()
        db.spareKeyDao().upsertAllSafe(
            listOf(
                com.example.data.db.SpareKeyInventoryEntity(
                    unitCode = "M-A01-14",
                    officeKeyCount = 0,
                    lastMovementType = com.example.data.db.SpareKeyMovementType.XLSX_IMPORT,
                    createdAtMillis = now,
                    updatedAtMillis = now
                ),
                com.example.data.db.SpareKeyInventoryEntity(
                    unitCode = "M-A01-15",
                    officeKeyCount = 0,
                    lastMovementType = com.example.data.db.SpareKeyMovementType.XLSX_IMPORT,
                    createdAtMillis = now,
                    updatedAtMillis = now
                ),
                com.example.data.db.SpareKeyInventoryEntity(
                    unitCode = "M-A01-16",
                    officeKeyCount = 2,
                    lastMovementType = com.example.data.db.SpareKeyMovementType.XLSX_IMPORT,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        )
        repository.setOrAdjustSpareKey(
            rawUnitCode = "M-B02-01",
            newCount = 0,
            movementType = com.example.data.db.SpareKeyMovementType.MANUAL_ADJUST,
            notes = "Confirmed NIL manually"
        ).getOrThrow()
        repository.saveKeyEntryWithSpareUpdate(
            entry = KeyRegisterEntity(
                si = 2201,
                dateOut = "2026-12-01",
                timeOut = "10:00",
                flatUnitLocation = "M-B02-02",
                keyCardType = "2 Keys",
                purpose = "Move In",
                issuedTo = "T-0077001",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT
            ),
            spareDelta = -2,
            spareMovementType = com.example.data.db.SpareKeyMovementType.MOVE_IN
        )

        val cleared = repository.resetZeroStockXlsxSpareKeys()
        assertEquals(2, cleared)
        assertNull(db.spareKeyDao().getByUnitCode("M-A01-14"))
        assertNull(db.spareKeyDao().getByUnitCode("M-A01-15"))
        assertEquals(2, db.spareKeyDao().getByUnitCode("M-A01-16")?.officeKeyCount)
        assertNotNull(db.spareKeyDao().getByUnitCode("M-B02-01"))
        assertNotNull(db.spareKeyDao().getByUnitCode("M-B02-02"))
    }

    @Test
    fun kahramaaXlsxRoundTripAutoDetectAndAiColumnMapping() {
        val now = OpsDateTime.nowMillis()
        val accounts = listOf(
            com.example.data.db.KahramaaAccountEntity(
                unitCode = "M-A01-14",
                kahramaaNumber = "KM-900112",
                electricityMeterNumber = "E-44120",
                waterMeterNumber = "W-88210",
                accountHolderName = "Ahmed Al-Thani",
                status = "Active",
                notes = "Main meter verified",
                createdAtMillis = now,
                updatedAtMillis = now
            ),
            com.example.data.db.KahramaaAccountEntity(
                unitCode = "M-F30-18",
                kahramaaNumber = "KM-900255",
                electricityMeterNumber = "E-44299",
                waterMeterNumber = "W-88305",
                accountHolderName = "Masaken Office",
                status = "Disconnected",
                notes = "Pending handover",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )

        val baos = ByteArrayOutputStream()
        XlsxEngine.writeAllWorkbooksXlsx(
            output = baos,
            keys = emptyList(),
            visitors = emptyList(),
            maintenance = emptyList(),
            sports = emptyList(),
            spareKeys = emptyList(),
            kahramaaAccounts = accounts
        )
        val autoBundle = XlsxEngine.readXlsx(
            input = ByteArrayInputStream(baos.toByteArray()),
            targetHint = com.example.data.sync.IngestTarget.AUTO
        )
        assertEquals(2, autoBundle.kahramaaAccounts.size)
        val a01 = autoBundle.kahramaaAccounts.first { it.unitCode == "M-A01-14" }
        assertEquals("KM-900112", a01.kahramaaNumber)
        assertEquals("E-44120", a01.electricityMeterNumber)
        assertEquals("W-88210", a01.waterMeterNumber)
        assertEquals("Active", a01.status)

        val customBytes = buildRawTestXlsx(
            listOf(
                "Utilities Register" to listOf(
                    listOf("Flat", "Ref No", "Power ID", "Aqua ID", "Holder", "Remarks"),
                    listOf("B04-11", "KH-7788", "EL-101", "WA-202", "Facility Pool", "Checked"),
                    listOf("TOTAL", "", "", "", "", "")
                )
            )
        )
        val previews = XlsxEngine.inspectXlsxBytes(customBytes)
        val analyzer = com.example.data.ai.WorkbookAiAnalyzer(context)
        val aiJson = """
            {
              "workbookSummary": "Utilities register with Kahramaa accounts and electricity/water meter IDs.",
              "sheets": [
                {
                  "sheetPath": "xl/worksheets/sheet1.xml",
                  "category": "KAHRAMAA",
                  "headerRowIndex": 0,
                  "confidence": "HIGH",
                  "reasoning": "Mapped custom Ref No, Power ID, and Aqua ID columns",
                  "unitColumnIndex": 0,
                  "accountNumberColumnIndex": 1,
                  "electricityMeterColumnIndex": 2,
                  "waterMeterColumnIndex": 3,
                  "personColumnIndex": 4,
                  "notesColumnIndex": 5
                }
              ]
            }
        """.trimIndent()
        val outcome = analyzer.parseOutcomeJson(aiJson, previews, "gemini-4-hydrogen")
        val aiBundle = XlsxEngine.readXlsx(
            input = ByteArrayInputStream(customBytes),
            targetHint = com.example.data.sync.IngestTarget.AUTO,
            aiMappings = outcome.mappingsByPath,
            aiInsights = outcome.insights,
            aiAnalysisUsed = true,
            aiStatusNotice = outcome.statusNotice
        )

        assertEquals(1, aiBundle.kahramaaAccounts.size)
        val b04 = aiBundle.kahramaaAccounts.first()
        assertEquals("B04-11", b04.unitCode)
        assertEquals("KH-7788", b04.kahramaaNumber)
        assertEquals("EL-101", b04.electricityMeterNumber)
        assertEquals("WA-202", b04.waterMeterNumber)
        assertEquals("Facility Pool", b04.accountHolderName)
        assertEquals("Checked", b04.notes)
    }

    @Test
    fun kahramaaRepositoryDiffSnapshotAndSoftDeleteRoundTrip() = runBlocking {
        val now = OpsDateTime.nowMillis()
        repository.saveKahramaaAccount(
            com.example.data.db.KahramaaAccountEntity(
                unitCode = "M-C12-03",
                kahramaaNumber = "KM-112233",
                electricityMeterNumber = "EM-5501",
                waterMeterNumber = "WM-6601",
                accountHolderName = "Existing Tenant",
                status = "Active",
                notes = "Initial reading",
                createdAtMillis = now,
                updatedAtMillis = now
            )
        ).getOrThrow()

        val syncMgr = WorkbookSyncManager(context, db)
        val preview = syncMgr.buildDiffPreview(
            sourceLabel = "Kahramaa.xlsx",
            bundle = ImportedWorkbookBundle(
                kahramaaAccounts = listOf(
                    com.example.data.db.KahramaaAccountEntity(
                        unitCode = "M-C12-03",
                        kahramaaNumber = "KM-112233",
                        electricityMeterNumber = "EM-5599",
                        waterMeterNumber = "WM-6601",
                        accountHolderName = "Existing Tenant",
                        status = "Active",
                        notes = "Meter swapped",
                        createdAtMillis = now,
                        updatedAtMillis = now
                    ),
                    com.example.data.db.KahramaaAccountEntity(
                        unitCode = "M-D01-05",
                        kahramaaNumber = "KM-998877",
                        electricityMeterNumber = "EM-7701",
                        waterMeterNumber = "WM-7702",
                        accountHolderName = "New Tenant",
                        status = "Active",
                        notes = "",
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
            )
        )
        assertEquals(1, preview.newKahramaaCount)
        assertEquals(1, preview.changedKahramaaCount)
        assertEquals(0, preview.unchangedKahramaaCount)

        val snapshotFile = File(context.cacheDir, "kahramaa_snapshot.json")
        snapshotFile.writeBytes(syncMgr.buildFullSnapshotJsonBytes())
        val jsonPreview = syncMgr.previewImportFromUri(
            uri = android.net.Uri.fromFile(snapshotFile),
            targetHint = com.example.data.sync.IngestTarget.AUTO
        ).getOrThrow()
        assertEquals(1, jsonPreview.bundle.kahramaaAccounts.size)
        assertEquals("M-C12-03", jsonPreview.bundle.kahramaaAccounts.first().unitCode)

        repository.softDeleteKahramaaAccount("M-C12-03")
        assertNull(db.kahramaaDao().getByUnitCode("M-C12-03"))
    }

    @Test
    fun tenantDossierAggregatorGroupsByFlatAndTCodeAcrossModules() {
        val now = 1796515200000L // fixed millis
        assertTrue(OpsDateTime.formatMillisDisplay(now).matches(Regex("""\d{2}/\d{2}/\d{4} \d{2}:\d{2} (AM|PM)""")))
        assertEquals("-", OpsDateTime.formatMillisDisplay(0L))

        val keys = listOf(
            KeyRegisterEntity(
                si = 101,
                dateOut = "2026-11-10",
                timeOut = "09:30",
                keyCardType = "2 Keys + 1 Access Card",
                flatUnitLocation = "M-A01-14",
                issuedTo = "Tariq Al-Mansoor (T-0077001)",
                issuedBy = "Wael",
                purpose = "Move-In Handover",
                qidOrNote = "28963401234",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT
            ),
            KeyRegisterEntity(
                si = 108,
                dateOut = "2026-11-18",
                timeOut = "14:00",
                keyCardType = "1 Spare Key",
                flatUnitLocation = "A01-14",
                issuedTo = "Tariq Al-Mansoor",
                issuedBy = "Omar",
                purpose = "Contractor Access",
                qidOrNote = "",
                dateIn = "2026-11-18",
                timeIn = "16:30",
                returnedBy = "Tariq",
                remarks = "",
                status = KeyStatus.RETURNED
            )
        )
        val spares = listOf(
            com.example.data.db.SpareKeyInventoryEntity(
                unitCode = "MM-A01-14",
                officeKeyCount = 2,
                lastMovementType = com.example.data.db.SpareKeyMovementType.MANUAL_ADJUST,
                lastKeyDelta = 1,
                lastRelatedKeySi = 108,
                notes = "2 brass keys on hook 14",
                updatedAtMillis = now
            )
        )
        val kahramaa = listOf(
            com.example.data.db.KahramaaAccountEntity(
                unitCode = "A01-14",
                kahramaaNumber = "KM-770014",
                electricityMeterNumber = "EM-1140",
                waterMeterNumber = "WM-2240",
                accountHolderName = "Tariq Al-Mansoor",
                status = "Active",
                notes = "Verified on handover",
                updatedAtMillis = now
            )
        )
        val visitors = listOf(
            VisitorDayEntity(
                dateIso = "2026-11-08",
                displayDate = "08/11/2026",
                monthKey = "2026-11",
                visitorCount = 3,
                viewingCount = 2,
                flatDetails = "M-A01-14, M-B02-05",
                notes = "Pre-lease viewing with Tariq"
            )
        )
        val maintenance = listOf(
            MaintenanceRequestEntity(
                sn = 55,
                date = "2026-11-22",
                names = "Tariq Al-Mansoor",
                phoneNumber = "+974 55123499",
                qidNumber = "28963401234",
                flatDetails = "",
                requestDetails = "AC thermostat check for T-0077001",
                workOrderNumber = "WO-9941"
            )
        )
        val sports = listOf(
            SportsBookingEntity(
                sn = 71,
                date = "2026-11-25",
                time = "19:00 - 20:00",
                sport = "Padel",
                name = "Tariq Al-Mansoor",
                unitDetails = "",
                discount = "",
                referenceNo = "T-0077001",
                durationPlayed = 1.0,
                remarks = "Court 1"
            )
        )
        val audits = listOf(
            AuditLogEntity(
                id = "aud-1",
                timestampMillis = now,
                actorUid = "uid-wael",
                actorLabel = "Wael",
                action = "CREATE",
                entityType = "KEY",
                entityKey = "101",
                oldValueJson = "",
                newValueJson = "",
                summary = "Issued Move-In keys for M-A01-14"
            )
        )

        val dossiers = com.example.ui.components.TenantDossierAggregator.buildDossiers(
            keys = keys,
            spareKeys = spares,
            kahramaaAccounts = kahramaa,
            visitors = visitors,
            maintenanceRequests = maintenance,
            sportsBookings = sports,
            auditLogs = audits
        )

        assertEquals(2, dossiers.size) // M-A01-14 plus M-B02-05 mentioned in visitor viewing log
        val d = dossiers.first { it.flatUnitCode == "M-A01-14" }
        assertEquals("M-A01-14", d.flatUnitCode)
        assertTrue(d.aliases.containsAll(listOf("M-A01-14", "A01-14", "MM-A01-14")))
        assertEquals("10/11/2026", d.moveInDateDisplay)
        assertEquals(101, d.moveInEntry?.si)
        assertEquals(3, d.totalKeysGivenCount) // extractKeyCountFromCardType("2 Keys + 1 Access Card") = 2, plus 1 on SI 108
        assertEquals(2, d.moveInKeysGivenCount)
        assertEquals(1, d.returnedKeysCount)
        assertEquals(2, d.currentlyOutKeysCount)
        assertEquals(2, d.spareKey?.officeKeyCount)
        assertEquals("KM-770014", d.kahramaa?.kahramaaNumber)
        assertEquals(listOf("T-0077001"), d.tCodes)
        assertEquals(1, d.maintenanceRequests.size)
        assertEquals(1, d.visitorDays.size)
        assertEquals(1, d.sportsBookings.size)
        assertEquals(1, d.auditLogs.size)
        assertTrue(d.contactEntries.any { it.fieldLabel == "phoneNumber" && it.value == "+974 55123499" })
        assertTrue(d.contactEntries.any { it.fieldLabel == "qidOrNote" && it.value == "28963401234" })

        assertTrue(d.matchesQuery("a01-14"))
        assertTrue(d.matchesQuery("T-0077001"))
        assertTrue(d.matchesQuery("EM-1140"))
        assertTrue(d.matchesQuery("WO-9941"))
        assertTrue(d.matchesQuery("28963401234"))
        assertTrue(d.matchesQuery("Tariq"))
        assertFalse(d.matchesQuery("M-F99-99"))
    }

    @Test
    fun tenantDossierAggregator_excludesTCodesAndMaintenanceStaffFromTenantNames() {
        val keys = listOf(
            KeyRegisterEntity(
                si = 1494,
                dateOut = "2026-09-29",
                timeOut = "12:00",
                keyCardType = "1 Key",
                flatUnitLocation = "M-A01-28",
                issuedTo = "T-0065374",
                issuedBy = "Mr. Rodel Cabrales",
                purpose = "Move-In Handover",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT
            ),
            KeyRegisterEntity(
                si = 1502,
                dateOut = "2026-10-05",
                timeOut = "10:15",
                keyCardType = "1 Key",
                flatUnitLocation = "M-A01-28",
                issuedTo = "Mr. Manu Ramesh",
                issuedBy = "Charles",
                purpose = "Maintenance",
                qidOrNote = "",
                dateIn = "2026-10-05",
                timeIn = "11:30",
                returnedBy = "Mr. Manu Ramesh",
                remarks = "AC filter service",
                status = KeyStatus.RETURNED
            ),
            KeyRegisterEntity(
                si = 1510,
                dateOut = "2026-10-12",
                timeOut = "09:00",
                keyCardType = "1 Key",
                flatUnitLocation = "A01-28",
                issuedTo = "Mr. Israel Agbofa",
                issuedBy = "Charles",
                purpose = "Inspection",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )
        val kahramaa = listOf(
            com.example.data.db.KahramaaAccountEntity(
                unitCode = "M-A01-28",
                kahramaaNumber = ".",
                electricityMeterNumber = "1050798",
                waterMeterNumber = "968168",
                accountHolderName = "",
                status = "Recorded"
            )
        )

        val dossiers = com.example.ui.components.TenantDossierAggregator.buildDossiers(
            keys = keys,
            spareKeys = emptyList(),
            kahramaaAccounts = kahramaa,
            visitors = emptyList(),
            maintenanceRequests = emptyList(),
            sportsBookings = emptyList()
        )

        assertEquals(1, dossiers.size)
        val dossier = dossiers.first()
        assertEquals("M-A01-28", dossier.flatUnitCode)
        assertEquals(listOf("T-0065374"), dossier.tCodes)
        assertTrue("Expected tenantNames to remain blank when only T-Code & staff keys exist, got ${dossier.tenantNames}", dossier.tenantNames.isEmpty())
        assertEquals("", dossier.primaryTenantTitle)
        assertEquals(3, dossier.keyEntries.size)
        assertTrue(dossier.matchesQuery("T-0065374"))
        assertTrue(dossier.matchesQuery("Manu Ramesh"))
    }

    @Test
    fun siteUnitCatalog_andDossierEnrichment_workAccurately() {
        assertEquals(14, com.example.data.SiteUnitCatalog.TWO_BEDROOM_BUILDINGS.size)
        assertEquals(17, com.example.data.SiteUnitCatalog.THREE_BEDROOM_BUILDINGS.size)
        assertEquals(31, com.example.data.SiteUnitCatalog.ALL_BUILDINGS.size)
        assertEquals(9, com.example.data.SiteUnitCatalog.ACCESSIBILITY_RESIDENTS.size)

        assertEquals(2, com.example.data.SiteUnitCatalog.bedroomCountForUnit("M-A01-28"))
        assertEquals(2, com.example.data.SiteUnitCatalog.bedroomCountForUnit("MM-D20-11"))
        assertEquals(3, com.example.data.SiteUnitCatalog.bedroomCountForUnit("M-F27-24"))
        assertEquals(3, com.example.data.SiteUnitCatalog.bedroomCountForUnit("B08-17"))

        val dossiers = com.example.ui.components.TenantDossierAggregator.buildDossiers(
            keys = listOf(
                KeyRegisterEntity(
                    si = 1600,
                    dateOut = "2026-10-01",
                    timeOut = "09:00",
                    keyCardType = "1 Key",
                    flatUnitLocation = "M-A01-28",
                    issuedTo = "T-0065374",
                    issuedBy = "Charles",
                    purpose = "Move-In Handover",
                    qidOrNote = "",
                    dateIn = "",
                    timeIn = "",
                    returnedBy = "",
                    remarks = "",
                    status = KeyStatus.ISSUED_TO_TENANT
                )
            ),
            spareKeys = emptyList(),
            kahramaaAccounts = emptyList(),
            visitors = emptyList(),
            maintenanceRequests = emptyList(),
            sportsBookings = emptyList(),
            accessibilityRecords = com.example.data.SiteUnitCatalog.ACCESSIBILITY_RESIDENTS
        )

        // M-A01-28 has no uploaded tenant name -> stays blank, but gets A01 2-Bedroom tag
        val unnamedUnit = dossiers.first { it.flatUnitCode == "M-A01-28" }
        assertEquals("A01", unnamedUnit.buildingCode)
        assertEquals(2, unnamedUnit.bedroomCount)
        assertTrue(unnamedUnit.tenantNames.isEmpty())
        assertTrue(unnamedUnit.matchesQuery("2br"))
        assertFalse(unnamedUnit.matchesQuery("3br"))

        // M-B08-17 from MM-Site directory gets Md Mushfiqul Alam, 3BR, and masked phone/email
        val pwdUnit = dossiers.first { it.flatUnitCode == "M-B08-17" }
        assertEquals("B08", pwdUnit.buildingCode)
        assertEquals(3, pwdUnit.bedroomCount)
        assertEquals(listOf("Md Mushfiqul Alam"), pwdUnit.tenantNames)
        assertTrue(pwdUnit.contactEntries.any { it.fieldLabel == "phoneNumber" && it.value == "33523554" })
        assertTrue(pwdUnit.contactEntries.any { it.fieldLabel == "email" && it.value == "mmalam@qatarairways.com.qa" })
        assertTrue(pwdUnit.matchesQuery("disability"))
        assertTrue(pwdUnit.matchesQuery("3 bedroom"))
        assertTrue(pwdUnit.matchesQuery("33523554"))
    }
}
