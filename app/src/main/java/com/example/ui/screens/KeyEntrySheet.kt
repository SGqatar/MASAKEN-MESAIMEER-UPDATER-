package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.extractKeyCountFromCardType
import com.example.data.db.normalizeSpareUnitCode
import com.example.ui.components.OpsCalendarDatePickerDialog
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionBar
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.TenantDossierAggregator
import com.example.ui.components.springPressScale
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsConsoleElevated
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun KeyEditBottomSheet(
    initial: KeyRegisterEntity,
    allKeys: List<KeyRegisterEntity>,
    spareKeys: List<SpareKeyInventoryEntity>,
    kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
    operatorLabel: String = "",
    canEdit: Boolean = true,
    onRevealPii: (String, String, String) -> Unit = { _, _, _ -> },
    onRetrySync: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (KeyRegisterEntity, Int, String) -> Unit,
    onDelete: (() -> Unit)? = null,
    workOrders: List<WorkOrderEntity> = emptyList(),
    onOpenWorkOrderDialog: ((WorkOrderEntity) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isExistingRow = remember(initial.si, allKeys) { allKeys.any { it.si == initial.si } }
    var sheetMode by remember(initial.si, canEdit, isExistingRow) {
        mutableStateOf(if (!canEdit || isExistingRow) KeySheetMode.SUMMARY else KeySheetMode.EDIT)
    }

    var showDeleteConfirm by remember(initial.si) { mutableStateOf(false) }
    var focusedField by remember(initial.si) { mutableStateOf<String?>("FLAT") }
    var flat by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.flatUnitLocation)) }
    var keyType by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.keyCardType)) }
    var purpose by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.purpose)) }
    var workOrderNumber by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.workOrderNumber)) }
    var issuedBy by remember(initial.si) {
        mutableStateOf(OpsSuggestionEngine.formatIssuedByWithMrCaps(initial.issuedBy.ifBlank { operatorLabel }))
    }
    var issuedTo by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.issuedTo)) }
    val initialExtractedTCode = remember(initial.si) {
        TenantDossierAggregator.extractTCodes(initial.qidOrNote, initial.issuedTo, initial.remarks).firstOrNull().orEmpty()
    }
    var tCode by remember(initial.si) { mutableStateOf(initialExtractedTCode) }
    var qid by remember(initial.si) {
        val rawQid = OpsSuggestionEngine.toUpperCaps(initial.qidOrNote)
        val stripped = if (initialExtractedTCode.isBlank()) rawQid else {
            rawQid.replace(Regex("(?i)\\b${Regex.escape(initialExtractedTCode)}\\b"), "")
                .replace(Regex("\\s*[•|/]+\\s*$"), "")
                .replace(Regex("^\\s*[•|/]+\\s*"), "")
                .replace(Regex("\\s*[•|/]{2,}\\s*"), " • ")
                .trim()
        }
        mutableStateOf(stripped)
    }
    var dateOut by remember(initial.si) { mutableStateOf(OpsDateTime.formatForDisplay(initial.dateOut)) }
    var timeOut by remember(initial.si) { mutableStateOf(OpsDateTime.formatTimeAmPm(initial.timeOut)) }
    var dateIn by remember(initial.si) { mutableStateOf(OpsDateTime.formatForDisplay(initial.dateIn)) }
    var timeIn by remember(initial.si) { mutableStateOf(OpsDateTime.formatTimeAmPm(initial.timeIn)) }
    var showDateOutPicker by remember(initial.si) { mutableStateOf(false) }
    var showDateInPicker by remember(initial.si) { mutableStateOf(false) }
    val returnedBy = remember(initial.si) { OpsSuggestionEngine.toUpperCaps(initial.returnedBy) }
    var remarks by remember(initial.si) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.remarks)) }
    var status by remember(initial.si) { mutableStateOf(initial.status) }

    val suggestionsEnabled = sheetMode == KeySheetMode.EDIT && canEdit
    val unitSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        flat,
        allKeys,
        spareKeys,
        kahramaaAccounts
    ) {
        value = if (suggestionsEnabled && focusedField == "FLAT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestUnits(flat, allKeys, spareKeys, kahramaaAccounts, workOrders = workOrders)
            }
        } else emptyList()
    }
    val keyTypeSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        keyType,
        allKeys
    ) {
        value = if (suggestionsEnabled && focusedField == "KEY_TYPE") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestKeyTypes(keyType, allKeys)
            }
        } else emptyList()
    }
    val purposeSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        purpose,
        allKeys
    ) {
        value = if (suggestionsEnabled && focusedField == "PURPOSE") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestPurposes(purpose, allKeys)
            }
        } else emptyList()
    }
    val woSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        workOrderNumber,
        flat,
        workOrders
    ) {
        value = if (suggestionsEnabled && focusedField == "WO") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestWorkOrderNumbers(
                    query = workOrderNumber,
                    flatUnit = flat,
                    workOrders = workOrders
                )
            }
        } else emptyList()
    }
    val issuedBySuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        issuedBy,
        allKeys,
        operatorLabel
    ) {
        value = if (suggestionsEnabled && focusedField == "ISSUED_BY") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestIssuedBy(issuedBy, allKeys, operatorLabel)
            }
        } else emptyList()
    }
    val issuedToSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        issuedTo,
        allKeys,
        kahramaaAccounts,
        workOrders
    ) {
        value = if (suggestionsEnabled && focusedField == "ISSUED_TO") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestIssuedTo(issuedTo, allKeys, kahramaaAccounts, workOrders = workOrders)
            }
        } else emptyList()
    }
    val qidSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        qid,
        issuedTo,
        flat,
        allKeys,
        kahramaaAccounts,
        workOrders
    ) {
        value = if (suggestionsEnabled && focusedField == "QID") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestQidOrNote(
                    query = qid,
                    issuedTo = issuedTo,
                    flatUnit = flat,
                    allKeys = allKeys,
                    kahramaaAccounts = kahramaaAccounts,
                    workOrders = workOrders
                )
            }
        } else emptyList()
    }
    val tCodeSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        tCode,
        flat,
        allKeys
    ) {
        value = if (suggestionsEnabled && focusedField == "TCODE") {
            withContext(Dispatchers.Default) {
                val flatNorm = normalizeSpareUnitCode(flat)
                val qNorm = tCode.trim().uppercase()
                val sameFlatCodes = allKeys
                    .filter { flatNorm.isNotBlank() && normalizeSpareUnitCode(it.flatUnitLocation) == flatNorm }
                    .flatMap { TenantDossierAggregator.extractTCodes(it.qidOrNote, it.issuedTo, it.remarks) }
                val allCodes = allKeys
                    .flatMap { TenantDossierAggregator.extractTCodes(it.qidOrNote, it.issuedTo, it.remarks) }
                (sameFlatCodes + allCodes)
                    .distinct()
                    .filter { qNorm.isBlank() || it.contains(qNorm) }
                    .take(6)
            }
        } else emptyList()
    }
    val remarksSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        suggestionsEnabled,
        focusedField,
        remarks,
        allKeys
    ) {
        value = if (suggestionsEnabled && focusedField == "REMARKS") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestRemarks(remarks, allKeys)
            }
        } else emptyList()
    }

    val fieldPolicy = remember(status, purpose, initial.status) {
        KeyWorkflowRules.buildFieldPolicy(status = status, purpose = purpose, initialStatus = initial.status)
    }

    val isMoveOutStatus = status.equals(KeyStatus.MOVE_OUT, ignoreCase = true)
    val isReturnedStatus = status.equals(KeyStatus.RETURNED, ignoreCase = true)
    val isSettledReturnStatus = isReturnedStatus || isMoveOutStatus
    val isMoveOutPurpose = KeyWorkflowRules.matchingQuickPurpose(purpose) == KeyQuickPurpose.MOVE_OUT
    val isMoveOutFlow = isMoveOutStatus || isMoveOutPurpose
    val isMoveIn = !isMoveOutFlow && (
        KeyStatus.isMoveInPurpose(purpose) ||
            status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
            status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
        )
    val isReturnTransition = isSettledReturnStatus &&
        !initial.status.equals(KeyStatus.RETURNED, ignoreCase = true) &&
        !initial.status.equals(KeyStatus.MOVE_OUT, ignoreCase = true)
    val showSpareCard = isMoveIn || isMoveOutFlow || isReturnedStatus

    val wasAlreadyMoveIn = remember(initial, isExistingRow) {
        isExistingRow && (
            KeyStatus.isMoveInPurpose(initial.purpose) ||
                initial.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                initial.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
            )
    }
    val wasAlreadyReturned = remember(initial, isExistingRow) {
        isExistingRow && (
            initial.status.equals(KeyStatus.RETURNED, ignoreCase = true) ||
                initial.status.equals(KeyStatus.MOVE_OUT, ignoreCase = true)
            )
    }

    var applySpareUpdate by remember(initial) { mutableStateOf(false) }
    var userToggledSpare by remember(initial) { mutableStateOf(false) }
    LaunchedEffect(isMoveIn, isMoveOutFlow, isReturnTransition) {
        if (!userToggledSpare) {
            applySpareUpdate = (isMoveIn && !wasAlreadyMoveIn) ||
                ((isMoveOutFlow || isReturnTransition) && !wasAlreadyReturned)
        }
    }

    var spareCountText by remember(initial) {
        mutableStateOf(extractKeyCountFromCardType(initial.keyCardType).toString())
    }
    var userEditedSpareCount by remember(initial) { mutableStateOf(false) }
    LaunchedEffect(keyType) {
        if (!userEditedSpareCount) {
            spareCountText = extractKeyCountFromCardType(keyType).toString()
        }
    }

    val normalizedFlat = normalizeSpareUnitCode(flat)
    val currentOfficeStock = remember(spareKeys, normalizedFlat) {
        spareKeys.firstOrNull { it.unitCode == normalizedFlat }?.officeKeyCount ?: 0
    }
    val parsedSpareCount = spareCountText.trim().toIntOrNull()
    val spareCountValid = !showSpareCard || !applySpareUpdate || (parsedSpareCount != null && parsedSpareCount in 0..99)
    val spareMovementType = when {
        !showSpareCard || !applySpareUpdate -> ""
        isMoveIn -> SpareKeyMovementType.MOVE_IN
        else -> SpareKeyMovementType.MOVE_OUT
    }
    val spareDelta = when {
        !showSpareCard || !applySpareUpdate -> 0
        isMoveIn -> -(parsedSpareCount ?: 0)
        else -> +(parsedSpareCount ?: 0)
    }
    val projectedOfficeStock = maxOf(0, currentOfficeStock + spareDelta)

    val parsedDateOut = remember(dateOut) { OpsDateTime.parseFormDateToIso(dateOut) }
    val parsedDateIn = remember(dateIn) { OpsDateTime.parseFormDateToIso(dateIn) }
    val dateOutValid = dateOut.isNotBlank() && parsedDateOut.isIso && !parsedDateOut.needsReview
    val dateInValid = dateIn.isBlank() || (parsedDateIn.isIso && !parsedDateIn.needsReview)
    val timeOutValid = timeOut.isBlank() || timeOut.trim().length <= 20
    val timeInValid = timeIn.isBlank() || (timeIn.trim().length <= 20 && OpsDateTime.isValidTime24h(timeIn))
    val statusKnown = KeyStatus.isKnownStatus(status)
    val lengthsValid = flat.trim().length <= 40 &&
        keyType.trim().length <= 40 &&
        purpose.trim().length <= 120 &&
        workOrderNumber.trim().length <= 40 &&
        issuedBy.trim().length <= 80 &&
        issuedTo.trim().length <= 80 &&
        qid.trim().length <= 80 &&
        tCode.trim().length <= 24 &&
        returnedBy.trim().length <= 80 &&
        remarks.trim().length <= 240

    val missingRequired = fieldPolicy.missingRequiredItems(
        flat = flat,
        issuedTo = issuedTo,
        dateOutValid = dateOutValid,
        dateIn = dateIn,
        dateInValid = dateInValid,
        timeIn = timeIn,
        timeInValid = timeInValid,
        returnedBy = returnedBy,
        statusKnown = statusKnown,
        tCode = tCode
    )
    val recommendedTips = fieldPolicy.recommendedItems(keyType = keyType, purpose = purpose, qid = qid)

    val canSave = canEdit &&
        missingRequired.isEmpty() &&
        timeOutValid &&
        spareCountValid &&
        lengthsValid

    if (sheetMode == KeySheetMode.EDIT && isExistingRow) {
        BackHandler {
            sheetMode = KeySheetMode.SUMMARY
        }
    }

    val reducedMotion = LocalReducedMotion.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            AnimatedContent(
                targetState = sheetMode,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        fadeIn() togetherWith fadeOut()
                    }
                },
                label = "keySheetMode"
            ) { mode ->
                if (mode == KeySheetMode.SUMMARY) {
                    KeyEntrySummaryView(
                        entry = initial,
                        spareKeys = spareKeys,
                        canEdit = canEdit,
                        onRevealPii = onRevealPii,
                        onRetrySync = onRetrySync,
                        onQuickReturn = {
                            status = KeyStatus.RETURNED
                            if (dateIn.isBlank()) dateIn = OpsDateTime.todayDisplay()
                            if (timeIn.isBlank()) timeIn = OpsDateTime.nowTimeAmPm()
                            focusedField = null
                            sheetMode = KeySheetMode.EDIT
                        },
                        onEditDetails = {
                            sheetMode = KeySheetMode.EDIT
                        },
                        onRequestDelete = if (canEdit && onDelete != null) {
                            { showDeleteConfirm = true }
                        } else null,
                        onDismiss = onDismiss,
                        workOrders = workOrders,
                        onOpenWorkOrderDialog = onOpenWorkOrderDialog
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Edit Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isExistingRow) "Edit Key • SI ${initial.si}" else "Issue Key • SI ${initial.si}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = OpsWhite
                                )
                                Text(
                                    text = fieldPolicy.modeBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsCyan
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isExistingRow) {
                                    TextButton(
                                        onClick = { sheetMode = KeySheetMode.SUMMARY },
                                        modifier = Modifier.testTag("key_edit_back_to_summary_button")
                                    ) {
                                        Text("Summary", color = OpsCyan)
                                    }
                                }
                                if (canEdit && onDelete != null) {
                                    IconButton(
                                        onClick = { showDeleteConfirm = true },
                                        modifier = Modifier.testTag("delete_key_button_${initial.si}")
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete key entry", tint = OpsCrimson)
                                    }
                                }
                            }
                        }

                        if (!statusKnown) {
                            Text(
                                text = "Current status \"$status\" needs review. Select one of the 4 statuses below before saving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsAmber
                            )
                        }

                        val applySelectedStatus: (String) -> Unit = { nextStatus ->
                            status = nextStatus
                            when (nextStatus) {
                                KeyStatus.RETURNED -> {
                                    if (dateIn.isBlank()) dateIn = OpsDateTime.todayDisplay()
                                    if (timeIn.isBlank()) timeIn = OpsDateTime.nowTimeAmPm()
                                }
                                KeyStatus.MOVE_OUT -> {
                                    if (dateIn.isBlank()) dateIn = OpsDateTime.todayDisplay()
                                    if (timeIn.isBlank()) timeIn = OpsDateTime.nowTimeAmPm()
                                    if (purpose.isBlank() || KeyWorkflowRules.matchingQuickPurpose(purpose) == KeyQuickPurpose.MOVE_IN) {
                                        purpose = KeyQuickPurpose.MOVE_OUT.purposeValue
                                    }
                                }
                                KeyStatus.ISSUED_TO_TENANT -> {
                                    if (purpose.isBlank() || KeyWorkflowRules.matchingQuickPurpose(purpose) == KeyQuickPurpose.MOVE_OUT) {
                                        purpose = KeyQuickPurpose.MOVE_IN.purposeValue
                                    }
                                }
                            }
                        }

                        // 2x2 Fully Visible Top Status Grid
                        KeyStatusGrid2x2(
                            selectedStatus = status,
                            canEdit = canEdit,
                            onSelectStatus = applySelectedStatus
                        )

                        // Contextual Reminder Strip
                        StatusReminderStrip(status = status, isMoveIn = isMoveIn)

                        // Quick Purpose Selector Bar
                        QuickPurposeBar(
                            currentPurpose = purpose,
                            currentStatus = status,
                            onSelectPurpose = { qp ->
                                purpose = qp.purposeValue
                            },
                            onNudgeStatus = applySelectedStatus
                        )

                        // Guidance Banner for Active Mode
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.35f)),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = fieldPolicy.modeGuidance,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }

                        // Flat / Unit (Required)
                        OutlinedTextField(
                            value = flat,
                            onValueChange = { flat = OpsSuggestionEngine.toUpperCaps(it) },
                            label = { Text("Flat / Unit / Location * (max 40)") },
                            isError = flat.trim().length > 40,
                            colors = highlightedBorderColors(highlight = flat.trim().isEmpty(), accent = OpsAmber),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedField = "FLAT" }
                                .testTag("key_flat_input")
                        )
                        if (focusedField == "FLAT") {
                            OpsSuggestionBar(
                                suggestions = unitSuggestions,
                                label = "Unit / Flat Suggestions",
                                onSelect = { flat = it },
                                testTagPrefix = "flat_suggestion"
                            )
                        }

                        // Key / Card Type
                        OutlinedTextField(
                            value = keyType,
                            onValueChange = { keyType = OpsSuggestionEngine.toUpperCaps(it) },
                            label = { Text(fieldPolicy.keyTypeLabel) },
                            placeholder = { Text("e.g. 1 ORIGINAL KEY or 2 KEYS + 1 CARD") },
                            isError = keyType.trim().length > 40,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedField = "KEY_TYPE" }
                                .testTag("key_type_input")
                        )
                        if (focusedField == "KEY_TYPE") {
                            OpsSuggestionBar(
                                suggestions = keyTypeSuggestions,
                                label = "Key / Card Suggestions",
                                onSelect = { keyType = it },
                                testTagPrefix = "key_type_suggestion"
                            )
                        }

                        // Custom Purpose input (synced with Quick Purpose chips)
                        OutlinedTextField(
                            value = purpose,
                            onValueChange = { purpose = OpsSuggestionEngine.toUpperCaps(it) },
                            label = { Text("Purpose (max 120)") },
                            placeholder = { Text("VIEWING, MOVE-IN, MAINTENANCE, MOVE-OUT, REFURBISHMENT...") },
                            isError = purpose.trim().length > 120,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedField = "PURPOSE" }
                                .testTag("key_purpose_input")
                        )
                        if (focusedField == "PURPOSE") {
                            OpsSuggestionBar(
                                suggestions = purposeSuggestions,
                                label = "Purpose Suggestions",
                                onSelect = { purpose = it },
                                testTagPrefix = "purpose_suggestion"
                            )
                        }

                        // Linked Work Order Number (WO#) + Tenant Sign Gate Check
                        OutlinedTextField(
                            value = workOrderNumber,
                            onValueChange = { workOrderNumber = OpsSuggestionEngine.toUpperCaps(it) },
                            label = { Text("Work Order No. (WO#, optional, max 40)") },
                            placeholder = { Text("e.g. WO-1042") },
                            isError = workOrderNumber.trim().length > 40,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedField = "WO" }
                                .testTag("key_wo_input")
                        )
                        if (focusedField == "WO") {
                            OpsSuggestionBar(
                                suggestions = woSuggestions,
                                label = "Work Order # Suggestions",
                                onSelect = { picked ->
                                    workOrderNumber = picked
                                    val woMatch = workOrders.firstOrNull {
                                        WorkOrderNumberNormalizer.matches(it.workOrderNumber, picked)
                                    }
                                    if (woMatch != null) {
                                        if (flat.isBlank() && woMatch.flatUnitLocation.isNotBlank()) {
                                            flat = OpsSuggestionEngine.toUpperCaps(woMatch.flatUnitLocation)
                                        }
                                        if (issuedTo.isBlank() && woMatch.tenantName.isNotBlank()) {
                                            issuedTo = OpsSuggestionEngine.toUpperCaps(woMatch.tenantName)
                                        }
                                        if (qid.isBlank() && woMatch.qidNumber.isNotBlank()) {
                                            qid = OpsSuggestionEngine.toUpperCaps(woMatch.qidNumber)
                                        }
                                    }
                                },
                                testTagPrefix = "key_wo_suggestion"
                            )
                        }
                        val matchedWo = remember(workOrderNumber, workOrders) {
                            val norm = WorkOrderNumberNormalizer.normalize(workOrderNumber)
                            if (norm.isBlank()) null
                            else workOrders.firstOrNull { WorkOrderNumberNormalizer.matches(it.workOrderNumber, norm) }
                        }
                        if (matchedWo != null && !matchedWo.tenantSigned) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsAmberDeep),
                                border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.6f)),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("key_wo_unsigned_warning")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WarningAmber,
                                        contentDescription = null,
                                        tint = OpsAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Awaiting Tenant Sign on ${matchedWo.workOrderNumber} (${matchedWo.pmRepName.ifBlank { "PM" }} signed: ${if (matchedWo.pmSigned) "Yes" else "No"}). Tenant must sign before duplicating keys or releasing access.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsAmber,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        } else if (matchedWo != null && matchedWo.tenantSigned) {
                            OpsStatusPill(
                                label = "WO Verified: Tenant Signed (${matchedWo.lifecycleStage.label})",
                                containerColor = OpsEmeraldDeep,
                                contentColor = OpsEmerald
                            )
                        }

                        // Key Issued By
                        OutlinedTextField(
                            value = issuedBy,
                            onValueChange = { issuedBy = OpsSuggestionEngine.onIssuedByInputChange(issuedBy, it) },
                            label = { Text(fieldPolicy.issuedByLabel) },
                            placeholder = { Text("MR. CHARLES") },
                            isError = issuedBy.trim().length > 80,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        focusedField = "ISSUED_BY"
                                        if (issuedBy.isBlank()) issuedBy = "MR. "
                                    }
                                }
                                .testTag("key_issued_by_input")
                        )
                        if (focusedField == "ISSUED_BY") {
                            OpsSuggestionBar(
                                suggestions = issuedBySuggestions,
                                label = "Issued By Suggestions (CAPS)",
                                onSelect = { issuedBy = OpsSuggestionEngine.formatIssuedByWithMrCaps(it) },
                                testTagPrefix = "issued_by_suggestion"
                            )
                        }

                        // Context-Tailored Recipient & ID / Note
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = issuedTo,
                                onValueChange = { issuedTo = OpsSuggestionEngine.toUpperCaps(it) },
                                label = { Text(fieldPolicy.issuedToLabel) },
                                placeholder = { Text(fieldPolicy.issuedToPlaceholder) },
                                isError = issuedTo.trim().length > 80,
                                colors = highlightedBorderColors(highlight = issuedTo.trim().isEmpty(), accent = OpsAmber),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { if (it.isFocused) focusedField = "ISSUED_TO" }
                                    .testTag("key_issued_to_input")
                            )
                            OutlinedTextField(
                                value = qid,
                                onValueChange = { qid = OpsSuggestionEngine.toUpperCaps(it) },
                                label = { Text(fieldPolicy.qidLabel) },
                                placeholder = { Text(fieldPolicy.qidPlaceholder) },
                                isError = qid.trim().length > 80,
                                colors = highlightedBorderColors(
                                    highlight = fieldPolicy.highlightQidForPurpose && qid.trim().isEmpty(),
                                    accent = OpsCyan
                                ),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { if (it.isFocused) focusedField = "QID" }
                                    .testTag("key_qid_input")
                            )
                        }
                        if (fieldPolicy.highlightQidForPurpose && qid.trim().isEmpty()) {
                            fieldPolicy.qidNeededTag?.let { badge ->
                                OpsStatusPill(
                                    label = "NEEDED: ${badge.uppercase()}",
                                    containerColor = OpsCyanDeep,
                                    contentColor = OpsCyan,
                                    modifier = Modifier.testTag("key_qid_needed_badge")
                                )
                            }
                        }

                        if (fieldPolicy.showTCodeField) {
                            OutlinedTextField(
                                value = tCode,
                                onValueChange = { next ->
                                    tCode = OpsSuggestionEngine.toUpperCaps(next).replace(" ", "")
                                },
                                label = {
                                    Text(
                                        if (fieldPolicy.requireTCode) "Tenant T-Code * (e.g. T-0066123)"
                                        else "Tenant T-Code (e.g. T-0066123)"
                                    )
                                },
                                placeholder = { Text("T-0066123") },
                                isError = tCode.trim().length > 24,
                                colors = highlightedBorderColors(
                                    highlight = fieldPolicy.requireTCode && tCode.trim().isEmpty(),
                                    accent = OpsAmber
                                ),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { if (it.isFocused) focusedField = "TCODE" }
                                    .testTag("key_tcode_input")
                            )
                            if (focusedField == "TCODE") {
                                OpsSuggestionBar(
                                    suggestions = tCodeSuggestions,
                                    label = "Tenant T-Code Suggestions",
                                    onSelect = { tCode = it },
                                    testTagPrefix = "key_tcode_suggestion"
                                )
                            }
                        }

                        if (focusedField == "ISSUED_TO") {
                            OpsSuggestionBar(
                                suggestions = issuedToSuggestions,
                                label = "Person / T-Code Suggestions",
                                onSelect = { selected ->
                                    issuedTo = selected
                                    if (qid.isBlank()) {
                                        val guessed = OpsSuggestionEngine.suggestQidOrNote(
                                            query = "",
                                            issuedTo = selected,
                                            flatUnit = flat,
                                            allKeys = allKeys,
                                            kahramaaAccounts = kahramaaAccounts,
                                            limit = 1
                                        ).firstOrNull()
                                        if (!guessed.isNullOrBlank()) qid = guessed
                                    }
                                },
                                testTagPrefix = "issued_to_suggestion"
                            )
                        } else if (focusedField == "QID") {
                            OpsSuggestionBar(
                                suggestions = qidSuggestions,
                                label = "ID / QID / Number Guesses",
                                onSelect = { qid = it },
                                testTagPrefix = "qid_suggestion"
                            )
                        }

                        // Date Out & Time Out
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = dateOut,
                                onValueChange = { dateOut = it },
                                label = { Text("Date Out *", maxLines = 1) },
                                placeholder = { Text("dd/MM/yyyy") },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showDateOutPicker = true },
                                        modifier = Modifier.testTag("edit_date_out_picker_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CalendarToday,
                                            contentDescription = "Pick Date Out",
                                            tint = OpsCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                isError = dateOut.isNotBlank() && !dateOutValid,
                                singleLine = true,
                                modifier = Modifier.weight(1.25f)
                            )
                            OutlinedTextField(
                                value = timeOut,
                                onValueChange = { timeOut = it },
                                label = { Text("Time Out (AM/PM)", maxLines = 1) },
                                placeholder = { Text("02:30 PM") },
                                isError = !timeOutValid,
                                singleLine = true,
                                modifier = Modifier.weight(0.95f)
                            )
                        }

                        // Context-Aware Return Section (hidden during active checkout / tenant move-in!)
                        AnimatedVisibility(
                            visible = fieldPolicy.showReturnSection,
                            enter = if (reducedMotion) fadeIn(snap()) else fadeIn() + expandVertically(),
                            exit = if (reducedMotion) fadeOut(snap()) else fadeOut() + shrinkVertically()
                        ) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                                border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.55f)),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("key_return_section")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "RETURN & SETTLEMENT DETAILS",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OpsEmerald
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = OpsEmeraldDeep,
                                            border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.6f)),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    dateIn = OpsDateTime.todayDisplay()
                                                    timeIn = OpsDateTime.nowTimeAmPm()
                                                }
                                                .testTag("edit_fill_current_return_time")
                                        ) {
                                            Text(
                                                text = "Now",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsEmerald,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = dateIn,
                                            onValueChange = { dateIn = it },
                                            label = {
                                                Text(
                                                    if (fieldPolicy.requireReturnDetailsToSave) "Date In *" else "Date In",
                                                    maxLines = 1
                                                )
                                            },
                                            placeholder = { Text("dd/MM/yyyy") },
                                            trailingIcon = {
                                                IconButton(
                                                    onClick = { showDateInPicker = true },
                                                    modifier = Modifier.testTag("edit_date_in_picker_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.CalendarToday,
                                                        contentDescription = "Pick Date In",
                                                        tint = OpsCyan,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            },
                                            isError = dateIn.isNotBlank() && !dateInValid,
                                            colors = highlightedBorderColors(
                                                highlight = fieldPolicy.requireReturnDetailsToSave && dateIn.isBlank(),
                                                accent = OpsAmber
                                            ),
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1.25f)
                                                .testTag("key_date_in_input")
                                        )
                                        OutlinedTextField(
                                            value = timeIn,
                                            onValueChange = { timeIn = it },
                                            label = {
                                                Text(
                                                    if (fieldPolicy.requireReturnDetailsToSave) "Time In (AM/PM) *" else "Time In (AM/PM)",
                                                    maxLines = 1
                                                )
                                            },
                                            placeholder = { Text("05:30 PM") },
                                            isError = !timeInValid,
                                            colors = highlightedBorderColors(
                                                highlight = fieldPolicy.requireReturnDetailsToSave && timeIn.isBlank(),
                                                accent = OpsAmber
                                            ),
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(0.95f)
                                                .testTag("key_time_in_input")
                                        )
                                    }
                                }
                            }
                        }

                        // Remarks
                        OutlinedTextField(
                            value = remarks,
                            onValueChange = { remarks = OpsSuggestionEngine.toUpperCaps(it) },
                            label = { Text(fieldPolicy.remarksLabel) },
                            placeholder = { Text(fieldPolicy.remarksPlaceholder) },
                            isError = remarks.trim().length > 240,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) focusedField = "REMARKS" }
                                .testTag("key_remarks_input")
                        )
                        if (focusedField == "REMARKS") {
                            OpsSuggestionBar(
                                suggestions = remarksSuggestions,
                                label = "Remarks Suggestions",
                                onSelect = { remarks = it },
                                testTagPrefix = "remarks_suggestion"
                            )
                        }

                        // Office Spare Keys Card (Move-In / Move-Out / Returned)
                        if (showSpareCard) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                border = BorderStroke(
                                    1.dp,
                                    if (isMoveIn) OpsCyan.copy(alpha = 0.55f) else OpsEmerald.copy(alpha = 0.55f)
                                ),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.testTag("key_sheet_spare_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isMoveIn) "Office Spare Keys (Move-In)" else "Office Spare Keys (Move-Out / Return)",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = OpsWhite
                                            )
                                            Text(
                                                text = if (isMoveIn) {
                                                    "Deduct issued keys from office spare key stock."
                                                } else {
                                                    "Add returned keys back into office spare key stock."
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsSteel
                                            )
                                        }
                                        Switch(
                                            checked = applySpareUpdate,
                                            onCheckedChange = {
                                                userToggledSpare = true
                                                applySpareUpdate = it
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = OpsObsidian,
                                                checkedTrackColor = if (isMoveIn) OpsCyan else OpsEmerald
                                            ),
                                            modifier = Modifier.testTag("key_sheet_apply_spare_toggle")
                                        )
                                    }
                                    if (applySpareUpdate) {
                                        OutlinedTextField(
                                            value = spareCountText,
                                            onValueChange = { next ->
                                                if (next.length <= 2 && next.all { it.isDigit() }) {
                                                    userEditedSpareCount = true
                                                    spareCountText = next
                                                }
                                            },
                                            label = {
                                                Text(
                                                    if (isMoveIn) "Keys Issued to Tenant (subtracted)"
                                                    else "Keys Returned to Office (added)"
                                                )
                                            },
                                            isError = !spareCountValid,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("key_sheet_spare_count_input")
                                        )
                                        Text(
                                            text = "Office Stock (${normalizedFlat.ifBlank { "Unit" }}): $currentOfficeStock -> $projectedOfficeStock",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                            color = when {
                                                projectedOfficeStock <= 0 -> OpsCrimsonText
                                                projectedOfficeStock == 1 -> OpsAmber
                                                else -> OpsEmerald
                                            },
                                            modifier = Modifier.testTag("key_sheet_spare_preview")
                                        )
                                        if (isMoveIn && (parsedSpareCount ?: 0) > currentOfficeStock) {
                                            Text(
                                                text = "Note: exceeds recorded stock ($currentOfficeStock); office balance will floor at 0.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsAmber
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "Office stock (${normalizedFlat.ifBlank { "Unit" }}: $currentOfficeStock key(s)) will not be changed on this save.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OpsSteel
                                        )
                                    }
                                }
                            }
                        }

                        // Live Readiness Checklist Strip
                        ReadinessChecklistBanner(
                            missingRequired = missingRequired,
                            recommendedTips = recommendedTips,
                            spareCountValid = spareCountValid,
                            lengthsValid = lengthsValid
                        )

                        // Save / Cancel Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SpringOutlinedButton(
                                onClick = {
                                    if (isExistingRow) sheetMode = KeySheetMode.SUMMARY else onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isExistingRow) "Back" else "Cancel", color = OpsSteel)
                            }
                            SpringButton(
                                onClick = {
                                    val cleanIssuedBy = issuedBy.trim().let { raw ->
                                        if (raw.equals("MR.", ignoreCase = true) || raw.equals("MR", ignoreCase = true)) "" else raw
                                    }
                                    val formattedTCode = if (fieldPolicy.showTCodeField) {
                                        KeyWorkflowRules.normalizeTCodeInput(tCode)
                                    } else {
                                        ""
                                    }
                                    val cleanQid = qid.trim()
                                    val combinedQidOrNote = buildList {
                                        if (cleanQid.isNotBlank()) add(cleanQid)
                                        if (formattedTCode.isNotBlank() && !cleanQid.contains(formattedTCode, ignoreCase = true)) {
                                            add(formattedTCode)
                                        }
                                    }.joinToString(" • ").take(80)
                                    onSave(
                                        initial.copy(
                                            flatUnitLocation = flat.trim(),
                                            keyCardType = keyType.trim(),
                                            purpose = purpose.trim(),
                                            workOrderNumber = WorkOrderNumberNormalizer.normalize(workOrderNumber),
                                            issuedBy = cleanIssuedBy,
                                            issuedTo = issuedTo.trim(),
                                            qidOrNote = combinedQidOrNote,
                                            dateOut = parsedDateOut.value,
                                            timeOut = timeOut.trim(),
                                            dateIn = if (dateIn.isBlank()) "" else parsedDateIn.value,
                                            timeIn = timeIn.trim(),
                                            returnedBy = returnedBy.trim(),
                                            remarks = remarks.trim(),
                                            status = status,
                                            dateNeedsReview = false,
                                            needsReview = false
                                        ),
                                        spareDelta,
                                        spareMovementType
                                    )
                                },
                                enabled = canSave,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSettledReturnStatus) OpsEmerald else OpsCyan,
                                    contentColor = OpsObsidian
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_key_entry_button")
                            ) {
                                Text(
                                    text = when {
                                        isReturnedStatus -> "Save Return"
                                        isMoveOutStatus -> "Save Move-Out"
                                        else -> "Save Key Row"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Key Entry?") },
            text = { Text("Soft-delete SI ${initial.si} (${initial.flatUnitLocation})? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_key_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }

    if (showDateOutPicker) {
        OpsCalendarDatePickerDialog(
            currentDateInput = dateOut,
            titleText = "Select Date Out",
            onDismiss = { showDateOutPicker = false },
            onDateSelected = { selected -> dateOut = selected }
        )
    }

    if (showDateInPicker) {
        OpsCalendarDatePickerDialog(
            currentDateInput = dateIn,
            titleText = "Select Date In",
            onDismiss = { showDateInPicker = false },
            onDateSelected = { selected -> dateIn = selected }
        )
    }
}

@Composable
private fun KeyStatusGrid2x2(
    selectedStatus: String,
    canEdit: Boolean,
    onSelectStatus: (String) -> Unit
) {
    val options = KeyWorkflowRules.STATUS_GRID_OPTIONS
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("key_status_grid_2x2"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "KEY STATUS",
            style = MaterialTheme.typography.labelSmall,
            color = OpsSteel
        )
        listOf(options.take(2), options.drop(2)).forEach { rowPair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowPair.forEach { option ->
                    val isSelected = selectedStatus.equals(option.status, ignoreCase = true) ||
                        (option.status == KeyStatus.NOT_YET_RETURNED && selectedStatus.equals(KeyStatus.ISSUED, ignoreCase = true)) ||
                        (option.status == KeyStatus.ISSUED_TO_TENANT && selectedStatus.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true))
                    val isAlert = KeyStatus.isUnreturnedOrActive(option.status)
                    val isTenant = option.status == KeyStatus.ISSUED_TO_TENANT
                    val reducedMotion = LocalReducedMotion.current
                    val animSpec = if (reducedMotion) snap<Color>() else spring(stiffness = Spring.StiffnessMedium)

                    val targetContainer = when {
                        !isSelected -> OpsConsole
                        isAlert -> OpsCrimsonSurface
                        isTenant -> OpsCyanDeep
                        else -> OpsEmeraldDeep
                    }
                    val targetBorder = when {
                        !isSelected -> OpsBorder
                        isAlert -> OpsCrimsonBorder
                        isTenant -> OpsCyan
                        else -> OpsEmerald
                    }
                    val targetAccent = when {
                        !isSelected -> OpsSteel
                        isAlert -> OpsCrimsonText
                        isTenant -> OpsCyan
                        else -> OpsEmerald
                    }
                    val bgColor by animateColorAsState(targetContainer, animSpec, label = "statusBg")
                    val borderColor by animateColorAsState(targetBorder, animSpec, label = "statusBorder")
                    val accentColor by animateColorAsState(targetAccent, animSpec, label = "statusAccent")

                    val icon = when (option.status) {
                        KeyStatus.NOT_YET_RETURNED -> Icons.Filled.Alarm
                        KeyStatus.ISSUED_TO_TENANT -> Icons.Filled.HomeWork
                        KeyStatus.MOVE_OUT -> Icons.AutoMirrored.Filled.ExitToApp
                        else -> Icons.Filled.CheckCircle
                    }

                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = bgColor,
                        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .springPressScale(interaction, pressedScale = 0.96f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(
                                enabled = canEdit,
                                interactionSource = interaction,
                                indication = androidx.compose.material3.ripple(),
                                onClick = { onSelectStatus(option.status) }
                            )
                            .testTag("key_status_card_${option.tagSuffix}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.shortTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) accentColor else OpsWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = option.roleHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) accentColor.copy(alpha = 0.85f) else OpsSteel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusReminderStrip(status: String, isMoveIn: Boolean) {
    when {
        KeyStatus.isUnreturnedOrActive(status) && !isMoveIn -> Text(
            text = "Next-day verification reminder & red highlight will stay active until returned.",
            style = MaterialTheme.typography.bodySmall,
            color = OpsCrimsonText
        )
        status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
            status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true) -> Text(
            text = "Move In (New Tenant) — permanent tenant handover, exempt from daily unreturned alerts.",
            style = MaterialTheme.typography.bodySmall,
            color = OpsCyan
        )
        status.equals(KeyStatus.MOVE_OUT, ignoreCase = true) -> Text(
            text = "Move Out (Tenant Leaving) — logs departing tenant handover & returns collected keys to Office Spare stock.",
            style = MaterialTheme.typography.bodySmall,
            color = OpsEmerald
        )
        status.equals(KeyStatus.RETURNED, ignoreCase = true) -> Text(
            text = "Key returned — saving marks this entry settled and clears any unreturned alert.",
            style = MaterialTheme.typography.bodySmall,
            color = OpsEmerald
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickPurposeBar(
    currentPurpose: String,
    currentStatus: String,
    onSelectPurpose: (KeyQuickPurpose) -> Unit,
    onNudgeStatus: (String) -> Unit
) {
    val activeQuick = remember(currentPurpose) { KeyWorkflowRules.matchingQuickPurpose(currentPurpose) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("key_quick_purpose_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "QUICK PURPOSE PRESET",
            style = MaterialTheme.typography.labelSmall,
            color = OpsSteel
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeyQuickPurpose.entries.forEach { qp ->
                val selected = activeQuick == qp
                val icon = when (qp) {
                    KeyQuickPurpose.VIEWING -> Icons.Filled.Visibility
                    KeyQuickPurpose.MOVE_IN -> Icons.Filled.HomeWork
                    KeyQuickPurpose.MAINTENANCE -> Icons.Filled.Build
                    KeyQuickPurpose.MOVE_OUT -> Icons.Filled.Restore
                    KeyQuickPurpose.INSPECTION -> Icons.Filled.Search
                    KeyQuickPurpose.CLEANING -> Icons.Filled.CheckCircle
                    KeyQuickPurpose.REFURBISHMENT -> Icons.Filled.Construction
                }
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPurpose(qp) },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text(qp.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = OpsConsole,
                        labelColor = OpsSteel,
                        iconColor = OpsSteel,
                        selectedContainerColor = OpsCyanDeep,
                        selectedLabelColor = OpsCyan,
                        selectedLeadingIconColor = OpsCyan
                    ),
                    modifier = Modifier.testTag("purpose_quick_${qp.name.lowercase()}")
                )
            }
        }

        if (activeQuick == KeyQuickPurpose.MOVE_IN &&
            !currentStatus.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = OpsCyanDeep,
                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onNudgeStatus(KeyStatus.ISSUED_TO_TENANT) }
                    .testTag("nudge_status_tenant")
            ) {
                Text(
                    text = "Tip: Tap here to switch status to Move In (New Tenant)",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpsCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        } else if (activeQuick == KeyQuickPurpose.MOVE_OUT &&
            !currentStatus.equals(KeyStatus.MOVE_OUT, ignoreCase = true) &&
            !currentStatus.equals(KeyStatus.RETURNED, ignoreCase = true)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = OpsEmeraldDeep,
                border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onNudgeStatus(KeyStatus.MOVE_OUT) }
                    .testTag("nudge_status_returned")
            ) {
                Text(
                    text = "Tip: Tap here to switch status to Move Out (Tenant Leaving)",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpsEmerald,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun ReadinessChecklistBanner(
    missingRequired: List<String>,
    recommendedTips: List<String>,
    spareCountValid: Boolean,
    lengthsValid: Boolean
) {
    val allRequiredOk = missingRequired.isEmpty() && spareCountValid && lengthsValid
    val container = when {
        !allRequiredOk -> OpsAmberDeep.copy(alpha = 0.55f)
        recommendedTips.isNotEmpty() -> OpsCyanDeep.copy(alpha = 0.45f)
        else -> OpsEmeraldDeep.copy(alpha = 0.5f)
    }
    val border = when {
        !allRequiredOk -> OpsAmber.copy(alpha = 0.7f)
        recommendedTips.isNotEmpty() -> OpsCyan.copy(alpha = 0.55f)
        else -> OpsEmerald.copy(alpha = 0.7f)
    }
    val textColor = when {
        !allRequiredOk -> OpsAmber
        recommendedTips.isNotEmpty() -> OpsCyan
        else -> OpsEmerald
    }
    val text = when {
        !spareCountValid -> "Needed: Valid Office Spare key count (0–99)"
        !lengthsValid -> "Check field length limits before saving"
        missingRequired.isNotEmpty() -> "Required: ${missingRequired.joinToString(" • ")}"
        recommendedTips.isNotEmpty() -> "Recommended for this mode: ${recommendedTips.joinToString(" • ")}"
        else -> "All required details ready to save"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        border = BorderStroke(1.dp, border),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("key_readiness_checklist")
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun highlightedBorderColors(highlight: Boolean, accent: Color) =
    if (highlight) {
        OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = accent.copy(alpha = 0.75f),
            unfocusedLabelColor = accent
        )
    } else {
        OutlinedTextFieldDefaults.colors()
    }
