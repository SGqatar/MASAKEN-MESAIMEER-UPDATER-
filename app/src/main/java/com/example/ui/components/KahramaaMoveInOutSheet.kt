package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.ui.KahramaaMeterAiUiState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KahramaaMoveInOutSheet(
    kahramaaAccounts: List<KahramaaAccountEntity>,
    kahramaaReadings: List<KahramaaReadingEntity>,
    allKeys: List<KeyRegisterEntity>,
    operatorLabel: String,
    aiState: KahramaaMeterAiUiState,
    hasCustomDocxLogos: Boolean,
    isBusy: Boolean,
    onCreateCameraTempFile: (isElectric: Boolean) -> Pair<Uri, File>,
    onCopyCameraTempPhoto: suspend (tempFile: File, isElectric: Boolean) -> String?,
    onImportGalleryPhoto: suspend (uri: Uri, isElectric: Boolean) -> String?,
    onScanMetersWithAi: (electricPath: String?, waterPath: String?, unitCode: String) -> Unit,
    onResetAiState: () -> Unit,
    onImportDocxTemplate: (Uri) -> Unit,
    onResetDocxTemplate: () -> Unit,
    onGenerateAndSave: (
        unitCode: String,
        movementType: String,
        readingDateIso: String,
        parentMeterNo: String,
        electricMeterNo: String,
        electricReadingKwh: String,
        waterMeterNo: String,
        waterReadingM3: String,
        representativeName: String,
        electricPhotoPath: String,
        waterPhotoPath: String,
        overwriteMasterMeters: Boolean,
        openGmailComposer: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var movementType by remember { mutableStateOf(KahramaaMovementType.MOVE_OUT) }
    var unitCode by remember { mutableStateOf("M-") }
    var readingDateIso by remember { mutableStateOf(OpsDateTime.todayIso()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var focusedField by remember { mutableStateOf<String?>("UNIT") }

    var parentMeterNo by remember { mutableStateOf("") }
    var electricMeterNo by remember { mutableStateOf("") }
    var electricReadingKwh by remember { mutableStateOf("") }
    var waterMeterNo by remember { mutableStateOf("") }
    var waterReadingM3 by remember { mutableStateOf("") }
    var representativeName by remember(operatorLabel) {
        mutableStateOf(
            if (operatorLabel.isNotBlank()) OpsSuggestionEngine.formatIssuedByWithMrCaps(operatorLabel)
            else "MR. "
        )
    }

    var electricPhotoPath by remember { mutableStateOf<String?>(null) }
    var waterPhotoPath by remember { mutableStateOf<String?>(null) }
    var isImportingElectric by remember { mutableStateOf(false) }
    var isImportingWater by remember { mutableStateOf(false) }
    var overwriteMasterMeters by remember { mutableStateOf(false) }
    var autoScanOnPhotoAdded by remember { mutableStateOf(true) }
    var cameraPermissionMessage by remember { mutableStateOf<String?>(null) }
    var pendingCameraSlotIsElectric by remember { mutableStateOf<Boolean?>(null) }
    var pendingCameraTempFile by remember { mutableStateOf<File?>(null) }

    val parsedParts = remember(unitCode) { SiteUnitCatalog.parseKahramaaUnitParts(unitCode) }
    val matchingMaster = remember(parsedParts.canonicalUnitKey, kahramaaAccounts) {
        if (parsedParts.canonicalUnitKey.isBlank()) null
        else kahramaaAccounts.firstOrNull {
            SiteUnitCatalog.canonicalUnitKey(it.unitCode).equals(parsedParts.canonicalUnitKey, ignoreCase = true)
        }
    }

    // Auto-fill blank meter serials when a known unit matches master DB.
    LaunchedEffect(matchingMaster?.unitCode) {
        matchingMaster?.let { master ->
            if (parentMeterNo.isBlank() && master.kahramaaNumber.isNotBlank()) {
                parentMeterNo = master.kahramaaNumber.uppercase(Locale.US)
            }
            if (electricMeterNo.isBlank() && master.electricityMeterNumber.isNotBlank()) {
                electricMeterNo = master.electricityMeterNumber.uppercase(Locale.US)
            }
            if (waterMeterNo.isBlank() && master.waterMeterNumber.isNotBlank()) {
                waterMeterNo = master.waterMeterNumber.uppercase(Locale.US)
            }
        }
    }

    // Auto-apply AI extraction results when ready.
    LaunchedEffect(aiState) {
        if (aiState is KahramaaMeterAiUiState.Extracted) {
            val res = aiState.result
            if (res.electricMeterNo.isNotBlank()) electricMeterNo = res.electricMeterNo.uppercase(Locale.US)
            if (res.electricReadingKwh.isNotBlank()) electricReadingKwh = res.electricReadingKwh.uppercase(Locale.US)
            if (res.waterMeterNo.isNotBlank()) waterMeterNo = res.waterMeterNo.uppercase(Locale.US)
            if (res.waterReadingM3.isNotBlank()) waterReadingM3 = res.waterReadingM3.uppercase(Locale.US)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val isElec = pendingCameraSlotIsElectric ?: true
        val tmpFile = pendingCameraTempFile
        pendingCameraTempFile = null
        if (success && tmpFile != null) {
            scope.launch {
                if (isElec) isImportingElectric = true else isImportingWater = true
                try {
                    val saved = onCopyCameraTempPhoto(tmpFile, isElec)
                    if (saved != null) {
                        cameraPermissionMessage = null
                        val updatedElec = if (isElec) saved else electricPhotoPath
                        val updatedWater = if (isElec) waterPhotoPath else saved
                        if (isElec) electricPhotoPath = saved else waterPhotoPath = saved
                        if (autoScanOnPhotoAdded && aiState !is KahramaaMeterAiUiState.Scanning) {
                            onScanMetersWithAi(updatedElec, updatedWater, parsedParts.canonicalUnitKey)
                        }
                    } else {
                        cameraPermissionMessage = "Could not save captured camera photo."
                    }
                } finally {
                    if (isElec) isImportingElectric = false else isImportingWater = false
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val isElec = pendingCameraSlotIsElectric ?: true
        if (granted) {
            cameraPermissionMessage = null
            val (uri, file) = onCreateCameraTempFile(isElec)
            pendingCameraTempFile = file
            runCatching { takePictureLauncher.launch(uri) }.onFailure {
                pendingCameraTempFile = null
                cameraPermissionMessage = "No camera app available. Use Gallery or Drive / Files below."
            }
        } else {
            cameraPermissionMessage = "Camera permission denied. You can still pick meter photos from Gallery or Google Drive."
        }
    }

    fun launchCameraCapture(isElectric: Boolean) {
        pendingCameraSlotIsElectric = isElectric
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            cameraPermissionMessage = null
            val (uri, file) = onCreateCameraTempFile(isElectric)
            pendingCameraTempFile = file
            runCatching { takePictureLauncher.launch(uri) }.onFailure {
                pendingCameraTempFile = null
                cameraPermissionMessage = "No camera app available. Use Gallery or Drive / Files below."
            }
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun importPickedMeterUri(uri: Uri, isElectric: Boolean) {
        scope.launch {
            if (isElectric) isImportingElectric = true else isImportingWater = true
            try {
                val saved = onImportGalleryPhoto(uri, isElectric)
                if (saved != null) {
                    cameraPermissionMessage = null
                    val updatedElec = if (isElectric) saved else electricPhotoPath
                    val updatedWater = if (isElectric) waterPhotoPath else saved
                    if (isElectric) electricPhotoPath = saved else waterPhotoPath = saved
                    if (autoScanOnPhotoAdded && aiState !is KahramaaMeterAiUiState.Scanning) {
                        onScanMetersWithAi(updatedElec, updatedWater, parsedParts.canonicalUnitKey)
                    }
                } else {
                    cameraPermissionMessage = "Could not import the selected image. Make sure it is a valid photo and available online if picked from Google Drive."
                }
            } finally {
                if (isElectric) isImportingElectric = false else isImportingWater = false
            }
        }
    }

    val electricGalleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { importPickedMeterUri(it, isElectric = true) }
    }

    val waterGalleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { importPickedMeterUri(it, isElectric = false) }
    }

    val electricDrivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { importPickedMeterUri(it, isElectric = true) }
    }

    val waterDrivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { importPickedMeterUri(it, isElectric = false) }
    }

    fun launchDriveOrFilesPicker(isElectric: Boolean) {
        val imageMimeTypes = arrayOf("image/*", "image/jpeg", "image/png", "image/webp", "image/heic")
        runCatching {
            if (isElectric) electricDrivePicker.launch(imageMimeTypes)
            else waterDrivePicker.launch(imageMimeTypes)
        }.onFailure {
            cameraPermissionMessage = "Could not open Google Drive / Files picker on this device."
        }
    }

    val docxTemplatePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(onImportDocxTemplate)
    }

    val unitSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        focusedField,
        unitCode,
        kahramaaAccounts,
        kahramaaReadings,
        allKeys
    ) {
        value = if (focusedField == "UNIT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestKahramaaUnits(unitCode, kahramaaAccounts, kahramaaReadings, allKeys)
            }
        } else emptyList()
    }
    val elecMeterSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        focusedField,
        electricMeterNo,
        unitCode,
        kahramaaAccounts,
        kahramaaReadings
    ) {
        value = if (focusedField == "ELEC") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestKahramaaMeters(electricMeterNo, unitCode, true, kahramaaAccounts, kahramaaReadings)
            }
        } else emptyList()
    }
    val waterMeterSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        focusedField,
        waterMeterNo,
        unitCode,
        kahramaaAccounts,
        kahramaaReadings
    ) {
        value = if (focusedField == "WATER") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestKahramaaMeters(waterMeterNo, unitCode, false, kahramaaAccounts, kahramaaReadings)
            }
        } else emptyList()
    }
    val repSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        focusedField,
        representativeName,
        kahramaaReadings,
        allKeys,
        operatorLabel
    ) {
        value = if (focusedField == "REP") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestKahramaaRepresentatives(representativeName, kahramaaReadings, allKeys, operatorLabel)
            }
        } else emptyList()
    }

    val hasMasterMismatch = remember(matchingMaster, electricMeterNo, waterMeterNo) {
        if (matchingMaster == null) false
        else {
            val mElec = matchingMaster.electricityMeterNumber.trim().uppercase(Locale.US)
            val mWater = matchingMaster.waterMeterNumber.trim().uppercase(Locale.US)
            val eDiff = mElec.isNotBlank() && electricMeterNo.isNotBlank() && !mElec.equals(electricMeterNo.trim(), true)
            val wDiff = mWater.isNotBlank() && waterMeterNo.isNotBlank() && !mWater.equals(waterMeterNo.trim(), true)
            eDiff || wDiff
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onResetAiState()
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kahramaa Move-In / Out Form",
                        style = MaterialTheme.typography.headlineSmall,
                        color = OpsWhite
                    )
                    Text(
                        text = "WSF-MM-PMD-KMA • Rev 02 • 2-Page PDF + Gmail",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpsSteel
                    )
                }
                OpsStatusPill(
                    label = KahramaaMovementType.displayLabel(movementType).uppercase(Locale.US),
                    containerColor = if (movementType == KahramaaMovementType.MOVE_IN) OpsEmeraldDeep else OpsAmberDeep,
                    contentColor = if (movementType == KahramaaMovementType.MOVE_IN) OpsEmerald else OpsAmber
                )
            }

            // Move Out / Move In Toggle
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = movementType == KahramaaMovementType.MOVE_OUT,
                    onClick = { movementType = KahramaaMovementType.MOVE_OUT },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = OpsAmberDeep,
                        activeContentColor = OpsAmber,
                        inactiveContainerColor = OpsConsole,
                        inactiveContentColor = OpsSteel
                    ),
                    modifier = Modifier.testTag("kahramaa_toggle_move_out")
                ) {
                    Text("Move Out", fontWeight = FontWeight.Bold)
                }
                SegmentedButton(
                    selected = movementType == KahramaaMovementType.MOVE_IN,
                    onClick = { movementType = KahramaaMovementType.MOVE_IN },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = OpsEmeraldDeep,
                        activeContentColor = OpsEmerald,
                        inactiveContainerColor = OpsConsole,
                        inactiveContentColor = OpsSteel
                    ),
                    modifier = Modifier.testTag("kahramaa_toggle_move_in")
                ) {
                    Text("Move In", fontWeight = FontWeight.Bold)
                }
            }

            // Flat / Unit Code + Parsed Cluster/Building/Apt Pill + Master DB Badge
            OutlinedTextField(
                value = unitCode,
                onValueChange = { unitCode = OpsSuggestionEngine.toUpperCaps(it) },
                label = { Text("Flat / Unit Code (e.g. M-D20-11)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focusedField = "UNIT" }
                    .testTag("kahramaa_unit_input")
            )
            if (focusedField == "UNIT") {
                OpsSuggestionBar(
                    suggestions = unitSuggestions,
                    label = "Suggested Units",
                    onSelect = { unitCode = it },
                    testTagPrefix = "km_unit_sug"
                )
            }

            if (parsedParts.canonicalUnitKey.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OpsStatusPill(
                        label = "Cluster ${parsedParts.clusterArea.ifBlank { "-" }}",
                        containerColor = OpsConsole,
                        contentColor = OpsWhite
                    )
                    OpsStatusPill(
                        label = "Bldg ${parsedParts.buildingNo.ifBlank { "-" }}",
                        containerColor = OpsConsole,
                        contentColor = OpsWhite
                    )
                    OpsStatusPill(
                        label = "Apt ${parsedParts.apartmentNo.ifBlank { "-" }}",
                        containerColor = OpsConsole,
                        contentColor = OpsWhite
                    )
                    OpsStatusPill(
                        label = parsedParts.page2UnitLabel.ifBlank { "MM-" },
                        containerColor = OpsCyanDeep,
                        contentColor = OpsCyan
                    )
                    OpsStatusPill(
                        label = if (matchingMaster != null) "Master DB Linked" else "New Unit Entry",
                        containerColor = if (matchingMaster != null) OpsEmeraldDeep else OpsAmberDeep,
                        contentColor = if (matchingMaster != null) OpsEmerald else OpsAmber
                    )
                }
            }

            // Ordinal Form Date + Date Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = OpsDateTime.formatKahramaaOrdinalDate(readingDateIso),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Form Date (Ordinal)") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kahramaa_date_display")
                )
                SpringOutlinedButton(
                    onClick = { showDatePicker = true },
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("kahramaa_pick_date_button")
                ) {
                    Icon(Icons.Filled.CalendarToday, contentDescription = "Pick Date", tint = OpsCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Change Date", color = OpsCyan)
                }
            }

            // Meter Photos & AI Scan Card
            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Meter Photos (Page 2 + AI Scan)", style = MaterialTheme.typography.titleSmall, color = OpsWhite)
                            Text(
                                "Capture via Camera, Gallery, or Google Drive / Files",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsSteel
                            )
                        }
                        OpsStatusPill(
                            label = "${listOfNotNull(electricPhotoPath, waterPhotoPath).size}/2 PHOTOS",
                            containerColor = OpsCyanDeep,
                            contentColor = OpsCyan
                        )
                    }

                    cameraPermissionMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MeterPhotoCaptureSlot(
                            title = "Electric (KWH)",
                            accent = OpsAmber,
                            photoPath = electricPhotoPath,
                            isImporting = isImportingElectric,
                            cameraTag = "km_elec_camera_btn",
                            galleryTag = "km_elec_gallery_btn",
                            driveTag = "km_elec_drive_btn",
                            onCamera = { launchCameraCapture(true) },
                            onGallery = {
                                runCatching {
                                    electricGalleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }.onFailure { launchDriveOrFilesPicker(true) }
                            },
                            onDriveOrFiles = { launchDriveOrFilesPicker(true) },
                            modifier = Modifier.weight(1f)
                        )
                        MeterPhotoCaptureSlot(
                            title = "Water (m³)",
                            accent = OpsCyan,
                            photoPath = waterPhotoPath,
                            isImporting = isImportingWater,
                            cameraTag = "km_water_camera_btn",
                            galleryTag = "km_water_gallery_btn",
                            driveTag = "km_water_drive_btn",
                            onCamera = { launchCameraCapture(false) },
                            onGallery = {
                                runCatching {
                                    waterGalleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }.onFailure { launchDriveOrFilesPicker(false) }
                            },
                            onDriveOrFiles = { launchDriveOrFilesPicker(false) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    FilterChip(
                        selected = autoScanOnPhotoAdded,
                        onClick = { autoScanOnPhotoAdded = !autoScanOnPhotoAdded },
                        label = { Text("Auto-Read Meter When Photo Added") },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsObsidian,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsEmeraldDeep,
                            selectedLabelColor = OpsEmerald
                        ),
                        modifier = Modifier.testTag("km_auto_scan_chip")
                    )

                    SpringButton(
                        onClick = { onScanMetersWithAi(electricPhotoPath, waterPhotoPath, parsedParts.canonicalUnitKey) },
                        enabled = (electricPhotoPath != null || waterPhotoPath != null) && aiState !is KahramaaMeterAiUiState.Scanning,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("km_scan_ai_button")
                    ) {
                        if (aiState is KahramaaMeterAiUiState.Scanning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsObsidian, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Reading Meters with Gemini AI...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Read Meters with AI", fontWeight = FontWeight.Bold)
                        }
                    }

                    when (aiState) {
                        is KahramaaMeterAiUiState.Extracted -> {
                            val note = aiState.result.confidenceNote.ifBlank {
                                "Extracted Meter Numbers & Readings into fields below. Verify before sending."
                            }
                            Text(note, style = MaterialTheme.typography.labelSmall, color = OpsEmerald)
                        }
                        is KahramaaMeterAiUiState.Error -> {
                            Text(aiState.message, style = MaterialTheme.typography.labelSmall, color = OpsCrimsonText)
                        }
                        else -> Unit
                    }
                }
            }

            // Master Meter Mismatch Warning Banner (No Silent Overwrite)
            if (hasMasterMismatch) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsAmberDeep),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Meter serial differs from Master Kahramaa DB (${matchingMaster?.electricityMeterNumber.orEmpty()} / ${matchingMaster?.waterMeterNumber.orEmpty()})",
                            style = MaterialTheme.typography.labelMedium,
                            color = OpsAmber
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = overwriteMasterMeters,
                                onCheckedChange = { overwriteMasterMeters = it },
                                colors = CheckboxDefaults.colors(checkedColor = OpsAmber, checkmarkColor = OpsObsidian)
                            )
                            Text(
                                text = "Update Master DB serials with new form meter numbers",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsWhite
                            )
                        }
                    }
                }
            }

            // Electric & Water Inputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = electricMeterNo,
                    onValueChange = { electricMeterNo = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Electric Meter No.") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = OpsTabularFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) focusedField = "ELEC" }
                        .testTag("km_electric_meter_input")
                )
                OutlinedTextField(
                    value = electricReadingKwh,
                    onValueChange = { electricReadingKwh = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Electric (KWH)") },
                    placeholder = { Text("00086091") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = OpsTabularFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) focusedField = null }
                        .testTag("km_electric_reading_input")
                )
            }
            if (focusedField == "ELEC") {
                OpsSuggestionBar(
                    suggestions = elecMeterSuggestions,
                    label = "Known Electric Meters",
                    onSelect = { electricMeterNo = it },
                    testTagPrefix = "km_elec_sug"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = waterMeterNo,
                    onValueChange = { waterMeterNo = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Water Meter No.") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = OpsTabularFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) focusedField = "WATER" }
                        .testTag("km_water_meter_input")
                )
                OutlinedTextField(
                    value = waterReadingM3,
                    onValueChange = { waterReadingM3 = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Water (m³)") },
                    placeholder = { Text("00547.737") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = OpsTabularFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) focusedField = null }
                        .testTag("km_water_reading_input")
                )
            }
            if (focusedField == "WATER") {
                OpsSuggestionBar(
                    suggestions = waterMeterSuggestions,
                    label = "Known Water Meters",
                    onSelect = { waterMeterNo = it },
                    testTagPrefix = "km_water_sug"
                )
            }

            OutlinedTextField(
                value = parentMeterNo,
                onValueChange = { parentMeterNo = OpsSuggestionEngine.toUpperCaps(it) },
                label = { Text("Parent Meter / Kahramaa Account No. (Optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focusedField = null }
                    .testTag("km_parent_meter_input")
            )

            OutlinedTextField(
                value = representativeName,
                onValueChange = { next ->
                    representativeName = OpsSuggestionEngine.onIssuedByInputChange(representativeName, next)
                },
                label = { Text("Property Management Representative (MR. ...)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focusedField = "REP" }
                    .testTag("km_representative_input")
            )
            if (focusedField == "REP") {
                OpsSuggestionBar(
                    suggestions = repSuggestions,
                    label = "Representative Suggestions (MR.)",
                    onSelect = { representativeName = it },
                    testTagPrefix = "km_rep_sug"
                )
            }

            // DOCX Header Branding Row
            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                border = BorderStroke(1.dp, OpsBorder),
                shape = MaterialTheme.shapes.small
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (hasCustomDocxLogos) "DOCX Template Logos Active" else "Bundled Masaken & Waseef Header",
                            style = MaterialTheme.typography.labelMedium,
                            color = OpsWhite
                        )
                        Text(
                            text = "Optionally import logos from your WSF .docx file",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsSteel
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                docxTemplatePicker.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            modifier = Modifier.testTag("km_import_docx_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .docx", color = OpsCyan)
                        }
                        if (hasCustomDocxLogos) {
                            IconButton(
                                onClick = onResetDocxTemplate,
                                modifier = Modifier.testTag("km_reset_docx_button")
                            ) {
                                Icon(Icons.Filled.RestartAlt, contentDescription = "Reset default logos", tint = OpsAmber)
                            }
                        }
                    }
                }
            }

            // Primary Action Buttons
            val canGenerate = parsedParts.canonicalUnitKey.isNotBlank() && !isBusy
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpringOutlinedButton(
                    onClick = {
                        onGenerateAndSave(
                            unitCode,
                            movementType,
                            readingDateIso,
                            parentMeterNo,
                            electricMeterNo,
                            electricReadingKwh,
                            waterMeterNo,
                            waterReadingM3,
                            representativeName,
                            electricPhotoPath.orEmpty(),
                            waterPhotoPath.orEmpty(),
                            overwriteMasterMeters,
                            false
                        )
                    },
                    enabled = canGenerate,
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("km_save_open_pdf_button")
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save & PDF", color = OpsCyan, maxLines = 1)
                }

                SpringButton(
                    onClick = {
                        onGenerateAndSave(
                            unitCode,
                            movementType,
                            readingDateIso,
                            parentMeterNo,
                            electricMeterNo,
                            electricReadingKwh,
                            waterMeterNo,
                            waterReadingM3,
                            representativeName,
                            electricPhotoPath.orEmpty(),
                            waterPhotoPath.orEmpty(),
                            overwriteMasterMeters,
                            true
                        )
                    },
                    enabled = canGenerate,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                    modifier = Modifier
                        .weight(1.3f)
                        .minimumInteractiveComponentSize()
                        .testTag("km_save_send_gmail_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save & Send via Gmail", fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = OpsDateTime.parseIsoToDate(readingDateIso)?.time ?: OpsDateTime.nowMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            readingDateIso = OpsDateTime.todayIso(millis)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Apply", color = OpsCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun MeterPhotoCaptureSlot(
    title: String,
    accent: androidx.compose.ui.graphics.Color,
    photoPath: String?,
    isImporting: Boolean,
    cameraTag: String,
    galleryTag: String,
    driveTag: String,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onDriveOrFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsObsidian),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OpsConsole),
                contentAlignment = Alignment.Center
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = accent,
                        strokeWidth = 2.dp
                    )
                } else if (!photoPath.isNullOrBlank() && File(photoPath).exists()) {
                    AsyncImage(
                        model = File(photoPath),
                        contentDescription = "$title photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("No photo", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SpringOutlinedButton(
                    onClick = onCamera,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(cameraTag)
                ) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = "Camera", tint = accent, modifier = Modifier.size(16.dp))
                }
                SpringOutlinedButton(
                    onClick = onGallery,
                    border = BorderStroke(1.dp, OpsBorder),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag(galleryTag)
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = "Gallery", tint = OpsWhite, modifier = Modifier.size(16.dp))
                }
            }
            SpringOutlinedButton(
                onClick = onDriveOrFiles,
                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.55f)),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag(driveTag)
            ) {
                Icon(
                    Icons.Filled.CloudUpload,
                    contentDescription = "Google Drive or Files",
                    tint = OpsCyan,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "Drive / Files",
                    color = OpsCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
