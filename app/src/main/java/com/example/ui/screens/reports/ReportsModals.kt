package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.cloud.OpsAuthPolicy
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.IngestTarget
import com.example.data.sync.LocalArchiveEntry
import com.example.ui.PendingEmailDraft
import com.example.ui.components.OpsGlidingPillTabs
import com.example.ui.components.OpsSheetHeader
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsTabItem
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BacklogHubSheet(
    keys: List<KeyRegisterEntity>,
    visibleVisitors: List<VisitorDayEntity>,
    maintenance: List<MaintenanceRequestEntity>,
    sports: List<SportsBookingEntity>,
    canEditRecords: Boolean = true,
    isBusy: Boolean,
    onPreviewBacklog: (String) -> Unit,
    onOpenBacklogXlsx: (String) -> Unit,
    onUploadBacklogXlsx: (IngestTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentMonthSlug = remember { OpsDateTime.currentMonthLabel().uppercase(Locale.ROOT).replace(' ', '-') }
    val currentYear = remember { OpsDateTime.currentYear() }
    val fbCount = remember(sports) { sports.count { it.sport.equals("FOOTBALL", ignoreCase = true) } }
    val pdCount = remember(sports) { sports.count { it.sport.equals("PADEL", ignoreCase = true) } }
    val redKeysCount = remember(keys) { keys.count { it.isUnreturnedAlert } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OpsSheetHeader(
                title = "Workbook Files & Backlogs",
                subtitle = "Preview backlogs, open .xlsx, or import updates",
                icon = Icons.Filled.TableView,
                accentColor = OpsCyan,
                onDismiss = onDismiss,
                closeTestTag = "close_backlog_hub_sheet"
            )

            BacklogFileItemRow(
                icon = Icons.Filled.SportsSoccer,
                accentColor = OpsEmerald,
                title = "1. Padel & Football",
                fileName = "MM-PADEL-AND-FOOTBALL-COURT-$currentMonthSlug.xlsx",
                summary = "${sports.size} bookings ($fbCount Football / $pdCount Padel)",
                previewTag = "preview_backlog_sports",
                openTag = "open_xlsx_sports",
                canEditRecords = canEditRecords,
                isBusy = isBusy,
                onPreview = { onPreviewBacklog("SPORTS") },
                onOpenXlsx = { onOpenBacklogXlsx("SPORTS") },
                onUploadXlsx = { onUploadBacklogXlsx(IngestTarget.SPORTS) }
            )

            BacklogFileItemRow(
                icon = Icons.Filled.Key,
                accentColor = OpsAmber,
                title = "2. MM Keys Register",
                fileName = "WSF-PMD-F-07-MM-KEYS-REGISTER-BACKLOG.xlsx",
                summary = "${keys.size} rows • $redKeysCount unreturned red",
                previewTag = "preview_backlog_keys",
                openTag = "open_xlsx_keys",
                canEditRecords = canEditRecords,
                isBusy = isBusy,
                onPreview = { onPreviewBacklog("KEYS") },
                onOpenXlsx = { onOpenBacklogXlsx("KEYS") },
                onUploadXlsx = { onUploadBacklogXlsx(IngestTarget.KEYS) }
            )

            BacklogFileItemRow(
                icon = Icons.Filled.Groups,
                accentColor = OpsCyan,
                title = "3. Visitors & Maintenance",
                fileName = "PM-VISITORS-$currentYear-AND-MAINTENANCE-BACKLOG.xlsx",
                summary = "${visibleVisitors.size} visitor days • ${maintenance.size} maintenance requests",
                previewTag = "preview_backlog_visitors_maint",
                openTag = "open_xlsx_visitors_maint",
                canEditRecords = canEditRecords,
                isBusy = isBusy,
                onPreview = { onPreviewBacklog("VISITORS_MAINT") },
                onOpenXlsx = { onOpenBacklogXlsx("VISITORS_MAINT") },
                onUploadXlsx = { onUploadBacklogXlsx(IngestTarget.VISITORS) }
            )
        }
    }
}

