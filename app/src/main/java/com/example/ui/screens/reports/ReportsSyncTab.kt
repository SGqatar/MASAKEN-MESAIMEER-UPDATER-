package com.example.ui.screens.reports

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.cloud.CloudSyncState
import com.example.data.cloud.DigestConfig
import com.example.data.cloud.DriveMasterConfig
import com.example.data.cloud.RtdbSyncState
import com.example.data.sync.DailyChangeDigestManager
import com.example.ui.DriveSyncUiState
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsExpandableSection
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.StaggeredMotionReveal
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsConsoleElevated
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCrimsonSurface
import com.example.ui.theme.OpsCrimsonText
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportsSyncTab(
    operatorLabel: String,
    operatorEmail: String,
    workspaceRole: String,
    isOwnerAdmin: Boolean,
    canEditRecords: Boolean = true,
    cloudSyncState: CloudSyncState,
    rtdbUrl: String,
    rtdbSyncState: RtdbSyncState,
    driveSyncUiState: DriveSyncUiState,
    driveMasterConfig: DriveMasterConfig?,
    digestConfig: DigestConfig?,
    todayAuditCount: Int,
    auditCount: Int,
    backupsCount: Int,
    lastPreImportSnapshotPath: String?,
    isGeneratingReport: Boolean,
    onOpenAdminAccess: () -> Unit,
    onLockApp: () -> Unit,
    onSignOut: () -> Unit,
    onOpenRtdbDialog: () -> Unit,
    onPickMasterWorkbookForDrive: (Uri) -> Unit,
    onRequestUnlinkDriveMaster: () -> Unit,
    onCheckDriveUpdates: (Activity) -> Unit,
    onMirrorMasterToDriveNow: (Activity) -> Unit,
    onPreviewTodayDigest: () -> Unit,
    onSendTodayDigestNow: (Activity) -> Unit,
    onSaveDigestSettings: (Boolean, String, Boolean) -> Unit,
    onBackupPhoneAndDrive: (Activity) -> Unit,
    onOpenBackupSheet: () -> Unit,
    onOpenAuditSheet: () -> Unit,
    onRequestRollbackImport: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var digestExpanded by remember { mutableStateOf(false) }

    var digestEnabledDraft by remember(digestConfig) { mutableStateOf(digestConfig?.enabled ?: true) }
    var digestRecipientDraft by remember(digestConfig) {
        mutableStateOf(
            digestConfig?.recipientEmail?.ifBlank { DailyChangeDigestManager.DEFAULT_RECIPIENT }
                ?: DailyChangeDigestManager.DEFAULT_RECIPIENT
        )
    }
    var digestIncludeXlsxDraft by remember(digestConfig) {
        mutableStateOf(digestConfig?.includeXlsxAttachment ?: true)
    }

    val masterXlsxPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(onPickMasterWorkbookForDrive)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("reports_sync_list"),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Operations Vault & Audit Bubbles
        item {
            StaggeredMotionReveal(
                delayMillis = 0,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OpsBubbleChip(
                        title = "Restore Backups",
                        subtitle = "$backupsCount snapshots",
                        icon = Icons.Filled.Backup,
                        accentColor = OpsEmerald,
                        badgeText = "$backupsCount",
                        onClick = onOpenBackupSheet,
                        testTag = "open_backups_sheet_button"
                    )
                    OpsBubbleChip(
                        title = "Audit Trail",
                        subtitle = "$auditCount entries",
                        icon = Icons.Filled.History,
                        accentColor = OpsAmber,
                        badgeText = "$auditCount",
                        onClick = onOpenAuditSheet,
                        testTag = "open_audit_log_sheet_button"
                    )
                    if (canEditRecords) {
                        OpsBubbleChip(
                            title = "Phone & Drive JSON",
                            subtitle = "Full backup now",
                            icon = Icons.Filled.CloudUpload,
                            accentColor = OpsCyan,
                            onClick = { activity?.let(onBackupPhoneAndDrive) },
                            testTag = "backup_phone_and_drive_button"
                        )
                    }
                    if (isOwnerAdmin && !lastPreImportSnapshotPath.isNullOrBlank()) {
                        OpsBubbleChip(
                            title = "Rollback Import",
                            subtitle = "Restore pre-import",
                            icon = Icons.Filled.Restore,
                            accentColor = OpsAmber,
                            highlighted = true,
                            onClick = onRequestRollbackImport,
                            testTag = "reports_rollback_import_button"
                        )
                    }
                }
            }
        }

        // 2. Admin Access & Cloud Session Controls
        item {
            StaggeredMotionReveal(
                delayMillis = 20,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                val (syncLabel, syncColor, syncIcon) = when (cloudSyncState) {
                    is CloudSyncState.Synced -> Triple("AUTO-SYNC LIVE", OpsEmerald, Icons.Filled.CloudDone)
                    is CloudSyncState.Syncing -> Triple("SYNCING...", OpsCyan, Icons.Filled.CloudSync)
                    is CloudSyncState.Error -> Triple("OFFLINE QUEUE", OpsAmber, Icons.Filled.CloudOff)
                    is CloudSyncState.SignedOut -> Triple("SIGNED OUT", OpsSteel, Icons.Filled.CloudOff)
                }
                val syncBg = when (cloudSyncState) {
                    is CloudSyncState.Synced -> OpsEmeraldDeep
                    is CloudSyncState.Syncing -> OpsCyanDeep
                    is CloudSyncState.Error -> OpsAmberDeep
                    is CloudSyncState.SignedOut -> OpsConsoleElevated
                }
                val secondarySyncText = when {
                    rtdbUrl.isBlank() -> "Cloud Firestore sync active"
                    rtdbSyncState is RtdbSyncState.Synced -> "RTDB Mirror synced ${rtdbSyncState.lastSyncedLabel}"
                    rtdbSyncState is RtdbSyncState.Syncing -> "RTDB Auto-Syncing..."
                    rtdbSyncState is RtdbSyncState.Error -> "RTDB Retry Queued"
                    else -> "RTDB Auto-Mirror On"
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.testTag("reports_admin_access_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.AdminPanelSettings, contentDescription = "Admin Access", tint = OpsAmber)
                                Text("Admin Access", style = MaterialTheme.typography.titleMedium, color = OpsWhite)
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(label = syncLabel, containerColor = syncBg, contentColor = syncColor)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(syncIcon, contentDescription = syncLabel, tint = syncColor, modifier = Modifier.size(16.dp))
                            Text(operatorLabel.ifBlank { "Signed-in Operator" }, style = MaterialTheme.typography.labelLarge, color = OpsWhite)
                            OpsStatusPill(
                                label = workspaceRole.uppercase(Locale.ROOT),
                                containerColor = if (workspaceRole == "viewer") OpsAmberDeep else OpsCyanDeep,
                                contentColor = if (workspaceRole == "viewer") OpsAmber else OpsCyan
                            )
                        }

                        Text(text = secondarySyncText, style = MaterialTheme.typography.bodySmall, color = OpsSteel)

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isOwnerAdmin) {
                                SpringButton(
                                    onClick = onOpenAdminAccess,
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reports_admin_access_button")
                                ) {
                                    Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Manage Staff", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                }
                            }
                            SpringOutlinedButton(
                                onClick = onLockApp,
                                border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("lock_app_button")
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = "Lock app screen", tint = OpsAmber, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Lock", color = OpsAmber, maxLines = 1, softWrap = false)
                            }
                            if (canEditRecords) {
                                SpringOutlinedButton(
                                    onClick = onOpenRtdbDialog,
                                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rtdb_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Settings,
                                        contentDescription = "Background RTDB mirror settings",
                                        tint = if (rtdbUrl.isBlank()) OpsSteel else OpsCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Sync DB", color = OpsCyan, maxLines = 1, softWrap = false)
                                }
                            }
                            SpringOutlinedButton(
                                onClick = onSignOut,
                                border = BorderStroke(1.dp, OpsBorder),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out", tint = OpsSteel, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign Out", color = OpsWhite, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // 3. Shared Google Drive Master .xlsx (Primary Owners Only)
        if (isOwnerAdmin) {
            item {
                StaggeredMotionReveal(
                    delayMillis = 40,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                ) {
                    val cfg = driveMasterConfig
                    val isLinked = cfg != null && cfg.masterFileId.isNotBlank()
                    val meLower = operatorEmail.trim().lowercase(Locale.US)
                    val isMainUploaderOwner = cfg == null ||
                        cfg.masterFileId.isBlank() ||
                        cfg.uploaderEmail.isBlank() ||
                        cfg.uploaderEmail.equals(meLower, ignoreCase = true)
                    val (statusLabel, statusBg, statusFg) = when (driveSyncUiState) {
                        is DriveSyncUiState.UpdateAvailable -> Triple("UPDATE AVAILABLE", OpsAmberDeep, OpsAmber)
                        DriveSyncUiState.Mirroring -> Triple("MIRRORING", OpsCyanDeep, OpsCyan)
                        is DriveSyncUiState.UpToDate -> Triple("LINKED", OpsEmeraldDeep, OpsEmerald)
                        is DriveSyncUiState.Error -> Triple("ATTENTION", OpsCrimsonSurface, OpsCrimsonText)
                        DriveSyncUiState.Unconfigured -> Triple("NOT LINKED", OpsConsoleElevated, OpsSteel)
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.5f)),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.testTag("drive_master_sync_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLinked) Icons.Filled.CloudDone else Icons.Filled.CloudSync,
                                        contentDescription = "Google Drive master workbook",
                                        tint = OpsCyan
                                    )
                                    Text("Shared Google Drive Master .xlsx", style = MaterialTheme.typography.titleMedium, color = OpsWhite)
                                }
                                Spacer(Modifier.width(8.dp))
                                OpsStatusPill(label = statusLabel, containerColor = statusBg, contentColor = statusFg)
                            }

                            if (isLinked) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OpsStatusPill(label = "UPLOADER LOCKED", containerColor = OpsAmberDeep, contentColor = OpsAmber)
                                    Text("Folder: ${cfg.folderName}", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                }
                                Text("Master File: ${cfg.masterFileName}", style = MaterialTheme.typography.labelLarge, color = OpsWhite)
                                Text(
                                    text = "Owner-uploader: ${cfg.uploaderEmail.ifBlank { "Owner" }} • Last update: ${cfg.lastUpdatedByEmail.ifBlank { "Owner" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                Text(
                                    text = "Owner-only master workbook: hidden from operators & viewers. Only the main uploader can replace or unlink it.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsSteel
                                )
                            } else {
                                Text(
                                    text = "Upload any master or combined Excel (.xlsx) workbook once so primary owners can sync live and mirror edits back to Google Drive.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                            }

                            if (driveSyncUiState is DriveSyncUiState.Error) {
                                Text(driveSyncUiState.message, style = MaterialTheme.typography.bodySmall, color = OpsCrimsonText)
                            }

                            if (isMainUploaderOwner) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpringButton(
                                        onClick = {
                                            masterXlsxPicker.launch(
                                                arrayOf(
                                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                    "application/vnd.ms-excel",
                                                    "application/octet-stream",
                                                    "*/*"
                                                )
                                            )
                                        },
                                        enabled = !isGeneratingReport,
                                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("drive_upload_master_button")
                                    ) {
                                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isLinked) "Replace Master .xlsx" else "Upload Master .xlsx", fontWeight = FontWeight.Bold)
                                    }
                                    if (isLinked) {
                                        SpringOutlinedButton(
                                            onClick = onRequestUnlinkDriveMaster,
                                            enabled = !isGeneratingReport,
                                            border = BorderStroke(1.dp, OpsCrimson.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("drive_unlink_master_button")
                                        ) {
                                            Icon(Icons.Filled.Lock, contentDescription = null, tint = OpsCrimson, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Unlink", color = OpsCrimsonText)
                                        }
                                    }
                                }
                            } else if (isLinked) {
                                Text(
                                    text = "Delete & replace locked to uploader (${cfg.uploaderEmail}). As a co-owner, you can review Drive changes and mirror row edits.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsAmber
                                )
                            }

                            if (isLinked) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpringOutlinedButton(
                                        onClick = { activity?.let(onCheckDriveUpdates) },
                                        enabled = activity != null && !isGeneratingReport,
                                        border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("drive_check_updates_button")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Check Drive", color = OpsAmber)
                                    }
                                    SpringOutlinedButton(
                                        onClick = { activity?.let(onMirrorMasterToDriveNow) },
                                        enabled = activity != null && !isGeneratingReport,
                                        border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("drive_mirror_now_button")
                                    ) {
                                        Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Mirror Now", color = OpsEmerald)
                                    }
                                }
                                if (com.example.data.cloud.GoogleWorkspaceService.isSafeDriveWebUrl(cfg.webViewLink)) {
                                    SpringOutlinedButton(
                                        onClick = {
                                            runCatching {
                                                if (com.example.data.cloud.GoogleWorkspaceService.isSafeDriveWebUrl(cfg.webViewLink)) {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cfg.webViewLink.trim())))
                                                }
                                            }
                                        },
                                        border = BorderStroke(1.dp, OpsBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("drive_open_webview_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Master Workbook in Google Drive", color = OpsCyan)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. 7:00 PM Daily Change Summary
        item {
            StaggeredMotionReveal(
                delayMillis = 60,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                val cfg = digestConfig
                val isEnabled = cfg?.enabled ?: true
                val recipient = cfg?.recipientEmail?.ifBlank { DailyChangeDigestManager.DEFAULT_RECIPIENT }
                    ?: DailyChangeDigestManager.DEFAULT_RECIPIENT
                val lastSentIso = cfg?.lastSentDateIso.orEmpty()

                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.5f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.testTag("daily_digest_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Schedule, contentDescription = "7 PM daily digest", tint = OpsAmber)
                                Text("7:00 PM Daily Change Summary", style = MaterialTheme.typography.titleMedium, color = OpsWhite)
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(
                                label = if (isEnabled) "7:00 PM QATAR" else "PAUSED",
                                containerColor = if (isEnabled) OpsAmberDeep else OpsConsoleElevated,
                                contentColor = if (isEnabled) OpsAmber else OpsSteel
                            )
                        }

                        Text(
                            text = "Recipient: $recipient  •  $todayAuditCount logged change(s) today",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )
                        if (lastSentIso.isNotBlank()) {
                            Text(
                                text = "Last sent: $lastSentIso${cfg?.lastSummary?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsEmerald
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpringOutlinedButton(
                                onClick = onPreviewTodayDigest,
                                enabled = !isGeneratingReport,
                                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("digest_preview_today_button")
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Preview Today", color = OpsCyan)
                            }
                            if (canEditRecords) {
                                SpringButton(
                                    onClick = { activity?.let(onSendTodayDigestNow) },
                                    enabled = activity != null && !isGeneratingReport,
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("digest_send_now_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Send Now", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (isOwnerAdmin) {
                            OpsExpandableSection(
                                title = "Owner Digest Settings",
                                summary = if (digestEnabledDraft) "Enabled • $digestRecipientDraft" else "Paused",
                                expanded = digestExpanded,
                                onToggle = { digestExpanded = !digestExpanded },
                                accentColor = OpsAmber,
                                testTag = "expand_digest_settings"
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = digestEnabledDraft,
                                        onCheckedChange = { digestEnabledDraft = it },
                                        colors = CheckboxDefaults.colors(checkedColor = OpsAmber, uncheckedColor = OpsSteel)
                                    )
                                    Text("Enable automatic 7:00 PM Asia/Qatar summary", style = MaterialTheme.typography.bodySmall, color = OpsWhite)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = digestIncludeXlsxDraft,
                                        onCheckedChange = { digestIncludeXlsxDraft = it },
                                        colors = CheckboxDefaults.colors(checkedColor = OpsCyan, uncheckedColor = OpsSteel)
                                    )
                                    Text("Attach updated master .xlsx workbook", style = MaterialTheme.typography.bodySmall, color = OpsWhite)
                                }
                                OutlinedTextField(
                                    value = digestRecipientDraft,
                                    onValueChange = { digestRecipientDraft = it },
                                    label = { Text("Recipient Gmail") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                SpringOutlinedButton(
                                    onClick = {
                                        onSaveDigestSettings(
                                            digestEnabledDraft,
                                            digestRecipientDraft.trim(),
                                            digestIncludeXlsxDraft
                                        )
                                    },
                                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("digest_save_settings_button")
                                ) {
                                    Text("Save 7:00 PM Digest Settings", color = OpsEmerald)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
