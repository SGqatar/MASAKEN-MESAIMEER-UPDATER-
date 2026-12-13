package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.OpsDateTime
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.IngestTarget
import com.example.ui.RealTimeIngestUiState
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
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
import com.example.ui.theme.OpsWhite
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RealTimeIngestSheet(
    initialTarget: IngestTarget,
    ingestState: RealTimeIngestUiState,
    lastPreImportSnapshotPath: String? = null,
    onPreviewFile: (Uri, IngestTarget) -> Unit,
    onOverrideSheetTarget: (String, IngestTarget?) -> Unit = { _, _ -> },
    onSavePickedPhoto: suspend (Uri) -> String?,
    onExtractFromPhoto: (String, IngestTarget, String) -> Unit,
    onCreateOfflineDraft: (String, IngestTarget, String?) -> Unit,
    onCommitBundle: (ImportedWorkbookBundle, String) -> Unit,
    onRollbackLastImport: () -> Unit = {},
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var selectedTarget by remember(initialTarget) { mutableStateOf(initialTarget) }
    var inputMode by remember { mutableIntStateOf(0) } // 0 = XLSX / CSV File, 1 = Photo / Note
    var photoPath by remember { mutableStateOf<String?>(null) }
    var noteHint by remember { mutableStateOf("") }
    var confirmRollback by remember { mutableStateOf(false) }

    var isImportingPhoto by remember { mutableStateOf(false) }
    var photoImportError by remember { mutableStateOf<String?>(null) }
    var autoExtractAfterPhotoPick by remember { mutableStateOf(true) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { onPreviewFile(it, selectedTarget) }
    }

    fun handlePickedPhotoUri(uri: Uri) {
        scope.launch {
            isImportingPhoto = true
            photoImportError = null
            try {
                val saved = onSavePickedPhoto(uri)
                if (saved != null) {
                    photoPath = saved
                    if (autoExtractAfterPhotoPick && ingestState !is RealTimeIngestUiState.Processing) {
                        onExtractFromPhoto(saved, selectedTarget, noteHint)
                    }
                } else {
                    photoImportError = "Could not import the selected image. Choose a valid local image or make the Drive file available offline."
                }
            } finally {
                isImportingPhoto = false
            }
        }
    }

    val drivePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { handlePickedPhotoUri(it) }
    }

    fun launchDriveOrFilesPhotoPicker() {
        val mimes = arrayOf("image/*", "image/jpeg", "image/png", "image/webp", "image/heic")
        runCatching {
            drivePhotoPicker.launch(mimes)
        }.onFailure {
            photoImportError = "Could not open Google Drive / Files photo picker."
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { handlePickedPhotoUri(it) }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onReset()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Live Add / Update Hub",
                style = MaterialTheme.typography.headlineSmall,
                color = OpsWhite
            )
            Text(
                text = "Add new rows or update existing records in real time from .xlsx, .csv, .json, or a photo. An automatic snapshot is created before applying.",
                style = MaterialTheme.typography.bodySmall,
                color = OpsSteel
            )
            if (!lastPreImportSnapshotPath.isNullOrBlank()) {
                SpringOutlinedButton(
                    onClick = { confirmRollback = true },
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("ingest_rollback_button")
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rollback Last Import Snapshot", color = OpsAmber)
                }
            }

            // Target Workbook Selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IngestTarget.entries.forEach { target ->
                    FilterChip(
                        selected = selectedTarget == target,
                        onClick = {
                            selectedTarget = target
                            onReset()
                        },
                        label = { Text(target.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        ),
                        modifier = Modifier.testTag("ingest_target_${target.name.lowercase()}")
                    )
                }
            }

            // Source Mode Toggle (XLSX/CSV vs Photo)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = inputMode == 0,
                    onClick = { inputMode = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = OpsAmberDeep,
                        activeContentColor = OpsAmber,
                        inactiveContainerColor = OpsConsole,
                        inactiveContentColor = OpsSteel
                    ),
                    modifier = Modifier.testTag("ingest_mode_file")
                ) {
                    Text("XLSX / CSV File")
                }
                SegmentedButton(
                    selected = inputMode == 1,
                    onClick = { inputMode = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = OpsAmberDeep,
                        activeContentColor = OpsAmber,
                        inactiveContainerColor = OpsConsole,
                        inactiveContentColor = OpsSteel
                    ),
                    modifier = Modifier.testTag("ingest_mode_photo")
                ) {
                    Text("Photo / Note")
                }
            }

            val reducedMotion = LocalReducedMotion.current
            AnimatedContent(
                targetState = inputMode,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    }
                },
                label = "ingestModeAnim"
            ) { mode ->
                if (mode == 0) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsBorder),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.TableChart, contentDescription = null, tint = OpsCyan)
                                Text(
                                    text = "Select Excel (.xlsx), CSV (.csv), or JSON",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OpsWhite
                                )
                            }
                            Text(
                                text = "Single-sheet or multi-sheet .xlsx workbooks automatically detect and route Key Register, Office Spare Keys, Kahramaa Utility Meters, PM Visitors, Maintenance Log, Work Orders, and Padel & Football sheets without overwriting unrelated logs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                            SpringButton(
                                onClick = {
                                    filePicker.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "application/vnd.ms-excel",
                                            "application/octet-stream",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "application/json",
                                            "*/*"
                                        )
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("pick_xlsx_csv_button")
                            ) {
                                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                val targetPrefix = if (selectedTarget == IngestTarget.AUTO) "" else "${selectedTarget.label} "
                                Text("Choose ${targetPrefix}.xlsx / .csv File", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsBorder),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpringOutlinedButton(
                                onClick = {
                                    photoImportError = null
                                    runCatching {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }.onFailure {
                                        launchDriveOrFilesPhotoPicker()
                                    }
                                },
                                enabled = !isImportingPhoto,
                                border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("pick_universal_photo_button")
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (photoPath == null) "Pick Register Photo" else "Change Photo", color = OpsAmber)
                            }
                            SpringOutlinedButton(
                                onClick = {
                                    photoImportError = null
                                    launchDriveOrFilesPhotoPicker()
                                },
                                enabled = !isImportingPhoto,
                                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("pick_universal_drive_photo_button")
                            ) {
                                Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Drive / Files", color = OpsCyan)
                            }
                        }

                        FilterChip(
                            selected = autoExtractAfterPhotoPick,
                            onClick = { autoExtractAfterPhotoPick = !autoExtractAfterPhotoPick },
                            label = { Text("Auto-Detect Reading on Upload") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsObsidian,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsEmeraldDeep,
                                selectedLabelColor = OpsEmerald
                            ),
                            modifier = Modifier.testTag("ingest_auto_extract_chip")
                        )

                        if (isImportingPhoto) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsAmber, strokeWidth = 2.dp)
                                Text("Importing photo & detecting reading...", style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                            }
                        }

                        photoImportError?.let { errText ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                                border = BorderStroke(1.dp, OpsCrimson),
                                modifier = Modifier.testTag("ingest_photo_import_error")
                            ) {
                                Text(
                                    text = errText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsCrimsonText,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        photoPath?.let { path ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OpsObsidian)
                            ) {
                                AsyncImage(
                                    model = File(path),
                                    contentDescription = "Selected operations photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        OutlinedTextField(
                            value = noteHint,
                            onValueChange = { noteHint = it },
                            label = { Text("Note / WhatsApp snippet (optional or offline)") },
                            placeholder = { Text("e.g. SI 1644 returned ${OpsDateTime.todayDisplay()} 17:10 or Padel 19:00-20:30 Resident") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ingest_note_input")
                        )

                        if (selectedTarget == IngestTarget.AUTO) {
                            Text(
                                text = "Auto-Detect photo extraction uses Gemini AI to identify Key Register, Visitors, Maintenance, Work Orders, Sports, Spare Keys, or Kahramaa automatically. For offline Parse Note, choose a register above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCyan
                            )
                        } else if (selectedTarget == IngestTarget.WORK_ORDERS) {
                            Text(
                                text = "Pick a Work Order sheet/form photo for Extract Photo, or type e.g. \"WO-1045 M-D20-11 Key duplication signed Shajith\" and tap Parse Note.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCyan
                            )
                        } else if (selectedTarget == IngestTarget.SPARE_KEYS) {
                            Text(
                                text = "Pick a spare-key inventory photo for Extract Photo, type e.g. \"M-A04-16 = 2\" and tap Parse Note, or switch to XLSX / CSV File.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCyan
                            )
                        } else if (selectedTarget == IngestTarget.KAHRAMAA) {
                            Text(
                                text = "Type e.g. \"M-A04-16 KM:10293847 E:E-5521 W:W-9910\", pick a meter sheet photo, or upload .xlsx.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCyan
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (photoPath != null) {
                                SpringButton(
                                    onClick = { onExtractFromPhoto(photoPath!!, selectedTarget, noteHint) },
                                    enabled = ingestState !is RealTimeIngestUiState.Processing,
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("extract_universal_photo_button")
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (selectedTarget == IngestTarget.AUTO) "Smart Extract Photo" else "Extract Photo",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            SpringOutlinedButton(
                                onClick = { onCreateOfflineDraft(noteHint, selectedTarget, photoPath) },
                                enabled = selectedTarget != IngestTarget.AUTO && noteHint.isNotBlank() && ingestState !is RealTimeIngestUiState.Processing,
                                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("draft_offline_note_button")
                            ) {
                                Text("Parse Note", color = OpsCyan)
                            }
                        }
                    }
                }
                }
            }

            when (ingestState) {
                RealTimeIngestUiState.Idle -> Unit
                RealTimeIngestUiState.Processing -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = OpsCyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (inputMode == 0) "Gemini AI inspecting sheets & columns..." else "Parsing records for live update...",
                            color = OpsWhite
                        )
                    }
                }
                is RealTimeIngestUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                        border = BorderStroke(1.dp, OpsCrimson)
                    ) {
                        Text(
                            text = ingestState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsCrimsonText,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                is RealTimeIngestUiState.PreviewReady -> {
                    val p = ingestState.preview
                    var reviewConfirmed by remember(p) { mutableStateOf(false) }
                    var highlightVisibleLimit by remember(p) { mutableIntStateOf(8) }
                    var diffVisibleLimit by remember(p) { mutableIntStateOf(8) }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsEmeraldDeep.copy(alpha = 0.7f)),
                        border = BorderStroke(1.dp, if (p.needsReviewCount > 0) OpsAmber.copy(alpha = 0.7f) else OpsEmerald.copy(alpha = 0.6f)),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = OpsEmerald)
                                Text(
                                    text = "Diff Preview: ${p.sourceLabel}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OpsWhite
                                )
                            }
                            val detectedCategories = remember(p) {
                                buildList {
                                    if (p.bundle.keys.isNotEmpty()) add("Key Register (${p.bundle.keys.size})")
                                    if (p.bundle.spareKeys.isNotEmpty()) add("Office Spare Keys (${p.bundle.spareKeys.size})")
                                    if (p.bundle.kahramaaAccounts.isNotEmpty()) add("Kahramaa (${p.bundle.kahramaaAccounts.size})")
                                    if (p.bundle.visitors.isNotEmpty()) add("PM Visitors (${p.bundle.visitors.size})")
                                    if (p.bundle.maintenance.isNotEmpty()) add("Maintenance Log (${p.bundle.maintenance.size})")
                                    if (p.bundle.workOrders.isNotEmpty()) add("Work Orders (${p.bundle.workOrders.size})")
                                    if (p.bundle.sports.isNotEmpty()) add("Padel & Football (${p.bundle.sports.size})")
                                }
                            }
                            if (detectedCategories.isNotEmpty()) {
                                Text(
                                    text = "Detected Categories (${detectedCategories.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsCyan
                                )
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detected_categories_row"),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    detectedCategories.forEach { catLabel ->
                                        OpsStatusPill(
                                            label = catLabel,
                                            containerColor = OpsCyanDeep,
                                            contentColor = OpsCyan
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OpsStatusPill(
                                    label = "+${p.totalNewCount} New",
                                    containerColor = OpsEmeraldDeep,
                                    contentColor = OpsEmerald
                                )
                                OpsStatusPill(
                                    label = "~${p.totalChangedCount} Changed",
                                    containerColor = OpsCyanDeep,
                                    contentColor = OpsCyan
                                )
                                OpsStatusPill(
                                    label = "=${p.totalUnchangedCount} Unchanged",
                                    containerColor = OpsConsole,
                                    contentColor = OpsSteel
                                )
                            }
                            if (p.bundle.keys.isNotEmpty()) {
                                Text(
                                    text = "• Key Register: ${p.newKeysCount} new, ${p.updatedKeysCount} update(s), ${p.unchangedKeysCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.spareKeysUpsertCount > 0 || p.unchangedSpareKeysCount > 0) {
                                Text(
                                    text = "• Office Spare Keys: ${p.newSpareKeysCount} new, ${p.changedSpareKeysCount} updated, ${p.unchangedSpareKeysCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.kahramaaUpsertCount > 0 || p.unchangedKahramaaCount > 0) {
                                Text(
                                    text = "• Kahramaa: ${p.newKahramaaCount} new, ${p.changedKahramaaCount} updated, ${p.unchangedKahramaaCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.visitorsUpsertCount > 0 || p.unchangedVisitorsCount > 0) {
                                Text(
                                    "• PM Visitors: ${p.newVisitorsCount} new, ${p.changedVisitorsCount} updated, ${p.unchangedVisitorsCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.maintenanceUpsertCount > 0 || p.unchangedMaintenanceCount > 0) {
                                Text(
                                    "• Maintenance Log: ${p.newMaintenanceCount} new, ${p.changedMaintenanceCount} updated, ${p.unchangedMaintenanceCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.workOrdersUpsertCount > 0 || p.unchangedWorkOrdersCount > 0) {
                                Text(
                                    "• Work Orders: ${p.newWorkOrdersCount} new, ${p.changedWorkOrdersCount} updated, ${p.unchangedWorkOrdersCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.sportsUpsertCount > 0 || p.unchangedSportsCount > 0) {
                                Text(
                                    "• Padel & Football: ${p.newSportsCount} new, ${p.changedSportsCount} updated, ${p.unchangedSportsCount} unchanged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (p.bundle.skippedTestRecords > 0) {
                                Text("• Filtered ${p.bundle.skippedTestRecords} deleted test entry(ies)", style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                            }
                            if (p.bundle.aiStatusNotice.isNotBlank() || p.bundle.aiInsights.isNotEmpty()) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(
                                        1.dp,
                                        if (p.bundle.aiAnalysisUsed) OpsCyan.copy(alpha = 0.55f) else OpsAmber.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier.testTag("ai_workbook_analysis_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = if (p.bundle.aiAnalysisUsed) OpsCyan else OpsAmber,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "Workbook Intelligence",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = OpsWhite
                                                )
                                            }
                                            OpsStatusPill(
                                                label = if (p.bundle.aiAnalysisUsed) "GEMINI AI" else "LOCAL RULES",
                                                containerColor = if (p.bundle.aiAnalysisUsed) OpsCyanDeep else OpsAmberDeep,
                                                contentColor = if (p.bundle.aiAnalysisUsed) OpsCyan else OpsAmber
                                            )
                                        }
                                        if (p.bundle.aiStatusNotice.isNotBlank()) {
                                            Text(
                                                text = p.bundle.aiStatusNotice,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (p.bundle.aiAnalysisUsed) OpsCyan else OpsAmber
                                            )
                                        }
                                        p.bundle.aiInsights.take(6).forEach { insight ->
                                            Text(
                                                text = "• $insight",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OpsSteel
                                            )
                                        }
                                    }
                                }
                            }
                            if (p.correspondenceInsights.isNotEmpty()) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.55f)),
                                    modifier = Modifier.testTag("cross_app_correspondence_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Cross-App Data Match & Intelligence",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OpsEmerald
                                        )
                                        p.correspondenceInsights.take(8).forEach { note ->
                                            Text(
                                                text = "• $note",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OpsWhite
                                            )
                                        }
                                    }
                                }
                            }
                            if (p.bundle.sheetSummaries.isNotEmpty()) {
                                Text(
                                    text = "Sheet Routing (tap any sheet to reassign or skip)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsCyan
                                )
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sheet_routing_override_row"),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    p.bundle.sheetSummaries.forEach { summary ->
                                        var menuExpanded by remember(summary.sheetPath) { mutableStateOf(false) }
                                        Box {
                                            Surface(
                                                onClick = { menuExpanded = true },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (summary.detectedTarget == IngestTarget.AUTO) OpsConsole else OpsCyanDeep,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (summary.detectedTarget == IngestTarget.AUTO) OpsBorder else OpsCyan.copy(alpha = 0.65f)
                                                ),
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Text(
                                                    text = "${summary.sheetName}: ${if (summary.detectedTarget == IngestTarget.AUTO) "Skipped" else "${summary.detectedTarget.label} (${summary.parsedRowsCount})"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OpsWhite,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = menuExpanded,
                                                onDismissRequest = { menuExpanded = false }
                                            ) {
                                                IngestTarget.entries.filter { it != IngestTarget.AUTO }.forEach { opt ->
                                                    DropdownMenuItem(
                                                        text = { Text("Map to ${opt.label}") },
                                                        onClick = {
                                                            menuExpanded = false
                                                            onOverrideSheetTarget(summary.sheetPath, opt)
                                                        }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("Reset to Auto-Detect") },
                                                    onClick = {
                                                        menuExpanded = false
                                                        onOverrideSheetTarget(summary.sheetPath, IngestTarget.AUTO)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Skip This Sheet") },
                                                    onClick = {
                                                        menuExpanded = false
                                                        onOverrideSheetTarget(summary.sheetPath, null)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (p.bundle.sheetDiagnostics.size > 1 || p.bundle.sheetDiagnostics.any { it.contains("SKIPPED") }) {
                                Text(
                                    text = "Sheets: ${p.bundle.sheetDiagnostics.joinToString(" • ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsSteel
                                )
                            }
                            if (p.diffEntries.isNotEmpty()) {
                                var diffKindFilter by remember(p) { mutableStateOf("ALL") }
                                val filteredDiffs = remember(p, diffKindFilter) {
                                    when (diffKindFilter) {
                                        "NEW" -> p.diffEntries.filter { it.kind == "NEW" }
                                        "CHANGED" -> p.diffEntries.filter { it.kind != "NEW" }
                                        else -> p.diffEntries
                                    }
                                }
                                val visibleDiffs = remember(filteredDiffs, diffVisibleLimit) {
                                    filteredDiffs.take(diffVisibleLimit)
                                }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                    border = BorderStroke(1.dp, OpsBorder)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Changes to Apply (${filteredDiffs.size})",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = OpsCyan
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                listOf("ALL" to "All", "NEW" to "New", "CHANGED" to "Changed").forEach { (k, lbl) ->
                                                    FilterChip(
                                                        selected = diffKindFilter == k,
                                                        onClick = {
                                                            diffKindFilter = k
                                                            diffVisibleLimit = 8
                                                        },
                                                        label = { Text(lbl) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            containerColor = OpsSlate,
                                                            labelColor = OpsSteel,
                                                            selectedContainerColor = OpsCyanDeep,
                                                            selectedLabelColor = OpsCyan
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                        visibleDiffs.forEach { d ->
                                            Text(
                                                text = "[${d.kind}] ${d.label}: ${d.detail}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (d.kind == "NEW") OpsEmerald else OpsWhite
                                            )
                                        }
                                        if (filteredDiffs.size > 8) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (diffVisibleLimit < filteredDiffs.size) {
                                                    TextButton(onClick = { diffVisibleLimit += 25 }) {
                                                        val remaining = filteredDiffs.size - diffVisibleLimit
                                                        Text(
                                                            text = if (remaining > 25) "+25 more ($remaining left)" else "Show remaining ($remaining)",
                                                            color = OpsCyan
                                                        )
                                                    }
                                                }
                                                if (diffVisibleLimit > 8) {
                                                    TextButton(onClick = { diffVisibleLimit = 8 }) {
                                                        Text("Show top 8", color = OpsSteel)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (p.needsReviewCount > 0) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpsAmberDeep),
                                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "NEEDS REVIEW (${p.needsReviewCount} record(s) have missing/unverified fields)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OpsAmber
                                        )
                                        val itemsToShow = remember(p.reviewHighlights, highlightVisibleLimit) {
                                            p.reviewHighlights.take(highlightVisibleLimit)
                                        }
                                        itemsToShow.forEach { hl ->
                                            Text("• $hl", style = MaterialTheme.typography.bodySmall, color = OpsWhite)
                                        }
                                        if (p.reviewHighlights.size > 8) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (highlightVisibleLimit < p.reviewHighlights.size) {
                                                    TextButton(onClick = { highlightVisibleLimit += 25 }) {
                                                        val remaining = p.reviewHighlights.size - highlightVisibleLimit
                                                        Text(
                                                            text = if (remaining > 25) "+25 more ($remaining left)" else "Show remaining ($remaining)",
                                                            color = OpsCyan
                                                        )
                                                    }
                                                }
                                                if (highlightVisibleLimit > 8) {
                                                    TextButton(onClick = { highlightVisibleLimit = 8 }) {
                                                        Text("Show top 8", color = OpsSteel)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Checkbox(
                                        checked = reviewConfirmed,
                                        onCheckedChange = { reviewConfirmed = it },
                                        colors = CheckboxDefaults.colors(checkedColor = OpsAmber, checkmarkColor = OpsObsidian)
                                    )
                                    Text(
                                        text = "I reviewed flagged/missing fields and want to save them marked for review.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsWhite
                                    )
                                }
                            }

                            SpringButton(
                                onClick = {
                                    onCommitBundle(p.bundle, p.sourceLabel)
                                    onDismiss()
                                },
                                enabled = p.needsReviewCount == 0 || reviewConfirmed,
                                colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("commit_realtime_update_button")
                            ) {
                                Text("Snapshot & Apply Update (${p.totalRows} row${if (p.totalRows == 1) "" else "s"})", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (confirmRollback) {
        AlertDialog(
            onDismissRequest = { confirmRollback = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Rollback Last Import?") },
            text = { Text("Restore the pre-import safety snapshot taken right before your last import?") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmRollback = false
                        onRollbackLastImport()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian)
                ) {
                    Text("Rollback", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRollback = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}
