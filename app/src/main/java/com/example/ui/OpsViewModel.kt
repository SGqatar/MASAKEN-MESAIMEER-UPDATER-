package com.example.ui

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MasakenOpsApp
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.SoftDeleteUndoToken
import com.example.data.ai.InspectionPhotoDraft
import com.example.data.ai.KahramaaMeterAiResult
import com.example.data.ai.ParsedBookingDraft
import com.example.data.cloud.AllowedStaffRecord
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.DigestConfig
import com.example.data.cloud.DriveMasterConfig
import com.example.data.cloud.DriveMasterFileMetadata
import com.example.data.cloud.EmailAttachmentBytes
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.OpsAuthPolicy
import com.example.data.cloud.RtdbSyncState
import com.example.data.cloud.WorkspaceAccessStatus
import com.example.data.cloud.WorkspaceAuthOutcome
import com.example.data.cloud.WorkspaceMemberRecord
import com.example.data.db.AuditLogEntity
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReminderType
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStage
import com.example.data.db.WorkOrderStatusHelper
import com.example.data.db.normalizeSpareUnitCode
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.ArchiveSubfolder
import com.example.data.sync.ArchivedFileResult
import com.example.data.sync.BackupRecordInfo
import com.example.data.sync.DailyChangeDigestManager
import com.example.data.sync.DailyDigestReport
import com.example.data.sync.DigestDispatchOutcome
import com.example.data.sync.DocxTemplateLogoExtractor
import com.example.data.sync.ImportPreviewResult
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.IngestTarget
import com.example.data.sync.InspectionExportItem
import com.example.data.sync.KahramaaPdfGenerator
import com.example.data.sync.KahramaaPdfInput
import com.example.data.sync.LocalArchiveEntry
import com.example.data.sync.LocalFolderArchiveManager
import com.example.data.sync.XlsxEngine
import com.example.notifications.OpsNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class KeyFilterMode(val label: String) {
    ALL("All"),
    UNRETURNED("Unreturned Red"),
    RETURNED("Returned / Settled")
}

enum class SportFilter(val label: String) {
    ALL("All"),
    FOOTBALL("Football"),
    PADEL("Padel")
}

sealed interface AiVisionUiState {
    data object Idle : AiVisionUiState
    data object Extracting : AiVisionUiState
    data class Extracted(val draft: ParsedBookingDraft) : AiVisionUiState
    data class Error(val message: String) : AiVisionUiState
}

sealed interface RealTimeIngestUiState {
    data object Idle : RealTimeIngestUiState
    data object Processing : RealTimeIngestUiState
    data class PreviewReady(val preview: ImportPreviewResult) : RealTimeIngestUiState
    data class Error(val message: String) : RealTimeIngestUiState
}

sealed interface KahramaaMeterAiUiState {
    data object Idle : KahramaaMeterAiUiState
    data object Scanning : KahramaaMeterAiUiState
    data class Extracted(val result: KahramaaMeterAiResult) : KahramaaMeterAiUiState
    data class Error(val message: String) : KahramaaMeterAiUiState
}

data class MonthlyVisitorSummary(
    val monthKey: String,
    val monthLabel: String,
    val totalVisitors: Int,
    val totalViewings: Int,
    val daysLogged: Int
)

data class DashboardSummaryUiState(
    val todayIso: String = "",
    val todayDisplay: String = "",
    val currentMonthShort: String = "",
    val latestKeySi: Int = 0,
    val novUnreturnedKeys: List<KeyRegisterEntity> = emptyList(),
    val backlogRedKeys: List<KeyRegisterEntity> = emptyList(),
    val allUnreturnedKeys: List<KeyRegisterEntity> = emptyList(),
    val moveInPendingKeys: List<KeyRegisterEntity> = emptyList(),
    val todayVisitor: VisitorDayEntity? = null,
    val footballCount: Int = 0,
    val padelCount: Int = 0,
    val totalSportsHours: Double = 0.0,
    val sportsTotalCount: Int = 0,
    val maintenanceCount: Int = 0,
    val daily0740: OpsReminderEntity? = null,
    val daily1530: OpsReminderEntity? = null,
    val satAudit: OpsReminderEntity? = null,
    val openCheckIsrael: OpsReminderEntity? = null,
    val keyReminders: List<OpsReminderEntity> = emptyList()
)

data class PendingEmailDraft(
    val reportType: String, // "WEEKLY" | "MONTHLY" | "INSPECTION"
    val periodLabel: String,
    val defaultSubject: String,
    val defaultBody: String,
    val htmlBody: String,
    val attachments: List<ArchivedFileResult>,
    val inspectionReportId: String? = null
)

sealed interface DriveSyncUiState {
    data object Unconfigured : DriveSyncUiState
    data class UpToDate(val config: DriveMasterConfig) : DriveSyncUiState
    data class UpdateAvailable(val config: DriveMasterConfig) : DriveSyncUiState
    data object Mirroring : DriveSyncUiState
    data class Error(val message: String) : DriveSyncUiState
}

data class DriveDiffPreviewState(
    val preview: ImportPreviewResult,
    val remoteMeta: DriveMasterFileMetadata? = null,
    val pendingBytes: ByteArray? = null,
    val pendingFileName: String = "",
    val isInitialUpload: Boolean = false,
    val statusError: String? = null
)

sealed interface PendingWorkspaceTask {
    data class SendEmailAndUpload(
        val draft: PendingEmailDraft,
        val toAddresses: List<String>,
        val ccAddresses: List<String>,
        val subject: String,
        val bodyText: String,
        val alsoUploadDrive: Boolean
    ) : PendingWorkspaceTask

    data class UploadDraftToDrive(val draft: PendingEmailDraft) : PendingWorkspaceTask
    data object BackupFullSnapshotToDrive : PendingWorkspaceTask
    data class UploadBackupToDrive(val backup: BackupRecordInfo) : PendingWorkspaceTask
    data class UploadNewMasterToDrive(
        val bundle: ImportedWorkbookBundle,
        val bytes: ByteArray,
        val fileName: String,
        val sourceLabel: String,
        val existingMasterFileId: String? = null
    ) : PendingWorkspaceTask

    data class CheckOrPullDriveMaster(val openDiffOnChange: Boolean) : PendingWorkspaceTask
    data object MirrorMasterToDriveNow : PendingWorkspaceTask
    data class SendDailyDigestNow(val forceSend: Boolean) : PendingWorkspaceTask
}

class OpsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MasakenOpsApp
    private val repo = app.repository
    private val cloudSync = app.firestoreSyncRepository
    private val cloudStorage by lazy { app.cloudAttachmentStorage }
    private val backupManager by lazy { app.backupRestoreManager }
    private val sync by lazy { app.workbookSyncManager }
    private val archive by lazy { app.localFolderArchiveManager }
    private val workspace by lazy { app.googleWorkspaceService }
    private val rtdbMirror = app.realtimeDbMirrorService
    private val parser by lazy { app.bookingParserService }
    private val universalPhotoIngest by lazy { app.universalPhotoIngestService }
    private val inspectionAi by lazy { app.inspectionAiService }
    private val meterAi by lazy { app.kahramaaMeterAiService }
    private val kahramaaPdf by lazy { app.kahramaaPdfGenerator }
    private val docxLogos by lazy { app.docxTemplateLogoExtractor }

    val cloudSyncState: StateFlow<CloudSyncState> = cloudSync.syncState
    val workspaceRole: StateFlow<String> = cloudSync.workspaceRole
    val isOwnerAdmin: StateFlow<Boolean> = cloudSync.isOwnerAdmin
    val canEditRecords: StateFlow<Boolean> = combine(workspaceRole, isOwnerAdmin) { role, owner ->
        owner || role == FirestoreSyncRepository.ROLE_ADMIN || role == FirestoreSyncRepository.ROLE_OPERATOR
    }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val accessStatus: StateFlow<WorkspaceAccessStatus> = cloudSync.accessStatus
    val allowedStaffList: StateFlow<List<AllowedStaffRecord>> = cloudSync.allowedStaffList
    val workspaceMembersList: StateFlow<List<WorkspaceMemberRecord>> = cloudSync.workspaceMembersList
    val rejectedSyncErrors: StateFlow<List<String>> = cloudSync.rejectedSyncErrors
    val rtdbSyncState: StateFlow<RtdbSyncState> = rtdbMirror.syncState
    val rtdbUrl: StateFlow<String> = rtdbMirror.rtdbUrlFlow
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    internal fun canEditNow(): Boolean {
        if (isOwnerAdmin.value) return true
        val role = workspaceRole.value
        return role == FirestoreSyncRepository.ROLE_ADMIN || role == FirestoreSyncRepository.ROLE_OPERATOR
    }

    private fun guardCanEdit(): Boolean {
        if (canEditNow()) return true
        viewModelScope.launch {
            _events.emit("Read-only Viewer account: editing and sending are disabled.")
        }
        return false
    }

    private fun guardOwnerOnly(actionMessage: String = "Only workspace owners can perform this action."): Boolean {
        if (isOwnerAdmin.value) return true
        viewModelScope.launch { _events.emit(actionMessage) }
        return false
    }

    val driveMasterConfig: StateFlow<DriveMasterConfig?> = cloudSync.driveMasterConfig
    val digestConfig: StateFlow<DigestConfig?> = cloudSync.digestConfig

    private val sessionPrefs by lazy {
        app.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
    }

    @Volatile
    private var lastSelfMirroredRevisionId: String? = null

    private val _driveSyncUiState = MutableStateFlow<DriveSyncUiState>(DriveSyncUiState.Unconfigured)
    val driveSyncUiState: StateFlow<DriveSyncUiState> = _driveSyncUiState.asStateFlow()

    private val _driveDiffPreview = MutableStateFlow<DriveDiffPreviewState?>(null)
    val driveDiffPreview: StateFlow<DriveDiffPreviewState?> = _driveDiffPreview.asStateFlow()

    private val _dailyDigestPreview = MutableStateFlow<DailyDigestReport?>(null)
    val dailyDigestPreview: StateFlow<DailyDigestReport?> = _dailyDigestPreview.asStateFlow()

    private val _isAdminActionBusy = MutableStateFlow(false)
    val isAdminActionBusy: StateFlow<Boolean> = _isAdminActionBusy.asStateFlow()

    private fun getLastAppliedDriveRevision(): String =
        sessionPrefs.getString("last_applied_drive_revision_id", "").orEmpty()

    private fun setLastAppliedDriveRevision(revisionId: String) {
        sessionPrefs.edit().putString("last_applied_drive_revision_id", revisionId).apply()
    }

    fun dismissRejectedSyncError(error: String) = cloudSync.dismissRejectedSyncError(error)
    fun clearRejectedSyncErrors() = cloudSync.clearRejectedSyncErrors()

    fun retryWorkspaceAccess() {
        viewModelScope.launch {
            cloudSync.startSessionSync()
        }
    }

    fun triggerManualCloudSync() {
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.startSessionSync().fold(
                    onSuccess = {
                        if (!canEditNow()) {
                            _events.emit("Cloud view refreshed.")
                            return@fold
                        }
                        cloudSync.syncPendingRecordsBatch(includeFailed = true).fold(
                            onSuccess = {
                                val cfg = driveMasterConfig.value
                                if (isOwnerAdmin.value && cfg != null && cfg.masterFileId.isNotBlank()) {
                                    val token = workspace.trySilentAccessToken(app)
                                    if (!token.isNullOrBlank()) {
                                        workspace.getDriveFileMetadata(token, cfg.masterFileId).onSuccess { meta ->
                                            if (meta.headRevisionId.isNotBlank() &&
                                                meta.headRevisionId != cfg.headRevisionId &&
                                                meta.headRevisionId != getLastAppliedDriveRevision()
                                            ) {
                                                _driveSyncUiState.value = DriveSyncUiState.UpdateAvailable(
                                                    cfg.copy(
                                                        headRevisionId = meta.headRevisionId,
                                                        driveModifiedTime = meta.modifiedTime
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                _events.emit("Cloud sync refreshed.")
                            },
                            onFailure = { err ->
                                com.example.data.cloud.FirestoreSyncWorker.enqueue(app)
                                _events.emit(err.localizedMessage ?: "Cloud sync queued for background retry.")
                            }
                        )
                    },
                    onFailure = { err ->
                        _events.emit(err.localizedMessage ?: "Cloud sync failed.")
                    }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    fun upsertAllowedStaff(email: String, role: String, note: String = "") {
        if (!guardOwnerOnly("Only workspace owners can manage staff access.")) return
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.upsertAllowedStaff(email, role, note).fold(
                    onSuccess = { _events.emit("Updated Gmail access for ${email.trim().lowercase(Locale.US)}.") },
                    onFailure = { err -> _events.emit(err.localizedMessage ?: "Could not update Gmail access.") }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    fun removeAllowedStaff(email: String) {
        if (!guardOwnerOnly("Only workspace owners can remove staff access.")) return
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.removeAllowedStaff(email).fold(
                    onSuccess = { _events.emit("Removed ${email.trim().lowercase(Locale.US)} from authorized staff.") },
                    onFailure = { err -> _events.emit(err.localizedMessage ?: "Could not remove staff member.") }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    fun updateMemberRoleOrRevoke(targetUid: String, newRole: String) {
        if (!guardOwnerOnly("Only workspace owners can update member roles.")) return
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.updateMemberRoleOrRevoke(targetUid, newRole).fold(
                    onSuccess = { _events.emit("Updated member access to ${newRole.uppercase(Locale.US)}.") },
                    onFailure = { err -> _events.emit(err.localizedMessage ?: "Could not update member role.") }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    val keys: StateFlow<List<KeyRegisterEntity>> = repo.keysFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val spareKeys: StateFlow<List<SpareKeyInventoryEntity>> = repo.spareKeysFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val kahramaaAccounts: StateFlow<List<KahramaaAccountEntity>> = repo.kahramaaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val kahramaaReadings: StateFlow<List<KahramaaReadingEntity>> = repo.kahramaaReadingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentMonthUnreturnedCount: StateFlow<Int> = keys
        .map { list -> list.count { it.isCurrentMonthUnreturnedAlert } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val visitors: StateFlow<List<VisitorDayEntity>> = repo.visitorsFlow
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val maintenanceRequests: StateFlow<List<MaintenanceRequestEntity>> = repo.maintenanceFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val workOrders: StateFlow<List<WorkOrderEntity>> = repo.workOrdersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sportsBookings: StateFlow<List<SportsBookingEntity>> = repo.sportsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<OpsReminderEntity>> = repo.remindersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val inspectionReports: StateFlow<List<InspectionReportEntity>> = repo.inspectionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reportDispatches: StateFlow<List<ReportDispatchEntity>> = repo.dispatchesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntity>> = repo.auditLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayAuditCount: StateFlow<Int> = auditLogs
        .map { logs ->
            val todayIso = OpsDateTime.todayIso()
            logs.count { OpsDateTime.todayIso(it.timestampMillis) == todayIso }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val dashboardSummary: StateFlow<DashboardSummaryUiState> = combine(
        keys,
        visitors,
        maintenanceRequests,
        sportsBookings,
        reminders
    ) { keyList, visitorList, maintList, sportsList, remList ->
        val todayIso = OpsDateTime.todayIso()
        val novUnreturned = keyList.filter { it.isCurrentMonthUnreturnedAlert }
        val backlogRed = keyList.filter { it.isUnreturnedAlert && !it.isCurrentMonthUnreturnedAlert }
        val allUnreturned = keyList.filter { it.isUnreturnedAlert }
        val moveInPending = keyList.filter { it.isMoveInPendingTCode }
        DashboardSummaryUiState(
            todayIso = todayIso,
            todayDisplay = OpsDateTime.todayDisplay(),
            currentMonthShort = OpsDateTime.currentMonthShortLabel(),
            latestKeySi = keyList.maxOfOrNull { it.si } ?: 0,
            novUnreturnedKeys = novUnreturned,
            backlogRedKeys = backlogRed,
            allUnreturnedKeys = allUnreturned,
            moveInPendingKeys = moveInPending,
            todayVisitor = visitorList.firstOrNull { it.dateIso == todayIso },
            footballCount = sportsList.count { it.sport.equals("FOOTBALL", ignoreCase = true) },
            padelCount = sportsList.count { it.sport.equals("PADEL", ignoreCase = true) },
            totalSportsHours = sportsList.sumOf { it.durationPlayed },
            sportsTotalCount = sportsList.size,
            maintenanceCount = maintList.size,
            daily0740 = remList.firstOrNull { it.type == ReminderType.DAILY_0740 },
            daily1530 = remList.firstOrNull { it.type == ReminderType.DAILY_1530 },
            satAudit = remList.firstOrNull { it.type == ReminderType.SAT_AUDIT_0900 },
            openCheckIsrael = remList.firstOrNull { it.id == "open_check_a4_16_israel" && !it.isDone },
            keyReminders = remList.filter { it.type == ReminderType.KEY_NEXT_DAY && !it.isDone }
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardSummaryUiState())

    private val _keyFilter = MutableStateFlow(KeyFilterMode.ALL)
    val keyFilter: StateFlow<KeyFilterMode> = _keyFilter.asStateFlow()

    private val _keyDateFilter = MutableStateFlow("ALL") // "ALL" | "TODAY"
    val keyDateFilter: StateFlow<String> = _keyDateFilter.asStateFlow()

    private val _keyQuery = MutableStateFlow("")
    val keyQuery: StateFlow<String> = _keyQuery.asStateFlow()

    val filteredKeys: StateFlow<List<KeyRegisterEntity>> = combine(
        keys,
        _keyFilter,
        _keyDateFilter,
        _keyQuery
    ) { list, filter, dateFilter, query ->
        val q = query.trim()
        val todayIso = OpsDateTime.todayIso()
        list.filter { item ->
            val matchesFilter = when (filter) {
                KeyFilterMode.ALL -> true
                KeyFilterMode.UNRETURNED -> item.isUnreturnedAlert
                KeyFilterMode.RETURNED -> !item.isUnreturnedAlert
            }
            val matchesDate = when (dateFilter) {
                "TODAY" -> OpsDateTime.matchesDate(item.dateOut, todayIso)
                else -> true
            }
            val matchesQuery = q.isBlank() ||
                item.si.toString().contains(q, ignoreCase = true) ||
                item.flatUnitLocation.contains(q, ignoreCase = true) ||
                item.issuedBy.contains(q, ignoreCase = true) ||
                item.issuedTo.contains(q, ignoreCase = true) ||
                item.returnedBy.contains(q, ignoreCase = true) ||
                item.qidOrNote.contains(q, ignoreCase = true) ||
                item.keyCardType.contains(q, ignoreCase = true) ||
                item.purpose.contains(q, ignoreCase = true) ||
                item.workOrderNumber.contains(q, ignoreCase = true)
            matchesFilter && matchesDate && matchesQuery
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _sportFilter = MutableStateFlow(SportFilter.ALL)
    val sportFilter: StateFlow<SportFilter> = _sportFilter.asStateFlow()

    private val _sportDateFilter = MutableStateFlow("ALL") // "ALL" | "TODAY" | "YESTERDAY"
    val sportDateFilter: StateFlow<String> = _sportDateFilter.asStateFlow()

    private val _sportQuery = MutableStateFlow("")
    val sportQuery: StateFlow<String> = _sportQuery.asStateFlow()

    val filteredSports: StateFlow<List<SportsBookingEntity>> = combine(
        sportsBookings,
        _sportFilter,
        _sportDateFilter,
        _sportQuery
    ) { list, filter, dateFilter, query ->
        val q = query.trim()
        val todayIso = OpsDateTime.todayIso()
        val yesterdayIso = OpsDateTime.yesterdayIso()
        list.filter { item ->
            val matchesFilter = when (filter) {
                SportFilter.ALL -> true
                SportFilter.FOOTBALL -> item.sport.equals("FOOTBALL", ignoreCase = true)
                SportFilter.PADEL -> item.sport.equals("PADEL", ignoreCase = true)
            }
            val matchesDate = when (dateFilter) {
                "TODAY" -> OpsDateTime.matchesDate(item.date, todayIso)
                "YESTERDAY" -> OpsDateTime.matchesDate(item.date, yesterdayIso)
                else -> true
            }
            val matchesQuery = q.isBlank() ||
                item.name.contains(q, ignoreCase = true) ||
                item.unitDetails.contains(q, ignoreCase = true) ||
                item.referenceNo.contains(q, ignoreCase = true) ||
                item.date.contains(q, ignoreCase = true) ||
                OpsDateTime.formatForDisplay(item.date).contains(q, ignoreCase = true) ||
                item.sn.toString() == q
            matchesFilter && matchesDate && matchesQuery
        }.sortedWithLatestDateFirst()
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _visitorQuery = MutableStateFlow("")
    val visitorQuery: StateFlow<String> = _visitorQuery.asStateFlow()

    private val _maintenanceQuery = MutableStateFlow("")
    val maintenanceQuery: StateFlow<String> = _maintenanceQuery.asStateFlow()

    val filteredMaintenance: StateFlow<List<MaintenanceRequestEntity>> = combine(
        maintenanceRequests,
        _maintenanceQuery
    ) { list, query ->
        val q = query.trim()
        val matching = if (q.isBlank()) list else list.filter {
            it.names.contains(q, ignoreCase = true) ||
                it.flatDetails.contains(q, ignoreCase = true) ||
                it.workOrderNumber.contains(q, ignoreCase = true) ||
                it.qidNumber.contains(q, ignoreCase = true) ||
                it.requestDetails.contains(q, ignoreCase = true)
        }
        matching.sortedWithLatestDateFirst()
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _workOrderQuery = MutableStateFlow("")
    val workOrderQuery: StateFlow<String> = _workOrderQuery.asStateFlow()

    private val _workOrderStageFilter = MutableStateFlow(WorkOrderStage.ALL)
    val workOrderStageFilter: StateFlow<WorkOrderStage> = _workOrderStageFilter.asStateFlow()

    val filteredWorkOrders: StateFlow<List<WorkOrderEntity>> = combine(
        workOrders,
        _workOrderQuery,
        _workOrderStageFilter
    ) { list, query, stage ->
        val q = query.trim()
        val normQueryWo = WorkOrderNumberNormalizer.coreKey(q)
        val matching = list.filter { item ->
            val matchesStage = stage == WorkOrderStage.ALL || item.lifecycleStage == stage
            val matchesQuery = q.isBlank() ||
                item.workOrderNumber.contains(q, ignoreCase = true) ||
                (normQueryWo.isNotEmpty() && WorkOrderNumberNormalizer.coreKey(item.workOrderNumber).contains(normQueryWo, ignoreCase = true)) ||
                item.flatUnitLocation.contains(q, ignoreCase = true) ||
                item.tenantName.contains(q, ignoreCase = true) ||
                item.phoneNumber.contains(q, ignoreCase = true) ||
                item.category.contains(q, ignoreCase = true) ||
                item.description.contains(q, ignoreCase = true) ||
                item.pmRepName.contains(q, ignoreCase = true) ||
                item.handedToName.contains(q, ignoreCase = true) ||
                item.remarks.contains(q, ignoreCase = true) ||
                item.sn.toString() == q
            matchesStage && matchesQuery
        }
        matching.sortedWithLatestDateFirst()
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _inspectionDrafts = MutableStateFlow<List<InspectionPhotoDraft>>(emptyList())
    val inspectionDrafts: StateFlow<List<InspectionPhotoDraft>> = _inspectionDrafts.asStateFlow()

    private val _isAnalyzingInspection = MutableStateFlow(false)
    val isAnalyzingInspection: StateFlow<Boolean> = _isAnalyzingInspection.asStateFlow()

    private val _isGeneratingReport = MutableStateFlow(false)
    val isGeneratingReport: StateFlow<Boolean> = _isGeneratingReport.asStateFlow()

    private val _pendingEmailDraft = MutableStateFlow<PendingEmailDraft?>(null)
    val pendingEmailDraft: StateFlow<PendingEmailDraft?> = _pendingEmailDraft.asStateFlow()

    private val _localArchiveFiles = MutableStateFlow<List<LocalArchiveEntry>>(emptyList())
    val localArchiveFiles: StateFlow<List<LocalArchiveEntry>> = _localArchiveFiles.asStateFlow()

    private val _backups = MutableStateFlow<List<BackupRecordInfo>>(emptyList())
    val backups: StateFlow<List<BackupRecordInfo>> = _backups.asStateFlow()

    private val _lastPreImportSnapshotPath = MutableStateFlow<String?>(null)
    val lastPreImportSnapshotPath: StateFlow<String?> = _lastPreImportSnapshotPath.asStateFlow()

    private var pendingWorkspaceTask: PendingWorkspaceTask? = null

    private val _workspaceAuthLauncherRequest = MutableSharedFlow<IntentSenderRequest>()
    val workspaceAuthLauncherRequest: SharedFlow<IntentSenderRequest> = _workspaceAuthLauncherRequest.asSharedFlow()

    private val _aiVisionState = MutableStateFlow<AiVisionUiState>(AiVisionUiState.Idle)
    val aiVisionState: StateFlow<AiVisionUiState> = _aiVisionState.asStateFlow()

    private val _ingestState = MutableStateFlow<RealTimeIngestUiState>(RealTimeIngestUiState.Idle)
    val ingestState: StateFlow<RealTimeIngestUiState> = _ingestState.asStateFlow()

    private val _kahramaaAiState = MutableStateFlow<KahramaaMeterAiUiState>(KahramaaMeterAiUiState.Idle)
    val kahramaaAiState: StateFlow<KahramaaMeterAiUiState> = _kahramaaAiState.asStateFlow()

    private val _kahramaaCustomLogosAvailable = MutableStateFlow(false)
    val kahramaaCustomLogosAvailable: StateFlow<Boolean> = _kahramaaCustomLogosAvailable.asStateFlow()

    @Volatile
    private var cachedIngestBytes: ByteArray? = null
    @Volatile
    private var cachedIngestSourceName: String = ""
    @Volatile
    private var cachedIngestTargetHint: IngestTarget = IngestTarget.AUTO
    private val cachedSheetOverrides = mutableMapOf<String, IngestTarget>()
    private val cachedIgnoredSheetPaths = mutableSetOf<String>()

    private val _softDeleteUndoEvent = MutableSharedFlow<SoftDeleteUndoToken>()
    val softDeleteUndoEvent: SharedFlow<SoftDeleteUndoToken> = _softDeleteUndoEvent.asSharedFlow()

    private val _events = MutableSharedFlow<String>()
    val events: SharedFlow<String> = _events.asSharedFlow()

    @OptIn(FlowPreview::class)
    private fun startBackgroundRtdbAutoSync() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(keys, visitors, sportsBookings, rtdbUrl) { k, v, s, url ->
                Triple(k, v, s) to url.trim()
            }
                .debounce(1500)
                .distinctUntilChanged()
                .collect { (datasets, url) ->
                    if (canEditNow() && url.isNotBlank() && datasets.first.isNotEmpty()) {
                        rtdbMirror.pushAllDatasets(
                            keys = datasets.first,
                            visitors = datasets.second,
                            sports = datasets.third
                        )
                    }
                }
        }
    }

    @OptIn(FlowPreview::class)
    private fun startBackgroundDriveMasterAutoMirror() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                combine(keys, spareKeys, kahramaaAccounts, workOrders) { _, _, _, _ -> Unit },
                visitors,
                maintenanceRequests,
                sportsBookings,
                driveMasterConfig
            ) { _, _, _, _, cfg ->
                cfg
            }
                .debounce(4000)
                .collect { cfg ->
                    if (cfg == null || cfg.masterFileId.isBlank() || !cfg.autoMirrorEnabled) return@collect
                    val role = workspaceRole.value
                    if (!isOwnerAdmin.value ||
                        role != com.example.data.cloud.FirestoreSyncRepository.ROLE_ADMIN
                    ) {
                        return@collect
                    }
                    if (_driveSyncUiState.value is DriveSyncUiState.UpdateAvailable) return@collect
                    val localFp = sync.computeWorkbookFingerprint()
                    if (localFp == cfg.rowFingerprint) return@collect

                    val token = workspace.trySilentAccessToken(app) ?: return@collect
                    _driveSyncUiState.value = DriveSyncUiState.Mirroring

                    val remoteMetaRes = workspace.getDriveFileMetadata(token, cfg.masterFileId)
                    val remoteMeta = remoteMetaRes.getOrNull()
                    if (remoteMeta != null &&
                        remoteMeta.headRevisionId.isNotBlank() &&
                        cfg.headRevisionId.isNotBlank() &&
                        remoteMeta.headRevisionId != cfg.headRevisionId &&
                        remoteMeta.headRevisionId != getLastAppliedDriveRevision() &&
                        remoteMeta.headRevisionId != lastSelfMirroredRevisionId
                    ) {
                        _driveSyncUiState.value = DriveSyncUiState.UpdateAvailable(
                            cfg.copy(
                                headRevisionId = remoteMeta.headRevisionId,
                                driveModifiedTime = remoteMeta.modifiedTime
                            )
                        )
                        return@collect
                    }

                    val xlsxBytes = sync.buildMasterWorkbookXlsxBytes()
                    workspace.uploadMasterWorkbookToDrive(
                        accessToken = token,
                        folderName = cfg.folderName,
                        fileName = cfg.masterFileName.ifBlank { "Masaken_Mesaimeer_Master.xlsx" },
                        bytes = xlsxBytes,
                        existingFileId = cfg.masterFileId
                    ).fold(
                        onSuccess = { meta ->
                            lastSelfMirroredRevisionId = meta.headRevisionId
                            if (meta.headRevisionId.isNotBlank()) {
                                setLastAppliedDriveRevision(meta.headRevisionId)
                            }
                            cloudSync.updateDriveMirrorRevision(
                                headRevisionId = meta.headRevisionId,
                                driveModifiedTime = meta.modifiedTime,
                                rowFingerprint = localFp
                            )
                            _driveSyncUiState.value = DriveSyncUiState.UpToDate(
                                cfg.copy(
                                    headRevisionId = meta.headRevisionId,
                                    driveModifiedTime = meta.modifiedTime,
                                    rowFingerprint = localFp,
                                    lastUpdatedByEmail = currentOperatorEmail().lowercase(Locale.US),
                                    lastUpdatedAtMillis = OpsDateTime.nowMillis()
                                )
                            )
                        },
                        onFailure = { err ->
                            _driveSyncUiState.value = DriveSyncUiState.Error(
                                err.localizedMessage ?: "Drive auto-mirror failed."
                            )
                        }
                    )
                }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                cloudSync.startSessionSync()
                accessStatus.first { it is WorkspaceAccessStatus.Authorized }
                runCatching { _kahramaaCustomLogosAvailable.value = docxLogos.hasCustomLogos() }
                runCatching { refreshLocalArchives() }
                runCatching { refreshBackups() }
                startBackgroundRtdbAutoSync()
                startBackgroundDriveMasterAutoMirror()
                launch(Dispatchers.IO) {
                    driveMasterConfig.collect { cfg ->
                        if (!isOwnerAdmin.value || cfg == null || cfg.masterFileId.isBlank()) {
                            _driveSyncUiState.value = DriveSyncUiState.Unconfigured
                        } else {
                            val rev = cfg.headRevisionId
                            val revChanged = rev.isNotBlank() &&
                                rev != getLastAppliedDriveRevision() &&
                                rev != lastSelfMirroredRevisionId
                            if (revChanged) {
                                val localFp = sync.computeWorkbookFingerprint()
                                if (cfg.rowFingerprint.isNotBlank() && localFp == cfg.rowFingerprint) {
                                    setLastAppliedDriveRevision(rev)
                                    _driveSyncUiState.value = DriveSyncUiState.UpToDate(cfg)
                                } else {
                                    _driveSyncUiState.value = DriveSyncUiState.UpdateAvailable(cfg)
                                }
                            } else if (_driveSyncUiState.value !is DriveSyncUiState.Mirroring) {
                                _driveSyncUiState.value = DriveSyncUiState.UpToDate(cfg)
                            }
                        }
                    }
                }
                com.example.data.cloud.FirestoreSyncWorker.enqueue(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("OpsViewModel", "Startup init error", e)
            }
        }
    }

    override fun onCleared() {
        cloudSync.detachListeners()
        super.onCleared()
    }

    fun setKeyFilter(mode: KeyFilterMode) {
        _keyFilter.value = mode
        _keyQuery.value = ""
        _keyDateFilter.value = "ALL"
    }

    fun jumpToKeySummaryFilter(
        mode: KeyFilterMode,
        dateFilter: String = "ALL",
        query: String = ""
    ) {
        _keyFilter.value = mode
        _keyDateFilter.value = dateFilter
        _keyQuery.value = query
    }

    fun resetAllKeyFilters() {
        _keyFilter.value = KeyFilterMode.ALL
        _keyDateFilter.value = "ALL"
        _keyQuery.value = ""
    }

    fun setKeyDateFilter(mode: String) {
        _keyDateFilter.value = mode
    }

    fun setKeyQuery(query: String) {
        _keyQuery.value = query
    }

    fun setSportFilter(filter: SportFilter) {
        _sportFilter.value = filter
    }

    fun setSportDateFilter(mode: String) {
        _sportDateFilter.value = mode
    }

    fun setSportQuery(query: String) {
        _sportQuery.value = query
    }

    fun setVisitorQuery(query: String) {
        _visitorQuery.value = query
    }

    fun setMaintenanceQuery(query: String) {
        _maintenanceQuery.value = query
    }

    fun setWorkOrderQuery(query: String) {
        _workOrderQuery.value = query
    }

    fun setWorkOrderStageFilter(stage: WorkOrderStage) {
        _workOrderStageFilter.value = stage
    }

    suspend fun allocateNextKeySi(): Int = repo.getNextKeySi()

    suspend fun allocateNextWorkOrderSn(): Int = repo.getNextWorkOrderSn()

    private fun currentOperatorName(): String {
        val user = app.firebaseAuth.currentUser
        return user?.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: user?.email?.trim()?.takeIf { it.isNotBlank() }
            ?: ""
    }

    private fun currentOperatorEmail(): String =
        app.firebaseAuth.currentUser?.email?.trim().orEmpty()

    private fun buildOperatorSignaturePlain(): String {
        val name = currentOperatorName().ifBlank { "Operations Team" }
        val email = currentOperatorEmail()
        return buildString {
            appendLine("Thanks and Kind Regards,")
            appendLine(name)
            append("Masaken Mesaimeer Operations")
            if (email.isNotBlank()) {
                appendLine()
                append("Email: $email")
            }
        }
    }

    fun saveKeyEntry(
        entry: KeyRegisterEntity,
        spareDelta: Int = 0,
        spareMovementType: String = ""
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            val saved = repo.saveKeyEntryWithSpareUpdate(
                entry = entry,
                spareDelta = spareDelta,
                spareMovementType = spareMovementType
            )
            val spareSuffix = when {
                spareDelta > 0 -> " • +$spareDelta office spare key(s)"
                spareDelta < 0 -> " • $spareDelta office spare key(s)"
                else -> ""
            }
            if (!saved) {
                _events.emit("Blocked test record excluded per operational policy.")
            } else if (entry.hasReviewFlag) {
                _events.emit("Saved SI ${entry.si} • Marked NEEDS REVIEW until date/status confirmed.$spareSuffix")
            } else if (entry.isUnreturnedAlert) {
                _events.emit("Saved SI ${entry.si} • Red alert & next-day reminder active.$spareSuffix")
            } else {
                _events.emit("Saved SI ${entry.si} (${entry.status}).$spareSuffix")
            }
        }
    }

    fun markKeyReturned(
        entry: KeyRegisterEntity,
        returnedBy: String,
        dateIn: String,
        timeIn: String,
        spareReturnCount: Int = 0
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.markKeyReturned(entry, returnedBy, dateIn, timeIn, spareReturnCount).fold(
                onSuccess = {
                    val spareSuffix = if (spareReturnCount > 0) " • +$spareReturnCount added to office spare keys" else ""
                    _events.emit("SI ${entry.si} marked returned • Red alert cleared$spareSuffix.")
                },
                onFailure = { err ->
                    _events.emit(err.localizedMessage ?: "Enter Date In and Time In first.")
                }
            )
        }
    }

    fun saveSpareKeyCount(unitCode: String, newCount: Int, notes: String) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.setOrAdjustSpareKey(
                rawUnitCode = unitCode,
                newCount = newCount,
                movementType = SpareKeyMovementType.MANUAL_ADJUST,
                notes = notes
            ).fold(
                onSuccess = { saved ->
                    _events.emit("Saved office spare keys: ${saved.unitCode} = ${saved.officeKeyCount} key(s).")
                },
                onFailure = { err ->
                    _events.emit(err.localizedMessage ?: "Unable to save spare key count.")
                }
            )
        }
    }

    fun deleteSpareKey(unitCode: String) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteSpareKey(unitCode)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun resetZeroStockXlsxSpareKeys() {
        if (!guardOwnerOnly("Only workspace owners can reset 0-key XLSX placeholders.")) return
        viewModelScope.launch {
            runCatching {
                val snapshot = backupManager.createBackup(reason = "pre_spare_reset", isPreImport = true)
                _lastPreImportSnapshotPath.value = snapshot.jsonFile.absolutePath
            }
            val cleared = repo.resetZeroStockXlsxSpareKeys()
            refreshBackups()
            if (cleared > 0) {
                _events.emit("Cleared $cleared 0-key XLSX placeholder(s). Manual and Move-In/Out records kept.")
            } else {
                _events.emit("No 0-key XLSX placeholders found to clear.")
            }
        }
    }

    fun saveKahramaaAccount(account: KahramaaAccountEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.saveKahramaaAccount(account).fold(
                onSuccess = { saved ->
                    _events.emit("Saved Kahramaa details for ${saved.unitCode}.")
                },
                onFailure = { err ->
                    _events.emit(err.localizedMessage ?: "Unable to save Kahramaa record.")
                }
            )
        }
    }

    fun deleteKahramaaAccount(unitCode: String) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteKahramaaAccount(unitCode)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun deleteKeyEntry(si: Int) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteKey(si)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun incrementTodayVisitor() {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            val today = OpsDateTime.todayDisplay()
            repo.incrementTodayVisitor()
            _events.emit("+1 Visitor logged for $today.")
        }
    }

    fun incrementTodayViewing(flatDetails: String) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            val today = OpsDateTime.todayDisplay()
            repo.incrementTodayViewing(flatDetails)
            _events.emit("+1 Viewing (${flatDetails.ifBlank { "Unit" }}) logged for $today.")
        }
    }

    fun saveVisitorDay(day: VisitorDayEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.saveVisitorDay(day)
            _events.emit("Updated PM Visitor log for ${day.displayDate}.")
        }
    }

    fun saveMaintenanceRequest(item: MaintenanceRequestEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.saveMaintenanceRequest(item)
            _events.emit("Saved Maintenance Request ${item.workOrderNumber.ifBlank { "#${item.sn}" }}.")
        }
    }

    fun deleteMaintenanceRequest(sn: Int) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteMaintenanceRequest(sn)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun saveWorkOrder(item: WorkOrderEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.saveWorkOrder(item)
            val label = item.workOrderNumber.ifBlank { "#${item.sn}" }
            _events.emit("Saved Work Order $label.")
        }
    }

    fun deleteWorkOrder(sn: Int) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteWorkOrder(sn)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun saveSportsBooking(booking: SportsBookingEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.saveSportsBooking(booking)
            _events.emit("Saved ${booking.sport} booking for ${booking.name}.")
            val localPath = booking.attachmentPath
            if (!localPath.isNullOrBlank() && booking.attachmentCloudPath.isBlank()) {
                launch {
                    cloudStorage.uploadLocalFile(
                        workspaceId = "masaken_mesaimeer_main",
                        category = "sports",
                        localFilePath = localPath
                    ).onSuccess { cloudPath ->
                        repo.updateSportsAttachmentCloudPath(
                            snHint = booking.sn,
                            date = booking.date,
                            time = booking.time,
                            name = booking.name,
                            cloudPath = cloudPath
                        )
                    }
                }
            }
        }
    }

    fun deleteSportsBooking(sn: Int) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteSportsBooking(sn)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun deleteInspectionReport(id: String) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can delete records.") }
            return
        }
        viewModelScope.launch {
            val token = repo.softDeleteInspectionReport(id)
            if (token != null) {
                _softDeleteUndoEvent.emit(token)
            }
        }
    }

    fun restoreSoftDeleted(token: SoftDeleteUndoToken) {
        if (!guardOwnerOnly("Only workspace owners can restore deleted records.")) return
        viewModelScope.launch {
            repo.restoreSoftDeleted(token)
            _events.emit("Restored ${token.displayLabel}.")
        }
    }

    fun recordPiiReveal(entityType: String, entityKey: String, fieldName: String) {
        if (!canEditNow()) return
        viewModelScope.launch {
            repo.recordPiiReveal(entityType, entityKey, fieldName)
        }
    }

    fun toggleChecklistItem(reminder: OpsReminderEntity, bitIndex: Int) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.toggleReminderChecklist(reminder, bitIndex)
        }
    }

    fun snoozeReminder(reminder: OpsReminderEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.snoozeReminder30Min(reminder)
            _events.emit("Snoozed '${reminder.title}' for 30 minutes.")
        }
    }

    fun markReminderDone(reminder: OpsReminderEntity, done: Boolean) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            repo.setReminderDone(reminder, done)
            _events.emit(if (done) "Marked reminder complete." else "Re-activated reminder.")
        }
    }

    fun previewNotificationNow(reminder: OpsReminderEntity) {
        OpsNotificationHelper.showReminderNotification(app, reminder)
        viewModelScope.launch {
            if (OpsNotificationHelper.hasNotificationPermission(app)) {
                _events.emit("Posted native notification for '${reminder.title}'.")
            } else {
                _events.emit("Enable notification permission to preview system alerts.")
            }
        }
    }

    // --- Firebase Realtime Database Mirror ---

    fun saveRtdbUrl(url: String) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            rtdbMirror.saveRtdbUrl(url).fold(
                onSuccess = {
                    if (url.isNotBlank()) {
                        syncAllToRealtimeDb()
                    } else {
                        _events.emit("Cleared Realtime Database mirror URL.")
                    }
                },
                onFailure = { err ->
                    _events.emit(err.localizedMessage ?: "Invalid Realtime Database URL.")
                }
            )
        }
    }

    fun syncAllToRealtimeDb() {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            rtdbMirror.pushAllDatasets(
                keys = keys.value,
                visitors = visitors.value,
                sports = sportsBookings.value
            ).fold(
                onSuccess = { _events.emit(it) },
                onFailure = { _events.emit(it.localizedMessage ?: "Realtime DB sync failed.") }
            )
        }
    }

    // --- Building Inspection XLSX + Photo Organization ---

    fun addInspectionPhotos(uris: List<Uri>, defaultArea: String = "") {
        if (!guardCanEdit()) return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val cleanArea = defaultArea.trim()
            val added = uris.mapNotNull { uri ->
                val path = archive.importPickedPhotoToLocal(uri, prefix = "insp")
                path?.let {
                    InspectionPhotoDraft(
                        id = UUID.randomUUID().toString(),
                        photoPath = it,
                        area = cleanArea,
                        finding = "",
                        severity = "",
                        actionRequired = "",
                        needsReview = true
                    )
                }
            }
            if (added.isNotEmpty()) {
                _inspectionDrafts.value = _inspectionDrafts.value + added
                _events.emit("Added ${added.size} inspection photo(s) • Review area & findings.")
            } else {
                _events.emit("Could not read selected inspection photo(s).")
            }
        }
    }

    fun addManualInspectionRow(area: String, finding: String, severity: String, actionRequired: String) {
        if (!guardCanEdit()) return
        val cleanArea = area.trim()
        val cleanFinding = finding.trim()
        val cleanSeverity = severity.trim()
        val cleanAction = actionRequired.trim()
        if (cleanArea.isBlank() || cleanFinding.isBlank()) {
            viewModelScope.launch { _events.emit("Area and Finding are required for a manual inspection row.") }
            return
        }
        _inspectionDrafts.value = _inspectionDrafts.value + InspectionPhotoDraft(
            id = UUID.randomUUID().toString(),
            photoPath = "",
            area = cleanArea,
            finding = cleanFinding,
            severity = cleanSeverity.ifBlank { "Minor" },
            actionRequired = cleanAction,
            needsReview = false
        )
    }

    fun updateInspectionDraft(updated: InspectionPhotoDraft) {
        if (!guardCanEdit()) return
        val reviewed = updated.copy(
            needsReview = updated.area.isBlank() || updated.finding.isBlank() || updated.severity.isBlank()
        )
        _inspectionDrafts.value = _inspectionDrafts.value.map {
            if (it.id == updated.id) reviewed else it
        }
    }

    fun removeInspectionDraft(id: String) {
        if (!guardCanEdit()) return
        _inspectionDrafts.value = _inspectionDrafts.value.filterNot { it.id == id }
    }

    fun clearInspectionDrafts() {
        if (!guardCanEdit()) return
        _inspectionDrafts.value = emptyList()
    }

    fun analyzeInspectionPhotosWithAi(buildingName: String, operatorHint: String) {
        if (!guardCanEdit()) return
        val current = _inspectionDrafts.value
        val withPhotos = current.filter { it.photoPath.isNotBlank() }
        if (withPhotos.isEmpty()) {
            viewModelScope.launch { _events.emit("Attach one or more building inspection photos first.") }
            return
        }
        viewModelScope.launch {
            _isAnalyzingInspection.value = true
            inspectionAi.analyzePhotosBatch(buildingName, current, operatorHint).fold(
                onSuccess = { organized ->
                    _inspectionDrafts.value = organized.sortedBy { it.area.lowercase(Locale.ROOT) }
                    _events.emit("AI organized ${withPhotos.size} photo(s) — verify areas & findings marked Needs Review.")
                },
                onFailure = { err ->
                    _events.emit(err.localizedMessage ?: "AI photo organization failed.")
                }
            )
            _isAnalyzingInspection.value = false
        }
    }

    fun generateBuildingInspectionXlsx(
        buildingName: String,
        inspectionDate: String,
        inspectorName: String,
        openEmailComposerAfter: Boolean = false
    ) {
        if (!guardCanEdit()) return
        val current = _inspectionDrafts.value
        if (current.isEmpty()) {
            viewModelScope.launch { _events.emit("Add at least one inspection photo or finding first.") }
            return
        }
        val cleanBuilding = buildingName.trim()
        val cleanInspector = inspectorName.trim()
        if (cleanBuilding.isBlank()) {
            viewModelScope.launch { _events.emit("Enter the Building / Block Name before generating XLSX.") }
            return
        }
        if (cleanInspector.isBlank()) {
            viewModelScope.launch { _events.emit("Enter the Inspector Name before generating XLSX.") }
            return
        }
        if (cleanBuilding.length > 160 || cleanInspector.length > 160) {
            viewModelScope.launch { _events.emit("Building and Inspector names must be under 160 characters.") }
            return
        }
        val incompleteCount = current.count { it.area.isBlank() || it.finding.isBlank() || it.severity.isBlank() }
        if (incompleteCount > 0) {
            viewModelScope.launch {
                _events.emit("Review $incompleteCount incomplete inspection row(s) (area, finding, severity required).")
            }
            return
        }
        val parsedDateRes = OpsDateTime.parseFormDateToIso(inspectionDate.trim())
        if (parsedDateRes.value.isBlank() || parsedDateRes.needsReview) {
            viewModelScope.launch { _events.emit("Enter a valid Inspection Date (dd/MM/yyyy).") }
            return
        }
        val cleanDate = parsedDateRes.value
        val displayDate = OpsDateTime.formatForDisplay(cleanDate)

        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val (saved, draftOrMessage) = withContext(Dispatchers.IO) {
                    val exportItems = current.sortedBy { it.area.lowercase(Locale.ROOT) }.map { item ->
                        val jpeg = if (item.photoPath.isNotBlank()) {
                            archive.loadScaledJpegForExcel(item.photoPath)
                        } else null
                        InspectionExportItem(
                            id = item.id,
                            area = item.area.trim(),
                            finding = item.finding.trim(),
                            severity = item.severity.trim(),
                            actionRequired = item.actionRequired.trim(),
                            jpegBytes = jpeg
                        )
                    }

                    val baos = ByteArrayOutputStream()
                    XlsxEngine.writeInspectionReportXlsx(
                        output = baos,
                        buildingName = cleanBuilding,
                        inspectionDate = displayDate,
                        inspectorName = cleanInspector,
                        items = exportItems
                    )
                    val safeBuildingSlug = cleanBuilding.replace(Regex("[^A-Za-z0-9_-]+"), "_")
                    val safeDateSlug = cleanDate.replace('/', '-')
                    val fileName = "Inspection_${safeBuildingSlug}_${safeDateSlug}.xlsx"

                    val savedFile = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.INSPECTIONS,
                        fileName = fileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = baos.toByteArray()
                    )

                    val areaSummary = current.groupBy { it.area.trim() }
                        .entries
                        .joinToString(", ") { "${it.key} (${it.value.size})" }
                    val reportId = "insp_${OpsDateTime.nowMillis()}"
                    val entity = InspectionReportEntity(
                        id = reportId,
                        buildingName = cleanBuilding,
                        inspectionDate = cleanDate,
                        inspectorName = cleanInspector,
                        itemCount = current.size,
                        summaryNote = areaSummary,
                        localFilePath = savedFile.cacheFile.absolutePath,
                        driveFileId = "",
                        dateNeedsReview = parsedDateRes.needsReview
                    )
                    repo.saveInspectionReport(entity)
                    _localArchiveFiles.value = archive.listCachedArchives()

                    val draft = if (openEmailComposerAfter) {
                        val subject = "Building Inspection Report - $cleanBuilding ($displayDate)"
                        val urgentCount = current.count { it.severity.equals("Urgent", true) }
                        val minorCount = current.count { it.severity.equals("Minor", true) }
                        val plainBody = buildString {
                            appendLine("Dear All,")
                            appendLine()
                            appendLine("Greetings.")
                            appendLine()
                            appendLine("Kindly find attached the building inspection report (.xlsx with embedded inspection photos) for $cleanBuilding dated $displayDate.")
                            appendLine()
                            appendLine("Inspection Items   | ${current.size}")
                            appendLine("Urgent Findings    | $urgentCount")
                            appendLine("Minor Findings     | $minorCount")
                            appendLine("Areas Covered      | $areaSummary")
                            appendLine()
                            append(buildOperatorSignaturePlain())
                        }
                        val htmlBody = buildHtmlReportEmail(
                            greetingLine = "Kindly find attached the building inspection report (.xlsx with embedded inspection photos) for <b>${escapeHtml(cleanBuilding)}</b> dated <b>${escapeHtml(displayDate)}</b>.",
                            tableRows = listOf(
                                "Building" to cleanBuilding,
                                "Inspection Items" to current.size.toString(),
                                "Urgent / Minor" to "$urgentCount Urgent / $minorCount Minor",
                                "Areas Covered" to areaSummary
                            )
                        )
                        PendingEmailDraft(
                            reportType = "INSPECTION",
                            periodLabel = "$cleanBuilding ($displayDate)",
                            defaultSubject = subject,
                            defaultBody = plainBody,
                            htmlBody = htmlBody,
                            attachments = listOf(savedFile),
                            inspectionReportId = reportId
                        )
                    } else null

                    Pair(entity to savedFile, draft)
                }

                val (entity, savedFile) = saved
                launch(Dispatchers.IO) {
                    cloudStorage.uploadLocalFile(
                        workspaceId = "masaken_mesaimeer_main",
                        category = "inspections",
                        localFilePath = savedFile.cacheFile.absolutePath
                    ).onSuccess { cloudPath ->
                        repo.saveInspectionReport(entity.copy(attachmentCloudPath = cloudPath))
                    }
                }

                if (draftOrMessage != null) {
                    _pendingEmailDraft.value = draftOrMessage
                } else {
                    _events.emit("Saved photo-embedded .xlsx to ${savedFile.publicDisplayPath}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Inspection export failed: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    // --- Weekly & Monthly Reports + Mandatory To/CC Email Composer ---

    fun prepareWeeklyReportEmail(
        weekNumber: Int = OpsDateTime.currentReportingWeek().weekNumber,
        startDateLabel: String = OpsDateTime.currentReportingWeek().startLabel,
        endDateLabel: String = OpsDateTime.currentReportingWeek().endLabel,
        dateIsoStart: String = OpsDateTime.currentReportingWeek().startIso,
        dateIsoEnd: String = OpsDateTime.currentReportingWeek().endIso
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val visitorsSnap = visitors.value
                val keysSnap = keys.value
                _pendingEmailDraft.value = withContext(Dispatchers.IO) {
                    val periodVisitors = filterVisitorsForPeriod(visitorsSnap, dateIsoStart, dateIsoEnd)
                    val periodKeys = filterKeysForPeriod(keysSnap, dateIsoStart, dateIsoEnd)
                    val totalVisitors = periodVisitors.sumOf { it.visitorCount }
                    val totalViewings = periodVisitors.sumOf { it.viewingCount }
                    val periodMonthKey = OpsDateTime.monthKeyOf(dateIsoEnd) ?: OpsDateTime.currentMonthKey()
                    val mmPart = periodMonthKey.substringAfter('-', "01")
                    val yyyyPart = periodMonthKey.substringBefore('-')

                    val weekFileName = "WSF-PMD-F-09 - Key- Access card Register -Iss 00- $mmPart-$yyyyPart Week $weekNumber ( $startDateLabel to $endDateLabel).xlsx"
                    val weekKeysBytes = sync.generateKeyRegisterReportXlsxBytes(
                        keysFilter = { key -> isKeyInIsoPeriod(key, dateIsoStart, dateIsoEnd) },
                        sheetTitle = "Week $weekNumber Keys"
                    )
                    val savedFile = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.WEEKLY_MONTHLY,
                        fileName = weekFileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = weekKeysBytes
                    )
                    _localArchiveFiles.value = archive.listCachedArchives()

                    val subject = "Weekly keys log report; Week $weekNumber ( $startDateLabel to $endDateLabel)"
                    val visitorStr = String.format(Locale.US, "%02d", totalVisitors)
                    val viewingStr = String.format(Locale.US, "%02d", totalViewings)
                    val periodKeyCountStr = periodKeys.size.toString()

                    val plainBody = buildString {
                        appendLine("Dear All,")
                        appendLine()
                        appendLine("Greetings.")
                        appendLine()
                        appendLine("Kindly receive attached weekly keys log report; Week $weekNumber ( $startDateLabel to $endDateLabel).")
                        appendLine()
                        appendLine("Key register entries (period)   | $periodKeyCountStr")
                        appendLine("Number of visitors              | $visitorStr")
                        appendLine("Number of vacant flat viewings  | $viewingStr")
                        appendLine()
                        append(buildOperatorSignaturePlain())
                    }
                    val htmlBody = buildHtmlReportEmail(
                        greetingLine = "Kindly receive attached weekly keys log report; Week $weekNumber ( ${escapeHtml(startDateLabel)} to ${escapeHtml(endDateLabel)}).",
                        tableRows = listOf(
                            "Key register entries (period)" to periodKeyCountStr,
                            "Number of visitors" to visitorStr,
                            "Number of vacant flat viewings" to viewingStr
                        )
                    )

                    PendingEmailDraft(
                        reportType = "WEEKLY",
                        periodLabel = "Week $weekNumber ($startDateLabel to $endDateLabel)",
                        defaultSubject = subject,
                        defaultBody = plainBody,
                        htmlBody = htmlBody,
                        attachments = listOf(savedFile)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Weekly report generation failed: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun prepareMonthlyReportEmail(
        monthKey: String = OpsDateTime.currentMonthKey(),
        monthLabel: String = OpsDateTime.currentMonthLabel()
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val keysSnap = keys.value
                val visitorsSnap = visitors.value
                val sportsSnap = sportsBookings.value
                _pendingEmailDraft.value = withContext(Dispatchers.IO) {
                    val monthKeys = filterKeysForMonth(keysSnap, monthKey)
                    val monthVisitorsList = filterVisitorsForMonth(visitorsSnap, monthKey)
                    val totalVisitors = monthVisitorsList.sumOf { it.visitorCount }
                    val totalViewings = monthVisitorsList.sumOf { it.viewingCount }
                    val monthSports = filterSportsForMonth(sportsSnap, monthKey)
                    val fbCount = monthSports.count { it.sport.equals("FOOTBALL", ignoreCase = true) }
                    val pdCount = monthSports.count { it.sport.equals("PADEL", ignoreCase = true) }
                    val totalSportsHours = monthSports.sumOf { it.durationPlayed }

                    val upperMonth = monthLabel.uppercase(Locale.ROOT)
                    val mmPart = monthKey.substringAfter('-', "01")
                    val yyyyPart = monthKey.substringBefore('-')

                    val keyFileName = "WSF-PMD-F-09 - Key- Access card Register -Iss 00- $mmPart-$yyyyPart END OF MONTH REPORT- $upperMonth.xlsx"
                    val visitorsFileName = "PM VISITORS LOG - $upperMonth.xlsx"
                    val sportsFileName = "MM-PADEL-AND-FOOTBALL-COURT-MONTHLY-REPORT-${upperMonth.replace(' ', '-')}.xlsx"

                    val savedKeys = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.WEEKLY_MONTHLY,
                        fileName = keyFileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = sync.generateKeyRegisterReportXlsxBytes(
                            keysFilter = { key -> isKeyInMonth(key, monthKey) },
                            sheetTitle = "$upperMonth Keys"
                        )
                    )
                    val savedVisitors = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.WEEKLY_MONTHLY,
                        fileName = visitorsFileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = sync.generateVisitorsReportXlsxBytes(
                            visitorsFilter = { visitor -> isVisitorInMonth(visitor, monthKey) },
                            sheetTitle = "PM VISITORS $upperMonth",
                            summaryLabel = "SUM ($upperMonth)"
                        )
                    )
                    val savedSports = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.WEEKLY_MONTHLY,
                        fileName = sportsFileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = sync.generateSportsReportXlsxBytes(
                            sportsFilter = { booking -> isSportsInMonth(booking, monthKey) },
                            sheetTitle = monthLabel
                        )
                    )
                    _localArchiveFiles.value = archive.listCachedArchives()

                    val subject = "End of month- $monthLabel Key(s) log & Visitors' log reports"
                    val sportsLine = "${monthSports.size} bookings ($fbCount Football, $pdCount Padel • ${String.format(Locale.US, "%.1f", totalSportsHours)} hrs)"
                    val monthKeyCountStr = monthKeys.size.toString()
                    val plainBody = buildString {
                        appendLine("Dear All,")
                        appendLine()
                        appendLine("Greetings.")
                        appendLine()
                        appendLine("Please receive attached $monthLabel report files for your reference.")
                        appendLine()
                        appendLine("Key register entries ($monthLabel) | $monthKeyCountStr")
                        appendLine("Total number of visitors            | $totalVisitors")
                        appendLine("Total vacant flat viewings          | $totalViewings")
                        appendLine("Football & Padel Court Log          | $sportsLine")
                        appendLine()
                        append(buildOperatorSignaturePlain())
                    }
                    val htmlBody = buildHtmlReportEmail(
                        greetingLine = "Please receive attached <b>${escapeHtml(monthLabel)}</b> report files for your reference.",
                        tableRows = listOf(
                            "Key register entries ($monthLabel)" to monthKeyCountStr,
                            "Total number of visitors" to totalVisitors.toString(),
                            "Total vacant flat viewings" to totalViewings.toString(),
                            "Football & Padel Court Log" to sportsLine
                        )
                    )

                    PendingEmailDraft(
                        reportType = "MONTHLY",
                        periodLabel = monthLabel,
                        defaultSubject = subject,
                        defaultBody = plainBody,
                        htmlBody = htmlBody,
                        attachments = listOf(savedKeys, savedVisitors, savedSports)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Monthly report generation failed: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun dismissEmailDraft() {
        _pendingEmailDraft.value = null
    }

    fun openBacklogWorkbookXlsx(backlogType: String) {
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val saved = withContext(Dispatchers.IO) {
                    val monthLabel = OpsDateTime.currentMonthLabel()
                    val monthSlug = monthLabel.uppercase(Locale.ROOT).replace(' ', '-')
                    val currentYear = OpsDateTime.currentYear()
                    val (subfolder, fileName, bytes) = when (backlogType) {
                        "SPORTS" -> Triple(
                            ArchiveSubfolder.WEEKLY_MONTHLY,
                            "MM-PADEL-AND-FOOTBALL-COURT-$monthSlug.xlsx",
                            sync.generateSportsReportXlsxBytes(sheetTitle = monthLabel)
                        )
                        "KEYS" -> Triple(
                            ArchiveSubfolder.KEY_REGISTER,
                            "WSF-PMD-F-07-MM-KEYS-REGISTER-BACKLOG.xlsx",
                            sync.generateKeyRegisterReportXlsxBytes(sheetTitle = "MM Keys Register")
                        )
                        else -> Triple(
                            ArchiveSubfolder.WEEKLY_MONTHLY,
                            "PM-VISITORS-$currentYear-AND-MAINTENANCE-BACKLOG.xlsx",
                            sync.generateVisitorsAndMaintenanceReportXlsxBytes()
                        )
                    }

                    val artifact = archive.saveExportArtifact(
                        subfolder = subfolder,
                        fileName = fileName,
                        mimeType = LocalFolderArchiveManager.MIME_XLSX,
                        bytes = bytes
                    )
                    _localArchiveFiles.value = archive.listCachedArchives()
                    artifact
                }

                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(saved.shareUri, LocalFolderArchiveManager.MIME_XLSX)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = try {
                    app.startActivity(viewIntent)
                    true
                } catch (_: ActivityNotFoundException) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = LocalFolderArchiveManager.MIME_XLSX
                        putExtra(Intent.EXTRA_STREAM, saved.shareUri)
                        putExtra(Intent.EXTRA_SUBJECT, saved.fileName)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        val chooser = Intent.createChooser(shareIntent, "Open or Share ${saved.fileName}").apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        app.startActivity(chooser)
                        true
                    } catch (_: Exception) {
                        false
                    }
                } catch (_: Exception) {
                    false
                }

                if (launched) {
                    _events.emit("Opened ${saved.fileName} (saved to ${saved.publicDisplayPath})")
                } else {
                    _events.emit("Saved ${saved.fileName} to ${saved.publicDisplayPath}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Could not export XLSX: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun openArchivedFileEmailComposer(entry: LocalArchiveEntry) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            val draft = withContext(Dispatchers.IO) {
                val file = java.io.File(entry.filePath)
                val uri = archive.getShareUriForPath(entry.filePath)
                if (!LocalFolderArchiveManager.isWithinAppStorage(app, file) || !file.exists() || uri == null) {
                    return@withContext null
                }
                val archived = ArchivedFileResult(
                    fileName = entry.fileName,
                    subfolder = ArchiveSubfolder.entries.firstOrNull { it.dirName == entry.subfolderName }
                        ?: ArchiveSubfolder.WEEKLY_MONTHLY,
                    publicDisplayPath = entry.filePath,
                    cacheFile = file,
                    shareUri = uri,
                    mimeType = entry.mimeType,
                    sizeBytes = entry.sizeBytes
                )
                val reportType = when (entry.subfolderName) {
                    ArchiveSubfolder.INSPECTIONS.dirName -> "INSPECTION"
                    ArchiveSubfolder.KAHRAMAA.dirName -> "KAHRAMAA"
                    else -> "WEEKLY"
                }
                PendingEmailDraft(
                    reportType = reportType,
                    periodLabel = entry.fileName,
                    defaultSubject = "Masaken Mesaimeer Ops Report - ${entry.fileName.substringBeforeLast('.')}",
                    defaultBody = "Dear All,\n\nGreetings.\n\nPlease receive attached file for your reference.\n\n${buildOperatorSignaturePlain()}",
                    htmlBody = buildHtmlReportEmail(
                        greetingLine = "Please receive attached file for your reference.",
                        tableRows = listOf("Attachment" to entry.fileName)
                    ),
                    attachments = listOf(archived)
                )
            }
            if (draft == null) {
                _events.emit("Archived file could not be read.")
            } else {
                _pendingEmailDraft.value = draft
            }
        }
    }

    fun sendDraftViaGmailApi(
        activity: Activity,
        draft: PendingEmailDraft,
        toInput: String,
        ccInput: String,
        subject: String,
        bodyText: String,
        alsoUploadToDrive: Boolean
    ) {
        if (!guardCanEdit()) return
        val toParsed = OpsAuthPolicy.parseEmailListStrict(toInput)
        val ccParsed = OpsAuthPolicy.parseEmailListStrict(ccInput)
        if (toParsed.invalidTokens.isNotEmpty() || ccParsed.invalidTokens.isNotEmpty()) {
            val bad = (toParsed.invalidTokens + ccParsed.invalidTokens).joinToString(", ")
            viewModelScope.launch { _events.emit("Invalid email address(es): $bad") }
            return
        }
        val toList = toParsed.validEmails
        val ccList = ccParsed.validEmails
        if (toList.isEmpty()) {
            viewModelScope.launch { _events.emit("Please enter at least one valid To email recipient.") }
            return
        }
        val task = PendingWorkspaceTask.SendEmailAndUpload(
            draft = draft,
            toAddresses = toList,
            ccAddresses = ccList,
            subject = subject.trim(),
            bodyText = bodyText,
            alsoUploadDrive = alsoUploadToDrive
        )
        runWithWorkspaceAuth(activity, task)
    }

    fun uploadDraftToDriveOnly(activity: Activity, draft: PendingEmailDraft) {
        if (!guardCanEdit()) return
        runWithWorkspaceAuth(activity, PendingWorkspaceTask.UploadDraftToDrive(draft))
    }

    fun backupFullSnapshotToPhoneAndDrive(activity: Activity) {
        if (!guardCanEdit()) return
        runWithWorkspaceAuth(activity, PendingWorkspaceTask.BackupFullSnapshotToDrive)
    }

    fun exportBackupToDrive(activity: Activity, backup: BackupRecordInfo) {
        if (!guardCanEdit()) return
        runWithWorkspaceAuth(activity, PendingWorkspaceTask.UploadBackupToDrive(backup))
    }

    fun refreshBackups() {
        viewModelScope.launch {
            _backups.value = backupManager.listBackups()
        }
    }

    fun createManualBackup() {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val created = backupManager.createBackup(reason = "manual", isPreImport = false)
                refreshBackups()
                _events.emit("Created JSON + XLSX backup (${created.recordSummary}).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Backup failed: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun restoreBackup(backup: BackupRecordInfo) {
        if (!guardOwnerOnly("Only workspace owners can restore backups.")) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            backupManager.restoreFromJsonFile(backup.jsonFile, repo, isRollback = false).fold(
                onSuccess = { summary ->
                    refreshBackups()
                    _events.emit("Restored ${summary.restoredKeys} keys, ${summary.restoredVisitors} visitor days, ${summary.restoredSports} sports.")
                },
                onFailure = { err ->
                    _events.emit("Restore failed: ${err.localizedMessage}")
                }
            )
            _isGeneratingReport.value = false
        }
    }

    fun rollbackLastImport() {
        if (!guardOwnerOnly("Only workspace owners can roll back imports.")) return
        val path = _lastPreImportSnapshotPath.value ?: return
        val file = java.io.File(path)
        if (!LocalFolderArchiveManager.isWithinAppStorage(app, file)) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            backupManager.restoreFromJsonFile(file, repo, isRollback = true).fold(
                onSuccess = { summary ->
                    _lastPreImportSnapshotPath.value = null
                    refreshBackups()
                    _events.emit("Rolled back last import (${summary.restoredKeys} keys, ${summary.restoredSports} sports).")
                },
                onFailure = { err ->
                    _events.emit("Rollback failed: ${err.localizedMessage}")
                }
            )
            _isGeneratingReport.value = false
        }
    }

    fun shareBackupFile(file: java.io.File) {
        val uri = backupManager.getShareUri(file)
        if (uri == null) {
            viewModelScope.launch { _events.emit("Backup file unavailable.") }
            return
        }
        val mime = if (file.extension.equals("xlsx", true)) {
            LocalFolderArchiveManager.MIME_XLSX
        } else {
            LocalFolderArchiveManager.MIME_JSON
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            val chooser = Intent.createChooser(intent, "Share ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(chooser)
        } catch (e: Exception) {
            viewModelScope.launch { _events.emit("Unable to share backup: ${e.localizedMessage}") }
        }
    }

    fun dispatchViaMailAppChooser(
        draft: PendingEmailDraft,
        toInput: String,
        ccInput: String,
        subject: String,
        bodyText: String
    ) {
        if (!guardCanEdit()) return
        val toParsed = OpsAuthPolicy.parseEmailListStrict(toInput)
        val ccParsed = OpsAuthPolicy.parseEmailListStrict(ccInput)
        if (toParsed.invalidTokens.isNotEmpty() || ccParsed.invalidTokens.isNotEmpty()) {
            val bad = (toParsed.invalidTokens + ccParsed.invalidTokens).joinToString(", ")
            viewModelScope.launch { _events.emit("Invalid email address(es): $bad") }
            return
        }
        val toList = toParsed.validEmails
        val ccList = ccParsed.validEmails
        if (toList.isEmpty()) {
            viewModelScope.launch { _events.emit("Please enter at least one valid To email recipient before opening Mail App.") }
            return
        }
        val uris = draft.attachments.map { it.shareUri }
        val launched = workspace.launchShareEmailChooser(
            context = app,
            toAddresses = toList,
            ccAddresses = ccList,
            subject = subject.trim(),
            plainBody = bodyText,
            attachmentUris = uris
        )
        viewModelScope.launch {
            if (launched) {
                val dispatch = ReportDispatchEntity(
                    id = "disp_${System.currentTimeMillis()}",
                    reportType = draft.reportType,
                    subject = subject.trim(),
                    periodLabel = draft.periodLabel,
                    recipientsTo = toList.joinToString(", "),
                    recipientsCc = ccList.joinToString(", "),
                    attachmentNames = draft.attachments.joinToString(", ") { it.fileName },
                    localPaths = draft.attachments.joinToString(", ") { it.publicDisplayPath },
                    driveStatus = "Local Share",
                    dispatchChannel = "MAIL_APP_INTENT"
                )
                repo.saveReportDispatch(dispatch)
                _pendingEmailDraft.value = null
                _events.emit("Opened Mail App with ${draft.attachments.size} attachment(s).")
            } else {
                _events.emit("No email app found on device. Use 'Send Directly (Gmail API)' instead.")
            }
        }
    }

    private fun requiresGmailScope(task: PendingWorkspaceTask): Boolean = when (task) {
        is PendingWorkspaceTask.SendEmailAndUpload,
        is PendingWorkspaceTask.SendDailyDigestNow -> true
        is PendingWorkspaceTask.UploadDraftToDrive,
        PendingWorkspaceTask.BackupFullSnapshotToDrive,
        is PendingWorkspaceTask.UploadBackupToDrive,
        is PendingWorkspaceTask.UploadNewMasterToDrive,
        is PendingWorkspaceTask.CheckOrPullDriveMaster,
        PendingWorkspaceTask.MirrorMasterToDriveNow -> false
    }

    private fun runWithWorkspaceAuth(activity: Activity, task: PendingWorkspaceTask) {
        val includeGmail = requiresGmailScope(task)
        viewModelScope.launch {
            _isGeneratingReport.value = true
            pendingWorkspaceTask = task
            when (val auth = workspace.authorizeScopes(activity, includeGmail = includeGmail)) {
                is WorkspaceAuthOutcome.Authorized -> {
                    executeWorkspaceTask(auth.accessToken, task)
                }
                is WorkspaceAuthOutcome.NeedsResolution -> {
                    _isGeneratingReport.value = false
                    _workspaceAuthLauncherRequest.emit(auth.intentSenderRequest)
                }
                is WorkspaceAuthOutcome.Error -> {
                    _isGeneratingReport.value = false
                    pendingWorkspaceTask = null
                    if (task is PendingWorkspaceTask.UploadNewMasterToDrive) {
                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = auth.message)
                    }
                    _events.emit(auth.message)
                }
            }
        }
    }

    fun onWorkspaceAuthLaunchError(message: String) {
        _isGeneratingReport.value = false
        pendingWorkspaceTask = null
        if (_driveDiffPreview.value != null) {
            _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = message)
        }
        viewModelScope.launch {
            _events.emit(message)
        }
    }

    fun onWorkspaceAuthResolutionResult(activity: Activity, data: Intent?) {
        val task = pendingWorkspaceTask ?: return
        val includeGmail = requiresGmailScope(task)
        viewModelScope.launch {
            _isGeneratingReport.value = true
            when (val res = workspace.handleAuthorizationResult(activity, data, includeGmail = includeGmail)) {
                is WorkspaceAuthOutcome.Authorized -> executeWorkspaceTask(res.accessToken, task)
                is WorkspaceAuthOutcome.NeedsResolution -> {
                    _isGeneratingReport.value = false
                    if (task is PendingWorkspaceTask.UploadNewMasterToDrive) {
                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(
                            statusError = "Additional Google Workspace permission needed."
                        )
                    }
                    _events.emit("Additional Google Workspace permission needed.")
                }
                is WorkspaceAuthOutcome.Error -> {
                    _isGeneratingReport.value = false
                    pendingWorkspaceTask = null
                    if (task is PendingWorkspaceTask.UploadNewMasterToDrive) {
                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = res.message)
                    }
                    _events.emit(res.message)
                }
            }
        }
    }

    private suspend fun executeWorkspaceTask(accessToken: String, task: PendingWorkspaceTask) {
        try {
            withContext(Dispatchers.IO) {
                when (task) {
                    is PendingWorkspaceTask.SendEmailAndUpload -> {
                        val draft = task.draft
                        val attachmentsBytes = draft.attachments.mapNotNull { file ->
                            if (file.cacheFile.exists()) {
                                EmailAttachmentBytes(
                                    fileName = file.fileName,
                                    mimeType = file.mimeType,
                                    bytes = file.cacheFile.readBytes()
                                )
                            } else null
                        }
                        var driveStatus = "Skipped"
                        var firstDriveId = ""
                        if (task.alsoUploadDrive) {
                            val uploadedIds = mutableListOf<String>()
                            for (file in draft.attachments) {
                                val bytes = if (file.cacheFile.exists()) file.cacheFile.readBytes() else continue
                                val up = workspace.uploadToDriveFolder(
                                    accessToken = accessToken,
                                    subfolderName = file.subfolder.dirName,
                                    fileName = file.fileName,
                                    mimeType = file.mimeType,
                                    bytes = bytes
                                )
                                up.onSuccess {
                                    uploadedIds.add(it.fileId)
                                    if (firstDriveId.isBlank()) firstDriveId = it.fileId
                                }
                            }
                            driveStatus = if (uploadedIds.size == draft.attachments.size) {
                                "Uploaded (${uploadedIds.size} file(s))"
                            } else {
                                "Partial (${uploadedIds.size}/${draft.attachments.size})"
                            }
                        }

                        val gmailResult = workspace.sendEmailViaGmailApi(
                            accessToken = accessToken,
                            toAddresses = task.toAddresses,
                            ccAddresses = task.ccAddresses,
                            subject = task.subject,
                            plainBody = task.bodyText,
                            htmlBody = draft.htmlBody,
                            attachments = attachmentsBytes
                        )
                        gmailResult.fold(
                            onSuccess = {
                                if (draft.inspectionReportId != null && firstDriveId.isNotBlank()) {
                                    val existing = inspectionReports.value.firstOrNull { it.id == draft.inspectionReportId }
                                    if (existing != null) {
                                        repo.saveInspectionReport(existing.copy(driveFileId = firstDriveId))
                                    }
                                }
                                repo.saveReportDispatch(
                                    ReportDispatchEntity(
                                        id = "disp_${System.currentTimeMillis()}",
                                        reportType = draft.reportType,
                                        subject = task.subject,
                                        periodLabel = draft.periodLabel,
                                        recipientsTo = task.toAddresses.joinToString(", "),
                                        recipientsCc = task.ccAddresses.joinToString(", "),
                                        attachmentNames = draft.attachments.joinToString(", ") { it.fileName },
                                        localPaths = draft.attachments.joinToString(", ") { it.publicDisplayPath },
                                        driveStatus = driveStatus,
                                        dispatchChannel = "GMAIL_API"
                                    )
                                )
                                _pendingEmailDraft.value = null
                                _events.emit("Sent via Gmail to ${task.toAddresses.joinToString(", ")} • Drive: $driveStatus")
                            },
                            onFailure = { err ->
                                _events.emit(err.localizedMessage ?: "Gmail send failed.")
                            }
                        )
                    }

                    is PendingWorkspaceTask.UploadDraftToDrive -> {
                        val draft = task.draft
                        var uploadedCount = 0
                        var firstId = ""
                        draft.attachments.forEach { file ->
                            if (file.cacheFile.exists()) {
                                workspace.uploadToDriveFolder(
                                    accessToken = accessToken,
                                    subfolderName = file.subfolder.dirName,
                                    fileName = file.fileName,
                                    mimeType = file.mimeType,
                                    bytes = file.cacheFile.readBytes()
                                ).onSuccess {
                                    uploadedCount++
                                    if (firstId.isBlank()) firstId = it.fileId
                                }
                            }
                        }
                        if (draft.inspectionReportId != null && firstId.isNotBlank()) {
                            val existing = inspectionReports.value.firstOrNull { it.id == draft.inspectionReportId }
                            if (existing != null) {
                                repo.saveInspectionReport(existing.copy(driveFileId = firstId))
                            }
                        }
                        repo.saveReportDispatch(
                            ReportDispatchEntity(
                                id = "disp_${System.currentTimeMillis()}",
                                reportType = draft.reportType,
                                subject = draft.defaultSubject,
                                periodLabel = draft.periodLabel,
                                recipientsTo = "-",
                                recipientsCc = "-",
                                attachmentNames = draft.attachments.joinToString(", ") { it.fileName },
                                localPaths = draft.attachments.joinToString(", ") { it.publicDisplayPath },
                                driveStatus = "Uploaded ($uploadedCount/${draft.attachments.size})",
                                dispatchChannel = "DRIVE_ARCHIVE_ONLY"
                            )
                        )
                        _pendingEmailDraft.value = null
                        _events.emit("Saved & uploaded $uploadedCount/${draft.attachments.size} file(s) to Google Drive.")
                    }

                    is PendingWorkspaceTask.BackupFullSnapshotToDrive -> {
                        val bytes = sync.buildFullSnapshotJsonBytes()
                        val dateStamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).apply {
                            timeZone = OpsDateTime.QATAR_TZ
                        }.format(Date(OpsDateTime.nowMillis()))
                        val fileName = "Masaken_Mesaimeer_Backup_$dateStamp.json"
                        val archived = archive.saveExportArtifact(
                            subfolder = ArchiveSubfolder.BACKUPS,
                            fileName = fileName,
                            mimeType = LocalFolderArchiveManager.MIME_JSON,
                            bytes = bytes
                        )
                        _localArchiveFiles.value = archive.listCachedArchives()
                        workspace.uploadToDriveFolder(
                            accessToken = accessToken,
                            subfolderName = ArchiveSubfolder.BACKUPS.dirName,
                            fileName = fileName,
                            mimeType = LocalFolderArchiveManager.MIME_JSON,
                            bytes = bytes
                        ).fold(
                            onSuccess = {
                                _events.emit("Backup saved locally (${archived.publicDisplayPath}) & uploaded to Drive.")
                            },
                            onFailure = { err ->
                                _events.emit("Saved locally, Drive backup failed: ${err.localizedMessage}")
                            }
                        )
                    }

                    is PendingWorkspaceTask.UploadBackupToDrive -> {
                        val b = task.backup
                        val filesToUpload = listOfNotNull(b.jsonFile, b.xlsxFile).filter { it.exists() }
                        var uploaded = 0
                        for (f in filesToUpload) {
                            val mime = if (f.extension.equals("xlsx", true)) {
                                LocalFolderArchiveManager.MIME_XLSX
                            } else {
                                LocalFolderArchiveManager.MIME_JSON
                            }
                            workspace.uploadToDriveFolder(
                                accessToken = accessToken,
                                subfolderName = ArchiveSubfolder.BACKUPS.dirName,
                                fileName = f.name,
                                mimeType = mime,
                                bytes = f.readBytes()
                            ).onSuccess { uploaded++ }
                        }
                        _events.emit("Uploaded $uploaded/${filesToUpload.size} backup file(s) to Google Drive.")
                    }

                    is PendingWorkspaceTask.UploadNewMasterToDrive -> {
                        if (!isOwnerAdmin.value) {
                            _events.emit("Only primary owners can upload or modify the master workbook.")
                            return@withContext
                        }
                        _driveSyncUiState.value = DriveSyncUiState.Mirroring
                        val uploaderLower = currentOperatorEmail().lowercase(Locale.US)
                        val uploadRes = workspace.uploadMasterWorkbookToDrive(
                            accessToken = accessToken,
                            folderName = com.example.data.cloud.GoogleWorkspaceService.DRIVE_ROOT_FOLDER,
                            fileName = task.fileName,
                            bytes = task.bytes,
                            existingFileId = task.existingMasterFileId
                        )
                        uploadRes.fold(
                            onSuccess = { meta ->
                                val ownerEmails = com.example.data.cloud.OpsAuthPolicy.OWNER_ADMIN_EMAILS.toList()
                                val shareRes = workspace.shareDriveFileWithStaffEmails(
                                    accessToken = accessToken,
                                    fileId = meta.fileId,
                                    emails = ownerEmails,
                                    ownerEmailLower = uploaderLower,
                                    revokeUnlistedUsers = true
                                )
                                sync.commitBundle(task.bundle, repo, task.sourceLabel).fold(
                                    onSuccess = { commitResult ->
                                        _lastPreImportSnapshotPath.value = commitResult.preImportSnapshotPath
                                        _backups.value = backupManager.listBackups()
                                        val freshFp = sync.computeWorkbookFingerprint()
                                        lastSelfMirroredRevisionId = meta.headRevisionId
                                        if (meta.headRevisionId.isNotBlank()) {
                                            setLastAppliedDriveRevision(meta.headRevisionId)
                                        }
                                        cloudSync.saveNewOrReplacedDriveMaster(
                                            meta = meta,
                                            folderId = meta.folderId,
                                            rowFingerprint = freshFp
                                        ).fold(
                                            onSuccess = {
                                                _driveDiffPreview.value = null
                                                cloudSync.syncPendingRecordsBatch(includeFailed = false)
                                                val sharedCount = shareRes.getOrDefault(0)
                                                _events.emit(
                                                    "Linked owner-only master ${meta.fileName} to Drive • Shared with $sharedCount primary owner(s) • ${commitResult.message}"
                                                )
                                            },
                                            onFailure = { err ->
                                                val msg = err.localizedMessage ?: "Could not save Drive master link."
                                                _driveSyncUiState.value = DriveSyncUiState.Error(msg)
                                                _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = msg)
                                                _events.emit(msg)
                                            }
                                        )
                                    },
                                    onFailure = { err ->
                                        val msg = err.localizedMessage ?: "Uploaded to Drive, but local import failed."
                                        _driveSyncUiState.value = DriveSyncUiState.Error(msg)
                                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = msg)
                                        _events.emit(msg)
                                    }
                                )
                            },
                            onFailure = { err ->
                                val msg = err.localizedMessage ?: "Google Drive master upload failed."
                                _driveSyncUiState.value = DriveSyncUiState.Error(msg)
                                _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = msg)
                                _events.emit(msg)
                            }
                        )
                    }

                    is PendingWorkspaceTask.CheckOrPullDriveMaster -> {
                        if (!isOwnerAdmin.value) {
                            _events.emit("Only primary owners can check the Drive master workbook.")
                            return@withContext
                        }
                        val cfg = driveMasterConfig.value
                        if (cfg == null || cfg.masterFileId.isBlank()) {
                            _events.emit("No master Google Drive workbook is linked yet.")
                            return@withContext
                        }
                        workspace.getDriveFileMetadata(accessToken, cfg.masterFileId).fold(
                            onSuccess = { meta ->
                                val remoteChanged = meta.headRevisionId.isBlank() ||
                                    meta.headRevisionId != getLastAppliedDriveRevision() ||
                                    meta.headRevisionId != cfg.headRevisionId
                                if (!remoteChanged && !task.openDiffOnChange) {
                                    _driveSyncUiState.value = DriveSyncUiState.UpToDate(cfg)
                                    _events.emit("Shared Drive master workbook is already up to date.")
                                    return@fold
                                }
                                workspace.downloadDriveFileBytes(accessToken, cfg.masterFileId).fold(
                                    onSuccess = { bytes ->
                                        sync.previewImportFromBytes(
                                            sourceLabel = "Drive Master: ${meta.fileName}",
                                            bytes = bytes
                                        ).fold(
                                            onSuccess = { preview ->
                                                if (preview.totalNewCount == 0 && preview.totalChangedCount == 0) {
                                                    if (meta.headRevisionId.isNotBlank()) {
                                                        setLastAppliedDriveRevision(meta.headRevisionId)
                                                        lastSelfMirroredRevisionId = meta.headRevisionId
                                                    }
                                                    _driveSyncUiState.value = DriveSyncUiState.UpToDate(
                                                        cfg.copy(
                                                            headRevisionId = meta.headRevisionId.ifBlank { cfg.headRevisionId },
                                                            driveModifiedTime = meta.modifiedTime.ifBlank { cfg.driveModifiedTime }
                                                        )
                                                    )
                                                    _events.emit("Drive master checked (${preview.totalUnchangedCount} rows match app data).")
                                                } else {
                                                    _driveDiffPreview.value = DriveDiffPreviewState(
                                                        preview = preview,
                                                        remoteMeta = meta,
                                                        isInitialUpload = false
                                                    )
                                                }
                                            },
                                            onFailure = { err ->
                                                _events.emit(err.localizedMessage ?: "Could not parse Drive workbook.")
                                            }
                                        )
                                    },
                                    onFailure = { err ->
                                        _events.emit(err.localizedMessage ?: "Could not download Drive workbook.")
                                    }
                                )
                            },
                            onFailure = { err ->
                                _events.emit(err.localizedMessage ?: "Could not inspect Drive workbook metadata.")
                            }
                        )
                    }

                    PendingWorkspaceTask.MirrorMasterToDriveNow -> {
                        if (!isOwnerAdmin.value) {
                            _events.emit("Only primary owners can mirror to the Drive master workbook.")
                            return@withContext
                        }
                        val cfg = driveMasterConfig.value
                        if (cfg == null || cfg.masterFileId.isBlank()) {
                            _events.emit("Link a master workbook in Google Drive first.")
                            return@withContext
                        }
                        _driveSyncUiState.value = DriveSyncUiState.Mirroring
                        val fp = sync.computeWorkbookFingerprint()
                        val xlsxBytes = sync.buildMasterWorkbookXlsxBytes()
                        workspace.uploadMasterWorkbookToDrive(
                            accessToken = accessToken,
                            folderName = cfg.folderName,
                            fileName = cfg.masterFileName.ifBlank { "Masaken_Mesaimeer_Master.xlsx" },
                            bytes = xlsxBytes,
                            existingFileId = cfg.masterFileId
                        ).fold(
                            onSuccess = { meta ->
                                lastSelfMirroredRevisionId = meta.headRevisionId
                                if (meta.headRevisionId.isNotBlank()) {
                                    setLastAppliedDriveRevision(meta.headRevisionId)
                                }
                                cloudSync.updateDriveMirrorRevision(
                                    headRevisionId = meta.headRevisionId,
                                    driveModifiedTime = meta.modifiedTime,
                                    rowFingerprint = fp
                                )
                                _driveSyncUiState.value = DriveSyncUiState.UpToDate(
                                    cfg.copy(
                                        headRevisionId = meta.headRevisionId,
                                        driveModifiedTime = meta.modifiedTime,
                                        rowFingerprint = fp,
                                        lastUpdatedByEmail = currentOperatorEmail().lowercase(Locale.US),
                                        lastUpdatedAtMillis = OpsDateTime.nowMillis()
                                    )
                                )
                                _events.emit("Mirrored latest app changes to Drive master ${meta.fileName}.")
                            },
                            onFailure = { err ->
                                _driveSyncUiState.value = DriveSyncUiState.Error(
                                    err.localizedMessage ?: "Drive mirror failed."
                                )
                                _events.emit(err.localizedMessage ?: "Drive mirror failed.")
                            }
                        )
                    }

                    is PendingWorkspaceTask.SendDailyDigestNow -> {
                        when (
                            val outcome = DailyChangeDigestManager.dispatchDailyDigest(
                                app = app,
                                accessTokenOverride = accessToken,
                                forceSend = task.forceSend
                            )
                        ) {
                            is DigestDispatchOutcome.Sent -> {
                                _dailyDigestPreview.value = null
                                _events.emit("Sent 7:00 PM summary (${outcome.report.totalChanges} changes) to ${digestConfig.value?.recipientEmail ?: DailyChangeDigestManager.DEFAULT_RECIPIENT}.")
                            }
                            is DigestDispatchOutcome.AlreadySentToday -> {
                                _events.emit("Today's daily change summary was already sent.")
                            }
                            DigestDispatchOutcome.Disabled -> {
                                _events.emit("Daily 7:00 PM summary is disabled in settings.")
                            }
                            is DigestDispatchOutcome.NeedsUserUnlock -> {
                                _events.emit(outcome.message)
                            }
                            is DigestDispatchOutcome.Failed -> {
                                _events.emit(outcome.message)
                            }
                        }
                    }
                }
            }
        } finally {
            pendingWorkspaceTask = null
            _isGeneratingReport.value = false
        }
    }

    private fun resolvePickedDisplayName(uri: Uri): String {
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Masaken_Master.xlsx"
    }

    fun previewMasterWorkbookForDriveUpload(uri: Uri) {
        if (!isOwnerAdmin.value) {
            viewModelScope.launch { _events.emit("Only workspace owners can upload or replace the master workbook.") }
            return
        }
        val existing = driveMasterConfig.value
        val meLower = currentOperatorEmail().lowercase(Locale.US)
        if (existing != null &&
            existing.masterFileId.isNotBlank() &&
            existing.uploaderEmail.isNotBlank() &&
            !existing.uploaderEmail.equals(meLower, ignoreCase = true)
        ) {
            viewModelScope.launch {
                _events.emit("Only the original uploader (${existing.uploaderEmail}) can replace or unlink this master workbook.")
            }
            return
        }
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val (fileName, previewResult) = withContext(Dispatchers.IO) {
                    val resolvedName = resolvePickedDisplayName(uri)
                    val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                        val maxBytes = 25L * 1024L * 1024L
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > maxBytes) {
                                throw IllegalStateException("Workbook exceeds 25 MB limit.")
                            }
                            baos.write(buf, 0, r)
                        }
                        baos.toByteArray()
                    } ?: throw IllegalStateException("Unable to read selected .xlsx file.")
                    val previewRes = sync.previewImportFromBytes(sourceLabel = resolvedName, bytes = bytes)
                    Triple(resolvedName, bytes, previewRes)
                }.let { (resolvedName, bytes, previewRes) ->
                    resolvedName to (bytes to previewRes)
                }
                val (bytes, previewRes) = previewResult
                previewRes.fold(
                    onSuccess = { preview ->
                        if (preview.totalRows == 0) {
                            val diag = preview.bundle.sheetDiagnostics.firstOrNull().orEmpty()
                            val detailSuffix = if (diag.isNotBlank()) " [$diag]" else ""
                            _events.emit("No Key, Visitor, Maintenance, Work Orders, or Sports rows found in $fileName.$detailSuffix")
                        } else {
                            _driveDiffPreview.value = DriveDiffPreviewState(
                                preview = preview,
                                pendingBytes = bytes,
                                pendingFileName = fileName,
                                isInitialUpload = true
                            )
                        }
                    },
                    onFailure = { err ->
                        _events.emit(err.localizedMessage ?: "Failed to read .xlsx file.")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(e.localizedMessage ?: "Could not load selected workbook.")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun confirmDriveDiffPreview(activity: Activity) {
        if (!guardOwnerOnly("Only primary owners can view or change the master workbook.")) return
        val state = _driveDiffPreview.value ?: return
        _driveDiffPreview.value = state.copy(statusError = null)
        if (state.isInitialUpload) {
            val bytes = state.pendingBytes
            if (bytes == null) {
                _driveDiffPreview.value = state.copy(statusError = "Selected workbook bytes are missing. Please pick the .xlsx file again.")
                return
            }
            val existing = driveMasterConfig.value
            val meLower = currentOperatorEmail().lowercase(Locale.US)
            val existingMasterId = existing?.masterFileId?.takeIf {
                it.isNotBlank() && existing.uploaderEmail.equals(meLower, ignoreCase = true)
            }
            runWithWorkspaceAuth(
                activity = activity,
                task = PendingWorkspaceTask.UploadNewMasterToDrive(
                    bundle = state.preview.bundle,
                    bytes = bytes,
                    fileName = state.pendingFileName.ifBlank { "Masaken_Master.xlsx" },
                    sourceLabel = state.preview.sourceLabel,
                    existingMasterFileId = existingMasterId
                )
            )
            return
        }

        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                sync.commitBundle(state.preview.bundle, repo, state.preview.sourceLabel).fold(
                    onSuccess = { result ->
                        _lastPreImportSnapshotPath.value = result.preImportSnapshotPath
                        refreshBackups()
                        val revId = state.remoteMeta?.headRevisionId.orEmpty()
                        if (revId.isNotBlank()) {
                            setLastAppliedDriveRevision(revId)
                            lastSelfMirroredRevisionId = revId
                        }
                        cloudSync.syncPendingRecordsBatch(includeFailed = true)
                        driveMasterConfig.value?.let { cfg ->
                            _driveSyncUiState.value = DriveSyncUiState.UpToDate(cfg)
                        }
                        _driveDiffPreview.value = null
                        _events.emit(result.message)
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Failed to apply Drive changes."
                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = msg)
                        _events.emit(msg)
                    }
                )
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun applyDriveDiffToAppOnly() {
        if (!guardOwnerOnly("Only primary owners can apply master workbook changes.")) return
        val state = _driveDiffPreview.value ?: return
        _driveDiffPreview.value = state.copy(statusError = null)
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                sync.commitBundle(state.preview.bundle, repo, state.preview.sourceLabel).fold(
                    onSuccess = { result ->
                        _lastPreImportSnapshotPath.value = result.preImportSnapshotPath
                        refreshBackups()
                        cloudSync.syncPendingRecordsBatch(includeFailed = true)
                        _driveDiffPreview.value = null
                        _events.emit("${result.message} (Synced to app & Firestore team live without Drive)")
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: "Failed to import workbook rows."
                        _driveDiffPreview.value = _driveDiffPreview.value?.copy(statusError = msg)
                        _events.emit(msg)
                    }
                )
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun dismissDriveDiffPreview() {
        _driveDiffPreview.value = null
    }

    fun dismissDriveUpdateBanner() {
        if (!guardOwnerOnly("Only primary owners can manage master workbook updates.")) return
        val current = _driveSyncUiState.value
        val cfg = (current as? DriveSyncUiState.UpdateAvailable)?.config ?: driveMasterConfig.value ?: return
        if (cfg.headRevisionId.isNotBlank()) {
            setLastAppliedDriveRevision(cfg.headRevisionId)
            lastSelfMirroredRevisionId = cfg.headRevisionId
        }
        _driveSyncUiState.value = DriveSyncUiState.UpToDate(cfg)
    }

    fun checkDriveForUpdates(activity: Activity) {
        if (!guardOwnerOnly("Only primary owners can check the Drive master workbook.")) return
        viewModelScope.launch {
            val token = workspace.trySilentAccessToken(app, includeGmail = false)
            if (!token.isNullOrBlank()) {
                _isGeneratingReport.value = true
                executeWorkspaceTask(token, PendingWorkspaceTask.CheckOrPullDriveMaster(openDiffOnChange = true))
            } else {
                runWithWorkspaceAuth(activity, PendingWorkspaceTask.CheckOrPullDriveMaster(openDiffOnChange = true))
            }
        }
    }

    fun mirrorMasterToDriveNow(activity: Activity) {
        if (!guardOwnerOnly("Only primary owners can modify or mirror the Drive master workbook.")) return
        viewModelScope.launch {
            val token = workspace.trySilentAccessToken(app, includeGmail = false)
            if (!token.isNullOrBlank()) {
                _isGeneratingReport.value = true
                executeWorkspaceTask(token, PendingWorkspaceTask.MirrorMasterToDriveNow)
            } else {
                runWithWorkspaceAuth(activity, PendingWorkspaceTask.MirrorMasterToDriveNow)
            }
        }
    }

    fun unlinkMasterFromDrive() {
        val existing = driveMasterConfig.value
        val meLower = currentOperatorEmail().lowercase(Locale.US)
        if (!isOwnerAdmin.value ||
            (existing != null && existing.uploaderEmail.isNotBlank() && !existing.uploaderEmail.equals(meLower, ignoreCase = true))
        ) {
            viewModelScope.launch {
                _events.emit("Only the original master uploader can unlink or remove the Drive master link.")
            }
            return
        }
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.clearDriveMasterLink().fold(
                    onSuccess = {
                        setLastAppliedDriveRevision("")
                        lastSelfMirroredRevisionId = null
                        _driveSyncUiState.value = DriveSyncUiState.Unconfigured
                        _events.emit("Unlinked shared Drive master workbook (file preserved in Google Drive).")
                    },
                    onFailure = { err ->
                        _events.emit(err.localizedMessage ?: "Failed to unlink master workbook.")
                    }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    fun previewTodayDigest() {
        viewModelScope.launch {
            val auditSnap = auditLogs.value
            val keysSnap = keys.value
            val visitorsSnap = visitors.value
            val maintSnap = maintenanceRequests.value
            val sportsSnap = sportsBookings.value
            _dailyDigestPreview.value = withContext(Dispatchers.Default) {
                DailyChangeDigestManager.compileDailyDigest(
                    dateIso = OpsDateTime.todayIso(),
                    auditLogs = auditSnap,
                    keys = keysSnap,
                    visitors = visitorsSnap,
                    maintenance = maintSnap,
                    sports = sportsSnap
                )
            }
        }
    }

    fun dismissDigestPreview() {
        _dailyDigestPreview.value = null
    }

    fun sendTodayDigestNow(activity: Activity) {
        if (!guardCanEdit()) return
        _dailyDigestPreview.value = null
        viewModelScope.launch {
            val token = workspace.trySilentAccessToken(app)
            if (!token.isNullOrBlank()) {
                _isGeneratingReport.value = true
                executeWorkspaceTask(token, PendingWorkspaceTask.SendDailyDigestNow(forceSend = true))
            } else {
                runWithWorkspaceAuth(activity, PendingWorkspaceTask.SendDailyDigestNow(forceSend = true))
            }
        }
    }

    fun saveDigestSettings(enabled: Boolean, recipientEmail: String, includeXlsx: Boolean) {
        if (!guardOwnerOnly("Only workspace owners can edit daily digest settings.")) return
        viewModelScope.launch {
            _isAdminActionBusy.value = true
            try {
                cloudSync.saveDigestConfig(enabled, recipientEmail, includeXlsx).fold(
                    onSuccess = { _events.emit("Saved 7:00 PM daily change digest settings.") },
                    onFailure = { err -> _events.emit(err.localizedMessage ?: "Could not update digest settings.") }
                )
            } finally {
                _isAdminActionBusy.value = false
            }
        }
    }

    fun consumeDigestNotificationTrigger() {
        previewTodayDigest()
    }

    fun refreshLocalArchives() {
        viewModelScope.launch {
            _localArchiveFiles.value = archive.listCachedArchives()
        }
    }

    private fun parseEmailList(raw: String): List<String> =
        OpsAuthPolicy.parseEmailListStrict(raw).validEmails

    internal fun buildHtmlReportEmail(
        greetingLine: String,
        tableRows: List<Pair<String, String>>
    ): String {
        val opName = escapeHtml(currentOperatorName().ifBlank { "Operations Team" })
        val opEmail = escapeHtml(currentOperatorEmail())
        return buildString {
            append("<div style=\"font-family:Calibri,Arial,sans-serif;font-size:14px;color:#111827;line-height:1.5;max-width:560px;\">")
            append("<div style=\"border:1px solid #0F172A;border-radius:4px;overflow:hidden;margin-bottom:14px;\">")
            append("<div style=\"background-color:#0F172A;color:#FFFFFF;padding:10px 14px;text-align:center;\">")
            append("<div style=\"font-size:13px;font-weight:bold;letter-spacing:0.3px;\">Property Management Department &bull; Waseef</div>")
            append("<div style=\"font-size:12px;color:#CBD5E1;margin-top:2px;\">MASAKEN MESAIMEER OPERATIONS</div>")
            append("</div>")
            append("<table style=\"border-collapse:collapse;width:100%;font-size:12px;\">")
            append("<tr>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;background-color:#F1F5F9;font-weight:bold;\">Property</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;\">MASAKEN MESAIMEER</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;background-color:#F1F5F9;font-weight:bold;\">Portfolio</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;padding:5px 10px;text-align:center;font-weight:bold;\">A</td>")
            append("</tr>")
            append("<tr>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;background-color:#F1F5F9;font-weight:bold;\">Location</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;\">MESAIMEER ABU HAMOR</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;border-right:1px solid #CBD5E1;padding:5px 10px;background-color:#F1F5F9;font-weight:bold;\">PM</td>")
            append("<td style=\"border-top:1px solid #CBD5E1;padding:5px 10px;text-align:center;\">MASAKEN MESAIMEER</td>")
            append("</tr>")
            append("</table>")
            append("</div>")
            append("<p>Dear All,</p>")
            append("<p>Greetings.</p>")
            append("<p>$greetingLine</p>")
            append("<table style=\"border-collapse:collapse;width:100%;margin:14px 0;border:1px solid #CBD5E1;\">")
            append("<thead><tr style=\"background-color:#0F172A;color:#FFFFFF;\">")
            append("<th style=\"padding:8px 12px;text-align:left;font-size:13px;border:1px solid #0F172A;\">Report Item</th>")
            append("<th style=\"padding:8px 12px;text-align:right;font-size:13px;border:1px solid #0F172A;\">Summary</th>")
            append("</tr></thead><tbody>")
            tableRows.forEachIndexed { idx, (k, v) ->
                val bg = if (idx % 2 == 1) "#F8FAFC" else "#FFFFFF"
                append("<tr style=\"background-color:$bg;\">")
                append("<td style=\"border:1px solid #CBD5E1;padding:7px 12px;color:#334155;\">${escapeHtml(k)}</td>")
                append("<td style=\"border:1px solid #CBD5E1;padding:7px 12px;text-align:right;font-weight:bold;color:#0F172A;\">${escapeHtml(v)}</td>")
                append("</tr>")
            }
            append("</tbody></table>")
            append("<p>Thanks and Kind Regards,<br/>")
            append("<b>$opName</b><br/>")
            append("Masaken Mesaimeer Operations")
            if (opEmail.isNotBlank()) {
                append("<br/>Email: $opEmail")
            }
            append("</p></div>")
        }
    }

    companion object {
        fun isKeyInIsoPeriod(entry: KeyRegisterEntity, startIso: String, endIso: String): Boolean =
            OpsDateTime.isDateInIsoRange(entry.dateOut, startIso, endIso) ||
                OpsDateTime.isDateInIsoRange(entry.dateIn, startIso, endIso)

        fun filterKeysForPeriod(
            keys: List<KeyRegisterEntity>,
            startIso: String,
            endIso: String
        ): List<KeyRegisterEntity> = keys.filter { isKeyInIsoPeriod(it, startIso, endIso) }

        fun filterVisitorsForPeriod(
            visitors: List<VisitorDayEntity>,
            startIso: String,
            endIso: String
        ): List<VisitorDayEntity> {
            val todayIso = OpsDateTime.todayIso()
            return visitors.filter {
                !it.isUnreachedEmptyFutureDay(todayIso) &&
                    OpsDateTime.isDateInIsoRange(it.dateIso, startIso, endIso)
            }
        }

        fun isKeyInMonth(entry: KeyRegisterEntity, monthKey: String): Boolean =
            OpsDateTime.matchesMonthKey(entry.dateOut, monthKey) ||
                OpsDateTime.matchesMonthKey(entry.dateIn, monthKey)

        fun filterKeysForMonth(
            keys: List<KeyRegisterEntity>,
            monthKey: String
        ): List<KeyRegisterEntity> = keys.filter { isKeyInMonth(it, monthKey) }

        fun isVisitorInMonth(visitor: VisitorDayEntity, monthKey: String): Boolean =
            visitor.monthKey == monthKey || OpsDateTime.matchesMonthKey(visitor.dateIso, monthKey)

        fun filterVisitorsForMonth(
            visitors: List<VisitorDayEntity>,
            monthKey: String
        ): List<VisitorDayEntity> {
            val todayIso = OpsDateTime.todayIso()
            return visitors.filter {
                !it.isUnreachedEmptyFutureDay(todayIso) && isVisitorInMonth(it, monthKey)
            }
        }

        fun isSportsInMonth(booking: SportsBookingEntity, monthKey: String): Boolean =
            OpsDateTime.matchesMonthKey(booking.date, monthKey)

        fun filterSportsForMonth(
            sports: List<SportsBookingEntity>,
            monthKey: String
        ): List<SportsBookingEntity> = sports.filter { isSportsInMonth(it, monthKey) }

        fun escapeHtml(raw: String): String = buildString(raw.length) {
            raw.forEach { ch ->
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }
    }

    // --- Existing Booking & Workbook Ingest Parsers ---

    fun parseTextOffline(rawText: String, attachmentPath: String?): ParsedBookingDraft =
        parser.parseTextOffline(rawText, attachmentPath)

    suspend fun savePickedBookingPhoto(uri: Uri): String? =
        parser.savePickedPhotoLocally(uri)

    fun extractBookingWithGeminiVision(imagePath: String, hint: String) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _aiVisionState.value = AiVisionUiState.Extracting
            val result = parser.extractFromPhotoWithGemini(imagePath, hint)
            result.fold(
                onSuccess = { draft -> _aiVisionState.value = AiVisionUiState.Extracted(draft) },
                onFailure = { err ->
                    _aiVisionState.value = AiVisionUiState.Error(
                        err.localizedMessage ?: "Failed to parse booking photo."
                    )
                }
            )
        }
    }

    fun resetAiVisionState() {
        _aiVisionState.value = AiVisionUiState.Idle
    }

    fun resetIngestState() {
        _ingestState.value = RealTimeIngestUiState.Idle
        cachedIngestBytes = null
        cachedIngestSourceName = ""
        cachedIngestTargetHint = IngestTarget.AUTO
        cachedSheetOverrides.clear()
        cachedIgnoredSheetPaths.clear()
    }

    fun previewWorkbookFile(uri: Uri, targetHint: IngestTarget) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _ingestState.value = RealTimeIngestUiState.Processing
            cachedSheetOverrides.clear()
            cachedIgnoredSheetPaths.clear()
            cachedIngestTargetHint = targetHint
            val loadedBytesResult = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    var displayName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
                    if (uri.scheme == "content") {
                        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) {
                                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (idx >= 0) {
                                    c.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                                }
                            }
                        }
                    }
                    val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                        val maxBytes = 25L * 1024L * 1024L
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > maxBytes) {
                                throw IllegalStateException("Selected workbook exceeds 25 MB limit.")
                            }
                            baos.write(buf, 0, r)
                        }
                        baos.toByteArray()
                    } ?: throw IllegalStateException("Unable to open selected file.")
                    displayName.ifBlank { "Workbook" } to bytes
                }
            }

            loadedBytesResult.fold(
                onSuccess = { (displayName, bytes) ->
                    cachedIngestBytes = bytes
                    cachedIngestSourceName = displayName
                    sync.previewImportFromBytes(
                        sourceLabel = displayName,
                        bytes = bytes,
                        targetHint = targetHint,
                        sheetOverrides = cachedSheetOverrides.toMap(),
                        ignoredSheetPaths = cachedIgnoredSheetPaths.toSet()
                    ).fold(
                        onSuccess = { preview ->
                            if (preview.totalRows == 0 && preview.bundle.sheetSummaries.isEmpty()) {
                                val diag = preview.bundle.sheetDiagnostics.firstOrNull().orEmpty()
                                val detailSuffix = if (diag.isNotBlank()) " ($diag)" else ""
                                _ingestState.value = RealTimeIngestUiState.Error(
                                    "No matching rows detected in ${preview.sourceLabel}.$detailSuffix Select the target sheet chip above and retry."
                                )
                            } else {
                                _ingestState.value = RealTimeIngestUiState.PreviewReady(preview)
                            }
                        },
                        onFailure = { err ->
                            _ingestState.value = RealTimeIngestUiState.Error(
                                err.localizedMessage ?: "Unable to parse selected file."
                            )
                        }
                    )
                },
                onFailure = { err ->
                    _ingestState.value = RealTimeIngestUiState.Error(
                        err.localizedMessage ?: "Unable to read selected file."
                    )
                }
            )
        }
    }

    fun overrideIngestSheetTarget(sheetPath: String, newTargetOrNullToSkip: IngestTarget?) {
        if (!guardCanEdit()) return
        val bytes = cachedIngestBytes ?: return
        val sourceLabel = cachedIngestSourceName.ifBlank { "Workbook" }
        viewModelScope.launch {
            if (newTargetOrNullToSkip == null) {
                cachedSheetOverrides.remove(sheetPath)
                cachedIgnoredSheetPaths.add(sheetPath)
            } else {
                cachedIgnoredSheetPaths.remove(sheetPath)
                if (newTargetOrNullToSkip == IngestTarget.AUTO) {
                    cachedSheetOverrides.remove(sheetPath)
                } else {
                    cachedSheetOverrides[sheetPath] = newTargetOrNullToSkip
                }
            }
            _ingestState.value = RealTimeIngestUiState.Processing
            sync.previewImportFromBytes(
                sourceLabel = sourceLabel,
                bytes = bytes,
                targetHint = cachedIngestTargetHint,
                sheetOverrides = cachedSheetOverrides.toMap(),
                ignoredSheetPaths = cachedIgnoredSheetPaths.toSet()
            ).fold(
                onSuccess = { preview ->
                    _ingestState.value = RealTimeIngestUiState.PreviewReady(preview)
                },
                onFailure = { err ->
                    _ingestState.value = RealTimeIngestUiState.Error(
                        err.localizedMessage ?: "Failed to re-parse sheet override."
                    )
                }
            )
        }
    }

    fun extractIngestFromPhoto(imagePath: String, target: IngestTarget, hint: String) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _ingestState.value = RealTimeIngestUiState.Processing
            val nextKeySi = repo.getNextKeySi()
            val nextMaintSn = (maintenanceRequests.value.maxOfOrNull { it.sn } ?: 0) + 1
            val nextSportsSn = (sportsBookings.value.maxOfOrNull { it.sn } ?: 0) + 1
            val nextWorkOrderSn = (workOrders.value.maxOfOrNull { it.sn } ?: 0) + 1

            universalPhotoIngest.extractRowsFromPhoto(
                imagePath = imagePath,
                target = target,
                nextKeySi = nextKeySi,
                nextMaintenanceSn = nextMaintSn,
                nextSportsSn = nextSportsSn,
                signedInOperator = currentOperatorName(),
                hint = hint,
                nextWorkOrderSn = nextWorkOrderSn
            ).fold(
                onSuccess = { bundle ->
                    val basePreview = sync.buildDiffPreview(
                        sourceLabel = "Photo (${target.label}) — Needs Review",
                        bundle = bundle
                    )
                    val preview = basePreview.copy(
                        needsReviewCount = basePreview.needsReviewCount.coerceAtLeast(1)
                    )
                    if (preview.totalRows == 0) {
                        _ingestState.value = RealTimeIngestUiState.Error("No structured rows found in photo. Add notes or choose the exact target workbook.")
                    } else {
                        _ingestState.value = RealTimeIngestUiState.PreviewReady(preview)
                    }
                },
                onFailure = { err ->
                    _ingestState.value = RealTimeIngestUiState.Error(
                        err.localizedMessage ?: "Photo extraction failed."
                    )
                }
            )
        }
    }

    fun createOfflineDraftFromNote(note: String, target: IngestTarget, attachmentPath: String?) {
        if (!guardCanEdit()) return
        val cleanNote = note.trim()
        if (cleanNote.isBlank()) {
            _ingestState.value = RealTimeIngestUiState.Error("Enter note text before parsing.")
            return
        }
        if (target == IngestTarget.AUTO) {
            _ingestState.value = RealTimeIngestUiState.Error(
                "Select a specific target workbook (Keys, Visitors, Maintenance, Work Orders, Sports, Spare Keys, or Kahramaa) before parsing an offline note."
            )
            return
        }
        viewModelScope.launch {
            val sportsSnap = sportsBookings.value
            val maintSnap = maintenanceRequests.value
            val woSnap = workOrders.value
            val operator = currentOperatorName()
            val resultState = withContext(Dispatchers.IO) {
                val unitRegex = Regex("""\bM{1,2}-[A-Za-z]\d{2}-\d{2}\b""", RegexOption.IGNORE_CASE)
                val bundle = when (target) {
                    IngestTarget.SPORTS -> {
                        val d = parser.parseTextOffline(cleanNote, attachmentPath)
                        val sn = (sportsSnap.maxOfOrNull { it.sn } ?: 0) + 1
                        ImportedWorkbookBundle(
                            sports = listOf(
                                SportsBookingEntity(
                                    sn = sn,
                                    sport = d.sport,
                                    date = d.date,
                                    time = d.time,
                                    name = d.name,
                                    unitDetails = d.unitDetails,
                                    discount = d.discount,
                                    referenceNo = d.referenceNo,
                                    durationPlayed = d.durationPlayed,
                                    remarks = d.remarks,
                                    attachmentPath = attachmentPath,
                                    dateNeedsReview = d.date.isBlank(),
                                    needsReview = true
                                )
                            )
                        )
                    }
                    IngestTarget.KEYS -> {
                        val si = repo.getNextKeySi()
                        val unit = unitRegex.find(cleanNote)?.value?.uppercase().orEmpty()
                        val isMoveIn = KeyStatus.isMoveInPurpose(cleanNote)
                        val status = if (isMoveIn) KeyStatus.ISSUED_TO_TENANT else ""
                        ImportedWorkbookBundle(
                            keys = listOf(
                                KeyRegisterEntity(
                                    si = si,
                                    dateOut = "",
                                    timeOut = "",
                                    flatUnitLocation = unit,
                                    keyCardType = "",
                                    purpose = "",
                                    issuedTo = "",
                                    qidOrNote = "",
                                    dateIn = "",
                                    timeIn = "",
                                    returnedBy = "",
                                    remarks = cleanNote,
                                    status = status,
                                    issuedBy = operator,
                                    dateNeedsReview = true,
                                    needsReview = true
                                )
                            )
                        )
                    }
                    IngestTarget.VISITORS -> {
                        val visitorMatch = Regex("""(\d+)\s*vis""", RegexOption.IGNORE_CASE).find(cleanNote)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        val viewingMatch = Regex("""(\d+)\s*view""", RegexOption.IGNORE_CASE).find(cleanNote)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        val dateMatch = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b|\b\d{4}-\d{2}-\d{2}\b""").find(cleanNote)?.value.orEmpty()
                        val dateRes = OpsDateTime.normalizeLegacyDate(dateMatch)
                        val dateIso = dateRes.value
                        ImportedWorkbookBundle(
                            visitors = listOf(
                                VisitorDayEntity(
                                    dateIso = dateIso,
                                    displayDate = OpsDateTime.formatForDisplay(dateIso),
                                    monthKey = OpsDateTime.monthKeyOf(dateIso).orEmpty(),
                                    visitorCount = visitorMatch ?: 0,
                                    viewingCount = viewingMatch ?: 0,
                                    flatDetails = unitRegex.find(cleanNote)?.value?.uppercase().orEmpty(),
                                    notes = cleanNote,
                                    dateNeedsReview = dateIso.isBlank() || dateRes.needsReview,
                                    needsReview = true
                                )
                            )
                        )
                    }
                    IngestTarget.MAINTENANCE -> {
                        val sn = (maintSnap.maxOfOrNull { it.sn } ?: 0) + 1
                        val unit = unitRegex.find(cleanNote)?.value?.uppercase().orEmpty()
                        val dateMatch = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b|\b\d{4}-\d{2}-\d{2}\b""").find(cleanNote)?.value.orEmpty()
                        val dateRes = OpsDateTime.normalizeLegacyDate(dateMatch)
                        ImportedWorkbookBundle(
                            maintenance = listOf(
                                MaintenanceRequestEntity(
                                    sn = sn,
                                    date = dateRes.value,
                                    names = "",
                                    phoneNumber = "",
                                    workOrderNumber = "",
                                    qidNumber = "",
                                    flatDetails = unit,
                                    requestDetails = cleanNote,
                                    dateNeedsReview = dateRes.value.isBlank() || dateRes.needsReview,
                                    needsReview = true
                                )
                            )
                        )
                    }
                    IngestTarget.WORK_ORDERS -> {
                        val sn = (woSnap.maxOfOrNull { it.sn } ?: 0) + 1
                        val unit = unitRegex.find(cleanNote)?.value?.uppercase().orEmpty()
                        val dateMatch = Regex("""\b\d{1,2}/\d{1,2}/\d{4}\b|\b\d{4}-\d{2}-\d{2}\b""").find(cleanNote)?.value.orEmpty()
                        val dateRes = OpsDateTime.normalizeLegacyDate(dateMatch)
                        val woNum = WorkOrderNumberNormalizer.extractWorkOrderTokens(cleanNote).firstOrNull().orEmpty()
                        val pmRep = if (cleanNote.contains("rodel", ignoreCase = true)) WorkOrderReps.MR_RODEL else WorkOrderReps.MR_SHAJITH
                        val hasNegatedOpen = Regex(
                            """\b(?:not\s+closed|unclosed|not\s+done|not\s+completed|pending|open|reopened)\b""",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(cleanNote)
                        val explicitClosed = !hasNegatedOpen && (
                            WorkOrderStatusHelper.isExplicitClosedRemark(cleanNote) ||
                                Regex(
                                    """\b(?:work\s*order|w\s*/\s*o|wo)\s+(?:is\s+)?(?:closed|completed|all\s+done|done)\b|\bstatus\s*[:=]\s*(?:closed|completed|done|all\s+done)\b""",
                                    RegexOption.IGNORE_CASE
                                ).containsMatchIn(cleanNote)
                            )
                        val pmSigned = explicitClosed ||
                            cleanNote.contains("shajith", ignoreCase = true) ||
                            cleanNote.contains("rodel", ignoreCase = true) ||
                            cleanNote.contains("pm sign", ignoreCase = true)
                        val tenantSigned = explicitClosed || cleanNote.contains("tenant sign", ignoreCase = true)
                        val handedOver = explicitClosed ||
                            cleanNote.contains("sandeep", ignoreCase = true) ||
                            cleanNote.contains("handed", ignoreCase = true)
                        val rawWo = WorkOrderEntity(
                            sn = sn,
                            workOrderNumber = woNum,
                            requestDate = dateRes.value,
                            category = WorkOrderCategory.inferFromText(cleanNote),
                            flatUnitLocation = unit,
                            description = cleanNote,
                            requestedVia = "Waseef Landline",
                            pmRepName = pmRep,
                            pmSigned = pmSigned,
                            pmSignedDate = if (pmSigned) dateRes.value else "",
                            tenantSigned = tenantSigned,
                            tenantSignedDate = if (tenantSigned) dateRes.value else "",
                            handedToName = WorkOrderReps.MR_SANDEEP,
                            handedOver = handedOver,
                            handedOverDate = if (handedOver) dateRes.value else "",
                            dateNeedsReview = dateRes.value.isBlank() || dateRes.needsReview,
                            needsReview = true
                        )
                        ImportedWorkbookBundle(
                            workOrders = listOf(
                                WorkOrderStatusHelper.applyClosedCompletion(rawWo, closedFlag = explicitClosed)
                            )
                        )
                    }
                    IngestTarget.SPARE_KEYS -> {
                        val unit = normalizeSpareUnitCode(
                            unitRegex.find(cleanNote)?.value
                                ?: cleanNote.substringBefore('=').substringBefore(':').trim()
                        )
                        val count = Regex("""(?:=|:|\s)(\d{1,2})\b""").find(cleanNote)
                            ?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0)
                        if (unit.isBlank() || count == null) {
                            return@withContext RealTimeIngestUiState.Error(
                                "Enter spare key note as e.g. \"M-A04-16 = 2\" or upload a workbook file."
                            )
                        }
                        ImportedWorkbookBundle(
                            spareKeys = listOf(
                                SpareKeyInventoryEntity(
                                    unitCode = unit,
                                    officeKeyCount = count,
                                    lastMovementType = SpareKeyMovementType.MANUAL_ADJUST,
                                    notes = cleanNote
                                )
                            )
                        )
                    }
                    IngestTarget.KAHRAMAA -> {
                        val unit = normalizeSpareUnitCode(
                            unitRegex.find(cleanNote)?.value
                                ?: cleanNote.substringBefore(' ').substringBefore(':').trim()
                        )
                        if (unit.isBlank()) {
                            return@withContext RealTimeIngestUiState.Error(
                                "Enter Kahramaa note as e.g. \"M-A04-16 KM:10293847 E:E-5521 W:W-9910\" or upload an .xlsx file."
                            )
                        }
                        val kmNo = Regex("""(?:KM|KAHRAMAA|ACC(?:OUNT)?)\s*[:#=]?\s*([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
                            .find(cleanNote)?.groupValues?.getOrNull(1).orEmpty()
                        val elecNo = Regex("""(?:E|ELEC(?:TRICITY)?)\s*[:#=]?\s*([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
                            .find(cleanNote)?.groupValues?.getOrNull(1).orEmpty()
                        val waterNo = Regex("""(?:W|WATER)\s*[:#=]?\s*([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
                            .find(cleanNote)?.groupValues?.getOrNull(1).orEmpty()
                        ImportedWorkbookBundle(
                            kahramaaAccounts = listOf(
                                KahramaaAccountEntity(
                                    unitCode = unit,
                                    kahramaaNumber = kmNo,
                                    electricityMeterNumber = elecNo,
                                    waterMeterNumber = waterNo,
                                    notes = cleanNote,
                                    needsReview = kmNo.isBlank() && elecNo.isBlank() && waterNo.isBlank()
                                )
                            )
                        )
                    }
                    IngestTarget.AUTO -> ImportedWorkbookBundle()
                }
                val basePreview = sync.buildDiffPreview(
                    sourceLabel = "Offline Note (${target.label}) — Needs Review",
                    bundle = bundle
                )
                RealTimeIngestUiState.PreviewReady(
                    basePreview.copy(needsReviewCount = basePreview.needsReviewCount.coerceAtLeast(1))
                )
            }
            _ingestState.value = resultState
        }
    }

    fun commitIngestPreview(bundle: ImportedWorkbookBundle, sourceLabel: String = "manual_import") {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            sync.commitBundle(bundle, repo, sourceLabel).fold(
                onSuccess = { result ->
                    _ingestState.value = RealTimeIngestUiState.Idle
                    _lastPreImportSnapshotPath.value = result.preImportSnapshotPath
                    refreshBackups()
                    _events.emit(result.message)
                },
                onFailure = { err ->
                    _ingestState.value = RealTimeIngestUiState.Error(
                        err.localizedMessage ?: "Failed to apply update."
                    )
                }
            )
        }
    }

    fun exportXlsx(uri: Uri) {
        viewModelScope.launch {
            sync.exportXlsxToUri(uri).fold(
                onSuccess = { _events.emit(it.message) },
                onFailure = { _events.emit("XLSX export failed: ${it.localizedMessage}") }
            )
        }
    }

    fun exportCsv(uri: Uri, targetWorkbook: String) {
        viewModelScope.launch {
            sync.exportCsvToUri(uri, targetWorkbook).fold(
                onSuccess = { _events.emit(it.message) },
                onFailure = { _events.emit("CSV export failed: ${it.localizedMessage}") }
            )
        }
    }

    fun exportJsonBackup(uri: Uri) {
        viewModelScope.launch {
            sync.exportJsonSnapshotToUri(uri).fold(
                onSuccess = { _events.emit(it.message) },
                onFailure = { _events.emit("JSON export failed: ${it.localizedMessage}") }
            )
        }
    }

    // --- Kahramaa Move-In / Move-Out Meter Assignment Form (WSF-MM-PMD-KMA) ---

    fun createKahramaaCameraTempFile(isElectric: Boolean): Pair<Uri, java.io.File> {
        val prefix = if (isElectric) "km_elec" else "km_water"
        return archive.createCameraTempFileUri(prefix)
    }

    suspend fun importKahramaaPhotoUri(uri: Uri, isElectric: Boolean): String? {
        val prefix = if (isElectric) "km_elec" else "km_water"
        return archive.importPickedPhotoToLocal(uri, prefix)
    }

    suspend fun copyKahramaaTempPhotoToStorage(tempFile: java.io.File, isElectric: Boolean): String? {
        val prefix = if (isElectric) "km_elec" else "km_water"
        return archive.saveCameraTempPhotoToLocal(tempFile, prefix)
    }

    fun resetKahramaaAiState() {
        _kahramaaAiState.value = KahramaaMeterAiUiState.Idle
    }

    fun scanKahramaaPhotosWithAi(
        electricPhotoPath: String?,
        waterPhotoPath: String?,
        unitCode: String
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _kahramaaAiState.value = KahramaaMeterAiUiState.Scanning
            meterAi.extractMeterReadings(electricPhotoPath, waterPhotoPath, unitCode).fold(
                onSuccess = { result ->
                    _kahramaaAiState.value = KahramaaMeterAiUiState.Extracted(result)
                },
                onFailure = { err ->
                    _kahramaaAiState.value = KahramaaMeterAiUiState.Error(
                        err.localizedMessage ?: "Failed to read Kahramaa meter photos."
                    )
                }
            )
        }
    }

    fun importKahramaaDocxTemplate(uri: Uri) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                docxLogos.importFromUri(uri).fold(
                    onSuccess = { count ->
                        _kahramaaCustomLogosAvailable.value = docxLogos.hasCustomLogos()
                        _events.emit("Extracted $count header logo(s) from DOCX template for Kahramaa PDFs.")
                    },
                    onFailure = { err ->
                        _events.emit(err.localizedMessage ?: "Failed to extract logos from DOCX template.")
                    }
                )
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun resetKahramaaDocxTemplate() {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            val hasCustom = withContext(Dispatchers.IO) {
                docxLogos.resetToDefault()
                docxLogos.hasCustomLogos()
            }
            _kahramaaCustomLogosAvailable.value = hasCustom
            _events.emit("Reset Kahramaa header logos to default Masaken Mesaimeer & Waseef branding.")
        }
    }

    fun generateSaveAndComposeKahramaaPdf(
        unitCodeRaw: String,
        movementType: String,
        readingDateIso: String,
        parentMeterNumber: String,
        electricMeterNumber: String,
        electricReadingKwh: String,
        waterMeterNumber: String,
        waterReadingM3: String,
        representativeName: String,
        electricPhotoPath: String,
        waterPhotoPath: String,
        updateMasterBlankMeters: Boolean = true,
        overwriteMasterMeters: Boolean = false,
        openGmailComposer: Boolean = true,
        onCompleted: () -> Unit = {}
    ) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val parts = SiteUnitCatalog.parseKahramaaUnitParts(unitCodeRaw)
                    if (parts.canonicalUnitKey.isBlank()) {
                        return@withContext Result.failure<Pair<KahramaaReadingEntity, ArchivedFileResult>>(
                            IllegalArgumentException("Enter a valid Flat / Unit code (e.g. M-D20-11).")
                        )
                    }
                    val movement = KahramaaMovementType.normalize(movementType)
                    val parsedDate = OpsDateTime.parseFormDateToIso(readingDateIso)
                    val cleanDateIso = if (parsedDate.isIso) parsedDate.value else OpsDateTime.todayIso()
                    val ordinalDate = OpsDateTime.formatKahramaaOrdinalDate(cleanDateIso)
                    val pdfInput = KahramaaPdfInput(
                        unitCode = parts.canonicalUnitKey,
                        page2UnitLabel = parts.page2UnitLabel,
                        clusterArea = parts.clusterArea,
                        buildingNo = parts.buildingNo,
                        apartmentNo = parts.apartmentNo,
                        movementType = movement,
                        readingDateOrdinal = ordinalDate,
                        parentMeterNumber = parentMeterNumber.trim().uppercase(Locale.US),
                        electricMeterNumber = electricMeterNumber.trim().uppercase(Locale.US),
                        electricReadingKwh = electricReadingKwh.trim().uppercase(Locale.US),
                        waterMeterNumber = waterMeterNumber.trim().uppercase(Locale.US),
                        waterReadingM3 = waterReadingM3.trim().uppercase(Locale.US),
                        representativeName = representativeName.trim().uppercase(Locale.US),
                        electricPhotoPath = electricPhotoPath,
                        waterPhotoPath = waterPhotoPath
                    )
                    val pdfBytes = kahramaaPdf.generatePdfBytes(pdfInput)
                    val suggestedName = KahramaaPdfGenerator.buildSuggestedPdfFileName(parts.canonicalUnitKey, movement)
                    val archived = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.KAHRAMAA,
                        fileName = suggestedName,
                        mimeType = LocalFolderArchiveManager.MIME_PDF,
                        bytes = pdfBytes
                    )
                    _localArchiveFiles.value = archive.listCachedArchives()

                    val entity = KahramaaReadingEntity(
                        id = "kmr_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}",
                        unitCode = parts.canonicalUnitKey,
                        page2UnitLabel = parts.page2UnitLabel,
                        clusterArea = parts.clusterArea,
                        buildingNo = parts.buildingNo,
                        apartmentNo = parts.apartmentNo,
                        movementType = movement,
                        readingDateIso = cleanDateIso,
                        readingDateOrdinal = ordinalDate,
                        parentMeterNumber = pdfInput.parentMeterNumber,
                        electricMeterNumber = pdfInput.electricMeterNumber,
                        electricReadingKwh = pdfInput.electricReadingKwh,
                        waterMeterNumber = pdfInput.waterMeterNumber,
                        waterReadingM3 = pdfInput.waterReadingM3,
                        electricPhotoPath = electricPhotoPath,
                        waterPhotoPath = waterPhotoPath,
                        pdfLocalPath = archived.cacheFile.absolutePath,
                        representativeName = pdfInput.representativeName
                    )
                    repo.saveKahramaaReading(
                        reading = entity,
                        updateMasterBlankMeters = updateMasterBlankMeters,
                        overwriteMasterMeters = overwriteMasterMeters
                    ).map { saved -> saved to archived }
                }
                result.fold(
                    onSuccess = { (saved, archived) ->
                        onCompleted()
                        if (openGmailComposer) {
                            composeEmailForKahramaa(saved, archived)
                        } else {
                            openArchivedFile(archived.cacheFile.absolutePath, LocalFolderArchiveManager.MIME_PDF, saved.page2UnitLabel)
                        }
                    },
                    onFailure = { err ->
                        _events.emit(err.localizedMessage ?: "Failed to save Kahramaa reading.")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Kahramaa PDF failed: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun openKahramaaPdf(reading: KahramaaReadingEntity) {
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val targetPath = withContext(Dispatchers.IO) {
                    val existingFile = reading.pdfLocalPath.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
                    if (existingFile != null &&
                        LocalFolderArchiveManager.isWithinAppStorage(app, existingFile) &&
                        existingFile.exists()
                    ) {
                        return@withContext existingFile.absolutePath
                    }
                    val pdfBytes = kahramaaPdf.generatePdfBytes(
                        KahramaaPdfInput(
                            unitCode = reading.unitCode,
                            page2UnitLabel = reading.page2UnitLabel,
                            clusterArea = reading.clusterArea,
                            buildingNo = reading.buildingNo,
                            apartmentNo = reading.apartmentNo,
                            movementType = reading.movementType,
                            readingDateOrdinal = reading.readingDateOrdinal.ifBlank {
                                OpsDateTime.formatKahramaaOrdinalDate(reading.readingDateIso)
                            },
                            parentMeterNumber = reading.parentMeterNumber,
                            electricMeterNumber = reading.electricMeterNumber,
                            electricReadingKwh = reading.electricReadingKwh,
                            waterMeterNumber = reading.waterMeterNumber,
                            waterReadingM3 = reading.waterReadingM3,
                            representativeName = reading.representativeName,
                            electricPhotoPath = reading.electricPhotoPath,
                            waterPhotoPath = reading.waterPhotoPath
                        )
                    )
                    val suggestedName = KahramaaPdfGenerator.buildSuggestedPdfFileName(reading.unitCode, reading.movementType)
                    val archived = archive.saveExportArtifact(
                        subfolder = ArchiveSubfolder.KAHRAMAA,
                        fileName = suggestedName,
                        mimeType = LocalFolderArchiveManager.MIME_PDF,
                        bytes = pdfBytes
                    )
                    _localArchiveFiles.value = archive.listCachedArchives()
                    archived.cacheFile.absolutePath
                }
                openArchivedFile(targetPath, LocalFolderArchiveManager.MIME_PDF, reading.page2UnitLabel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Unable to open Kahramaa PDF: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun resendKahramaaReading(reading: KahramaaReadingEntity) {
        if (!guardCanEdit()) return
        viewModelScope.launch {
            _isGeneratingReport.value = true
            try {
                val finalArchived = withContext(Dispatchers.IO) {
                    val existingFile = reading.pdfLocalPath.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
                    val archived = if (existingFile != null &&
                        LocalFolderArchiveManager.isWithinAppStorage(app, existingFile) &&
                        existingFile.exists()
                    ) {
                        val uri = archive.getShareUriForPath(existingFile.absolutePath)
                        if (uri != null) {
                            ArchivedFileResult(
                                fileName = existingFile.name,
                                subfolder = ArchiveSubfolder.KAHRAMAA,
                                publicDisplayPath = existingFile.absolutePath,
                                cacheFile = existingFile,
                                shareUri = uri,
                                mimeType = LocalFolderArchiveManager.MIME_PDF,
                                sizeBytes = existingFile.length()
                            )
                        } else null
                    } else null

                    archived ?: run {
                        val pdfBytes = kahramaaPdf.generatePdfBytes(
                            KahramaaPdfInput(
                                unitCode = reading.unitCode,
                                page2UnitLabel = reading.page2UnitLabel,
                                clusterArea = reading.clusterArea,
                                buildingNo = reading.buildingNo,
                                apartmentNo = reading.apartmentNo,
                                movementType = reading.movementType,
                                readingDateOrdinal = reading.readingDateOrdinal.ifBlank {
                                    OpsDateTime.formatKahramaaOrdinalDate(reading.readingDateIso)
                                },
                                parentMeterNumber = reading.parentMeterNumber,
                                electricMeterNumber = reading.electricMeterNumber,
                                electricReadingKwh = reading.electricReadingKwh,
                                waterMeterNumber = reading.waterMeterNumber,
                                waterReadingM3 = reading.waterReadingM3,
                                representativeName = reading.representativeName,
                                electricPhotoPath = reading.electricPhotoPath,
                                waterPhotoPath = reading.waterPhotoPath
                            )
                        )
                        val suggestedName = KahramaaPdfGenerator.buildSuggestedPdfFileName(reading.unitCode, reading.movementType)
                        val saved = archive.saveExportArtifact(
                            subfolder = ArchiveSubfolder.KAHRAMAA,
                            fileName = suggestedName,
                            mimeType = LocalFolderArchiveManager.MIME_PDF,
                            bytes = pdfBytes
                        )
                        _localArchiveFiles.value = archive.listCachedArchives()
                        saved
                    }
                }
                composeEmailForKahramaa(reading, finalArchived)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit("Failed to prepare Kahramaa email: ${e.localizedMessage}")
            } finally {
                _isGeneratingReport.value = false
            }
        }
    }

    fun deleteKahramaaReading(id: String) {
        if (!guardOwnerOnly("Only workspace owners can delete Kahramaa readings.")) return
        viewModelScope.launch {
            val undo = repo.softDeleteKahramaaReading(id)
            if (undo != null) {
                _softDeleteUndoEvent.emit(undo)
            } else {
                _events.emit("Kahramaa reading not found or already deleted.")
            }
        }
    }

    private fun composeEmailForKahramaa(
        reading: KahramaaReadingEntity,
        archived: ArchivedFileResult
    ) {
        val movementLabel = KahramaaMovementType.displayLabel(reading.movementType)
        val unitLabel = reading.page2UnitLabel.ifBlank {
            SiteUnitCatalog.parseKahramaaUnitParts(reading.unitCode).page2UnitLabel
        }
        val dateText = reading.readingDateOrdinal.ifBlank {
            OpsDateTime.formatKahramaaOrdinalDate(reading.readingDateIso)
        }
        val subject = "Kahramaa Meter Assignment ($movementLabel) - $unitLabel - $dateText"
        val plainBody = buildString {
            appendLine("Dear All,")
            appendLine()
            appendLine("Greetings.")
            appendLine()
            appendLine("Please find attached the Kahramaa Meter Assignment Form ($movementLabel) for $unitLabel as of $dateText.")
            appendLine()
            appendLine("Unit / Premises: $unitLabel (Cluster ${reading.clusterArea}, Building ${reading.buildingNo}, Apt ${reading.apartmentNo})")
            if (reading.parentMeterNumber.isNotBlank()) {
                appendLine("Parent Meter No: ${reading.parentMeterNumber}")
            }
            appendLine("Electric Meter (KWH): ${reading.electricMeterNumber.ifBlank { "-" }} | Reading: ${reading.electricReadingKwh.ifBlank { "-" }}")
            appendLine("Water Meter (m³): ${reading.waterMeterNumber.ifBlank { "-" }} | Reading: ${reading.waterReadingM3.ifBlank { "-" }}")
            if (reading.representativeName.isNotBlank()) {
                appendLine("Property Management Representative: ${reading.representativeName}")
            }
            appendLine()
            append(buildOperatorSignaturePlain())
        }
        val htmlBody = buildHtmlReportEmail(
            greetingLine = "Please find attached the Kahramaa Meter Assignment Form ($movementLabel) for <b>${escapeHtml(unitLabel)}</b> as of <b>${escapeHtml(dateText)}</b>.",
            tableRows = buildList {
                add("Movement Type" to movementLabel.uppercase(Locale.US))
                add("Unit / Premises" to "$unitLabel (${reading.buildingNo} / Apt ${reading.apartmentNo})")
                add("Date" to dateText)
                if (reading.parentMeterNumber.isNotBlank()) {
                    add("Parent Meter Number" to reading.parentMeterNumber)
                }
                add("Electric Meter (KWH)" to "${reading.electricMeterNumber.ifBlank { "-" }} (${reading.electricReadingKwh.ifBlank { "-" }})")
                add("Water Meter (m³)" to "${reading.waterMeterNumber.ifBlank { "-" }} (${reading.waterReadingM3.ifBlank { "-" }})")
                if (reading.representativeName.isNotBlank()) {
                    add("Property Management Representative" to reading.representativeName)
                }
            }
        )
        _pendingEmailDraft.value = PendingEmailDraft(
            reportType = "KAHRAMAA",
            periodLabel = "$unitLabel ($movementLabel)",
            defaultSubject = subject,
            defaultBody = plainBody,
            htmlBody = htmlBody,
            attachments = listOf(archived)
        )
    }

    private suspend fun openArchivedFile(filePath: String, mimeType: String, label: String) {
        val shareUri = archive.getShareUriForPath(filePath)
        if (shareUri == null) {
            _events.emit("Saved file could not be opened on this device.")
            return
        }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = try {
            app.startActivity(viewIntent)
            true
        } catch (_: ActivityNotFoundException) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                val chooser = Intent.createChooser(shareIntent, "Open or Share $label").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(chooser)
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            false
        }
        if (launched) {
            _events.emit("Opened Kahramaa PDF for $label.")
        } else {
            _events.emit("Saved Kahramaa PDF to $filePath")
        }
    }
}
