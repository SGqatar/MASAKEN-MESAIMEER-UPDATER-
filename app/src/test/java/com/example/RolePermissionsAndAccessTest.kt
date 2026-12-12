package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.DriveMasterConfig
import com.example.data.cloud.OpsAuthPolicy
import com.example.data.cloud.RealtimeDbMirrorService
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.SportsBookingEntity
import com.example.data.sync.BackupRecordInfo
import com.example.ui.AiVisionUiState
import com.example.ui.DriveSyncUiState
import com.example.ui.KeyFilterMode
import com.example.ui.SportFilter
import com.example.ui.components.BackupRestoreSheet
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.KeyRegisterScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SportsBookingScreen
import com.example.ui.theme.MasakenOpsTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RolePermissionsAndAccessTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rolePoliciesEnforceOwnerOperatorAndViewerBoundaries() {
        assertTrue(OpsAuthPolicy.isOwnerAdminEmail("mukuriac1@gmail.com"))
        assertTrue(OpsAuthPolicy.isOwnerAdminEmail("charlesmacharia9999@gmail.com"))
        assertFalse(OpsAuthPolicy.isOwnerAdminEmail("operator@gmail.com"))
        assertFalse(OpsAuthPolicy.isOwnerAdminEmail("viewer@gmail.com"))

        assertTrue(RealtimeDbMirrorService.isRoleAllowedToPush("admin"))
        assertTrue(RealtimeDbMirrorService.isRoleAllowedToPush("operator"))
        assertFalse(RealtimeDbMirrorService.isRoleAllowedToPush("viewer"))
        assertFalse(RealtimeDbMirrorService.isRoleAllowedToPush("revoked"))
        assertFalse(RealtimeDbMirrorService.isRoleAllowedToPush(""))
    }

    @Test
    fun keyRegisterScreen_hidesEditFabForViewer_andShowsForOperator() {
        val sampleKey = KeyRegisterEntity(
            si = 101,
            dateOut = "2026-12-01",
            timeOut = "09:00",
            flatUnitLocation = "M-A01-01",
            keyCardType = "1 Key",
            purpose = "Inspection",
            issuedBy = "Charles",
            issuedTo = "Ali",
            qidOrNote = "",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.NOT_YET_RETURNED
        )

        var viewerEditMode by mutableStateOf(false)
        composeRule.setContent {
            MasakenOpsTheme {
                KeyRegisterScreen(
                    allKeys = listOf(sampleKey),
                    filteredKeys = listOf(sampleKey),
                    selectedFilter = KeyFilterMode.ALL,
                    selectedDateFilter = "",
                    searchQuery = "",
                    operatorLabel = if (viewerEditMode) "Operator User" else "Viewer User",
                    onSelectFilter = {},
                    onJumpToSummaryFilter = { _, _, _ -> },
                    onResetFilters = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onAllocateNextSi = { 102 },
                    onSaveKeyEntry = { _, _, _ -> },
                    onMarkKeyReturned = { _, _, _, _, _ -> },
                    canDeleteRecords = false,
                    canEditRecords = viewerEditMode,
                    onOpenLiveIngest = {},
                    onExportCsv = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("VIEW-ONLY").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_issue_key").assertDoesNotExist()

        viewerEditMode = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fab_issue_key").assertIsDisplayed()
        composeRule.onNodeWithText("VIEW-ONLY").assertDoesNotExist()
    }

    @Test
    fun sportsBookingScreen_enforcesViewerReadOnly() {
        val sampleBooking = SportsBookingEntity(
            sn = 1,
            sport = "PADEL",
            date = "2026-12-01",
            time = "18:00 - 19:00",
            name = "Tariq",
            unitDetails = "M-A01-01",
            discount = "FREE",
            referenceNo = "PD-1",
            durationPlayed = 1.0,
            remarks = ""
        )

        composeRule.setContent {
            MasakenOpsTheme {
                SportsBookingScreen(
                    allBookings = listOf(sampleBooking),
                    filteredBookings = listOf(sampleBooking),
                    selectedFilter = SportFilter.ALL,
                    selectedDateFilter = "",
                    searchQuery = "",
                    aiVisionState = AiVisionUiState.Idle,
                    onSelectFilter = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onParseTextOffline = { _, _ -> throw UnsupportedOperationException() },
                    onSavePickedPhoto = { null },
                    onExtractWithGeminiVision = { _, _ -> },
                    onResetAiVision = {},
                    onSaveBooking = {},
                    onDeleteBooking = {},
                    canDeleteRecords = false,
                    canEditRecords = false,
                    onOpenLiveIngest = {},
                    onExportCsv = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("VIEW-ONLY").assertIsDisplayed()
        composeRule.onNodeWithTag("add_booking_fab").assertDoesNotExist()
        composeRule.onNodeWithTag("open_quick_parser_button").assertDoesNotExist()
        composeRule.onNodeWithTag("ingest_sports_xlsx_button").assertDoesNotExist()
    }

    @Test
    fun reportsSyncTab_scopesToolsByViewerOperatorAndOwnerAdmin() {
        // 1. Viewer
        composeRule.setContent {
            MasakenOpsTheme {
                ReportsScreen(
                    keys = emptyList(),
                    visitors = emptyList(),
                    maintenance = emptyList(),
                    sports = emptyList(),
                    inspectionDrafts = emptyList(),
                    inspectionReports = emptyList(),
                    reportDispatches = emptyList(),
                    localArchives = emptyList(),
                    isAnalyzingInspection = false,
                    isGeneratingReport = false,
                    pendingEmailDraft = null,
                    operatorLabel = "Viewer Staff",
                    workspaceRole = "viewer",
                    cloudSyncState = CloudSyncState.Synced("uid-v", 1_000L),
                    driveSyncUiState = DriveSyncUiState.UpToDate(
                        DriveMasterConfig(
                            folderId = "folder_1",
                            folderName = "Masaken Mesaimeer Ops",
                            masterFileId = "file_master_1",
                            masterFileName = "ORIGINAL WSF-PMD-F-07 TEMPLATE.xlsx",
                            webViewLink = "https://drive.google.com/file/d/file_master_1/view",
                            headRevisionId = "rev_1",
                            uploaderEmail = "charlesmacharia9999@gmail.com"
                        )
                    ),
                    driveMasterConfig = DriveMasterConfig(
                        folderId = "folder_1",
                        folderName = "Masaken Mesaimeer Ops",
                        masterFileId = "file_master_1",
                        masterFileName = "ORIGINAL WSF-PMD-F-07 TEMPLATE.xlsx",
                        webViewLink = "https://drive.google.com/file/d/file_master_1/view",
                        headRevisionId = "rev_1",
                        uploaderEmail = "charlesmacharia9999@gmail.com"
                    ),
                    lastPreImportSnapshotPath = "/tmp/snap.json",
                    canDeleteRecords = false,
                    canEditRecords = false,
                    isOwnerAdmin = false,
                    onAddInspectionPhotos = { _, _ -> },
                    onAddManualInspectionRow = { _, _, _, _ -> },
                    onUpdateInspectionDraft = {},
                    onRemoveInspectionDraft = {},
                    onClearInspectionDrafts = {},
                    onAnalyzeInspectionPhotos = { _, _ -> },
                    onGenerateInspectionXlsx = { _, _, _, _ -> },
                    onPrepareWeeklyReport = { _, _, _, _, _ -> },
                    onPrepareMonthlyReport = { _, _ -> },
                    onOpenBacklogXlsx = {},
                    onOpenArchiveEmailComposer = {},
                    onSendDraftViaGmailApi = { _, _, _, _, _, _, _ -> },
                    onDispatchViaMailApp = { _, _, _, _, _ -> },
                    onUploadDraftToDriveOnly = { _, _ -> },
                    onDismissEmailDraft = {},
                    onBackupPhoneAndDrive = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reports_tab_sync").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("open_backups_sheet_button").assertIsDisplayed()
        composeRule.onNodeWithTag("open_audit_log_sheet_button").assertIsDisplayed()
        composeRule.onNodeWithTag("lock_app_button").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_phone_and_drive_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reports_rollback_import_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reports_admin_access_button").assertDoesNotExist()
        composeRule.onNodeWithTag("rtdb_url_button").assertDoesNotExist()
        composeRule.onNodeWithTag("drive_master_sync_card").assertDoesNotExist()
    }

    @Test
    fun reportsSyncTab_operatorCannotSeeAdminOrRollback_whileOwnerCan() {
        val sampleMasterConfig = DriveMasterConfig(
            folderId = "folder_1",
            folderName = "Masaken Mesaimeer Ops",
            masterFileId = "file_master_1",
            masterFileName = "ORIGINAL WSF-PMD-F-07 TEMPLATE.xlsx",
            webViewLink = "https://drive.google.com/file/d/file_master_1/view",
            headRevisionId = "rev_1",
            uploaderEmail = "charlesmacharia9999@gmail.com",
            lastUpdatedByEmail = "charlesmacharia9999@gmail.com"
        )
        var isOwner by mutableStateOf(false)
        composeRule.setContent {
            MasakenOpsTheme {
                ReportsScreen(
                    keys = emptyList(),
                    visitors = emptyList(),
                    maintenance = emptyList(),
                    sports = emptyList(),
                    inspectionDrafts = emptyList(),
                    inspectionReports = emptyList(),
                    reportDispatches = emptyList(),
                    localArchives = emptyList(),
                    isAnalyzingInspection = false,
                    isGeneratingReport = false,
                    pendingEmailDraft = null,
                    operatorLabel = if (isOwner) "Charles Owner" else "Operator Staff",
                    operatorEmail = if (isOwner) "charlesmacharia9999@gmail.com" else "operator@gmail.com",
                    workspaceRole = if (isOwner) "admin" else "operator",
                    cloudSyncState = CloudSyncState.Synced(if (isOwner) "uid-a" else "uid-o", 1_000L),
                    driveSyncUiState = DriveSyncUiState.UpToDate(sampleMasterConfig),
                    driveMasterConfig = sampleMasterConfig,
                    lastPreImportSnapshotPath = "/tmp/snap.json",
                    canDeleteRecords = isOwner,
                    canEditRecords = true,
                    isOwnerAdmin = isOwner,
                    onAddInspectionPhotos = { _, _ -> },
                    onAddManualInspectionRow = { _, _, _, _ -> },
                    onUpdateInspectionDraft = {},
                    onRemoveInspectionDraft = {},
                    onClearInspectionDrafts = {},
                    onAnalyzeInspectionPhotos = { _, _ -> },
                    onGenerateInspectionXlsx = { _, _, _, _ -> },
                    onPrepareWeeklyReport = { _, _, _, _, _ -> },
                    onPrepareMonthlyReport = { _, _ -> },
                    onOpenBacklogXlsx = {},
                    onOpenArchiveEmailComposer = {},
                    onSendDraftViaGmailApi = { _, _, _, _, _, _, _ -> },
                    onDispatchViaMailApp = { _, _, _, _, _ -> },
                    onUploadDraftToDriveOnly = { _, _ -> },
                    onDismissEmailDraft = {},
                    onBackupPhoneAndDrive = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reports_tab_sync").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drive_master_sync_card").assertDoesNotExist()
        composeRule.onNodeWithTag("reports_admin_access_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reports_rollback_import_button").assertDoesNotExist()
        composeRule.onNodeWithTag("backup_phone_and_drive_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reports_sync_list").performScrollToNode(hasTestTag("rtdb_url_button"))
        composeRule.onNodeWithTag("rtdb_url_button").assertIsDisplayed()
        composeRule.onNodeWithTag("drive_master_sync_card").assertDoesNotExist()

        isOwner = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reports_sync_list").performScrollToNode(hasTestTag("drive_master_sync_card"))
        composeRule.onNodeWithTag("drive_master_sync_card").assertIsDisplayed()
        composeRule.onNodeWithTag("reports_sync_list").performScrollToNode(hasTestTag("reports_admin_access_button"))
        composeRule.onNodeWithTag("reports_admin_access_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reports_sync_list").performScrollToNode(hasTestTag("reports_rollback_import_button"))
        composeRule.onNodeWithTag("reports_rollback_import_button").assertIsDisplayed()
    }

    @Test
    fun dashboardScreen_hidesMasterDriveBannerFromOperatorAndViewer() {
        val sampleMasterConfig = DriveMasterConfig(
            folderId = "folder_1",
            folderName = "Masaken Mesaimeer Ops",
            masterFileId = "file_master_1",
            masterFileName = "ORIGINAL WSF-PMD-F-07 TEMPLATE.xlsx",
            webViewLink = "https://drive.google.com/file/d/file_master_1/view",
            headRevisionId = "rev_2",
            uploaderEmail = "charlesmacharia9999@gmail.com"
        )
        var isOwner by mutableStateOf(false)
        var canEdit by mutableStateOf(false) // Viewer first
        composeRule.setContent {
            MasakenOpsTheme {
                DashboardScreen(
                    hasNotificationPermission = true,
                    onRequestNotificationPermission = {},
                    onNavigateToKeys = {},
                    onNavigateToVisitors = {},
                    onNavigateToSports = {},
                    onPlusOneVisitor = {},
                    onPlusOneViewing = {},
                    onToggleDailyStep = { _, _ -> },
                    onSnoozeReminder = {},
                    onDoneReminder = { _, _ -> },
                    onPreviewNotify = {},
                    onOpenLiveIngest = {},
                    onExportXlsx = {},
                    onExportJson = {},
                    workspaceRole = when {
                        isOwner -> "admin"
                        canEdit -> "operator"
                        else -> "viewer"
                    },
                    isOwnerAdmin = isOwner,
                    canEditRecords = canEdit,
                    driveSyncUiState = DriveSyncUiState.UpdateAvailable(sampleMasterConfig)
                )
            }
        }

        // Viewer cannot see Master .xlsx update banner
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drive_update_available_banner").assertDoesNotExist()

        // Operator cannot see Master .xlsx update banner
        canEdit = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drive_update_available_banner").assertDoesNotExist()

        // Primary owner sees Master .xlsx update banner
        isOwner = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drive_update_available_banner").assertIsDisplayed()
    }

    @Test
    fun backupRestoreSheet_gatesCreateAndRestoreByRole() {
        val sampleBackup = BackupRecordInfo(
            id = "b1",
            jsonFile = File("/tmp/b1.json"),
            xlsxFile = File("/tmp/b1.xlsx"),
            createdAtMillis = 1_700_000_000_000L,
            displayTime = "09-Dec-2026 10:00",
            reason = "manual",
            isPreImport = false,
            sizeBytes = 4096L,
            recordSummary = "12 keys"
        )

        var canEdit by mutableStateOf(false)
        var canRestore by mutableStateOf(false)
        composeRule.setContent {
            MasakenOpsTheme {
                BackupRestoreSheet(
                    backups = listOf(sampleBackup),
                    isBusy = false,
                    canEditRecords = canEdit,
                    canRestoreBackups = canRestore,
                    onCreateBackupNow = {},
                    onRestoreBackup = {},
                    onExportBackupToDrive = {},
                    onShareBackupFile = {},
                    onDismiss = {}
                )
            }
        }

        // Viewer: neither create nor restore
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_manual_backup_button").assertDoesNotExist()
        composeRule.onNodeWithTag("restore_backup_button_b1").assertDoesNotExist()

        // Operator: can create, cannot restore
        canEdit = true
        canRestore = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_manual_backup_button").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_backup_button_b1").assertDoesNotExist()

        // Owner Admin: can create and restore
        canEdit = true
        canRestore = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_manual_backup_button").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_backup_button_b1").assertIsDisplayed()
    }
}
