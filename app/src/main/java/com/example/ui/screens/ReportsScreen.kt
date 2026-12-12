package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.ai.InspectionPhotoDraft
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.DigestConfig
import com.example.data.cloud.DriveMasterConfig
import com.example.data.cloud.RtdbSyncState
import com.example.data.db.AuditLogEntity
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.sync.BackupRecordInfo
import com.example.data.sync.IngestTarget
import com.example.data.sync.LocalArchiveEntry
import com.example.ui.DriveSyncUiState
import com.example.ui.KahramaaMeterAiUiState
import com.example.ui.OpsViewModel
import com.example.ui.PendingEmailDraft
import com.example.ui.components.AuditLogSheet
import com.example.ui.components.BackupRestoreSheet
import com.example.ui.components.KahramaaHistorySheet
import com.example.ui.components.KahramaaMoveInOutSheet
import com.example.ui.components.OpsGlidingPillTabs
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.OpsTabItem
import com.example.ui.components.SpringButton
import com.example.ui.screens.reports.ArchivesAndDispatchesSheet
import com.example.ui.screens.reports.BacklogHubSheet
import com.example.ui.screens.reports.BacklogPreviewBottomSheet
import com.example.ui.screens.reports.PreSendEmailComposerSheet
import com.example.ui.screens.reports.ReportsDispatchTab
import com.example.ui.screens.reports.ReportsInspectionsTab
import com.example.ui.screens.reports.ReportsKahramaaTab
import com.example.ui.screens.reports.ReportsSyncTab
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsConsoleElevated
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import java.io.File
import java.util.Locale

private enum class ReportsTab(val label: String, val testTag: String) {
    DISPATCH("Dispatch", "reports_tab_dispatch"),
    INSPECTIONS("Inspections", "reports_tab_inspections"),
    KAHRAMAA("Kahramaa", "reports_tab_kahramaa"),
    SYNC("Sync", "reports_tab_sync")
}

