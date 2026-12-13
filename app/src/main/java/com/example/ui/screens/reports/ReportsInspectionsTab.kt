package com.example.ui.screens.reports

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.OpsDateTime
import com.example.data.ai.InspectionPhotoDraft
import com.example.data.db.InspectionReportEntity
import com.example.data.sync.LocalArchiveEntry
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsExpandableSection
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionEngine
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
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportsInspectionsTab(
    buildingName: String,
    inspectionDate: String,
    inspectorName: String,
    defaultArea: String,
    aiHint: String,
    onBuildingNameChange: (String) -> Unit,
    onInspectionDateChange: (String) -> Unit,
    onInspectorNameChange: (String) -> Unit,
    onDefaultAreaChange: (String) -> Unit,
    onAiHintChange: (String) -> Unit,
    inspectionDrafts: List<InspectionPhotoDraft>,
    inspectionReports: List<InspectionReportEntity>,
    localArchives: List<LocalArchiveEntry>,
    isAnalyzingInspection: Boolean,
    isGeneratingReport: Boolean,
    canEditRecords: Boolean = true,
    onAddInspectionPhotos: (List<Uri>, String) -> Unit,
    onShowAddManualDialog: () -> Unit,
    onClearInspectionDrafts: () -> Unit,
    onAnalyzeInspectionPhotos: (String, String) -> Unit,
    onUpdateInspectionDraft: (InspectionPhotoDraft) -> Unit,
    onRemoveInspectionDraft: (String) -> Unit,
    onGenerateInspectionXlsx: (String, String, String, Boolean) -> Unit,
    onOpenInspectionHistory: () -> Unit,
    onOpenArchivesHub: () -> Unit
) {
    var detailsExpanded by remember { mutableStateOf(buildingName.isBlank()) }
    var photoPickerError by remember { mutableStateOf<String?>(null) }

    val drivePhotosPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            photoPickerError = null
            onAddInspectionPhotos(uris, defaultArea)
        }
    }

    fun launchDriveOrFilesMultiPicker() {
        val mimes = arrayOf("image/*", "image/jpeg", "image/png", "image/webp", "image/heic")
        runCatching {
            drivePhotosPicker.launch(mimes)
        }.onFailure {
            photoPickerError = "Could not open the Google Drive / Files photo picker."
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris ->
        if (uris.isNotEmpty()) {
            photoPickerError = null
            onAddInspectionPhotos(uris, defaultArea)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Utility Bubbles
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
                        title = "Saved Inspections",
                        subtitle = "${inspectionReports.size} completed",
                        icon = Icons.Filled.History,
                        accentColor = OpsEmerald,
                        badgeText = "${inspectionReports.size}",
                        onClick = onOpenInspectionHistory,
                        testTag = "bubble_saved_inspections"
                    )
                    OpsBubbleChip(
                        title = "Archives",
                        subtitle = "${localArchives.size} workbooks",
                        icon = Icons.Filled.FolderCopy,
                        accentColor = OpsCyan,
                        badgeText = "${localArchives.size}",
                        onClick = onOpenArchivesHub,
                        testTag = "bubble_inspections_archives"
                    )
                }
            }
        }

        // Building Inspection (.xlsx) Builder
        item {
            StaggeredMotionReveal(
                delayMillis = 25,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.42f)),
                    shape = MaterialTheme.shapes.large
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
                                Icon(Icons.Filled.HomeWork, contentDescription = null, tint = OpsCyan)
                                Text(
                                    text = "Building Inspection (.xlsx)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OpsWhite
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(
                                label = if (canEditRecords) "PHOTOS IN ROWS" else "VIEW-ONLY",
                                containerColor = if (canEditRecords) OpsEmeraldDeep else OpsAmberDeep,
                                contentColor = if (canEditRecords) OpsEmerald else OpsAmber
                            )
                        }

                        Text(
                            text = if (canEditRecords) {
                                "Attach building photos, organize by area with Gemini AI or manual edits, and embed thumbnails inside Excel rows."
                            } else {
                                "View-only access: open Saved Inspections or Archives above to review completed inspection reports."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )

                        OpsExpandableSection(
                            title = "Report Metadata",
                            summary = buildString {
                                append(buildingName.ifBlank { "Set Building / Block Name" })
                                if (inspectionDate.isNotBlank()) append(" • $inspectionDate")
                            },
                            expanded = detailsExpanded,
                            onToggle = { detailsExpanded = !detailsExpanded },
                            accentColor = OpsCyan,
                            testTag = "expand_inspection_metadata"
                        ) {
                            OutlinedTextField(
                                value = buildingName,
                                onValueChange = { if (canEditRecords) onBuildingNameChange(OpsSuggestionEngine.toUpperCaps(it)) },
                                readOnly = !canEditRecords,
                                label = { Text("Building / Block Name") },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("inspection_building_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = inspectionDate,
                                    onValueChange = { if (canEditRecords) onInspectionDateChange(it) },
                                    readOnly = !canEditRecords,
                                    label = { Text("Date") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = inspectorName,
                                    onValueChange = { if (canEditRecords) onInspectorNameChange(OpsSuggestionEngine.toUpperCaps(it)) },
                                    readOnly = !canEditRecords,
                                    label = { Text("Inspector") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = defaultArea,
                                    onValueChange = { if (canEditRecords) onDefaultAreaChange(OpsSuggestionEngine.toUpperCaps(it)) },
                                    readOnly = !canEditRecords,
                                    label = { Text("Default Area") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = aiHint,
                                    onValueChange = { if (canEditRecords) onAiHintChange(OpsSuggestionEngine.toUpperCaps(it)) },
                                    readOnly = !canEditRecords,
                                    label = { Text("AI Note (optional)") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        if (canEditRecords) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SpringOutlinedButton(
                                    onClick = {
                                        photoPickerError = null
                                        runCatching {
                                            multiPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }.onFailure {
                                            launchDriveOrFilesMultiPicker()
                                        }
                                    },
                                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("pick_inspection_photos_button")
                                ) {
                                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Photos", color = OpsCyan)
                                }
                                SpringOutlinedButton(
                                    onClick = {
                                        photoPickerError = null
                                        launchDriveOrFilesMultiPicker()
                                    },
                                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("pick_inspection_drive_photos_button")
                                ) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Drive / Files", color = OpsCyan)
                                }
                                SpringOutlinedButton(
                                    onClick = onShowAddManualDialog,
                                    border = BorderStroke(1.dp, OpsBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("add_manual_inspection_row_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Manual", color = OpsWhite)
                                }
                            }
                            photoPickerError?.let { errText ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                                    border = BorderStroke(1.dp, OpsCrimson),
                                    modifier = Modifier.testTag("inspection_photo_picker_error")
                                ) {
                                    Text(
                                        text = errText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsCrimsonText,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }

                        if (inspectionDrafts.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${inspectionDrafts.size} item(s) • Grouped by Area",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OpsAmber
                                )
                                if (canEditRecords) {
                                    TextButton(onClick = onClearInspectionDrafts) {
                                        Text("Clear All", color = OpsSteel)
                                    }
                                }
                            }

                            if (canEditRecords) {
                                SpringButton(
                                    onClick = { onAnalyzeInspectionPhotos(buildingName, aiHint) },
                                    enabled = !isAnalyzingInspection && inspectionDrafts.any { it.photoPath.isNotBlank() },
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("ai_organize_inspection_button")
                                ) {
                                    if (isAnalyzingInspection) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsObsidian, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Organizing with Gemini Vision...")
                                    } else {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("AI Organize Photos by Area (Gemini)", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            inspectionDrafts.forEachIndexed { idx, draft ->
                                key(draft.id) {
                                    InspectionDraftEditorCard(
                                        index = idx + 1,
                                        draft = draft,
                                        canEdit = canEditRecords,
                                        onUpdate = onUpdateInspectionDraft,
                                        onRemove = { onRemoveInspectionDraft(draft.id) }
                                    )
                                }
                            }

                            if (canEditRecords) {
                                val hasPendingReview = remember(inspectionDrafts) {
                                    inspectionDrafts.any {
                                        it.needsReview || it.area.isBlank() || it.finding.isBlank() || it.severity.isBlank()
                                    }
                                }
                                val parsedInspDate = remember(inspectionDate) { OpsDateTime.parseFormDateToIso(inspectionDate) }
                                val canExportInspection = !isGeneratingReport &&
                                    buildingName.isNotBlank() &&
                                    inspectorName.isNotBlank() &&
                                    parsedInspDate.isIso && !parsedInspDate.needsReview &&
                                    !hasPendingReview

                                if (!canExportInspection && !isGeneratingReport) {
                                    val hint = when {
                                        buildingName.isBlank() -> "Enter Building / Block Name before saving."
                                        inspectorName.isBlank() -> "Enter Inspector name before saving."
                                        !parsedInspDate.isIso || parsedInspDate.needsReview -> "Enter a valid Inspection Date (dd/MM/yyyy)."
                                        hasPendingReview -> "Complete all flagged Area / Finding / Severity rows before exporting."
                                        else -> ""
                                    }
                                    if (hint.isNotEmpty()) {
                                        Text(hint, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpringOutlinedButton(
                                        onClick = { onGenerateInspectionXlsx(buildingName, parsedInspDate.value, inspectorName, false) },
                                        enabled = canExportInspection,
                                        border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("export_inspection_xlsx_only_button")
                                    ) {
                                        Icon(Icons.Filled.TableView, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save .xlsx", color = OpsEmerald)
                                    }
                                    SpringButton(
                                        onClick = { onGenerateInspectionXlsx(buildingName, parsedInspDate.value, inspectorName, true) },
                                        enabled = canExportInspection,
                                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("export_and_email_inspection_button")
                                    ) {
                                        Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("XLSX & Email", fontWeight = FontWeight.Bold)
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

@Composable
private fun InspectionDraftEditorCard(
    index: Int,
    draft: InspectionPhotoDraft,
    canEdit: Boolean = true,
    onUpdate: (InspectionPhotoDraft) -> Unit,
    onRemove: () -> Unit
) {
    val rowNeedsReview = draft.needsReview || draft.area.isBlank() || draft.finding.isBlank() || draft.severity.isBlank()
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
        border = BorderStroke(1.dp, if (rowNeedsReview) OpsAmber.copy(alpha = 0.7f) else OpsBorder),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Item #$index", style = MaterialTheme.typography.labelLarge, color = OpsCyan)
                    if (rowNeedsReview) {
                        OpsStatusPill(
                            label = "NEEDS REVIEW",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("Pass", "Minor", "Urgent").forEach { sev ->
                        val selected = draft.severity.equals(sev, true)
                        FilterChip(
                            selected = selected,
                            enabled = canEdit,
                            onClick = {
                                if (canEdit) {
                                    val updated = draft.copy(severity = sev)
                                    onUpdate(
                                        updated.copy(
                                            needsReview = updated.area.isBlank() || updated.finding.isBlank() || updated.severity.isBlank()
                                        )
                                    )
                                }
                            },
                            label = { Text(sev) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = when (sev) {
                                    "Urgent" -> OpsCrimsonSurface
                                    "Minor" -> OpsAmberDeep
                                    else -> OpsEmeraldDeep
                                },
                                selectedLabelColor = when (sev) {
                                    "Urgent" -> OpsCrimsonText
                                    "Minor" -> OpsAmber
                                    else -> OpsEmerald
                                }
                            )
                        )
                    }
                    if (canEdit) {
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove item", tint = OpsCrimson)
                        }
                    }
                }
            }

            if (draft.photoPath.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(OpsObsidian)
                ) {
                    AsyncImage(
                        model = File(draft.photoPath),
                        contentDescription = "Inspection item $index photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            OutlinedTextField(
                value = draft.area,
                onValueChange = { next ->
                    if (canEdit) {
                        val updated = draft.copy(area = OpsSuggestionEngine.toUpperCaps(next))
                        onUpdate(updated.copy(needsReview = updated.area.isBlank() || updated.finding.isBlank() || updated.severity.isBlank()))
                    }
                },
                readOnly = !canEdit,
                label = { Text("Area / Zone (required)") },
                isError = draft.area.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.finding,
                onValueChange = { next ->
                    if (canEdit) {
                        val updated = draft.copy(finding = OpsSuggestionEngine.toUpperCaps(next))
                        onUpdate(updated.copy(needsReview = updated.area.isBlank() || updated.finding.isBlank() || updated.severity.isBlank()))
                    }
                },
                readOnly = !canEdit,
                label = { Text("Inspection Finding (required)") },
                isError = draft.finding.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.actionRequired,
                onValueChange = { if (canEdit) onUpdate(draft.copy(actionRequired = OpsSuggestionEngine.toUpperCaps(it))) },
                readOnly = !canEdit,
                label = { Text("Action Required") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
