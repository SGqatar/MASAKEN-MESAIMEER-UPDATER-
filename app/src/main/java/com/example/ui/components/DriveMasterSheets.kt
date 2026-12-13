package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.sync.DailyDigestReport
import com.example.ui.DriveDiffPreviewState
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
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
import com.example.ui.theme.OpsWhite

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveDiffPreviewSheet(
    state: DriveDiffPreviewState,
    isBusy: Boolean,
    onConfirmApply: () -> Unit,
    onDismiss: () -> Unit,
    onApplyAppOnly: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val preview = state.preview

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .testTag("drive_diff_preview_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        imageVector = Icons.Filled.CloudSync,
                        contentDescription = "Google Drive workbook diff preview",
                        tint = OpsCyan
                    )
                    Column {
                        Text(
                            text = if (state.isInitialUpload) {
                                "Upload & Share Master .xlsx"
                            } else {
                                "Drive Workbook Changes Preview"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = OpsWhite
                        )
                        Text(
                            text = preview.sourceLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )
                    }
                }
                OpsStatusPill(
                    label = if (state.isInitialUpload) "OWNER MASTER" else "DIFF CHECK",
                    containerColor = OpsAmberDeep,
                    contentColor = OpsAmber
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = BorderStroke(1.dp, OpsBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OpsStatusPill(
                            label = "${preview.totalNewCount} NEW",
                            containerColor = OpsEmeraldDeep,
                            contentColor = OpsEmerald
                        )
                        OpsStatusPill(
                            label = "${preview.totalChangedCount} CHANGED",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                        OpsStatusPill(
                            label = "${preview.totalUnchangedCount} SAME",
                            containerColor = OpsCyanDeep,
                            contentColor = OpsCyan
                        )
                    }
                    Text(
                        text = "Keys: ${preview.newKeysCount} new / ${preview.updatedKeysCount} updated  •  " +
                            "Visitors: ${preview.newVisitorsCount} new / ${preview.changedVisitorsCount} updated  •  " +
                            "Maint: ${preview.newMaintenanceCount} new / ${preview.changedMaintenanceCount} updated  •  " +
                            "Work Orders: ${preview.newWorkOrdersCount} new / ${preview.changedWorkOrdersCount} updated  •  " +
                            "Sports: ${preview.newSportsCount} new / ${preview.changedSportsCount} updated",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                    if (preview.needsReviewCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = "Needs review",
                                tint = OpsAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${preview.needsReviewCount} row(s) flagged Needs Review (preserved verbatim).",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsAmber
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "Automatic backup before applying",
                            tint = OpsEmerald,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (state.isInitialUpload) {
                                "Auto-creates a local rollback snapshot, shares strictly with primary owners, and locks delete/replace to you."
                            } else {
                                "Saves an automatic local rollback snapshot before applying Drive changes into the app."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsSteel
                        )
                    }
                }
            }

            if (preview.diffEntries.isNotEmpty()) {
                Text(
                    text = "Row Changes (${preview.diffEntries.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = OpsCyan
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = preview.diffEntries.take(80),
                        key = { idx, e -> "$idx|${e.kind}|${e.label}" },
                        contentType = { _, _ -> "diff_entry" }
                    ) { _, entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = entry.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OpsWhite
                                    )
                                    Text(
                                        text = entry.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsSteel
                                    )
                                }
                                OpsStatusPill(
                                    label = entry.kind,
                                    containerColor = if (entry.kind == "NEW") OpsEmeraldDeep else OpsAmberDeep,
                                    contentColor = if (entry.kind == "NEW") OpsEmerald else OpsAmber
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "All ${preview.totalUnchangedCount} parsed rows match your current records.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsEmerald
                )
            }

            state.statusError?.takeIf { it.isNotBlank() }?.let { errMsg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                    border = BorderStroke(1.dp, OpsCrimsonBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("drive_diff_error_card")
                ) {
                    Text(
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsCrimsonText,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (isBusy) {
                androidx.compose.material3.LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = OpsCyan,
                    trackColor = OpsConsole
                )
            }

            HorizontalDivider(color = OpsBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (state.isInitialUpload && onApplyAppOnly != null) 4.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("drive_diff_cancel_button")
                ) {
                    Text("Cancel", color = OpsSteel)
                }
                SpringButton(
                    onClick = onConfirmApply,
                    enabled = !isBusy && preview.totalRows > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                    modifier = Modifier
                        .weight(2f)
                        .minimumInteractiveComponentSize()
                        .testTag("drive_diff_confirm_button")
                ) {
                    Text(
                        text = if (isBusy) {
                            "Applying..."
                        } else if (state.isInitialUpload) {
                            "Upload & Sync Team"
                        } else {
                            "Apply Drive Changes"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (state.isInitialUpload && onApplyAppOnly != null) {
                TextButton(
                    onClick = onApplyAppOnly,
                    enabled = !isBusy && preview.totalRows > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("drive_diff_app_only_button")
                ) {
                    Text(
                        text = "Sync App & Firestore Only (Skip Google Drive)",
                        color = OpsEmerald,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyDigestPreviewSheet(
    report: DailyDigestReport,
    recipientEmail: String,
    includeXlsx: Boolean,
    isBusy: Boolean,
    canEditRecords: Boolean = true,
    onSendNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .testTag("daily_digest_preview_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        imageVector = Icons.Filled.Email,
                        contentDescription = "Daily 7 PM change summary",
                        tint = OpsAmber
                    )
                    Column {
                        Text(
                            text = "7:00 PM Daily Change Summary",
                            style = MaterialTheme.typography.titleMedium,
                            color = OpsWhite
                        )
                        Text(
                            text = "${report.displayDate} • To: $recipientEmail",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )
                    }
                }
                OpsStatusPill(
                    label = "${report.totalChanges} CHANGES",
                    containerColor = OpsAmberDeep,
                    contentColor = OpsAmber
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = BorderStroke(1.dp, OpsBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Keys: ${report.keysChanges}  •  Visitors: ${report.visitorsChanges}  •  " +
                            "Maint: ${report.maintenanceChanges}  •  WO: ${report.workOrdersChanges}  •  " +
                            "Sports: ${report.sportsChanges}",
                        style = MaterialTheme.typography.labelMedium,
                        color = OpsCyan
                    )
                    Text(
                        text = "Unreturned Keys Red Alert: ${report.unreturnedKeysCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                    if (includeXlsx) {
                        Text(
                            text = "Includes latest Masaken_Mesaimeer_Master_${report.dateIso}.xlsx snapshot",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsEmerald
                        )
                    }
                }
            }

            if (report.lines.isEmpty()) {
                Text(
                    text = "No operational changes logged yet for ${report.displayDate}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsSteel
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = report.lines,
                        key = { idx, _ -> "digest_$idx" },
                        contentType = { _, _ -> "digest_line" }
                    ) { _, line ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsWhite,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = OpsBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                ) {
                    Text("Close", color = OpsSteel)
                }
                if (canEditRecords) {
                    SpringButton(
                        onClick = onSendNow,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                        modifier = Modifier
                            .weight(2f)
                            .minimumInteractiveComponentSize()
                            .testTag("daily_digest_send_confirm_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isBusy) "Sending..." else "Send Summary Email",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
