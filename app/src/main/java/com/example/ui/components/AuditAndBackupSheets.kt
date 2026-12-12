package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.db.AuditLogEntity
import com.example.data.db.SyncStatus
import com.example.data.sync.BackupRecordInfo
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
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordSyncBadge(
    syncStatus: String,
    syncError: String = "",
    modifier: Modifier = Modifier,
    onRetrySync: (() -> Unit)? = null
) {
    var showErrorDialog by remember { mutableStateOf(false) }
    val hasFailure = syncStatus == SyncStatus.FAILED || syncError.isNotBlank()
    val (label, container, content, icon) = when (syncStatus) {
        SyncStatus.SYNCED -> Quad(
            "Synced",
            OpsEmeraldDeep,
            OpsEmerald,
            Icons.Filled.CloudDone
        )
        SyncStatus.FAILED -> Quad(
            "Sync Failed",
            OpsCrimsonSurface,
            OpsCrimsonText,
            Icons.Filled.SyncProblem
        )
        else -> Quad(
            "Queued",
            OpsConsoleElevated,
            OpsSteel,
            Icons.Filled.CloudUpload
        )
    }
    Surface(
        color = container,
        shape = MaterialTheme.shapes.small,
        onClick = { if (hasFailure) showErrorDialog = true },
        enabled = hasFailure,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = if (syncError.isNotBlank()) "$label: $syncError" else label,
                tint = content,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = if (syncStatus == SyncStatus.FAILED) "Sync Failed • Info" else label,
                style = MaterialTheme.typography.labelSmall,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (showErrorDialog) {
        AlertDialog(
            onDismissRequest = { showErrorDialog = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Cloud Sync Issue") },
            text = {
                Text(
                    syncError.ifBlank {
                        "This record has not finished syncing to Firestore. Check your connection or tap Retry Sync."
                    }
                )
            },
            confirmButton = {
                if (onRetrySync != null) {
                    TextButton(
                        onClick = {
                            showErrorDialog = false
                            onRetrySync()
                        }
                    ) {
                        Text("Retry Sync", color = OpsCyan)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showErrorDialog = false }) {
                    Text("Close", color = OpsSteel)
                }
            }
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogSheet(
    logs: List<AuditLogEntity>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    var actionFilter by remember { mutableStateOf("ALL") }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val timeFmt = remember {
        SimpleDateFormat("dd/MM/yyyy hh:mm:ss a", Locale.US).apply {
            timeZone = OpsDateTime.QATAR_TZ
        }
    }

    val filteredLogs = remember(logs, search, actionFilter) {
        val q = search.trim().lowercase(Locale.ROOT)
        logs.filter { log ->
            val matchesAction = actionFilter == "ALL" || log.action.equals(actionFilter, ignoreCase = true)
            val matchesQuery = q.isBlank() ||
                log.actorLabel.lowercase(Locale.ROOT).contains(q) ||
                log.entityType.lowercase(Locale.ROOT).contains(q) ||
                log.entityKey.lowercase(Locale.ROOT).contains(q) ||
                log.summary.lowercase(Locale.ROOT).contains(q) ||
                log.action.lowercase(Locale.ROOT).contains(q)
            matchesAction && matchesQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.History, contentDescription = null, tint = OpsCyan)
                    Column {
                        Text("Audit Trail (${logs.size})", style = MaterialTheme.typography.titleLarge, color = OpsWhite)
                        Text("Who, what, when & old → new field history", style = MaterialTheme.typography.bodySmall, color = OpsSteel)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Audit Trail", tint = OpsSteel)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search operator, SI/SN, action, or summary...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("audit_log_search")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL", "CREATE", "UPDATE", "SOFT_DELETE", "RESTORE", "IMPORT", "ROLLBACK", "REVEAL_PII").forEach { act ->
                    FilterChip(
                        selected = actionFilter == act,
                        onClick = { actionFilter = act },
                        label = { Text(act) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        )
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (filteredLogs.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Text(
                                text = "No audit log entries match your filter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredLogs, key = { it.id }, contentType = { "audit_log" }) { log ->
                        val isExpanded = expandedId == log.id
                        val (badgeBg, badgeFg) = when (log.action) {
                            "SOFT_DELETE" -> OpsCrimsonSurface to OpsCrimsonText
                            "RESTORE", "ROLLBACK", "BACKUP_RESTORE" -> OpsEmeraldDeep to OpsEmerald
                            "REVEAL_PII" -> OpsAmberDeep to OpsAmber
                            else -> OpsCyanDeep to OpsCyan
                        }
                        Card(
                            onClick = { expandedId = if (isExpanded) null else log.id },
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OpsStatusPill(
                                        label = "${log.action} • ${log.entityType}",
                                        containerColor = badgeBg,
                                        contentColor = badgeFg
                                    )
                                    Text(
                                        text = timeFmt.format(Date(log.timestampMillis)),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsSteel
                                    )
                                }
                                Text(
                                    text = log.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OpsWhite
                                )
                                Text(
                                    text = "Actor: ${log.actorLabel.ifBlank { "System" }} • Key: ${log.entityKey}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsSteel
                                )
                                if (isExpanded && (log.oldValueJson.isNotBlank() || log.newValueJson.isNotBlank())) {
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                                        border = BorderStroke(1.dp, OpsBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (log.oldValueJson.isNotBlank()) {
                                                Text(
                                                    text = "OLD: ${log.oldValueJson}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                                    color = OpsAmber
                                                )
                                            }
                                            if (log.newValueJson.isNotBlank()) {
                                                Text(
                                                    text = "NEW: ${log.newValueJson}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                                    color = OpsEmerald
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreSheet(
    backups: List<BackupRecordInfo>,
    isBusy: Boolean,
    canEditRecords: Boolean = true,
    canRestoreBackups: Boolean = false,
    onCreateBackupNow: () -> Unit,
    onRestoreBackup: (BackupRecordInfo) -> Unit,
    onExportBackupToDrive: (BackupRecordInfo) -> Unit,
    onShareBackupFile: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmRestoreTarget by remember { mutableStateOf<BackupRecordInfo?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Backup, contentDescription = null, tint = OpsCyan)
                    Column {
                        Text("Backups & Restore (${backups.size})", style = MaterialTheme.typography.titleLarge, color = OpsWhite)
                        Text("Daily automatic JSON + XLSX (last 30 kept) & pre-import snapshots", style = MaterialTheme.typography.bodySmall, color = OpsSteel)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Backups", tint = OpsSteel)
                }
            }

            if (canEditRecords) {
                SpringButton(
                    onClick = onCreateBackupNow,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("create_manual_backup_button")
                ) {
                    Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create JSON + XLSX Backup Now", fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    text = "View-only access: you can browse and share existing backup files. Creating or restoring backups is restricted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsAmber
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (backups.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Text(
                                text = "No backups stored yet. Tap Create JSON + XLSX Backup Now above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(backups, key = { it.id }, contentType = { "backup_item" }) { item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, if (item.isPreImport) OpsAmber.copy(alpha = 0.5f) else OpsBorder),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.displayTime,
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsWhite
                                    )
                                    OpsStatusPill(
                                        label = if (item.isPreImport) "PRE-IMPORT" else item.reason.uppercase(Locale.ROOT),
                                        containerColor = if (item.isPreImport) OpsAmberDeep else OpsCyanDeep,
                                        contentColor = if (item.isPreImport) OpsAmber else OpsCyan
                                    )
                                }
                                Text(
                                    text = "${item.recordSummary} • ${(item.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (canRestoreBackups) {
                                        SpringOutlinedButton(
                                            onClick = { confirmRestoreTarget = item },
                                            enabled = !isBusy,
                                            border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("restore_backup_button_${item.id}")
                                        ) {
                                            Icon(Icons.Filled.Restore, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Restore", color = OpsEmerald)
                                        }
                                    }
                                    if (canEditRecords) {
                                        SpringOutlinedButton(
                                            onClick = { onExportBackupToDrive(item) },
                                            enabled = !isBusy,
                                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Drive", color = OpsCyan)
                                        }
                                    }
                                    IconButton(
                                        onClick = { onShareBackupFile(item.xlsxFile ?: item.jsonFile) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = "Share Backup File", tint = OpsAmber)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmRestoreTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmRestoreTarget = null },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Restore Backup?") },
            text = {
                Text(
                    "Restore records from ${target.displayTime} (${target.recordSummary})?\n\nA safety snapshot of your current register will be created automatically before restoring."
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onRestoreBackup(target)
                        confirmRestoreTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian)
                ) {
                    Text("Restore Now", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestoreTarget = null }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}
