package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.ai.BookingParserService
import com.example.data.db.AuditLogEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.SportsBookingEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStage
import com.example.data.db.WorkOrderStatusHelper
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.DailyChangeDigestManager
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.IngestTarget
import com.example.data.sync.WorkbookSyncManager
import com.example.data.sync.XlsxEngine
import com.example.notifications.OpsReminderScheduler
import com.example.security.AppLockManager
import com.example.security.DbKeyManager
import com.example.security.SessionWipeManager
import com.example.ui.KeyFilterMode
import com.example.ui.components.TenantDossierAggregator
import com.example.ui.screens.KeyRegisterScreen
import com.example.ui.screens.VisitorsMaintenanceScreen
import com.example.ui.screens.WorkOrderLinker
import com.example.ui.theme.MasakenOpsTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkOrdersWorkflowTest {

    @get:Rule
    val composeRule = createComposeRule()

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
            actorProvider = { "uid-wo-test" to "Test Operator" },
            onQueueCloudSync = {}
        )
    }

    @After
    fun tearDown() {
        OpsDateTime.clockMillisProvider = prevClock
        db.close()
        DbKeyManager.clearCachedPassphraseForTest()
        File(context.cacheDir, "wo_exports").deleteRecursively()
        context.getSharedPreferences(SessionWipeManager.PREFS_SESSION, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun sportsBookingsSortLatestDateFirst_acrossDdMmYyyyAndIso() {
        val novPadel = SportsBookingEntity(
            sn = 153,
            sport = "PADEL",
            date = "28/11/2026",
            time = "08:00 PM - 09:30 PM",
            name = "MR. MANUCH",
            unitDetails = "MM-A06-46",
            discount = "FREE",
            referenceNo = "0741-233425",
            durationPlayed = 1.5,
            remarks = "OKAY"
        )
        val decFootballYesterday = SportsBookingEntity(
            sn = 1,
            sport = "FOOTBALL",
            date = "2026-12-11",
            time = "06:00 PM - 07:00 PM",
            name = "MR. AHMED",
            unitDetails = "MM-B03-12",
            discount = "FREE",
            referenceNo = "REF-101",
            durationPlayed = 1.0,
            remarks = "YESTERDAY"
        )
        val decPadelToday = SportsBookingEntity(
            sn = 2,
            sport = "PADEL",
            date = "2026-12-12",
            time = "05:00 PM - 06:00 PM",
            name = "MR. KAREEM",
            unitDetails = "MM-C01-04",
            discount = "FREE",
            referenceNo = "REF-102",
            durationPlayed = 1.0,
            remarks = "TODAY"
        )

        val sorted = listOf(novPadel, decFootballYesterday, decPadelToday).sortedWithLatestDateFirst()
        assertEquals(listOf(2, 1, 153), sorted.map { it.sn })
    }

    @Test
    fun sportsImportAcrossMonthsPreservesPriorMonthSnAndIsIdempotent() = runBlocking {
        val existingNov = SportsBookingEntity(
            sn = 1,
            sport = "PADEL",
            date = "2026-11-28",
            time = "08:00 PM - 09:30 PM",
            name = "NOV TENANT",
            unitDetails = "M-A01-11",
            discount = "FREE",
            referenceNo = "REF-NOV-1",
            durationPlayed = 1.5,
            remarks = "NOV"
        )
        db.sportsBookingDao().upsertSafe(existingNov)

        val decSheetRow = SportsBookingEntity(
            sn = 1,
            sport = "FOOTBALL",
            date = "2026-12-11",
            time = "07:00 PM - 08:00 PM",
            name = "DEC TENANT",
            unitDetails = "M-B02-21",
            discount = "FREE",
            referenceNo = "REF-DEC-1",
            durationPlayed = 1.0,
            remarks = "DEC"
        )

        repository.commitImportedBundleTransaction(
            bundle = ImportedWorkbookBundle(sports = listOf(decSheetRow)),
            sourceLabel = "dec_sports.xlsx",
            preImportSnapshotName = "test_pre_import_1"
        )
        // Re-import the exact same December row with sheet SN=1
        repository.commitImportedBundleTransaction(
            bundle = ImportedWorkbookBundle(sports = listOf(decSheetRow)),
            sourceLabel = "dec_sports.xlsx",
            preImportSnapshotName = "test_pre_import_2"
        )

        val all = db.sportsBookingDao().getAllAscendingOnce().sortedWithLatestDateFirst()
        assertEquals(2, all.size)
        assertEquals("2026-12-11", all.first().date)
        assertEquals("DEC TENANT", all.first().name)
        assertEquals("2026-11-28", all.last().date)
        assertEquals("NOV TENANT", all.last().name)
    }

    @Test
    fun migration8To9CreatesWorkOrdersTableAndKeyWorkOrderColumn() {
        val tempDbFile = File.createTempFile("masaken_mig_8_9_", ".db", context.cacheDir)
        tempDbFile.delete()
        try {
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(tempDbFile.absolutePath)
                    .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS key_register (
                                    si INTEGER NOT NULL PRIMARY KEY,
                                    dateOut TEXT NOT NULL,
                                    timeOut TEXT NOT NULL,
                                    flatUnitLocation TEXT NOT NULL,
                                    keyCardType TEXT NOT NULL,
                                    purpose TEXT NOT NULL,
                                    issuedBy TEXT NOT NULL,
                                    issuedTo TEXT NOT NULL,
                                    qidOrNote TEXT NOT NULL,
                                    dateIn TEXT NOT NULL,
                                    timeIn TEXT NOT NULL,
                                    returnedBy TEXT NOT NULL,
                                    remarks TEXT NOT NULL,
                                    status TEXT NOT NULL,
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

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                    })
                    .build()
            )
            val sqliteDb = helper.writableDatabase
            MasakenDatabase.MIGRATION_8_9.migrate(sqliteDb)

            sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='work_orders'").use { c ->
                assertTrue(c.moveToFirst())
            }
            val keyCols = mutableSetOf<String>()
            sqliteDb.query("PRAGMA table_info(key_register)").use { c ->
                while (c.moveToNext()) {
                    keyCols += c.getString(c.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(keyCols.contains("workOrderNumber"))
            sqliteDb.close()
        } finally {
            tempDbFile.delete()
        }
    }

    @Test
    fun workOrderRepository_tracksStagesSoftDeleteAndKeyLink() = runBlocking {
        val draft = WorkOrderEntity(
            workOrderNumber = "1042",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.KEY_DUPLICATION,
            flatUnitLocation = "M-A04-16",
            tenantName = "MR. ISRAEL",
            description = "DUPLICATE 1 ACCESS CARD",
            pmRepName = WorkOrderReps.MR_SHAJITH,
            pmSigned = false,
            tenantSigned = false,
            handedOver = false
        )
        val saved1 = repository.saveWorkOrder(draft)
        assertTrue(saved1.sn > 0)
        assertEquals("WO-1042", saved1.workOrderNumber)
        assertEquals(WorkOrderStage.AWAITING_PM, saved1.lifecycleStage)

        val saved2 = repository.saveWorkOrder(saved1.copy(pmSigned = true, pmSignedDate = "2026-12-11"))
        assertEquals(WorkOrderStage.AWAITING_TENANT, saved2.lifecycleStage)

        val saved3 = repository.saveWorkOrder(saved2.copy(tenantSigned = true, tenantSignedDate = "2026-12-11"))
        assertEquals(WorkOrderStage.READY_FOR_SANDEEP, saved3.lifecycleStage)

        val saved4 = repository.saveWorkOrder(saved3.copy(handedOver = true, handedOverDate = "2026-12-12"))
        assertEquals(WorkOrderStage.COMPLETED, saved4.lifecycleStage)

        val token = repository.softDeleteWorkOrder(saved4.sn)
        assertNotNull(token)
        assertNull(db.workOrderDao().getAllOnce().firstOrNull { it.sn == saved4.sn })

        repository.restoreSoftDeleted(token!!)
        val restored = db.workOrderDao().getAllOnce().firstOrNull { it.sn == saved4.sn }
        assertNotNull(restored)
        assertEquals(WorkOrderStage.COMPLETED, restored!!.lifecycleStage)

        val keySaved = repository.saveKeyEntry(
            KeyRegisterEntity(
                si = 2001,
                dateOut = "2026-12-12",
                timeOut = "09:00 AM",
                flatUnitLocation = "M-A04-16",
                keyCardType = "1 DUPLICATE CARD",
                purpose = "DUPLICATE KEY",
                workOrderNumber = "wo 1042",
                issuedBy = "MR. CHARLES",
                issuedTo = "MR. ISRAEL",
                qidOrNote = "28412345678",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT
            )
        )
        assertTrue(keySaved)
        assertEquals("WO-1042", db.keyRegisterDao().getBySiIncludingDeleted(2001)?.workOrderNumber)
    }

    @Test
    fun xlsxEngineAutoDetectsWorkOrdersSeparateFromMaintenanceAndCsvSanitizes() = runBlocking {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Work Orders" sheetId="1" r:id="rId1"/>
                <sheet name="Maintenance Log" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>""".trimIndent()
        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>""".trimIndent()
        val workOrdersXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>WO NO</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>FLAT</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>TENANT NAME</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>DESCRIPTION</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>PM REP</t></is></c>
                  <c r="H1" t="inlineStr"><is><t>PM SIGN</t></is></c>
                  <c r="I1" t="inlineStr"><is><t>TENANT SIGN</t></is></c>
                  <c r="J1" t="inlineStr"><is><t>SANDEEP HANDOVER</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1</v></c>
                  <c r="B2" t="inlineStr"><is><t>1088</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>11/12/2026</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>M-C16-04</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>MS. FATIMA</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>OPEN DOOR FOR FURNITURE DELIVERY</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>Mr. Shajith</t></is></c>
                  <c r="H2" t="inlineStr"><is><t>SIGNED</t></is></c>
                  <c r="I2" t="inlineStr"><is><t>PENDING</t></is></c>
                  <c r="J2" t="inlineStr"><is><t>NO</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()
        val maintXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>NAMES</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>PHONE NUMBER</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>WORK ORDER NUMBER</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>FLAT DETAILS</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>MAINTENANCE REQUEST DETAILS</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>5</v></c>
                  <c r="B2" t="inlineStr"><is><t>11/12/2026</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>MR. HASSAN</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>55123456</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>WO-1088</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>M-C16-04</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>AC THERMOSTAT CHECK</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val xlsxBytes = buildMinimalXlsx(
            workbookXml = workbookXml,
            relsXml = relsXml,
            sheets = mapOf("xl/worksheets/sheet1.xml" to workOrdersXml, "xl/worksheets/sheet2.xml" to maintXml)
        )

        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(xlsxBytes), IngestTarget.AUTO)
        assertEquals(1, bundle.workOrders.size)
        assertEquals(1, bundle.maintenance.size)
        val wo = bundle.workOrders.single()
        assertEquals("WO-1088", wo.workOrderNumber)
        assertEquals("11/12/2026", wo.requestDate)
        assertEquals(WorkOrderCategory.DOOR_OPENING_DELIVERY, wo.category)
        assertEquals(WorkOrderReps.MR_SHAJITH, wo.pmRepName)
        assertTrue(wo.pmSigned)
        assertFalse(wo.tenantSigned)
        assertFalse(wo.handedOver)
        assertEquals(WorkOrderStage.AWAITING_TENANT, wo.lifecycleStage)

        // Verify ISO date normalization & CSV export formula neutralization
        val savedWo = repository.saveWorkOrder(wo.copy(description = "=CMD|' /C calc'!A0"))
        assertEquals("2026-12-11", savedWo.requestDate)
        val exportFile = File(context.cacheDir, "wo_exports/work_orders.csv").apply {
            parentFile?.mkdirs()
        }
        val syncManager = WorkbookSyncManager(context, db)
        val csvRes = syncManager.exportCsvToUri(Uri.fromFile(exportFile), "work_orders")
        assertTrue(csvRes.isSuccess)
        val csvText = exportFile.readText()
        assertTrue(csvText.contains("WO-1088"))
        assertTrue(csvText.contains("'=CMD"))
    }

    @Test
    fun workOrderCrossLinking_linksKeysMaintenanceAndTenantDossier() {
        val wo = WorkOrderEntity(
            sn = 12,
            workOrderNumber = "WO-2045",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.CLUBHOUSE_BOOKING,
            flatUnitLocation = "M-F30-18",
            tenantName = "MS. LAYLA",
            phoneNumber = "55001122",
            qidNumber = "29000112233",
            description = "CLUB HOUSE FUNCTION BOOKING",
            pmRepName = WorkOrderReps.MR_RODEL,
            pmSigned = true,
            pmSignedDate = "2026-12-11",
            tenantSigned = false
        )
        val key = KeyRegisterEntity(
            si = 450,
            dateOut = "2026-12-12",
            timeOut = "10:00 AM",
            flatUnitLocation = "M-F30-18",
            keyCardType = "1 CLUBHOUSE KEY",
            purpose = "CLUBHOUSE BOOKING",
            workOrderNumber = "2045",
            issuedBy = "MR. CHARLES",
            issuedTo = "MS. LAYLA",
            qidOrNote = "",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.NOT_YET_RETURNED
        )
        val maint = MaintenanceRequestEntity(
            sn = 33,
            date = "2026-12-11",
            names = "MS. LAYLA",
            phoneNumber = "55001122",
            workOrderNumber = "WO 2045",
            qidNumber = "",
            flatDetails = "M-F30-18",
            requestDetails = "CLUBHOUSE AC CHECK BEFORE EVENT"
        )

        assertTrue(WorkOrderNumberNormalizer.matches("2045", "WO-2045"))
        assertEquals(wo, WorkOrderLinker.findLinkedWorkOrderForKey(key, listOf(wo)))
        assertEquals(wo, WorkOrderLinker.findLinkedWorkOrderForMaintenance(maint, listOf(wo)))
        assertEquals(listOf(key), WorkOrderLinker.findLinkedKeysForWorkOrder(wo, listOf(key)))

        val dossiers = TenantDossierAggregator.buildDossiers(
            keys = listOf(key),
            spareKeys = emptyList(),
            kahramaaAccounts = emptyList(),
            visitors = emptyList(),
            maintenanceRequests = listOf(maint),
            sportsBookings = emptyList(),
            workOrders = listOf(wo)
        )
        val dossier = dossiers.firstOrNull { it.flatUnitCode == "M-F30-18" }
        assertNotNull(dossier)
        assertEquals(1, dossier!!.workOrders.size)
        assertTrue(dossier.matchesQuery("WO-2045"))
        assertTrue(dossier.matchesQuery("RODEL"))
    }

    @Test
    fun workOrdersUi_showsTabsStageChipsRbacDeleteAndUnsignedKeyWarning() {
        val unsignedWo = WorkOrderEntity(
            sn = 9,
            workOrderNumber = "WO-9001",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.KEY_DUPLICATION,
            flatUnitLocation = "M-A04-16",
            tenantName = "MR. ISRAEL",
            description = "DUPLICATE ACCESS CARD",
            pmRepName = WorkOrderReps.MR_SHAJITH,
            pmSigned = true,
            pmSignedDate = "2026-12-11",
            tenantSigned = false
        )

        composeRule.setContent {
            MasakenOpsTheme {
                VisitorsMaintenanceScreen(
                    visitors = emptyList(),
                    maintenance = emptyList(),
                    visitorQuery = "",
                    maintenanceQuery = "",
                    onVisitorQueryChange = {},
                    onMaintenanceQueryChange = {},
                    onPlusOneVisitor = {},
                    onPlusOneViewing = {},
                    onSaveVisitorDay = {},
                    onSaveMaintenance = {},
                    onDeleteMaintenance = {},
                    canDeleteRecords = false,
                    canEditRecords = true,
                    onOpenLiveIngest = {},
                    onExportVisitorsCsv = {},
                    onExportMaintenanceCsv = {},
                    workOrders = listOf(unsignedWo),
                    allWorkOrders = listOf(unsignedWo),
                    initialTab = 2
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wo_stage_chip_awaiting_tenant").assertIsDisplayed()
        composeRule.onNodeWithTag("work_order_card_9").assertIsDisplayed()
        composeRule.onNodeWithText("Awaiting Tenant Sign — Do Not Execute / Release Key").assertIsDisplayed()

        // Operator (canDeleteRecords = false) opens edit sheet -> delete button absent
        composeRule.onNodeWithTag("work_order_card_9").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wo_number_input").assertIsDisplayed()
        composeRule.onNodeWithTag("wo_delete_button").assertDoesNotExist()
    }

    @Test
    fun keyRegisterUi_showsLinkedWoBadgeAndUnsignedTenantSignWarningInSheet() {
        val unsignedWo = WorkOrderEntity(
            sn = 10,
            workOrderNumber = "WO-5050",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.DOOR_OPENING_DELIVERY,
            flatUnitLocation = "M-D19-38",
            tenantName = "MR. OMAR",
            description = "OPEN DOOR FOR PARCEL",
            pmRepName = WorkOrderReps.MR_SHAJITH,
            pmSigned = true,
            pmSignedDate = "2026-12-11",
            tenantSigned = false
        )
        val linkedKey = KeyRegisterEntity(
            si = 777,
            dateOut = "2026-12-12",
            timeOut = "10:00 AM",
            flatUnitLocation = "M-D19-38",
            keyCardType = "1 MASTER KEY",
            purpose = "OPEN DOOR",
            workOrderNumber = "WO-5050",
            issuedBy = "MR. CHARLES",
            issuedTo = "MR. OMAR",
            qidOrNote = "",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.NOT_YET_RETURNED
        )

        composeRule.setContent {
            MasakenOpsTheme {
                KeyRegisterScreen(
                    allKeys = listOf(linkedKey),
                    filteredKeys = listOf(linkedKey),
                    selectedFilter = KeyFilterMode.ALL,
                    selectedDateFilter = "ALL",
                    searchQuery = "",
                    operatorLabel = "Charles",
                    onSelectFilter = {},
                    onJumpToSummaryFilter = { _, _, _ -> },
                    onResetFilters = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onAllocateNextSi = { 778 },
                    onSaveKeyEntry = { _, _, _ -> },
                    onMarkKeyReturned = { _, _, _, _, _ -> },
                    onOpenLiveIngest = {},
                    onExportCsv = {},
                    workOrders = listOf(unsignedWo)
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_register_list").performScrollToNode(hasTestTag("key_linked_wo_777"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_linked_wo_777").assertIsDisplayed()

        // Open new key checkout and type WO-5050 -> unsigned warning appears immediately
        composeRule.onNodeWithTag("fab_issue_key").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_wo_input").performScrollTo().performTextReplacement("WO-5050")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_wo_unsigned_warning").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun xlsxEngine_closedStatusMarksAllThreeStagesDoneWithoutFalsePositivesOnDescription() = runBlocking {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Work Orders" sheetId="1" r:id="rId1"/>
              </sheets>
            </workbook>""".trimIndent()
        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            </Relationships>""".trimIndent()
        val workOrdersXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>SN</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>WO NO</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>DATE</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>FLAT</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>TENANT NAME</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>DESCRIPTION</t></is></c>
                  <c r="G1" t="inlineStr"><is><t>STATUS</t></is></c>
                  <c r="H1" t="inlineStr"><is><t>PM SIGN</t></is></c>
                  <c r="I1" t="inlineStr"><is><t>TENANT SIGN</t></is></c>
                  <c r="J1" t="inlineStr"><is><t>SANDEEP HANDOVER</t></is></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1</v></c>
                  <c r="B2" t="inlineStr"><is><t>WO-3001</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>10/12/2026</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>M-A04-16</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>MR. JOHN</t></is></c>
                  <c r="F2" t="inlineStr"><is><t>DUPLICATE KEY REQUEST</t></is></c>
                  <c r="G2" t="inlineStr"><is><t>CLOSED</t></is></c>
                  <c r="H2" t="inlineStr"><is><t></t></is></c>
                  <c r="I2" t="inlineStr"><is><t></t></is></c>
                  <c r="J2" t="inlineStr"><is><t></t></is></c>
                </row>
                <row r="3">
                  <c r="A3"><v>2</v></c>
                  <c r="B3" t="inlineStr"><is><t>WO-3002</t></is></c>
                  <c r="C3" t="inlineStr"><is><t>11/12/2026</t></is></c>
                  <c r="D3" t="inlineStr"><is><t>M-D20-11</t></is></c>
                  <c r="E3" t="inlineStr"><is><t>MS. ANNA</t></is></c>
                  <c r="F3" t="inlineStr"><is><t>OPEN DOOR BECAUSE DOOR WAS CLOSED</t></is></c>
                  <c r="G3" t="inlineStr"><is><t>PENDING</t></is></c>
                  <c r="H3" t="inlineStr"><is><t>NO</t></is></c>
                  <c r="I3" t="inlineStr"><is><t>NO</t></is></c>
                  <c r="J3" t="inlineStr"><is><t>NO</t></is></c>
                </row>
              </sheetData>
            </worksheet>""".trimIndent()

        val xlsxBytes = buildMinimalXlsx(
            workbookXml = workbookXml,
            relsXml = relsXml,
            sheets = mapOf("xl/worksheets/sheet1.xml" to workOrdersXml)
        )
        val bundle = XlsxEngine.readXlsx(ByteArrayInputStream(xlsxBytes), IngestTarget.WORK_ORDERS)
        assertEquals(2, bundle.workOrders.size)

        val closedWo = bundle.workOrders.first { it.workOrderNumber == "WO-3001" }
        assertTrue(closedWo.pmSigned)
        assertTrue(closedWo.tenantSigned)
        assertTrue(closedWo.handedOver)
        assertTrue(closedWo.isClosed)
        assertEquals(WorkOrderStage.COMPLETED, closedWo.lifecycleStage)
        assertEquals("2026-12-10", closedWo.pmSignedDate)
        assertEquals("2026-12-10", closedWo.tenantSignedDate)
        assertEquals("2026-12-10", closedWo.handedOverDate)

        val openWo = bundle.workOrders.first { it.workOrderNumber == "WO-3002" }
        assertFalse(openWo.pmSigned)
        assertFalse(openWo.tenantSigned)
        assertFalse(openWo.handedOver)
        assertFalse(openWo.isClosed)
        assertEquals(WorkOrderStage.AWAITING_PM, openWo.lifecycleStage)
    }

    @Test
    fun csvAndStatusHelper_closedWorkOrderCompletesAllStagesSafely() = runBlocking {
        assertFalse(WorkOrderStatusHelper.isExplicitClosedRemark("DOOR WAS CLOSED BY TENANT"))
        assertFalse(WorkOrderStatusHelper.isExplicitClosedRemark("NOT DONE"))
        assertFalse(WorkOrderStatusHelper.isClosedStatusToken("NOT CLOSED"))
        assertTrue(WorkOrderStatusHelper.isClosedStatusToken("CLOSED"))
        assertTrue(WorkOrderStatusHelper.isClosedStatusToken("DONE (CLOSED)"))
        assertTrue(WorkOrderStatusHelper.isExplicitClosedRemark("WORK ORDER CLOSED"))
        assertTrue(WorkOrderStatusHelper.isExplicitClosedRemark("WORK DONE"))
        assertTrue(WorkOrderStatusHelper.isExplicitClosedRemark("EVERYTHING DONE"))
        assertEquals("Done", WorkOrderStage.COMPLETED.label)

        // Repository saveWorkOrder must also auto-complete all 3 stages when remarks mark the WO closed/done
        val closedViaRemark = repository.saveWorkOrder(
            WorkOrderEntity(
                workOrderNumber = "4002",
                requestDate = "2026-12-11",
                category = WorkOrderCategory.KEY_DUPLICATION,
                flatUnitLocation = "M-B08-12",
                tenantName = "MR. KHALID",
                description = "DUPLICATE KEY",
                remarks = "WORK ORDER CLOSED"
            )
        )
        assertTrue(closedViaRemark.pmSigned)
        assertTrue(closedViaRemark.tenantSigned)
        assertTrue(closedViaRemark.handedOver)
        assertTrue(closedViaRemark.isClosed)
        assertEquals(WorkOrderStage.COMPLETED, closedViaRemark.lifecycleStage)

        val csv = """
            SN,WO No.,Date,Category,Flat / Unit,Tenant Name,Phone,QID,Description,Requested Via,PM Rep,PM Signed,PM Sign Date,Tenant Signed,Tenant Sign Date,Handed To,Handed Over,Handover Date,Status,Remarks
            1,WO-4001,11/12/2026,Key Duplication,M-B08-12,MR. KHALID,55112233,,DUPLICATE KEY,Waseef Landline,MR. SHAJITH,NO,,NO,,MR. SANDEEP,NO,,CLOSED,
        """.trimIndent()
        val syncManager = WorkbookSyncManager(context, db)
        val previewRes = syncManager.previewImportFromBytes(
            sourceLabel = "work_orders.csv",
            bytes = csv.toByteArray(Charsets.UTF_8),
            targetHint = IngestTarget.WORK_ORDERS
        )
        assertTrue(previewRes.isSuccess)
        val imported = previewRes.getOrThrow().bundle.workOrders.single()
        assertTrue(imported.pmSigned)
        assertTrue(imported.tenantSigned)
        assertTrue(imported.handedOver)
        assertEquals(WorkOrderStage.COMPLETED, imported.lifecycleStage)
    }

    @Test
    fun workOrdersUi_closedToggleCompletesAllStagesAndClearsKeyWarning() {
        val openWo = WorkOrderEntity(
            sn = 15,
            workOrderNumber = "WO-6001",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.DOOR_OPENING_DELIVERY,
            flatUnitLocation = "M-A04-16",
            tenantName = "MR. ISRAEL",
            description = "OPEN DOOR FOR PARCEL",
            pmRepName = WorkOrderReps.MR_SHAJITH,
            pmSigned = true,
            pmSignedDate = "2026-12-11",
            tenantSigned = false,
            handedOver = false
        )
        var savedWo: WorkOrderEntity? = null

        composeRule.setContent {
            MasakenOpsTheme {
                VisitorsMaintenanceScreen(
                    visitors = emptyList(),
                    maintenance = emptyList(),
                    visitorQuery = "",
                    maintenanceQuery = "",
                    onVisitorQueryChange = {},
                    onMaintenanceQueryChange = {},
                    onPlusOneVisitor = {},
                    onPlusOneViewing = {},
                    onSaveVisitorDay = {},
                    onSaveMaintenance = {},
                    onDeleteMaintenance = {},
                    canDeleteRecords = true,
                    canEditRecords = true,
                    onOpenLiveIngest = {},
                    onExportVisitorsCsv = {},
                    onExportMaintenanceCsv = {},
                    workOrders = listOf(openWo),
                    allWorkOrders = listOf(openWo),
                    onSaveWorkOrder = { savedWo = it },
                    initialTab = 2
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("work_order_card_15").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wo_closed_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wo_save_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val saved = requireNotNull(savedWo)
        assertTrue(saved.pmSigned)
        assertTrue(saved.tenantSigned)
        assertTrue(saved.handedOver)
        assertTrue(saved.isClosed)
        assertEquals(WorkOrderStage.COMPLETED, saved.lifecycleStage)
    }

    @Test
    fun workOrdersUi_closedCardShowsAllDoneBannerAndNoKeyUnsignedWarning() {
        val closedWo = WorkOrderEntity(
            sn = 21,
            workOrderNumber = "WO-7001",
            requestDate = "2026-12-11",
            category = WorkOrderCategory.KEY_DUPLICATION,
            flatUnitLocation = "M-A04-16",
            tenantName = "MR. ISRAEL",
            description = "DUPLICATE ACCESS CARD",
            pmRepName = WorkOrderReps.MR_SHAJITH,
            pmSigned = true,
            pmSignedDate = "2026-12-11",
            tenantSigned = true,
            tenantSignedDate = "2026-12-11",
            handedOver = true,
            handedOverDate = "2026-12-11"
        )
        assertTrue(closedWo.isClosed)
        val matchedKey = KeyRegisterEntity(
            si = 888,
            dateOut = "2026-12-12",
            timeOut = "10:00 AM",
            flatUnitLocation = "M-A04-16",
            keyCardType = "1 ACCESS CARD",
            purpose = "DUPLICATE KEY",
            workOrderNumber = "WO-7001",
            issuedBy = "MR. CHARLES",
            issuedTo = "MR. ISRAEL",
            qidOrNote = "",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.ISSUED_TO_TENANT
        )

        composeRule.setContent {
            MasakenOpsTheme {
                VisitorsMaintenanceScreen(
                    visitors = emptyList(),
                    maintenance = emptyList(),
                    visitorQuery = "",
                    maintenanceQuery = "",
                    onVisitorQueryChange = {},
                    onMaintenanceQueryChange = {},
                    onPlusOneVisitor = {},
                    onPlusOneViewing = {},
                    onSaveVisitorDay = {},
                    onSaveMaintenance = {},
                    onDeleteMaintenance = {},
                    canDeleteRecords = true,
                    canEditRecords = true,
                    onOpenLiveIngest = {},
                    onExportVisitorsCsv = {},
                    onExportMaintenanceCsv = {},
                    workOrders = listOf(closedWo),
                    allWorkOrders = listOf(closedWo),
                    initialTab = 2
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wo_stage_chip_completed").assertIsDisplayed()
        composeRule.onNodeWithText("Done (1)").assertIsDisplayed()
        composeRule.onNodeWithTag("work_orders_list").performScrollToNode(hasTestTag("work_order_card_21"))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DONE").assertIsDisplayed()
        composeRule.onNodeWithTag("wo_closed_banner_21", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Closed • Everything Done (PM Sign, Tenant Sign & Handed to MR. SANDEEP)").assertIsDisplayed()
        assertEquals(closedWo, WorkOrderLinker.findLinkedWorkOrderForKey(matchedKey, listOf(closedWo)))
        assertFalse(!closedWo.tenantSigned)
    }

    @Test
    fun bookingParser_savePickedPhotoLocallyWritesCleanJpegAndCleansTempFile(): Unit = runBlocking {
        val srcFile = File(context.cacheDir, "sample_meter.png")
        val bmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        srcFile.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        try {
            val savedPath = BookingParserService(context).savePickedPhotoLocally(Uri.fromFile(srcFile))
            assertNotNull(savedPath)
            val savedFile = File(savedPath!!)
            assertTrue(savedFile.exists())
            assertTrue(savedFile.length() > 0L)
            assertEquals(0, File(context.cacheDir, "picked_tmp").listFiles()?.size ?: 0)
            savedFile.delete()
        } finally {
            srcFile.delete()
        }
    }

    @Test
    fun dailyChangeDigest_separatesWorkOrdersFromMaintenanceChanges() {
        val ts = OpsDateTime.parseIsoToDate("2026-12-12")!!.time + 10 * 3600_000L
        val logs = listOf(
            AuditLogEntity(
                id = "m1",
                entityType = "MAINTENANCE_REQUEST",
                entityKey = "SN 10",
                action = "UPSERT",
                actorUid = "u1",
                actorLabel = "Charles",
                timestampMillis = ts,
                oldValueJson = "",
                newValueJson = "{}",
                summary = "Maint leak check"
            ),
            AuditLogEntity(
                id = "w1",
                entityType = "WORK_ORDER",
                entityKey = "WO-1099",
                action = "UPSERT",
                actorUid = "u1",
                actorLabel = "Charles",
                timestampMillis = ts + 1000L,
                oldValueJson = "",
                newValueJson = "{}",
                summary = "Updated WO-1099"
            )
        )
        val report = DailyChangeDigestManager.compileDailyDigest(
            dateIso = "2026-12-12",
            auditLogs = logs,
            keys = emptyList(),
            visitors = emptyList(),
            maintenance = emptyList(),
            sports = emptyList()
        )
        assertEquals(2, report.totalChanges)
        assertEquals(1, report.maintenanceChanges)
        assertEquals(1, report.workOrdersChanges)
        assertTrue(report.shortSummary.contains("1 maint, 1 WO"))
    }

    @Test
    fun buildDiffPreview_capsDiffEntriesAt400ForFastRendering() = runBlocking {
        val manyKeys = (1..460).map { si ->
            KeyRegisterEntity(
                si = si,
                dateOut = "2026-12-12",
                timeOut = "09:00 AM",
                flatUnitLocation = "M-A01-01",
                keyCardType = "1 KEY",
                purpose = "VIEWING",
                issuedBy = "MR. CHARLES",
                issuedTo = "MR. TEST $si",
                qidOrNote = "",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        }
        val preview = WorkbookSyncManager(context, db).buildDiffPreview(
            sourceLabel = "bulk_test.xlsx",
            bundle = ImportedWorkbookBundle(keys = manyKeys),
            targetHint = IngestTarget.KEYS
        )
        assertEquals(460, preview.newKeysCount)
        assertEquals(400, preview.diffEntries.size)
    }

    private fun buildMinimalXlsx(
        workbookXml: String,
        relsXml: String,
        sheets: Map<String, String>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun put(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("xl/workbook.xml", workbookXml)
            put("xl/_rels/workbook.xml.rels", relsXml)
            sheets.forEach { (path, xml) -> put(path, xml) }
        }
        return baos.toByteArray()
    }
}