@Composable
private fun BacklogFileItemRow(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    fileName: String,
    summary: String,
    previewTag: String,
    openTag: String,
    canEditRecords: Boolean = true,
    isBusy: Boolean,
    onPreview: () -> Unit,
    onOpenXlsx: () -> Unit,
    onUploadXlsx: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
        border = BorderStroke(1.dp, OpsBorder),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = OpsWhite)
                    Text(fileName, style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                        color = accentColor
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpringOutlinedButton(
                    onClick = onPreview,
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(previewTag)
                ) {
                    Icon(Icons.Filled.Visibility, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Preview", color = OpsCyan)
                }
                if (canEditRecords) {
                    SpringOutlinedButton(
                        onClick = onUploadXlsx,
                        border = BorderStroke(1.dp, OpsBorder),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = "Upload .xlsx", tint = OpsSteel, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import", color = OpsWhite)
                    }
                }
                SpringButton(
                    onClick = onOpenXlsx,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = OpsObsidian),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(openTag)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open .xlsx", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchivesAndDispatchesSheet(
    initialTab: Int,
    localArchives: List<LocalArchiveEntry>,
    inspectionReports: List<InspectionReportEntity>,
    reportDispatches: List<ReportDispatchEntity>,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean = true,
    onOpenArchiveEmailComposer: (LocalArchiveEntry) -> Unit,
    onRequestDeleteInspection: (InspectionReportEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var subTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var search by remember { mutableStateOf("") }
    val archiveTimeFmt = remember {
        SimpleDateFormat("dd-MMM hh:mm a", Locale.US).apply {
            timeZone = OpsDateTime.QATAR_TZ
        }
    }

    val q = search.trim().lowercase()
    val filteredArchives = remember(localArchives, q) {
        if (q.isBlank()) localArchives else localArchives.filter {
            it.fileName.lowercase().contains(q) || it.subfolderName.lowercase().contains(q)
        }
    }
    val filteredInspections = remember(inspectionReports, q) {
        if (q.isBlank()) inspectionReports else inspectionReports.filter {
            it.buildingName.lowercase().contains(q) || it.inspectionDate.lowercase().contains(q)
        }
    }
    val filteredDispatches = remember(reportDispatches, q) {
        if (q.isBlank()) reportDispatches else reportDispatches.filter {
            it.subject.lowercase().contains(q) || it.recipientsTo.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OpsSheetHeader(
                title = "Archives & History",
                subtitle = "${localArchives.size} files • ${inspectionReports.size} inspections • ${reportDispatches.size} sent",
                icon = Icons.Filled.FolderCopy,
                accentColor = OpsAmber,
                onDismiss = onDismiss,
                closeTestTag = "close_archives_hub_sheet"
            )

            OpsGlidingPillTabs(
                tabs = listOf(
                    OpsTabItem("Archives", "${localArchives.size}", "archives_tab_files"),
                    OpsTabItem("Inspections", "${inspectionReports.size}", "archives_tab_inspections"),
                    OpsTabItem("Dispatches", "${reportDispatches.size}", "archives_tab_dispatches")
                ),
                selectedIndex = subTab,
                onSelect = { subTab = it },
                activeAccent = when (subTab) {
                    0 -> OpsAmber
                    1 -> OpsEmerald
                    else -> OpsCyan
                },
                activeContainer = when (subTab) {
                    0 -> OpsAmberDeep
                    1 -> OpsEmeraldDeep
                    else -> OpsCyanDeep
                }
            )

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search filename, building, recipient, or subject...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("archives_hub_search")
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                when (subTab) {
                    0 -> {
                        if (filteredArchives.isEmpty()) {
                            item { Text("No local archives matching filter.", color = OpsSteel, modifier = Modifier.padding(12.dp)) }
                        } else {
                            items(filteredArchives, key = { it.filePath }) { entry ->
                                val timeText = remember(entry.modifiedAtMillis) {
                                    archiveTimeFmt.format(Date(entry.modifiedAtMillis))
                                }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.fileName, style = MaterialTheme.typography.bodySmall, color = OpsWhite)
                                            Text(
                                                text = "${entry.subfolderName} • ${(entry.sizeBytes / 1024).coerceAtLeast(1)} KB • $timeText",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsSteel
                                            )
                                        }
                                        if (canEditRecords) {
                                            TextButton(
                                                onClick = { onOpenArchiveEmailComposer(entry) },
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Text("Send", color = OpsCyan)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (filteredInspections.isEmpty()) {
                            item { Text("No saved inspections matching filter.", color = OpsSteel, modifier = Modifier.padding(12.dp)) }
                        } else {
                            items(filteredInspections, key = { it.id }) { insp ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = "${insp.buildingName} (${OpsDateTime.formatForDisplay(insp.inspectionDate)})",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = OpsWhite
                                            )
                                            Text(
                                                text = "${insp.itemCount} items${if (insp.driveFileId.isNotBlank()) " • Drive synced" else ""}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OpsSteel
                                            )
                                            RecordSyncBadge(syncStatus = insp.syncStatus, syncError = insp.syncError)
                                        }
                                        if (canDeleteRecords) {
                                            IconButton(
                                                onClick = { onRequestDeleteInspection(insp) },
                                                modifier = Modifier.testTag("delete_inspection_${insp.id}")
                                            ) {
                                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete inspection", tint = OpsCrimson)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        if (filteredDispatches.isEmpty()) {
                            item { Text("No sent dispatches matching filter.", color = OpsSteel, modifier = Modifier.padding(12.dp)) }
                        } else {
                            items(filteredDispatches, key = { it.id }) { disp ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(disp.subject, style = MaterialTheme.typography.labelMedium, color = OpsWhite)
                                        Text(
                                            text = "To: ${disp.recipientsTo} • ${disp.dispatchChannel} • ${disp.driveStatus}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsSteel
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreSendEmailComposerSheet(
    draft: PendingEmailDraft,
    isSending: Boolean,
    onDismiss: () -> Unit,
    onSendGmailApi: (String, String, String, String, Boolean) -> Unit,
    onSendMailApp: (String, String, String, String) -> Unit,
    onUploadDriveOnly: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // CRITICAL: Never pre-fill To or CC — always prompt the user every time
    var toInput by remember(draft) { mutableStateOf("") }
    var ccInput by remember(draft) { mutableStateOf("") }
    var subject by remember(draft) { mutableStateOf(draft.defaultSubject) }
    var bodyText by remember(draft) { mutableStateOf(draft.defaultBody) }
    var alsoUploadDrive by remember(draft) { mutableStateOf(true) }

    val toParsed = remember(toInput) { OpsAuthPolicy.parseEmailListStrict(toInput) }
    val ccParsed = remember(ccInput) { OpsAuthPolicy.parseEmailListStrict(ccInput) }
    val toHasError = toInput.isNotBlank() && (toParsed.invalidTokens.isNotEmpty() || toParsed.validEmails.isEmpty())
    val ccHasError = ccInput.isNotBlank() && ccParsed.invalidTokens.isNotEmpty()
    val hasValidRecipients = toParsed.validEmails.isNotEmpty() &&
        toParsed.invalidTokens.isEmpty() &&
        ccParsed.invalidTokens.isEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Compose & Send Report Email", style = MaterialTheme.typography.titleLarge, color = OpsWhite)
                OpsStatusPill(label = draft.reportType, containerColor = OpsCyanDeep, contentColor = OpsCyan)
            }

            Text(
                text = "Enter To and CC email addresses for this send (kept blank by policy). Attachments saved to phone & ready to send.",
                style = MaterialTheme.typography.bodySmall,
                color = OpsAmber
            )

            OutlinedTextField(
                value = toInput,
                onValueChange = { toInput = it },
                label = { Text("To (required — comma-separated emails)") },
                placeholder = { Text("example1@domain.com, example2@domain.com") },
                isError = toHasError,
                supportingText = {
                    if (toParsed.invalidTokens.isNotEmpty()) {
                        Text(
                            text = "Invalid email(s): ${toParsed.invalidTokens.joinToString(", ")}",
                            color = OpsCrimsonText
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_to_input")
            )
            OutlinedTextField(
                value = ccInput,
                onValueChange = { ccInput = it },
                label = { Text("CC (optional — comma-separated emails)") },
                placeholder = { Text("cc-team@domain.com") },
                isError = ccHasError,
                supportingText = {
                    if (ccParsed.invalidTokens.isNotEmpty()) {
                        Text(
                            text = "Invalid CC email(s): ${ccParsed.invalidTokens.joinToString(", ")}",
                            color = OpsCrimsonText
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_cc_input")
            )
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Subject") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("email_subject_input")
            )
            OutlinedTextField(
                value = bodyText,
                onValueChange = { bodyText = it },
                label = { Text("Message Body & Signature") },
                minLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Attachments (${draft.attachments.size})", style = MaterialTheme.typography.labelLarge, color = OpsCyan)
            draft.attachments.forEach { file ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.AttachFile, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${file.fileName} (${(file.sizeBytes / 1024).coerceAtLeast(1)} KB)",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsWhite
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = alsoUploadDrive,
                    onCheckedChange = { alsoUploadDrive = it },
                    colors = CheckboxDefaults.colors(checkedColor = OpsCyan, checkmarkColor = OpsObsidian)
                )
                Text(
                    text = "Also upload attachments to Google Drive (Masaken Mesaimeer Ops)",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsWhite
                )
            }

            SpringButton(
                onClick = { onSendGmailApi(toInput, ccInput, subject, bodyText, alsoUploadDrive) },
                enabled = hasValidRecipients && subject.isNotBlank() && !isSending,
                colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("send_gmail_api_button")
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsObsidian, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Dispatching...")
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send Directly (Gmail API)", fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpringOutlinedButton(
                    onClick = { onSendMailApp(toInput, ccInput, subject, bodyText) },
                    enabled = hasValidRecipients && subject.isNotBlank() && !isSending,
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("open_mail_app_button")
                ) {
                    Icon(Icons.Filled.Email, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mail App", color = OpsAmber)
                }
                SpringOutlinedButton(
                    onClick = onUploadDriveOnly,
                    enabled = !isSending,
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("upload_drive_only_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Drive Only", color = OpsEmerald)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BacklogPreviewBottomSheet(
    backlogType: String,
    keys: List<KeyRegisterEntity>,
    visitors: List<VisitorDayEntity>,
    maintenance: List<MaintenanceRequestEntity>,
    sports: List<SportsBookingEntity>,
    onOpenXlsx: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember(backlogType) { mutableStateOf("") }
    var visitorsTab by remember(backlogType) { mutableStateOf("VISITORS") }

    val title = when (backlogType) {
        "SPORTS" -> "Padel & Football Backlog"
        "KEYS" -> "MM Keys Register Backlog"
        else -> "Visitors & Maintenance Backlog"
    }
    val todayIso = remember { OpsDateTime.todayIso() }
    val visibleVisitors = remember(visitors, todayIso) {
        visitors.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = OpsWhite)
                    Text(
                        text = when (backlogType) {
                            "SPORTS" -> "${sports.size} bookings logged"
                            "KEYS" -> "${keys.size} register rows"
                            else -> "${visibleVisitors.size} days & ${maintenance.size} maintenance requests"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                }
                SpringButton(
                    onClick = onOpenXlsx,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                    modifier = Modifier.testTag("sheet_open_xlsx_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open .xlsx", fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close backlog preview", tint = OpsSteel)
                }
            }

            if (backlogType == "VISITORS_MAINT") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = visitorsTab == "VISITORS",
                        onClick = { visitorsTab = "VISITORS" },
                        label = { Text("PM Visitors ${OpsDateTime.currentYear()} (${visibleVisitors.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        )
                    )
                    FilterChip(
                        selected = visitorsTab == "MAINTENANCE",
                        onClick = { visitorsTab = "MAINTENANCE" },
                        label = { Text("Maintenance (${maintenance.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsAmberDeep,
                            selectedLabelColor = OpsAmber
                        )
                    )
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search unit, name, date, SI/SN, or status...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backlog_preview_search")
            )

            val q = search.trim()
            val sportsRows = remember(backlogType, q, sports) {
                if (backlogType != "SPORTS") emptyList()
                else sports.sortedByDescending { it.sn }.filter { s ->
                    q.isBlank() ||
                        s.name.contains(q, ignoreCase = true) ||
                        s.unitDetails.contains(q, ignoreCase = true) ||
                        s.sport.contains(q, ignoreCase = true) ||
                        s.date.contains(q, ignoreCase = true) ||
                        s.sn.toString() == q
                }
            }
            val keyRows = remember(backlogType, q, keys) {
                if (backlogType != "KEYS") emptyList()
                else keys.sortedByDescending { it.si }.filter { k ->
                    q.isBlank() ||
                        k.si.toString().contains(q, ignoreCase = true) ||
                        k.flatUnitLocation.contains(q, ignoreCase = true) ||
                        k.issuedTo.contains(q, ignoreCase = true) ||
                        k.status.contains(q, ignoreCase = true) ||
                        k.dateOut.contains(q, ignoreCase = true)
                }
            }
            val visitorRows = remember(backlogType, visitorsTab, q, visibleVisitors) {
                if (backlogType == "SPORTS" || backlogType == "KEYS" || visitorsTab != "VISITORS") emptyList()
                else visibleVisitors.sortedByDescending { it.dateIso }.filter { v ->
                    q.isBlank() ||
                        v.displayDate.contains(q, ignoreCase = true) ||
                        v.flatDetails.contains(q, ignoreCase = true) ||
                        v.notes.contains(q, ignoreCase = true)
                }
            }
            val maintenanceRows = remember(backlogType, visitorsTab, q, maintenance) {
                if (backlogType == "SPORTS" || backlogType == "KEYS" || visitorsTab == "VISITORS") emptyList()
                else maintenance.sortedWithLatestDateFirst().filter { m ->
                    q.isBlank() ||
                        m.sn.toString() == q ||
                        m.names.contains(q, ignoreCase = true) ||
                        m.flatDetails.contains(q, ignoreCase = true) ||
                        m.workOrderNumber.contains(q, ignoreCase = true) ||
                        m.requestDetails.contains(q, ignoreCase = true)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                when (backlogType) {
                    "SPORTS" -> {
                        items(sportsRows, key = { it.sn }, contentType = { "backlog_sports" }) { item ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                border = BorderStroke(1.dp, OpsBorder)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "SN ${item.sn} • ${item.sport} (${item.unitDetails})",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsWhite
                                        )
                                        Text(
                                            text = "${item.durationPlayed} hr",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OpsEmerald
                                        )
                                    }
                                    Text(
                                        text = "${OpsDateTime.formatForDisplay(item.date)} • ${OpsDateTime.formatTimeAmPm(item.time)} • ${item.name}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsSteel
                                    )
                                    if (item.remarks.isNotBlank() || item.referenceNo.isNotBlank()) {
                                        Text(
                                            text = "Ref: ${item.referenceNo.ifBlank { "-" }} • ${item.remarks.ifBlank { item.discount }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OpsCyan
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "KEYS" -> {
                        items(keyRows, key = { it.si }, contentType = { "backlog_key" }) { item ->
                            val container = if (item.isUnreturnedAlert) OpsCrimsonSurface else OpsConsole
                            val accent = if (item.isUnreturnedAlert) OpsCrimsonText else OpsEmerald
                            Card(
                                colors = CardDefaults.cardColors(containerColor = container),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "SI ${item.si} • ${item.flatUnitLocation}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsWhite
                                        )
                                        Text(
                                            text = item.status,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent
                                        )
                                    }
                                    Text(
                                        text = "Out: ${OpsDateTime.formatForDisplay(item.dateOut)} ${OpsDateTime.formatTimeAmPm(item.timeOut)} • ${item.issuedTo} (${item.purpose})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsSteel
                                    )
                                    if (item.dateIn.isNotBlank() || item.timeIn.isNotBlank() || item.returnedBy.isNotBlank() || item.remarks.isNotBlank()) {
                                        val byPart = item.returnedBy.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                                        val remarksPart = if (item.remarks.isNotBlank()) " • ${item.remarks}" else ""
                                        Text(
                                            text = "In: ${OpsDateTime.formatForDisplay(item.dateIn)} ${OpsDateTime.formatTimeAmPm(item.timeIn)}$byPart$remarksPart".trim(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        if (visitorsTab == "VISITORS") {
                            items(visitorRows, key = { it.dateIso }, contentType = { "backlog_visitor" }) { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = OpsDateTime.formatForDisplay(item.dateIso).ifBlank { item.displayDate },
                                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                                color = OpsWhite
                                            )
                                            if (item.flatDetails.isNotBlank() && item.flatDetails != "-") {
                                                Text(
                                                    text = "Flats: ${item.flatDetails}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OpsSteel
                                                )
                                            }
                                            if (item.notes.isNotBlank()) {
                                                Text(
                                                    text = item.notes,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OpsAmber
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "${item.visitorCount} visitors",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = OpsTabularFontFamily),
                                                color = OpsCyan
                                            )
                                            Text(
                                                text = "${item.viewingCount} viewings",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                                color = OpsEmerald
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            items(maintenanceRows, key = { it.sn }, contentType = { "backlog_maint" }) { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "SN ${item.sn} • ${item.flatDetails}",
                                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                                color = OpsWhite
                                            )
                                            Text(
                                                text = OpsDateTime.formatForDisplay(item.date),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsAmber
                                            )
                                        }
                                        Text(
                                            text = "${item.names} (${item.phoneNumber.ifBlank { "-" }}) • WO: ${item.workOrderNumber.ifBlank { "-" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsSteel
                                        )
                                        Text(
                                            text = item.requestDetails,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsCyan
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