@Composable
fun ReportsScreen(
    keys: List<KeyRegisterEntity>,
    visitors: List<VisitorDayEntity>,
    maintenance: List<MaintenanceRequestEntity>,
    sports: List<SportsBookingEntity>,
    inspectionDrafts: List<InspectionPhotoDraft>,
    inspectionReports: List<InspectionReportEntity>,
    reportDispatches: List<ReportDispatchEntity>,
    localArchives: List<LocalArchiveEntry>,
    isAnalyzingInspection: Boolean,
    isGeneratingReport: Boolean,
    pendingEmailDraft: PendingEmailDraft?,
    operatorLabel: String = "",
    workspaceRole: String = "operator",
    cloudSyncState: CloudSyncState = CloudSyncState.SignedOut,
    rtdbUrl: String = "",
    rtdbSyncState: RtdbSyncState = RtdbSyncState.Unconfigured,
    onSaveRtdbUrl: (String) -> Unit = {},
    onOpenAdminAccess: () -> Unit = {},
    onLockApp: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onAddInspectionPhotos: (List<Uri>, String) -> Unit,
    onAddManualInspectionRow: (String, String, String, String) -> Unit,
    onUpdateInspectionDraft: (InspectionPhotoDraft) -> Unit,
    onRemoveInspectionDraft: (String) -> Unit,
    onClearInspectionDrafts: () -> Unit,
    onAnalyzeInspectionPhotos: (String, String) -> Unit,
    onGenerateInspectionXlsx: (String, String, String, Boolean) -> Unit,
    onPrepareWeeklyReport: (Int, String, String, String, String) -> Unit,
    onPrepareMonthlyReport: (String, String) -> Unit,
    onOpenBacklogXlsx: (String) -> Unit,
    onUploadBacklogXlsx: (IngestTarget) -> Unit = {},
    onOpenArchiveEmailComposer: (LocalArchiveEntry) -> Unit,
    onSendDraftViaGmailApi: (Activity, PendingEmailDraft, String, String, String, String, Boolean) -> Unit,
    onDispatchViaMailApp: (PendingEmailDraft, String, String, String, String) -> Unit,
    onUploadDraftToDriveOnly: (Activity, PendingEmailDraft) -> Unit,
    onDismissEmailDraft: () -> Unit,
    onBackupPhoneAndDrive: (Activity) -> Unit,
    auditLogs: List<AuditLogEntity> = emptyList(),
    backups: List<BackupRecordInfo> = emptyList(),
    lastPreImportSnapshotPath: String? = null,
    onCreateBackupNow: () -> Unit = {},
    onRestoreBackup: (BackupRecordInfo) -> Unit = {},
    onExportBackupToDrive: (BackupRecordInfo) -> Unit = {},
    onShareBackupFile: (File) -> Unit = {},
    onRollbackLastImport: () -> Unit = {},
    onDeleteInspectionReport: (String) -> Unit = {},
    canDeleteRecords: Boolean = false,
    canEditRecords: Boolean = true,
    operatorEmail: String = "",
    isOwnerAdmin: Boolean = false,
    driveSyncUiState: DriveSyncUiState = DriveSyncUiState.Unconfigured,
    driveMasterConfig: DriveMasterConfig? = null,
    digestConfig: DigestConfig? = null,
    todayAuditCount: Int = 0,
    onPickMasterWorkbookForDrive: (Uri) -> Unit = {},
    onCheckDriveUpdates: (Activity) -> Unit = {},
    onMirrorMasterToDriveNow: (Activity) -> Unit = {},
    onUnlinkMasterFromDrive: () -> Unit = {},
    onPreviewTodayDigest: () -> Unit = {},
    onSendTodayDigestNow: (Activity) -> Unit = {},
    onSaveDigestSettings: (Boolean, String, Boolean) -> Unit = { _, _, _ -> },
    kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
    kahramaaReadings: List<KahramaaReadingEntity> = emptyList(),
    kahramaaAiState: KahramaaMeterAiUiState = KahramaaMeterAiUiState.Idle,
    hasCustomKahramaaLogos: Boolean = false,
    onCreateKahramaaCameraTempFile: (Boolean) -> Pair<Uri, File> = { Uri.EMPTY to File("") },
    onCopyKahramaaCameraTempPhoto: suspend (File, Boolean) -> String? = { _, _ -> null },
    onImportKahramaaGalleryPhoto: suspend (Uri, Boolean) -> String? = { _, _ -> null },
    onScanKahramaaMetersWithAi: (String?, String?, String) -> Unit = { _, _, _ -> },
    onResetKahramaaAiState: () -> Unit = {},
    onImportKahramaaDocxTemplate: (Uri) -> Unit = {},
    onResetKahramaaDocxTemplate: () -> Unit = {},
    onGenerateSaveKahramaaPdf: (
        String, String, String, String, String, String, String, String, String, String, String, Boolean, Boolean
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onOpenKahramaaPdf: (KahramaaReadingEntity) -> Unit = {},
    onResendKahramaaReading: (KahramaaReadingEntity) -> Unit = {},
    onDeleteKahramaaReading: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val reducedMotion = LocalReducedMotion.current

    var selectedTab by remember { mutableStateOf(ReportsTab.DISPATCH) }
    BackHandler(enabled = selectedTab != ReportsTab.DISPATCH) {
        selectedTab = ReportsTab.DISPATCH
    }

    // Modal & Sheet states
    var activeBacklogPreview by remember { mutableStateOf<String?>(null) }
    var showBacklogHubSheet by remember { mutableStateOf(false) }
    var showArchivesHubSheet by remember { mutableStateOf(false) }
    var archivesInitialTab by remember { mutableIntStateOf(0) }
    var showAuditSheet by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var showKahramaaFormSheet by remember { mutableStateOf(false) }
    var showKahramaaHistorySheet by remember { mutableStateOf(false) }
    var showAddManualDialog by remember { mutableStateOf(false) }
    var confirmDeleteInspection by remember { mutableStateOf<InspectionReportEntity?>(null) }
    var confirmRollbackImport by remember { mutableStateOf(false) }
    var confirmUnlinkDriveMaster by remember { mutableStateOf(false) }
    var showRtdbDialog by remember { mutableStateOf(false) }

    // Reporting period selectors (Asia/Qatar)
    val defaultWeek = remember { OpsDateTime.currentReportingWeek() }
    val recentWeeks = remember { OpsDateTime.recentWeekRanges(6) }
    val lastTwelveMonths = remember { OpsDateTime.lastTwelveMonths() }

    var weekNumberText by remember { mutableStateOf(defaultWeek.weekNumber.toString()) }
    var weekStartLabel by remember { mutableStateOf(defaultWeek.startLabel) }
    var weekEndLabel by remember { mutableStateOf(defaultWeek.endLabel) }
    var weekStartIso by remember { mutableStateOf(defaultWeek.startIso) }
    var weekEndIso by remember { mutableStateOf(defaultWeek.endIso) }

    var selectedMonthKey by remember { mutableStateOf(lastTwelveMonths.first().first) }
    var selectedMonthLabel by remember { mutableStateOf(lastTwelveMonths.first().second) }

    // Building inspection inputs
    var buildingName by remember { mutableStateOf("") }
    var inspectionDate by remember { mutableStateOf(OpsDateTime.todayDisplay()) }
    var inspectorName by remember(operatorLabel) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(operatorLabel)) }
    var defaultArea by remember { mutableStateOf("") }
    var aiHint by remember { mutableStateOf("") }

    val todayIso = remember { OpsDateTime.todayIso() }
    val visibleVisitors = remember(visitors, todayIso) {
        visitors.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
    }
    val weekVisitors = remember(visibleVisitors, weekStartIso, weekEndIso) {
        OpsViewModel.filterVisitorsForPeriod(visibleVisitors, weekStartIso, weekEndIso)
    }
    val weekKeys = remember(keys, weekStartIso, weekEndIso) {
        OpsViewModel.filterKeysForPeriod(keys, weekStartIso, weekEndIso)
    }
    val weekVisCount = remember(weekVisitors) { weekVisitors.sumOf { it.visitorCount } }
    val weekViewCount = remember(weekVisitors) { weekVisitors.sumOf { it.viewingCount } }

    val monthKeys = remember(keys, selectedMonthKey) {
        OpsViewModel.filterKeysForMonth(keys, selectedMonthKey)
    }
    val monthVisitors = remember(visibleVisitors, selectedMonthKey) {
        OpsViewModel.filterVisitorsForMonth(visibleVisitors, selectedMonthKey)
    }
    val monthVisCount = remember(monthVisitors) { monthVisitors.sumOf { it.visitorCount } }
    val monthViewCount = remember(monthVisitors) { monthVisitors.sumOf { it.viewingCount } }
    val monthSports = remember(sports, selectedMonthKey) {
        OpsViewModel.filterSportsForMonth(sports, selectedMonthKey)
    }
    val monthFbCount = remember(monthSports) { monthSports.count { it.sport.equals("FOOTBALL", ignoreCase = true) } }
    val monthPdCount = remember(monthSports) { monthSports.count { it.sport.equals("PADEL", ignoreCase = true) } }
    val monthSportsHours = remember(monthSports) { monthSports.sumOf { it.durationPlayed } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OpsObsidian),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Compact Top Hub Bar + 4-Tab Gliding Pill Selector
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reports & Inspections",
                        style = MaterialTheme.typography.headlineMedium,
                        color = OpsWhite
                    )
                    Text(
                        text = "Dispatch, Building XLSX, Kahramaa & Cloud Sync",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                }
                Spacer(Modifier.width(8.dp))
                val (syncPillText, syncPillColor, syncPillBg) = when (cloudSyncState) {
                    is CloudSyncState.Synced -> Triple("SYNC LIVE", OpsEmerald, OpsEmeraldDeep)
                    is CloudSyncState.Syncing -> Triple("SYNCING", OpsCyan, OpsCyanDeep)
                    is CloudSyncState.Error -> Triple("QUEUED", OpsAmber, OpsAmberDeep)
                    is CloudSyncState.SignedOut -> Triple("LOCAL", OpsSteel, OpsConsoleElevated)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!canEditRecords) {
                        OpsStatusPill(
                            label = "VIEW-ONLY",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    OpsStatusPill(
                        label = syncPillText,
                        containerColor = syncPillBg,
                        contentColor = syncPillColor
                    )
                }
            }

            val tabAccent = when (selectedTab) {
                ReportsTab.DISPATCH -> OpsCyan
                ReportsTab.INSPECTIONS -> OpsEmerald
                ReportsTab.KAHRAMAA -> OpsAmber
                ReportsTab.SYNC -> OpsCyan
            }
            val tabContainer = when (selectedTab) {
                ReportsTab.DISPATCH -> OpsCyanDeep
                ReportsTab.INSPECTIONS -> OpsEmeraldDeep
                ReportsTab.KAHRAMAA -> OpsAmberDeep
                ReportsTab.SYNC -> OpsCyanDeep
            }

            OpsGlidingPillTabs(
                tabs = listOf(
                    OpsTabItem(ReportsTab.DISPATCH.label, null, ReportsTab.DISPATCH.testTag),
                    OpsTabItem(
                        label = ReportsTab.INSPECTIONS.label,
                        badge = inspectionDrafts.size.takeIf { it > 0 }?.toString(),
                        testTag = ReportsTab.INSPECTIONS.testTag
                    ),
                    OpsTabItem(
                        label = ReportsTab.KAHRAMAA.label,
                        badge = kahramaaReadings.size.takeIf { it > 0 }?.toString(),
                        testTag = ReportsTab.KAHRAMAA.testTag
                    ),
                    OpsTabItem(
                        label = ReportsTab.SYNC.label,
                        badge = todayAuditCount.takeIf { it > 0 }?.toString(),
                        testTag = ReportsTab.SYNC.testTag
                    )
                ),
                selectedIndex = selectedTab.ordinal,
                onSelect = { idx ->
                    ReportsTab.entries.getOrNull(idx)?.let { selectedTab = it }
                },
                activeAccent = tabAccent,
                activeContainer = tabContainer
            )
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (reducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val forward = targetState.ordinal > initialState.ordinal
                    val enterOffset = if (forward) 1 else -1
                    val exitOffset = -enterOffset
                    (slideInHorizontally(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        initialOffsetX = { it * enterOffset / 3 }
                    ) + fadeIn(tween(180))) togetherWith (slideOutHorizontally(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        targetOffsetX = { it * exitOffset / 4 }
                    ) + fadeOut(tween(140)))
                }
            },
            modifier = Modifier.weight(1f),
            label = "reportsTabTransition"
        ) { tab ->
            when (tab) {
                ReportsTab.DISPATCH -> ReportsDispatchTab(
                    keys = keys,
                    maintenance = maintenance,
                    sports = sports,
                    localArchives = localArchives,
                    inspectionReports = inspectionReports,
                    reportDispatches = reportDispatches,
                    recentWeeks = recentWeeks,
                    lastTwelveMonths = lastTwelveMonths,
                    weekNumberText = weekNumberText,
                    weekStartLabel = weekStartLabel,
                    weekEndLabel = weekEndLabel,
                    weekStartIso = weekStartIso,
                    weekEndIso = weekEndIso,
                    onWeekNumberChange = { weekNumberText = it },
                    onWeekStartLabelChange = { weekStartLabel = it },
                    onWeekEndLabelChange = { weekEndLabel = it },
                    onSelectWeekPeriod = { period ->
                        weekNumberText = period.weekNumber.toString()
                        weekStartLabel = period.startLabel
                        weekEndLabel = period.endLabel
                        weekStartIso = period.startIso
                        weekEndIso = period.endIso
                    },
                    weekKeys = weekKeys,
                    weekVisCount = weekVisCount,
                    weekViewCount = weekViewCount,
                    selectedMonthKey = selectedMonthKey,
                    selectedMonthLabel = selectedMonthLabel,
                    onSelectMonth = { mk, ml ->
                        selectedMonthKey = mk
                        selectedMonthLabel = ml
                    },
                    monthKeysCount = monthKeys.size,
                    monthVisCount = monthVisCount,
                    monthViewCount = monthViewCount,
                    monthSportsCount = monthSports.size,
                    monthFbCount = monthFbCount,
                    monthPdCount = monthPdCount,
                    monthSportsHours = monthSportsHours,
                    isGeneratingReport = isGeneratingReport,
                    canEditRecords = canEditRecords,
                    defaultWeekNumber = defaultWeek.weekNumber,
                    onOpenBacklogHub = { showBacklogHubSheet = true },
                    onOpenArchivesHub = {
                        archivesInitialTab = 0
                        showArchivesHubSheet = true
                    },
                    onPrepareWeeklyReport = onPrepareWeeklyReport,
                    onPrepareMonthlyReport = onPrepareMonthlyReport
                )

                ReportsTab.INSPECTIONS -> ReportsInspectionsTab(
                    buildingName = buildingName,
                    inspectionDate = inspectionDate,
                    inspectorName = inspectorName,
                    defaultArea = defaultArea,
                    aiHint = aiHint,
                    onBuildingNameChange = { buildingName = it },
                    onInspectionDateChange = { inspectionDate = it },
                    onInspectorNameChange = { inspectorName = it },
                    onDefaultAreaChange = { defaultArea = it },
                    onAiHintChange = { aiHint = it },
                    inspectionDrafts = inspectionDrafts,
                    inspectionReports = inspectionReports,
                    localArchives = localArchives,
                    isAnalyzingInspection = isAnalyzingInspection,
                    isGeneratingReport = isGeneratingReport,
                    canEditRecords = canEditRecords,
                    onAddInspectionPhotos = onAddInspectionPhotos,
                    onShowAddManualDialog = { if (canEditRecords) showAddManualDialog = true },
                    onClearInspectionDrafts = onClearInspectionDrafts,
                    onAnalyzeInspectionPhotos = onAnalyzeInspectionPhotos,
                    onUpdateInspectionDraft = onUpdateInspectionDraft,
                    onRemoveInspectionDraft = onRemoveInspectionDraft,
                    onGenerateInspectionXlsx = onGenerateInspectionXlsx,
                    onOpenInspectionHistory = {
                        archivesInitialTab = 1
                        showArchivesHubSheet = true
                    },
                    onOpenArchivesHub = {
                        archivesInitialTab = 0
                        showArchivesHubSheet = true
                    }
                )

                ReportsTab.KAHRAMAA -> ReportsKahramaaTab(
                    kahramaaAccounts = kahramaaAccounts,
                    kahramaaReadings = kahramaaReadings,
                    isGeneratingReport = isGeneratingReport,
                    canEditRecords = canEditRecords,
                    onOpenKahramaaForm = { if (canEditRecords) showKahramaaFormSheet = true },
                    onOpenKahramaaHistory = { showKahramaaHistorySheet = true },
                    onOpenKahramaaPdf = onOpenKahramaaPdf
                )

                ReportsTab.SYNC -> ReportsSyncTab(
                    operatorLabel = operatorLabel,
                    operatorEmail = operatorEmail,
                    workspaceRole = workspaceRole,
                    isOwnerAdmin = isOwnerAdmin,
                    canEditRecords = canEditRecords,
                    cloudSyncState = cloudSyncState,
                    rtdbUrl = rtdbUrl,
                    rtdbSyncState = rtdbSyncState,
                    driveSyncUiState = driveSyncUiState,
                    driveMasterConfig = driveMasterConfig,
                    digestConfig = digestConfig,
                    todayAuditCount = todayAuditCount,
                    auditCount = auditLogs.size,
                    backupsCount = backups.size,
                    lastPreImportSnapshotPath = lastPreImportSnapshotPath,
                    isGeneratingReport = isGeneratingReport,
                    onOpenAdminAccess = onOpenAdminAccess,
                    onLockApp = onLockApp,
                    onSignOut = onSignOut,
                    onOpenRtdbDialog = { showRtdbDialog = true },
                    onPickMasterWorkbookForDrive = onPickMasterWorkbookForDrive,
                    onRequestUnlinkDriveMaster = { confirmUnlinkDriveMaster = true },
                    onCheckDriveUpdates = onCheckDriveUpdates,
                    onMirrorMasterToDriveNow = onMirrorMasterToDriveNow,
                    onPreviewTodayDigest = onPreviewTodayDigest,
                    onSendTodayDigestNow = onSendTodayDigestNow,
                    onSaveDigestSettings = onSaveDigestSettings,
                    onBackupPhoneAndDrive = onBackupPhoneAndDrive,
                    onOpenBackupSheet = { showBackupSheet = true },
                    onOpenAuditSheet = { showAuditSheet = true },
                    onRequestRollbackImport = { confirmRollbackImport = true }
                )
            }
        }
    }

    if (canEditRecords && showAddManualDialog) {
        var area by remember { mutableStateOf(OpsSuggestionEngine.toUpperCaps(defaultArea)) }
        var finding by remember { mutableStateOf("") }
        var severity by remember { mutableStateOf("") }
        var action by remember { mutableStateOf("") }
        val manualCanAdd = area.trim().isNotEmpty() && finding.trim().isNotEmpty() && severity.isNotBlank()

        AlertDialog(
            onDismissRequest = { showAddManualDialog = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Add Manual Inspection Row") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = area,
                        onValueChange = { area = OpsSuggestionEngine.toUpperCaps(it) },
                        label = { Text("Area / Zone (required)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = finding,
                        onValueChange = { finding = OpsSuggestionEngine.toUpperCaps(it) },
                        label = { Text("Finding (required)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Pass", "Minor", "Urgent").forEach { sev ->
                            FilterChip(
                                selected = severity == sev,
                                onClick = { severity = sev },
                                label = { Text(sev.uppercase(Locale.ROOT)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = action,
                        onValueChange = { action = OpsSuggestionEngine.toUpperCaps(it) },
                        label = { Text("Action Required") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!manualCanAdd) {
                        Text("Enter Area, Finding, and select Severity.", style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                    }
                }
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onAddManualInspectionRow(area.trim(), finding.trim(), severity, action.trim())
                        showAddManualDialog = false
                    },
                    enabled = manualCanAdd,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian)
                ) {
                    Text("Add Row")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddManualDialog = false }) { Text("Cancel", color = OpsSteel) }
            }
        )
    }

    if (canEditRecords) {
        pendingEmailDraft?.let { draft ->
            PreSendEmailComposerSheet(
                draft = draft,
                isSending = isGeneratingReport,
                onDismiss = onDismissEmailDraft,
                onSendGmailApi = { to, cc, subject, body, uploadDrive ->
                    activity?.let { act ->
                        onSendDraftViaGmailApi(act, draft, to, cc, subject, body, uploadDrive)
                    }
                },
                onSendMailApp = { to, cc, subject, body ->
                    onDispatchViaMailApp(draft, to, cc, subject, body)
                },
                onUploadDriveOnly = {
                    activity?.let { act ->
                        onUploadDraftToDriveOnly(act, draft)
                    }
                }
            )
        }
    }

    if (showBacklogHubSheet) {
        BacklogHubSheet(
            keys = keys,
            visibleVisitors = visibleVisitors,
            maintenance = maintenance,
            sports = sports,
            canEditRecords = canEditRecords,
            isBusy = isGeneratingReport,
            onPreviewBacklog = { type ->
                showBacklogHubSheet = false
                activeBacklogPreview = type
            },
            onOpenBacklogXlsx = onOpenBacklogXlsx,
            onUploadBacklogXlsx = { target ->
                showBacklogHubSheet = false
                onUploadBacklogXlsx(target)
            },
            onDismiss = { showBacklogHubSheet = false }
        )
    }

    if (showArchivesHubSheet) {
        ArchivesAndDispatchesSheet(
            initialTab = archivesInitialTab,
            localArchives = localArchives,
            inspectionReports = inspectionReports,
            reportDispatches = reportDispatches,
            canDeleteRecords = canDeleteRecords,
            canEditRecords = canEditRecords,
            onOpenArchiveEmailComposer = { entry ->
                showArchivesHubSheet = false
                onOpenArchiveEmailComposer(entry)
            },
            onRequestDeleteInspection = { insp ->
                confirmDeleteInspection = insp
            },
            onDismiss = { showArchivesHubSheet = false }
        )
    }

    activeBacklogPreview?.let { type ->
        BacklogPreviewBottomSheet(
            backlogType = type,
            keys = keys,
            visitors = visitors,
            maintenance = maintenance,
            sports = sports,
            onOpenXlsx = { onOpenBacklogXlsx(type) },
            onDismiss = { activeBacklogPreview = null }
        )
    }

    if (showAuditSheet) {
        AuditLogSheet(
            logs = auditLogs,
            onDismiss = { showAuditSheet = false }
        )
    }

    if (showBackupSheet) {
        BackupRestoreSheet(
            backups = backups,
            isBusy = isGeneratingReport,
            canEditRecords = canEditRecords,
            canRestoreBackups = isOwnerAdmin,
            onCreateBackupNow = onCreateBackupNow,
            onRestoreBackup = onRestoreBackup,
            onExportBackupToDrive = onExportBackupToDrive,
            onShareBackupFile = onShareBackupFile,
            onDismiss = { showBackupSheet = false }
        )
    }

    confirmDeleteInspection?.let { insp ->
        AlertDialog(
            onDismissRequest = { confirmDeleteInspection = null },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Inspection Report?") },
            text = { Text("Soft-delete ${insp.buildingName} (${OpsDateTime.formatForDisplay(insp.inspectionDate)})? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onDeleteInspectionReport(insp.id)
                        confirmDeleteInspection = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteInspection = null }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }

    if (confirmRollbackImport) {
        AlertDialog(
            onDismissRequest = { confirmRollbackImport = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Rollback Last Import?") },
            text = { Text("Restore the safety snapshot created before your most recent import?") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmRollbackImport = false
                        onRollbackLastImport()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian)
                ) {
                    Text("Rollback", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRollbackImport = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }

    if (confirmUnlinkDriveMaster) {
        AlertDialog(
            onDismissRequest = { confirmUnlinkDriveMaster = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Unlink Shared Master Workbook?") },
            text = { Text("This stops live Drive mirroring and unlinks the shared master file reference (your file stays safely in Google Drive).") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmUnlinkDriveMaster = false
                        onUnlinkMasterFromDrive()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite)
                ) {
                    Text("Unlink Master", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnlinkDriveMaster = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }

    if (showRtdbDialog) {
        var urlDraft by remember(rtdbUrl) { mutableStateOf(rtdbUrl) }
        AlertDialog(
            onDismissRequest = { showRtdbDialog = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Background Realtime DB Mirror") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Cloud Firestore syncs automatically in the background. Optionally enter your .firebaseio.com URL to also auto-mirror changes in real time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("https://<your-db>.firebaseio.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onSaveRtdbUrl(urlDraft)
                        showRtdbDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian)
                ) {
                    Text("Save & Auto-Sync")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRtdbDialog = false }) { Text("Cancel", color = OpsSteel) }
            }
        )
    }

    if (canEditRecords && showKahramaaFormSheet) {
        KahramaaMoveInOutSheet(
            kahramaaAccounts = kahramaaAccounts,
            kahramaaReadings = kahramaaReadings,
            allKeys = keys,
            operatorLabel = operatorLabel,
            aiState = kahramaaAiState,
            hasCustomDocxLogos = hasCustomKahramaaLogos,
            isBusy = isGeneratingReport,
            onCreateCameraTempFile = onCreateKahramaaCameraTempFile,
            onCopyCameraTempPhoto = onCopyKahramaaCameraTempPhoto,
            onImportGalleryPhoto = onImportKahramaaGalleryPhoto,
            onScanMetersWithAi = onScanKahramaaMetersWithAi,
            onResetAiState = onResetKahramaaAiState,
            onImportDocxTemplate = onImportKahramaaDocxTemplate,
            onResetDocxTemplate = onResetKahramaaDocxTemplate,
            onGenerateAndSave = { unit, moveType, dateIso, parentNo, elecNo, elecVal, waterNo, waterVal, repName, elecPath, waterPath, overwriteMaster, openGmail ->
                onGenerateSaveKahramaaPdf(
                    unit,
                    moveType,
                    dateIso,
                    parentNo,
                    elecNo,
                    elecVal,
                    waterNo,
                    waterVal,
                    repName,
                    elecPath,
                    waterPath,
                    overwriteMaster,
                    openGmail
                )
                showKahramaaFormSheet = false
            },
            onDismiss = { showKahramaaFormSheet = false }
        )
    }

    if (showKahramaaHistorySheet) {
        KahramaaHistorySheet(
            readings = kahramaaReadings,
            canDeleteRecords = canDeleteRecords,
            canEditRecords = canEditRecords,
            isBusy = isGeneratingReport,
            onOpenPdf = onOpenKahramaaPdf,
            onResendGmail = onResendKahramaaReading,
            onDeleteReading = onDeleteKahramaaReading,
            onDismiss = { showKahramaaHistorySheet = false }
        )
    }
}
