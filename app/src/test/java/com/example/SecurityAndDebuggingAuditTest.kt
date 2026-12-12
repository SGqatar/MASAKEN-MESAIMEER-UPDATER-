package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.OperationsRepository
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.db.KahramaaMovementType
import com.example.data.db.MasakenDatabase
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReminderType
import com.example.data.sync.BackupRestoreManager
import com.example.data.sync.DocxTemplateLogoExtractor
import com.example.data.sync.KahramaaPdfGenerator
import com.example.data.sync.KahramaaPdfInput
import com.example.data.sync.LocalFolderArchiveManager
import com.example.data.sync.WorkbookSyncManager
import com.example.notifications.OpsReminderScheduler
import com.example.security.AppLockManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [TestShadowPdfDocument::class])
class SecurityAndDebuggingAuditTest {

    private lateinit var context: Context
    private lateinit var db: MasakenDatabase
    private lateinit var repository: OperationsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppLockManager.clearInMemoryStateForTest()
        context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, MasakenDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = OperationsRepository(
            db = db,
            scheduler = OpsReminderScheduler(context),
            actorProvider = { "uid-audit" to "Audit Operator" },
            onQueueCloudSync = {}
        )
    }

    @After
    fun tearDown() {
        AppLockManager.clearInMemoryStateForTest()
        context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE).edit().clear().commit()
        db.close()
    }

    @Test
    fun csvSanitizerNeutralizesFormulaTriggersWhilePreservingNumbers() {
        assertEquals("'=cmd|' /C calc'!A0", WorkbookSyncManager.sanitizeCsvCell("=cmd|' /C calc'!A0"))
        assertEquals("'+1+1", WorkbookSyncManager.sanitizeCsvCell("+1+1"))
        assertEquals("'-2+3", WorkbookSyncManager.sanitizeCsvCell("-2+3"))
        assertEquals("'@SUM(A1:A2)", WorkbookSyncManager.sanitizeCsvCell("@SUM(A1:A2)"))
        assertEquals("'\t=HYPERLINK(\"http://evil\")", WorkbookSyncManager.sanitizeCsvCell("\t=HYPERLINK(\"http://evil\")"))
        assertEquals("'  =1+1", WorkbookSyncManager.sanitizeCsvCell("  =1+1"))
        assertEquals("Regular maintenance note", WorkbookSyncManager.sanitizeCsvCell("Regular maintenance note"))
        assertEquals("-1", WorkbookSyncManager.sanitizeCsvCell(-1))
        assertEquals("1690", WorkbookSyncManager.sanitizeCsvCell(1690))
    }

    @Test
    fun appLockPersistsAcrossProcessRestartUntilUnlocked() {
        AppLockManager.resetOnSignOut(context)
        assertFalse(AppLockManager.isLocked.value)

        // Operator taps Lock manually
        AppLockManager.lockNow(context)
        assertTrue(AppLockManager.isLocked.value)

        // Simulate process death & restart by clearing in-memory state
        AppLockManager.clearInMemoryStateForTest()
        assertFalse(AppLockManager.isLocked.value)

        // Re-initializing prefs on startup must immediately re-engage the lock
        AppLockManager.prewarm(context)
        assertTrue(AppLockManager.isLocked.value)

        // Foregrounding while locked must stay locked
        AppLockManager.clearInMemoryStateForTest()
        AppLockManager.onAppForegrounded(context, isSignedIn = true)
        assertTrue(AppLockManager.isLocked.value)

        // Only explicit unlock clears persisted lock
        AppLockManager.markUnlocked(context)
        assertFalse(AppLockManager.isLocked.value)
        AppLockManager.clearInMemoryStateForTest()
        AppLockManager.prewarm(context)
        assertFalse(AppLockManager.isLocked.value)
    }

    @Test
    fun kahramaaPdfFooterDisplaysTwoPagesAndIgnoresOutsidePhotoPaths() = runBlocking {
        assertEquals("1 | 2", KahramaaPdfGenerator.formatFooterPageLabel(1, 2))
        assertEquals("2 | 2", KahramaaPdfGenerator.formatFooterPageLabel(2, 2))

        val outsidePhoto = File(context.cacheDir.parentFile, "outside_meter.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        }
        try {
            val generator = KahramaaPdfGenerator(context, DocxTemplateLogoExtractor(context))
            val pdfBytes = generator.generatePdfBytes(
                KahramaaPdfInput(
                    unitCode = "M-D20-11",
                    movementType = KahramaaMovementType.MOVE_OUT,
                    readingDateOrdinal = "11th-DECEMBER-2026",
                    electricMeterNumber = "1046462",
                    electricReadingKwh = "00086091",
                    waterMeterNumber = "967285",
                    waterReadingM3 = "00547.737",
                    representativeName = "MR. CHARLES",
                    electricPhotoPath = outsidePhoto.absolutePath,
                    waterPhotoPath = "/etc/passwd"
                )
            )
            assertTrue(pdfBytes.toString(Charsets.ISO_8859_1).contains("Pages:2"))
        } finally {
            outsidePhoto.delete()
        }
    }

    @Test
    fun driveWebUrlAndEmailChooserEnforceSafeSchemesAndFileProviderAuthority() {
        assertTrue(GoogleWorkspaceService.isSafeDriveWebUrl("https://drive.google.com/file/d/1AbC/view"))
        assertTrue(GoogleWorkspaceService.isSafeDriveWebUrl("https://docs.google.com/spreadsheets/d/1AbC/edit"))
        assertFalse(GoogleWorkspaceService.isSafeDriveWebUrl("http://drive.google.com/file/d/1AbC/view"))
        assertFalse(GoogleWorkspaceService.isSafeDriveWebUrl("javascript:alert(1)"))
        assertFalse(GoogleWorkspaceService.isSafeDriveWebUrl("https://evil.example.com/drive.google.com"))
        assertFalse(GoogleWorkspaceService.isSafeDriveWebUrl("https://user:pass@drive.google.com/file/d/1AbC"))

        val svc = GoogleWorkspaceService()
        val invalidUri = Uri.parse("file:///etc/passwd")
        assertFalse(
            svc.launchShareEmailChooser(
                context = context,
                toAddresses = listOf("ops@example.com"),
                ccAddresses = emptyList(),
                subject = "Test",
                plainBody = "Body",
                attachmentUris = listOf(invalidUri)
            )
        )
        val foreignProviderUri = Uri.parse("content://com.other.app.fileprovider/exports/secret.xlsx")
        assertFalse(
            svc.launchShareEmailChooser(
                context = context,
                toAddresses = listOf("ops@example.com"),
                ccAddresses = emptyList(),
                subject = "Test",
                plainBody = "Body",
                attachmentUris = listOf(foreignProviderUri)
            )
        )
        val validProviderUri = Uri.parse("content://${context.packageName}.fileprovider/exports/report.pdf")
        assertFalse(
            svc.launchShareEmailChooser(
                context = context,
                toAddresses = listOf("bad-email\r\nBcc:evil@x.com"),
                ccAddresses = emptyList(),
                subject = "Test",
                plainBody = "Body",
                attachmentUris = listOf(validProviderUri)
            )
        )
    }

    @Test
    fun backupRestoreAndArchiveRejectPathsOutsideAppStorage() = runBlocking {
        val outsideJson = File(context.cacheDir.parentFile, "outside_backup.json").apply {
            writeText("{}")
        }
        try {
            assertFalse(LocalFolderArchiveManager.isWithinAppStorage(context, outsideJson))
            val backupMgr = BackupRestoreManager(context, db)
            assertNull(backupMgr.getShareUri(outsideJson))
            val restoreRes = backupMgr.restoreFromJsonFile(outsideJson, repository)
            assertTrue(restoreRes.isFailure)
        } finally {
            outsideJson.delete()
        }
    }

    @Test
    fun deletedReminderIsNotScheduledInAlarmManager() {
        val scheduler = OpsReminderScheduler(context)
        val shadowAlarm = Shadows.shadowOf(context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager)
        val deletedReminder = OpsReminderEntity(
            id = "rem_deleted_test",
            type = ReminderType.KEY_NEXT_DAY,
            title = "Deleted Reminder",
            message = "Should not fire",
            scheduledAtMillis = System.currentTimeMillis() + 60_000L,
            isDone = false,
            isDeleted = true
        )
        scheduler.scheduleReminder(deletedReminder)
        assertTrue(shadowAlarm.scheduledAlarms.isEmpty())
    }
}
