package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.RtdbSyncState
import com.example.data.db.AuditLogEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReminderType
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderEntity
import com.example.ui.DashboardSummaryUiState
import com.example.ui.DriveSyncUiState
import com.example.ui.components.DailyRoutineChecklistCard
import com.example.ui.components.LivePulseBeacon
import com.example.ui.components.OpsAlertBanner
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsMetricCard
import com.example.ui.components.OpsQuickActionPill
import com.example.ui.components.OpsSheetHeader
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.TenantDossierSheet
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCrimsonBorder
import com.example.ui.theme.OpsCrimsonSurface
import com.example.ui.theme.OpsCrimsonText
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.util.Locale

private enum class HomeBubbleSheet {
    BRIEFING_330,
    MORNING_0740,
    SAT_AUDIT,
    UNRETURNED_ALERTS,
    EXPORT_SNAPSHOTS
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    keys: List<KeyRegisterEntity> = emptyList(),
    visitors: List<VisitorDayEntity> = emptyList(),
    maintenance: List<MaintenanceRequestEntity> = emptyList(),
    sports: List<SportsBookingEntity> = emptyList(),
    reminders: List<OpsReminderEntity> = emptyList(),
    spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
    kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
    auditLogs: List<AuditLogEntity> = emptyList(),
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onNavigateToKeys: () -> Unit,
    onNavigateToVisitors: () -> Unit,
    onNavigateToSports: () -> Unit,
    onNavigateToReports: () -> Unit = {},
    onPlusOneVisitor: () -> Unit,
    onPlusOneViewing: (String) -> Unit,
    onToggleDailyStep: (OpsReminderEntity, Int) -> Unit,
    onSnoozeReminder: (OpsReminderEntity) -> Unit,
    onDoneReminder: (OpsReminderEntity, Boolean) -> Unit,
    onPreviewNotify: (OpsReminderEntity) -> Unit,
    onOpenLiveIngest: () -> Unit,
    onExportXlsx: () -> Unit,
    onExportJson: () -> Unit,
    onRevealPii: (String, String, String) -> Unit = { _, _, _ -> },
    operatorLabel: String = "",
    workspaceRole: String = "operator",
    isOwnerAdmin: Boolean = false,
    onOpenAdminAccess: () -> Unit = {},
    cloudSyncState: CloudSyncState = CloudSyncState.SignedOut,
    rejectedSyncErrors: List<String> = emptyList(),
    onDismissRejectedSyncError: (String) -> Unit = {},
    onDismissAllRejectedSyncErrors: () -> Unit = {},
    rtdbUrl: String = "",
    rtdbSyncState: RtdbSyncState = RtdbSyncState.Unconfigured,
    onSaveRtdbUrl: (String) -> Unit = {},
    onSyncRtdbNow: () -> Unit = {},
    driveSyncUiState: DriveSyncUiState = DriveSyncUiState.Unconfigured,
    onCheckDriveUpdates: () -> Unit = {},
    onDismissDriveUpdate: () -> Unit = {},
    onLockApp: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onOpenTenantSearch: (() -> Unit)? = null,
    summary: DashboardSummaryUiState? = null,
    canEditRecords: Boolean = true,
    workOrders: List<WorkOrderEntity> = emptyList(),
    modifier: Modifier = Modifier
) {
    val todayIso = summary?.todayIso ?: remember { OpsDateTime.todayIso() }
    val todayDisplay = summary?.todayDisplay ?: remember { OpsDateTime.todayDisplay() }
    val currentMonthShort = summary?.currentMonthShort ?: remember { OpsDateTime.currentMonthShortLabel() }
    val latestKeySi = summary?.latestKeySi ?: remember(keys) { keys.maxOfOrNull { it.si } ?: 0 }
    val novUnreturnedKeys = summary?.novUnreturnedKeys ?: remember(keys) { keys.filter { it.isCurrentMonthUnreturnedAlert } }
    val backlogRedKeys = summary?.backlogRedKeys ?: remember(keys) { keys.filter { it.isUnreturnedAlert && !it.isCurrentMonthUnreturnedAlert } }
    val allUnreturnedKeys = summary?.allUnreturnedKeys ?: remember(keys) { keys.filter { it.isUnreturnedAlert } }
    val moveInPendingKeys = summary?.moveInPendingKeys ?: remember(keys) { keys.filter { it.isMoveInPendingTCode } }
    val todayVisitor = summary?.todayVisitor ?: remember(visitors, todayIso) { visitors.firstOrNull { it.dateIso == todayIso } }
    val footballCount = summary?.footballCount ?: remember(sports) { sports.count { it.sport.equals("FOOTBALL", ignoreCase = true) } }
    val padelCount = summary?.padelCount ?: remember(sports) { sports.count { it.sport.equals("PADEL", ignoreCase = true) } }
    val totalSportsHours = summary?.totalSportsHours ?: remember(sports) { sports.sumOf { it.durationPlayed } }
    val sportsTotalCount = summary?.sportsTotalCount ?: sports.size
    val maintenanceCount = summary?.maintenanceCount ?: maintenance.size
    val daily0740 = summary?.daily0740 ?: remember(reminders) { reminders.firstOrNull { it.type == ReminderType.DAILY_0740 } }
    val daily1530 = summary?.daily1530 ?: remember(reminders) { reminders.firstOrNull { it.type == ReminderType.DAILY_1530 } }
    val satAudit = summary?.satAudit ?: remember(reminders) { reminders.firstOrNull { it.type == ReminderType.SAT_AUDIT_0900 } }
    val openCheckIsrael = summary?.openCheckIsrael ?: remember(reminders) { reminders.firstOrNull { it.id == "open_check_a4_16_israel" && !it.isDone } }
    val keyReminders = summary?.keyReminders ?: remember(reminders) { reminders.filter { it.type == ReminderType.KEY_NEXT_DAY && !it.isDone } }

    var showHomeViewingDialog by remember { mutableStateOf(false) }
    var showTenantDossierSheet by remember { mutableStateOf(false) }
    var activeHomeSheet by remember { mutableStateOf<HomeBubbleSheet?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OpsObsidian),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (rejectedSyncErrors.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                    border = BorderStroke(1.dp, OpsCrimsonBorder),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .testTag("rejected_sync_banner")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = "Rejected cloud sync warning",
                                    tint = OpsCrimson
                                )
                                Text(
                                    text = "Cloud Sync Attention (${rejectedSyncErrors.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OpsWhite
                                )
                            }
                            if (rejectedSyncErrors.size > 1) {
                                TextButton(
                                    onClick = onDismissAllRejectedSyncErrors,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Dismiss All", color = OpsWhite)
                                }
                            }
                        }
                        rejectedSyncErrors.forEach { errMsg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsCrimsonText,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { onDismissRejectedSyncError(errMsg) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Dismiss", color = OpsWhite)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isOwnerAdmin && driveSyncUiState is DriveSyncUiState.UpdateAvailable) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsAmberDeep),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .testTag("drive_update_available_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudSync,
                            contentDescription = "Google Drive master workbook updated",
                            tint = OpsAmber
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Master .xlsx Updated in Drive",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                            Text(
                                text = "${driveSyncUiState.config.masterFileName.ifBlank { "Shared Master Workbook" }} has newer changes. Preview diff before applying.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsAmber
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (canEditRecords) {
                                SpringButton(
                                    onClick = onCheckDriveUpdates,
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("drive_banner_review_button")
                                ) {
                                    Text("Review Changes", fontWeight = FontWeight.Bold)
                                }
                            }
                            TextButton(
                                onClick = onDismissDriveUpdate,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("drive_banner_dismiss_button")
                            ) {
                                Text("Dismiss", color = OpsAmber)
                            }
                        }
                    }
                }
            }
        }

        // Centered Home Tenant & Flat Dossier Search + All-in-One .xlsx Uploader Hub
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.55f)),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .testTag("home_tenant_and_uploader_hub")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OpsStatusPill(
                            label = "AI AUTO-DETECT",
                            containerColor = OpsEmeraldDeep,
                            contentColor = OpsEmerald
                        )
                        if (!canEditRecords) {
                            OpsStatusPill(
                                label = "VIEW-ONLY",
                                containerColor = OpsAmberDeep,
                                contentColor = OpsAmber
                            )
                        }
                    }
                    Text(
                        text = if (canEditRecords) "Tenant Lookup & All-in-One Upload" else "Tenant & Unit Lookup",
                        style = MaterialTheme.typography.titleLarge,
                        color = OpsWhite,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (canEditRecords) {
                            "Search any flat, tenant, or T-Code for Move-In dates, keys given, spares, Kahramaa meters, maintenance, viewings & sports—or upload any .xlsx workbook directly."
                        } else {
                            "Search any flat, tenant, or T-Code for Move-In dates, keys given, spares, Kahramaa meters, maintenance, viewings & sports (read-only Viewer access)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SpringButton(
                            onClick = {
                                if (onOpenTenantSearch != null) {
                                    onOpenTenantSearch()
                                } else {
                                    showTenantDossierSheet = true
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("home_tenant_search_button")
                        ) {
                            Icon(Icons.Filled.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Search Tenant", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        if (canEditRecords) {
                            SpringButton(
                                onClick = onOpenLiveIngest,
                                colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("all_in_one_upload_xlsx_button")
                            ) {
                                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Upload .xlsx", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Single-Row Equal-Width Quick Action Strip (Reports, +1 Visitor, +1 Viewing, Keys)
        item {
            Row(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OpsQuickActionPill(
                    label = "Reports",
                    icon = Icons.Filled.Assessment,
                    accentColor = OpsAmber,
                    testTag = "quick_reports_pill",
                    onClick = onNavigateToReports,
                    compactStacked = true,
                    modifier = Modifier.weight(1f)
                )
                if (canEditRecords) {
                    OpsQuickActionPill(
                        label = "+1 Visitor",
                        icon = Icons.Filled.PersonAdd,
                        accentColor = OpsEmerald,
                        testTag = "quick_plus_visitor_pill",
                        onClick = onPlusOneVisitor,
                        compactStacked = true,
                        modifier = Modifier.weight(1f)
                    )
                    OpsQuickActionPill(
                        label = "+1 Viewing",
                        icon = Icons.Filled.HomeWork,
                        accentColor = OpsAmber,
                        testTag = "quick_plus_viewing_pill",
                        onClick = { showHomeViewingDialog = true },
                        compactStacked = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OpsQuickActionPill(
                    label = "Keys (${novUnreturnedKeys.size})",
                    icon = Icons.Filled.Key,
                    accentColor = if (novUnreturnedKeys.isNotEmpty()) OpsCrimson else OpsEmerald,
                    testTag = "quick_keys_pill",
                    onClick = onNavigateToKeys,
                    compactStacked = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Notification permission prompt when needed on Android 13+
        if (!hasNotificationPermission) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsAmberDeep),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.5f)),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = OpsAmber
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable Native Notifications",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                            Text(
                                text = "Allow alerts for 07:40 AM daily checks, 3:30 PM briefing, Sat 09:00 AM audit, Sat Weekly & 1st-of-Month reports.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                        }
                        SpringButton(
                            onClick = onRequestNotificationPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                            modifier = Modifier.testTag("enable_notifications_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }
        }

        // 2x2 Operational KPI Grid (single-pass uniform min-height layout)
        item {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val novUnitLabels = novUnreturnedKeys.joinToString(", ") {
                        it.flatUnitLocation.removePrefix("M-")
                    }.ifBlank { "All returned" }
                    val backlogNote = if (backlogRedKeys.isNotEmpty()) {
                        " (+${backlogRedKeys.size} earlier)"
                    } else ""
                    OpsMetricCard(
                        title = "Unreturned Keys",
                        count = novUnreturnedKeys.size,
                        subtitle = "$novUnitLabels$backlogNote",
                        accentColor = if (novUnreturnedKeys.isNotEmpty()) OpsCrimson else OpsEmerald,
                        icon = Icons.Filled.Key,
                        testTag = "kpi_unreturned_keys",
                        onClick = onNavigateToKeys,
                        pulseWhenPositive = true,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 122.dp)
                    )
                    val todayViewingFlats = todayVisitor?.flatDetails?.takeIf { it.isNotBlank() && it != "-" }
                    OpsMetricCard(
                        title = "Today Visitors",
                        count = todayVisitor?.visitorCount ?: 0,
                        subtitle = if (todayViewingFlats != null) {
                            "${todayVisitor.viewingCount} viewings ($todayViewingFlats)"
                        } else {
                            "${todayVisitor?.viewingCount ?: 0} viewings today"
                        },
                        accentColor = OpsCyan,
                        icon = Icons.Filled.Groups,
                        testTag = "kpi_today_visitors",
                        onClick = onNavigateToVisitors,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 122.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OpsMetricCard(
                        title = "$currentMonthShort Sports",
                        count = sportsTotalCount,
                        subtitle = String.format(Locale.US, "%d FB / %d PD • %.1f hrs", footballCount, padelCount, totalSportsHours),
                        accentColor = OpsAmber,
                        icon = Icons.Filled.SportsSoccer,
                        testTag = "kpi_sports_bookings",
                        onClick = onNavigateToSports,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 122.dp)
                    )
                    OpsMetricCard(
                        title = "Maintenance",
                        count = maintenanceCount,
                        subtitle = "Maintenance & repair requests",
                        accentColor = OpsEmerald,
                        icon = Icons.Filled.Build,
                        testTag = "kpi_maintenance_orders",
                        onClick = onNavigateToVisitors,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 122.dp)
                    )
                }
            }
        }

        // Compact Operations Bubble Hub (Secondary briefings, checklists, alerts & exports)
        item {
            val checklistMask = daily0740?.checklistMask ?: 0
            val checklistDone = (0 until 4).count { (checklistMask and (1 shl it)) != 0 }
            val morningDone = daily0740?.isDone == true

            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "OPERATIONS CONSOLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpsSteel,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OpsBubbleChip(
                        title = "3:30 PM Briefing",
                        subtitle = if (novUnreturnedKeys.isNotEmpty()) "${novUnreturnedKeys.size} key alert" else "All clear • $todayDisplay",
                        icon = Icons.Filled.Schedule,
                        accentColor = OpsCyan,
                        badgeText = "LIVE",
                        badgeColor = OpsCyan,
                        compactDual = true,
                        onClick = { activeHomeSheet = HomeBubbleSheet.BRIEFING_330 },
                        testTag = "briefing_330_bubble",
                        modifier = Modifier.weight(1f)
                    )
                    OpsBubbleChip(
                        title = "07:40 AM Check",
                        subtitle = if (morningDone) "Routine complete" else "${4 - checklistDone} steps left",
                        icon = Icons.Filled.Checklist,
                        accentColor = if (morningDone) OpsEmerald else OpsAmber,
                        badgeText = "$checklistDone/4",
                        badgeColor = if (morningDone) OpsEmerald else OpsAmber,
                        compactDual = true,
                        onClick = { activeHomeSheet = HomeBubbleSheet.MORNING_0740 },
                        testTag = "morning_check_bubble",
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (allUnreturnedKeys.isNotEmpty()) {
                        OpsBubbleChip(
                            title = "Unreturned Alerts",
                            subtitle = "${novUnreturnedKeys.size} this mo" + if (backlogRedKeys.isNotEmpty()) " +${backlogRedKeys.size}" else "",
                            icon = Icons.Filled.WarningAmber,
                            accentColor = OpsCrimson,
                            badgeText = "${allUnreturnedKeys.size}",
                            badgeColor = OpsCrimsonText,
                            highlighted = true,
                            onClick = { activeHomeSheet = HomeBubbleSheet.UNRETURNED_ALERTS },
                            testTag = "unreturned_alerts_bubble"
                        )
                    }
                    if (satAudit != null && !satAudit.isDone) {
                        OpsBubbleChip(
                            title = "Saturday Audit",
                            subtitle = "09:00 AM key verify",
                            icon = Icons.Filled.Alarm,
                            accentColor = OpsAmber,
                            badgeText = "OPEN",
                            badgeColor = OpsAmber,
                            onClick = { activeHomeSheet = HomeBubbleSheet.SAT_AUDIT },
                            testTag = "sat_audit_bubble"
                        )
                    }
                    OpsBubbleChip(
                        title = "Export & Snapshots",
                        subtitle = "Workbook .xlsx • JSON",
                        icon = Icons.Filled.Download,
                        accentColor = OpsAmber,
                        badgeText = "EXPORT",
                        badgeColor = OpsAmber,
                        onClick = { activeHomeSheet = HomeBubbleSheet.EXPORT_SNAPSHOTS },
                        testTag = "export_snapshots_bubble"
                    )
                }
            }
        }
    }

    activeHomeSheet?.let { sheet ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeHomeSheet = null },
            sheetState = sheetState,
            containerColor = OpsSlate,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (sheet) {
                    HomeBubbleSheet.BRIEFING_330 -> {
                        OpsSheetHeader(
                            title = "3:30 PM Daily Briefing",
                            subtitle = "${todayDisplay.uppercase(Locale.ROOT)} • Live Summary",
                            icon = Icons.Filled.Schedule,
                            accentColor = OpsCyan,
                            onDismiss = { activeHomeSheet = null },
                            closeTestTag = "close_briefing_sheet"
                        )
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.45f)),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("daily_briefing_330_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val novAlertLine = novUnreturnedKeys.joinToString(", ") {
                                    "${it.flatUnitLocation} (SI ${it.si})"
                                }.ifBlank { "None" }
                                val backlogSuffix = if (backlogRedKeys.isNotEmpty()) {
                                    " + ${backlogRedKeys.size} earlier backlog (${backlogRedKeys.joinToString { "SI ${it.si}" }} confirm later)"
                                } else ""
                                Text(
                                    text = "• This Month Unreturned (${novUnreturnedKeys.size}): $novAlertLine$backlogSuffix",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (novUnreturnedKeys.isNotEmpty()) OpsCrimsonText else OpsEmerald
                                )
                                val todayFlatsSummary = todayVisitor?.flatDetails?.takeIf { it.isNotBlank() && it != "-" }
                                Text(
                                    text = "• PM Visitors ($todayDisplay): ${todayVisitor?.visitorCount ?: 0} visitors, ${todayVisitor?.viewingCount ?: 0} viewings" +
                                        if (todayFlatsSummary != null) " ($todayFlatsSummary)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                Text(
                                    text = "• Court Bookings ($currentMonthShort): $sportsTotalCount total ($footballCount Football / $padelCount Padel • ${String.format(Locale.US, "%.1f", totalSportsHours)} hrs)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                openCheckIsrael?.let { openNote ->
                                    Text(
                                        text = "• Open Check: ${openNote.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsAmber
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpringButton(
                                        onClick = {
                                            activeHomeSheet = null
                                            onNavigateToReports()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("briefing_open_reports_btn")
                                    ) {
                                        Icon(Icons.Filled.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reports & Insp.", fontWeight = FontWeight.Bold)
                                    }
                                    if (canEditRecords && daily1530 != null) {
                                        SpringOutlinedButton(
                                            onClick = { onPreviewNotify(daily1530) },
                                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("briefing_preview_notify_btn")
                                        ) {
                                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Notify", color = OpsCyan)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HomeBubbleSheet.MORNING_0740 -> {
                        OpsSheetHeader(
                            title = "Morning Operations Check",
                            subtitle = "Daily 07:40 AM Routine Checklist",
                            icon = Icons.Filled.Checklist,
                            accentColor = OpsAmber,
                            onDismiss = { activeHomeSheet = null },
                            closeTestTag = "close_morning_check_sheet"
                        )
                        DailyRoutineChecklistCard(
                            reminder = daily0740,
                            onToggleStep = { bit -> daily0740?.let { onToggleDailyStep(it, bit) } },
                            onSnooze = { daily0740?.let(onSnoozeReminder) },
                            onMarkDone = { done -> daily0740?.let { onDoneReminder(it, done) } },
                            onPreviewNotify = { daily0740?.let(onPreviewNotify) },
                            canEditRecords = canEditRecords,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HomeBubbleSheet.SAT_AUDIT -> {
                        OpsSheetHeader(
                            title = "Saturday 09:00 AM Audit",
                            subtitle = "Weekly Unreturned Key Verification",
                            icon = Icons.Filled.Alarm,
                            accentColor = OpsAmber,
                            onDismiss = { activeHomeSheet = null },
                            closeTestTag = "close_sat_audit_sheet"
                        )
                        satAudit?.let { audit ->
                            OpsAlertBanner(
                                reminder = audit,
                                accentColor = OpsAmber,
                                containerColor = OpsConsole,
                                onActionClick = {
                                    activeHomeSheet = null
                                    onNavigateToKeys()
                                },
                                actionLabel = "Inspect Keys",
                                onSnoozeClick = { onSnoozeReminder(audit) },
                                onDoneClick = {
                                    onDoneReminder(audit, true)
                                    activeHomeSheet = null
                                },
                                onPreviewNotifyClick = { onPreviewNotify(audit) },
                                canEditRecords = canEditRecords,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    HomeBubbleSheet.UNRETURNED_ALERTS -> {
                        OpsSheetHeader(
                            title = "Unreturned Key Alerts",
                            subtitle = "${novUnreturnedKeys.size} this month • ${backlogRedKeys.size} earlier backlog",
                            icon = Icons.Filled.WarningAmber,
                            accentColor = OpsCrimson,
                            onDismiss = { activeHomeSheet = null },
                            closeTestTag = "close_unreturned_alerts_sheet"
                        )
                        Text(
                            text = "Unreturned keys remain red until confirmed returned (Move-In keys excluded).",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsCrimsonText
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpringButton(
                                onClick = {
                                    activeHomeSheet = null
                                    onNavigateToKeys()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Key Register", fontWeight = FontWeight.Bold)
                            }
                            if (canEditRecords && keyReminders.isNotEmpty()) {
                                SpringOutlinedButton(
                                    onClick = { onPreviewNotify(keyReminders.first()) },
                                    border = BorderStroke(1.dp, OpsCrimsonText.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("test_key_notification_btn")
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = OpsCrimsonText, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Notify", color = OpsCrimsonText)
                                }
                            }
                        }
                        allUnreturnedKeys.forEach { unreturnedKey ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                                border = BorderStroke(1.dp, OpsCrimsonBorder.copy(alpha = 0.7f)),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            activeHomeSheet = null
                                            onNavigateToKeys()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "SI ${unreturnedKey.si} • ${unreturnedKey.flatUnitLocation}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsWhite
                                        )
                                        Text(
                                            text = "${unreturnedKey.issuedTo} (${OpsDateTime.formatForDisplay(unreturnedKey.dateOut)} ${OpsDateTime.formatTimeAmPm(unreturnedKey.timeOut)}) — ${unreturnedKey.status}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsCrimsonText
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    OpsStatusPill(
                                        label = "VERIFY",
                                        containerColor = OpsCrimsonBorder.copy(alpha = 0.45f),
                                        contentColor = OpsCrimsonText
                                    )
                                }
                            }
                        }
                    }

                    HomeBubbleSheet.EXPORT_SNAPSHOTS -> {
                        OpsSheetHeader(
                            title = "Export & Snapshots",
                            subtitle = "Workbook .xlsx & Full JSON Backup",
                            icon = Icons.Filled.Download,
                            accentColor = OpsAmber,
                            onDismiss = { activeHomeSheet = null },
                            closeTestTag = "close_export_snapshots_sheet"
                        )
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "Export formatted Excel (.xlsx) sheets with unreturned-key highlights or download a full JSON backup snapshot.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    SpringButton(
                                        onClick = {
                                            activeHomeSheet = null
                                            onExportXlsx()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("export_xlsx_button")
                                    ) {
                                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Export .xlsx", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                    }
                                    SpringOutlinedButton(
                                        onClick = {
                                            activeHomeSheet = null
                                            onExportJson()
                                        },
                                        border = BorderStroke(1.dp, OpsBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("export_json_button")
                                    ) {
                                        Text("Export JSON", color = OpsWhite, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showHomeViewingDialog) {
        var flatCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showHomeViewingDialog = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Quick Log Viewing (+1)") },
            text = {
                OutlinedTextField(
                    value = flatCode,
                    onValueChange = { flatCode = it },
                    label = { Text("Flat Details (e.g. M-C16-04)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onPlusOneViewing(flatCode)
                        showHomeViewingDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian)
                ) {
                    Text("Log Viewing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showHomeViewingDialog = false }) { Text("Cancel", color = OpsSteel) }
            }
        )
    }

    if (showTenantDossierSheet) {
        TenantDossierSheet(
            keys = keys,
            spareKeys = spareKeys,
            kahramaaAccounts = kahramaaAccounts,
            visitors = visitors,
            maintenanceRequests = maintenance,
            sportsBookings = sports,
            auditLogs = auditLogs,
            onRevealPii = onRevealPii,
            onDismiss = { showTenantDossierSheet = false },
            workOrders = workOrders
        )
    }
}
