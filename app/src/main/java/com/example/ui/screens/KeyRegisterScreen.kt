package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import com.example.data.OpsDateTime
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.WorkOrderEntity
import com.example.data.db.extractKeyCountFromCardType
import com.example.data.db.normalizeSpareUnitCode
import com.example.ui.KeyFilterMode
import com.example.ui.components.KahramaaPanel
import com.example.ui.components.LivePulseBeacon
import com.example.ui.components.MaskedSensitiveText
import com.example.ui.components.OfficeSpareKeysPanel
import com.example.ui.components.OpsCalendarDatePickerDialog
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionBar
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SensitiveMasking
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringFloatingActionButton
import com.example.ui.components.SpringListItemContainer
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.springPressScale
import com.example.ui.theme.OpsTabularFontFamily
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
import com.example.ui.theme.OpsWhite
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeyRegisterScreen(
    allKeys: List<KeyRegisterEntity>,
    filteredKeys: List<KeyRegisterEntity>,
    spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
    kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
    selectedFilter: KeyFilterMode,
    selectedDateFilter: String,
    searchQuery: String,
    operatorLabel: String = "",
    onSelectFilter: (KeyFilterMode) -> Unit,
    onJumpToSummaryFilter: (KeyFilterMode, String, String) -> Unit,
    onResetFilters: () -> Unit,
    onSelectDateFilter: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAllocateNextSi: suspend () -> Int,
    onSaveKeyEntry: (KeyRegisterEntity, Int, String) -> Unit,
    onMarkKeyReturned: (KeyRegisterEntity, String, String, String, Int) -> Unit,
    onSaveSpareKey: (String, Int, String) -> Unit = { _, _, _ -> },
    onDeleteSpareKey: (String) -> Unit = {},
    onResetZeroXlsxSpareKeys: () -> Unit = {},
    onSaveKahramaa: (KahramaaAccountEntity) -> Unit = {},
    onDeleteKahramaa: (String) -> Unit = {},
    onDeleteKey: (Int) -> Unit = {},
    canDeleteRecords: Boolean = false,
    canEditRecords: Boolean = true,
    onOpenLiveIngest: () -> Unit,
    onOpenSpareKeysIngest: () -> Unit = onOpenLiveIngest,
    onOpenKahramaaIngest: () -> Unit = onOpenLiveIngest,
    onExportCsv: () -> Unit,
    onExportKahramaaCsv: () -> Unit = {},
    onRevealPii: (String, String, String) -> Unit = { _, _, _ -> },
    onRetrySync: () -> Unit = {},
    workOrders: List<WorkOrderEntity> = emptyList(),
    onOpenWorkOrdersTab: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var editingEntry by remember { mutableStateOf<KeyRegisterEntity?>(null) }
    var returningEntry by remember { mutableStateOf<KeyRegisterEntity?>(null) }
    var inspectedWorkOrder by remember { mutableStateOf<WorkOrderEntity?>(null) }

    val todayDisplay = remember { OpsDateTime.todayDisplay() }
    val currentMonthShort = remember { OpsDateTime.currentMonthShortLabel() }
    val novUnreturnedKeys = remember(allKeys) { allKeys.filter { it.isCurrentMonthUnreturnedAlert } }
    val backlogUnreturnedKeys = remember(allKeys) { allKeys.filter { it.isUnreturnedAlert && !it.isCurrentMonthUnreturnedAlert } }
    val unreturnedCount = novUnreturnedKeys.size
    val settledCount = remember(allKeys) { allKeys.count { !it.isUnreturnedAlert } }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = OpsObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (canEditRecords) {
                SpringFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val nextSi = onAllocateNextSi()
                            editingEntry = KeyRegisterEntity(
                                si = nextSi,
                                dateOut = OpsDateTime.todayIso(),
                                timeOut = OpsDateTime.nowTimeAmPm(),
                                flatUnitLocation = "",
                                keyCardType = "",
                                purpose = "",
                                issuedTo = "",
                                qidOrNote = "",
                                dateIn = "",
                                timeIn = "",
                                returnedBy = "",
                                remarks = "",
                                status = KeyStatus.NOT_YET_RETURNED,
                                issuedBy = OpsSuggestionEngine.formatIssuedByWithMrCaps(operatorLabel)
                            )
                        }
                    },
                    containerColor = OpsCyan,
                    contentColor = OpsObsidian,
                    modifier = Modifier.testTag("fab_issue_key")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Issue Key or Access Card")
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("key_register_list"),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Key & Access Card Register",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OpsWhite
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpsStatusPill(
                                label = "WSF-PMD-F-07",
                                containerColor = OpsCyanDeep,
                                contentColor = OpsCyan
                            )
                            OpsStatusPill(
                                label = "${allKeys.size} rows • $todayDisplay",
                                containerColor = OpsConsole,
                                contentColor = OpsSteel
                            )
                            if (!canEditRecords) {
                                OpsStatusPill(
                                    label = "VIEW-ONLY",
                                    containerColor = OpsAmberDeep,
                                    contentColor = OpsAmber
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = onExportCsv,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_keys_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "Export Key Register CSV", tint = OpsAmber)
                    }
                }
            }

            // November 26-27 Key Register Operational Summary Strip
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsBorder),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.testTag("key_register_summary_strip")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val novUnitsText = novUnreturnedKeys.joinToString(", ") {
                                it.flatUnitLocation.removePrefix("M-")
                            }.ifBlank { "None" }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        onJumpToSummaryFilter(KeyFilterMode.UNRETURNED, "ALL", "")
                                    }
                                    .testTag("summary_pill_unreturned_nov")
                            ) {
                                OpsStatusPill(
                                    label = "$unreturnedCount Unreturned ($currentMonthShort): $novUnitsText",
                                    containerColor = OpsCrimsonSurface,
                                    contentColor = OpsCrimsonText
                                )
                            }
                        }
                        if (backlogUnreturnedKeys.isNotEmpty()) {
                            val backlogLabels = backlogUnreturnedKeys.joinToString(", ") { "SI ${it.si} (${it.flatUnitLocation})" }
                            Text(
                                text = "Red Backlog (Confirm Later): $backlogLabels — tap to inspect",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCrimsonText,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        onJumpToSummaryFilter(
                                            KeyFilterMode.UNRETURNED,
                                            "ALL",
                                            backlogUnreturnedKeys.first().si.toString()
                                        )
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Two Side-by-Side Compact Tool Bubbles: Office Spare Keys & Kahramaa Utilities
            item {
                Row(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OfficeSpareKeysPanel(
                        spareKeys = spareKeys,
                        searchQuery = searchQuery,
                        canDeleteRecords = canDeleteRecords,
                        canEditRecords = canEditRecords,
                        onSaveSpareKey = onSaveSpareKey,
                        onDeleteSpareKey = onDeleteSpareKey,
                        onResetZeroXlsxSpareKeys = onResetZeroXlsxSpareKeys,
                        onOpenLiveIngest = onOpenSpareKeysIngest,
                        onRetrySync = onRetrySync,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bubble_office_spare_keys")
                    )
                    KahramaaPanel(
                        accounts = kahramaaAccounts,
                        searchQuery = searchQuery,
                        canDeleteRecords = canDeleteRecords,
                        canEditRecords = canEditRecords,
                        onSaveKahramaa = onSaveKahramaa,
                        onDeleteKahramaa = onDeleteKahramaa,
                        onOpenLiveIngest = onOpenKahramaaIngest,
                        onExportCsv = onExportKahramaaCsv,
                        onRetrySync = onRetrySync,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bubble_kahramaa_accounts")
                    )
                }
            }

            // Search & Filter Bar
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search SI, flat (M-A04-16), name, WO#, or QID...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("key_search_input")
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KeyFilterMode.entries.forEach { mode ->
                            val badge = when (mode) {
                                KeyFilterMode.ALL -> "${allKeys.size}"
                                KeyFilterMode.UNRETURNED -> if (backlogUnreturnedKeys.isNotEmpty()) {
                                    "$unreturnedCount+${backlogUnreturnedKeys.size} prior"
                                } else {
                                    "$unreturnedCount"
                                }
                                KeyFilterMode.RETURNED -> "$settledCount"
                            }
                            FilterChip(
                                selected = selectedFilter == mode,
                                onClick = { onSelectFilter(mode) },
                                label = { Text("${mode.label} ($badge)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = OpsConsole,
                                    labelColor = OpsSteel,
                                    selectedContainerColor = when (mode) {
                                        KeyFilterMode.UNRETURNED -> OpsCrimsonSurface
                                        else -> OpsCyanDeep
                                    },
                                    selectedLabelColor = when (mode) {
                                        KeyFilterMode.UNRETURNED -> OpsCrimsonText
                                        else -> OpsCyan
                                    }
                                ),
                                modifier = Modifier.testTag("key_filter_${mode.name.lowercase()}")
                            )
                        }
                    }
                    // Quick Date & Priority Unit Filter Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedDateFilter == "ALL",
                            onClick = { onSelectDateFilter("ALL") },
                            label = { Text("All Dates") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            ),
                            modifier = Modifier.testTag("key_date_all")
                        )
                        FilterChip(
                            selected = selectedDateFilter == "TODAY",
                            onClick = { onSelectDateFilter(if (selectedDateFilter == "TODAY") "ALL" else "TODAY") },
                            label = { Text("Today ($todayDisplay)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsAmberDeep,
                                selectedLabelColor = OpsAmber
                            ),
                            modifier = Modifier.testTag("key_date_today")
                        )
                        listOf("M-A04-16", "M-F30-18", "M-C13-16", "M-C15-21").forEach { unitCode ->
                            val isSelected = searchQuery.equals(unitCode, ignoreCase = true)
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSearchQueryChange(if (isSelected) "" else unitCode) },
                                label = { Text(unitCode) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = OpsConsole,
                                    labelColor = OpsSteel,
                                    selectedContainerColor = OpsCyanDeep,
                                    selectedLabelColor = OpsCyan
                                ),
                                modifier = Modifier.testTag("key_unit_chip_$unitCode")
                            )
                        }
                    }
                }
            }

            if (filteredKeys.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(36.dp))
                            Text("No key register rows match this filter.", color = OpsSteel)
                            if (selectedFilter != KeyFilterMode.ALL || selectedDateFilter != "ALL" || searchQuery.isNotBlank()) {
                                SpringOutlinedButton(
                                    onClick = onResetFilters,
                                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                    modifier = Modifier.testTag("reset_key_filters_button")
                                ) {
                                    Text("Reset Filters", color = OpsCyan)
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = filteredKeys,
                    key = { _, entry -> entry.si },
                    contentType = { _, _ -> "key_row" }
                ) { index, entry ->
                    SpringListItemContainer(itemKey = entry.si, index = index) {
                        val linkedWo = remember(entry, workOrders) {
                            WorkOrderLinker.findLinkedWorkOrderForKey(entry, workOrders)
                        }
                        KeyRegisterRowCard(
                            entry = entry,
                            linkedWorkOrder = linkedWo,
                            canEdit = canEditRecords,
                            onMarkReturnedClick = { returningEntry = entry },
                            onEditClick = { editingEntry = entry },
                            onOpenLinkedWorkOrder = { wo -> inspectedWorkOrder = wo },
                            onRevealPii = onRevealPii,
                            onRetrySync = onRetrySync
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (canEditRecords) {
        returningEntry?.let { target ->
            MarkKeyReturnedDialog(
                entry = target,
                allKeys = allKeys,
                spareKeys = spareKeys,
                onDismiss = { returningEntry = null },
                onConfirm = { returnedBy, dateIn, timeIn, spareReturnCount ->
                    onMarkKeyReturned(target, returnedBy, dateIn, timeIn, spareReturnCount)
                    returningEntry = null
                }
            )
        }
    }

    editingEntry?.let { target ->
        KeyEditBottomSheet(
            initial = target,
            allKeys = allKeys,
            spareKeys = spareKeys,
            kahramaaAccounts = kahramaaAccounts,
            operatorLabel = operatorLabel,
            canEdit = canEditRecords,
            onRevealPii = onRevealPii,
            onRetrySync = onRetrySync,
            onDismiss = { editingEntry = null },
            onSave = { updated, spareDelta, spareMovementType ->
                onSaveKeyEntry(updated, spareDelta, spareMovementType)
                editingEntry = null
            },
            onDelete = if (canEditRecords && canDeleteRecords && allKeys.any { it.si == target.si }) {
                {
                    onDeleteKey(target.si)
                    editingEntry = null
                }
            } else null,
            workOrders = workOrders,
            onOpenWorkOrderDialog = { wo ->
                editingEntry = null
                inspectedWorkOrder = wo
            }
        )
    }

    inspectedWorkOrder?.let { wo ->
        WorkOrderSignOffSummaryDialog(
            workOrder = wo,
            onDismiss = { inspectedWorkOrder = null },
            onJumpToWorkOrders = onOpenWorkOrdersTab?.let { jump ->
                {
                    val num = wo.workOrderNumber
                    inspectedWorkOrder = null
                    jump(num)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyRegisterRowCard(
    entry: KeyRegisterEntity,
    linkedWorkOrder: WorkOrderEntity?,
    canEdit: Boolean,
    onMarkReturnedClick: () -> Unit,
    onEditClick: () -> Unit,
    onOpenLinkedWorkOrder: (WorkOrderEntity) -> Unit,
    onRevealPii: (String, String, String) -> Unit,
    onRetrySync: () -> Unit
) {
    val isAlert = entry.isUnreturnedAlert

    // Strictly reserve red fill / red highlight ONLY for unreturned keys.
    val containerColor = if (isAlert) OpsCrimsonSurface else OpsConsole
    val borderColor = if (isAlert) OpsCrimsonBorder else OpsBorder

    val cardInteraction = remember { MutableInteractionSource() }
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("key_row_${entry.si}")
            .clickable(
                interactionSource = cardInteraction,
                indication = androidx.compose.material3.ripple(),
                onClick = onEditClick
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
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
                    if (isAlert) {
                        LivePulseBeacon(color = OpsCrimson, size = 7.dp, animate = false)
                    }
                    Text(
                        text = "SI ${entry.si}",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                        color = if (isAlert) OpsCrimsonText else OpsCyan
                    )
                    Text(
                        text = entry.flatUnitLocation,
                        style = MaterialTheme.typography.titleMedium,
                        color = OpsWhite
                    )
                }
                Spacer(Modifier.width(8.dp))
                val isTenantIssued = entry.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                    entry.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
                val isBacklogRed = isAlert && !entry.isCurrentMonthUnreturnedAlert
                val pillLabel = when {
                    isBacklogRed -> "PRIOR RED • CONFIRM LATER"
                    entry.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true) ||
                        entry.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) -> "MOVE IN • NEW TENANT"
                    entry.status.equals(KeyStatus.MOVE_OUT, ignoreCase = true) -> "MOVE OUT • TENANT LEAVING"
                    else -> entry.status.trim().uppercase()
                }
                if (pillLabel.isNotEmpty()) {
                    OpsStatusPill(
                        label = pillLabel,
                        containerColor = when {
                            isAlert -> OpsCrimsonBorder.copy(alpha = 0.45f)
                            isTenantIssued -> OpsCyanDeep
                            else -> OpsEmeraldDeep
                        },
                        contentColor = when {
                            isAlert -> OpsCrimsonText
                            isTenantIssued -> OpsCyan
                            else -> OpsEmerald
                        }
                    )
                }
            }

            if (entry.hasReviewFlag) {
                Spacer(Modifier.height(6.dp))
                OpsStatusPill(
                    label = if (entry.dateNeedsReview) "DATE NEEDS REVIEW" else "NEEDS REVIEW",
                    containerColor = OpsAmberDeep,
                    contentColor = OpsAmber
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = listOf(entry.keyCardType, entry.purpose).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Needs type & purpose" },
                style = MaterialTheme.typography.bodyMedium,
                color = OpsWhite
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Out: ${OpsDateTime.formatForDisplay(entry.dateOut)} ${OpsDateTime.formatTimeAmPm(entry.timeOut)}  |  Issued By: ${entry.issuedBy.ifBlank { "-" }}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                color = if (isAlert) OpsCrimsonText.copy(alpha = 0.9f) else OpsSteel
            )
            val rowTextColor = if (isAlert) OpsCrimsonText.copy(alpha = 0.9f) else OpsSteel
            if (SensitiveMasking.containsSensitiveDigits(entry.qidOrNote)) {
                Text(
                    text = "To: ${entry.issuedTo.ifBlank { "-" }}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                    color = rowTextColor
                )
                MaskedSensitiveText(
                    labelPrefix = "ID/Note: ",
                    rawValue = entry.qidOrNote,
                    onReveal = { onRevealPii("KEY", entry.si.toString(), "qidOrNote") },
                    color = rowTextColor,
                    testTag = "mask_key_qid_${entry.si}"
                )
            } else {
                Text(
                    text = "To: ${entry.issuedTo.ifBlank { "-" }}  |  ID/Note: ${entry.qidOrNote.ifBlank { "-" }}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                    color = rowTextColor
                )
            }

            if (entry.dateIn.isNotBlank() || entry.timeIn.isNotBlank() || entry.returnedBy.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                val returnBySuffix = entry.returnedBy.takeIf { it.isNotBlank() }?.let { "  |  By: $it" }.orEmpty()
                Text(
                    text = "In: ${OpsDateTime.formatForDisplay(entry.dateIn).ifBlank { "-" }} ${OpsDateTime.formatTimeAmPm(entry.timeIn).ifBlank { "-" }}$returnBySuffix",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                    color = OpsEmerald
                )
            }

            if (entry.remarks.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Remarks: ${entry.remarks}",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsSteel
                )
            }

            if (linkedWorkOrder != null || entry.workOrderNumber.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (linkedWorkOrder != null) {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(50),
                            color = if (linkedWorkOrder.tenantSigned) OpsEmeraldDeep else OpsAmberDeep,
                            border = BorderStroke(
                                1.dp,
                                (if (linkedWorkOrder.tenantSigned) OpsEmerald else OpsAmber).copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onOpenLinkedWorkOrder(linkedWorkOrder) }
                                .testTag("key_linked_wo_${entry.si}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Link,
                                    contentDescription = "Open linked Work Order approval",
                                    tint = if (linkedWorkOrder.tenantSigned) OpsEmerald else OpsAmber,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "${linkedWorkOrder.workOrderNumber} • ${linkedWorkOrder.lifecycleStage.label}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (linkedWorkOrder.tenantSigned) OpsEmerald else OpsAmber
                                )
                            }
                        }
                    } else {
                        OpsStatusPill(
                            label = "WO: ${entry.workOrderNumber}",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber,
                            modifier = Modifier.testTag("key_linked_wo_${entry.si}")
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecordSyncBadge(
                    syncStatus = entry.syncStatus,
                    syncError = entry.syncError,
                    onRetrySync = onRetrySync
                )
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpringOutlinedButton(
                        onClick = onEditClick,
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.testTag("edit_key_${entry.si}")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (canEdit) "View / Edit" else "View", color = OpsSteel)
                    }
                    if (isAlert && canEdit) {
                        Spacer(Modifier.width(8.dp))
                        SpringButton(
                            onClick = onMarkReturnedClick,
                            colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                            modifier = Modifier.testTag("return_key_${entry.si}")
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Mark Returned", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkKeyReturnedDialog(
    entry: KeyRegisterEntity,
    allKeys: List<KeyRegisterEntity> = emptyList(),
    spareKeys: List<SpareKeyInventoryEntity>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Int) -> Unit
) {
    var dateIn by remember(entry.si) {
        mutableStateOf(OpsDateTime.formatForDisplay(entry.dateIn).ifBlank { OpsDateTime.todayDisplay() })
    }
    var timeIn by remember(entry.si) {
        mutableStateOf(OpsDateTime.formatTimeAmPm(entry.timeIn).ifBlank { OpsDateTime.nowTimeAmPm() })
    }
    var confirmed by remember(entry.si) { mutableStateOf(false) }
    var showDatePicker by remember(entry.si) { mutableStateOf(false) }

    val unitCode = remember(entry.flatUnitLocation) { normalizeSpareUnitCode(entry.flatUnitLocation) }
    val currentOfficeStock = remember(spareKeys, unitCode) {
        spareKeys.firstOrNull { it.unitCode == unitCode }?.officeKeyCount ?: 0
    }
    val defaultMoveReturn = remember(entry) {
        val lower = entry.purpose.lowercase()
        lower.contains("move") || lower.contains("spare")
    }
    var applySpareReturn by remember(entry) { mutableStateOf(defaultMoveReturn) }
    var returnedKeyCountText by remember(entry) {
        mutableStateOf(extractKeyCountFromCardType(entry.keyCardType).toString())
    }
    val parsedSpareCount = returnedKeyCountText.trim().toIntOrNull()
    val spareCountValid = !applySpareReturn || (parsedSpareCount != null && parsedSpareCount in 0..99)
    val effectiveSpareReturn = if (applySpareReturn) (parsedSpareCount ?: 0) else 0
    val projectedStock = currentOfficeStock + effectiveSpareReturn

    val parsedDateIn = remember(dateIn) { OpsDateTime.parseFormDateToIso(dateIn) }
    val dateValid = parsedDateIn.isIso && !parsedDateIn.needsReview
    val timeValid = OpsDateTime.isValidTime24h(timeIn)
    val canConfirm = dateValid &&
        timeValid &&
        spareCountValid &&
        confirmed

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpsSlate,
        titleContentColor = OpsWhite,
        textContentColor = OpsSteel,
        title = { Text("Return Key — SI ${entry.si} (${entry.flatUnitLocation})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Verify return date and time (with AM/PM), then confirm before saving.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateIn,
                        onValueChange = { dateIn = it },
                        label = { Text("Date In", maxLines = 1) },
                        placeholder = { Text("dd/MM/yyyy") },
                        trailingIcon = {
                            IconButton(
                                onClick = { showDatePicker = true },
                                modifier = Modifier.testTag("return_date_in_picker_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CalendarToday,
                                    contentDescription = "Pick Date In",
                                    tint = OpsCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        isError = dateIn.isNotBlank() && !dateValid,
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.25f)
                            .testTag("return_date_in_input")
                    )
                    OutlinedTextField(
                        value = timeIn,
                        onValueChange = { timeIn = it },
                        label = { Text("Time In (AM/PM)", maxLines = 1) },
                        placeholder = { Text("05:30 PM") },
                        isError = timeIn.isNotBlank() && !timeValid,
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("return_time_in_input")
                    )
                }
                SpringOutlinedButton(
                    onClick = {
                        dateIn = OpsDateTime.todayDisplay()
                        timeIn = OpsDateTime.nowTimeAmPm()
                    },
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Use Current Qatar Date & Time", color = OpsCyan)
                }

                // Office Spare Key Return Stock Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.small
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Update Office Spare Keys",
                                style = MaterialTheme.typography.labelLarge,
                                color = OpsWhite
                            )
                            Switch(
                                checked = applySpareReturn,
                                onCheckedChange = { applySpareReturn = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = OpsObsidian,
                                    checkedTrackColor = OpsEmerald
                                ),
                                modifier = Modifier.testTag("return_apply_spare_toggle")
                            )
                        }
                        if (applySpareReturn) {
                            OutlinedTextField(
                                value = returnedKeyCountText,
                                onValueChange = { next ->
                                    if (next.length <= 2 && next.all { it.isDigit() }) {
                                        returnedKeyCountText = next
                                    }
                                },
                                label = { Text("Keys Returned to Office") },
                                isError = !spareCountValid,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("return_spare_count_input")
                            )
                            Text(
                                text = "Office Stock ($unitCode): $currentOfficeStock -> $projectedStock",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsEmerald,
                                modifier = Modifier.testTag("return_spare_preview")
                            )
                        } else {
                            Text(
                                text = "Temporary key return only — office spare key count ($currentOfficeStock) unchanged.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsSteel
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = confirmed,
                        onCheckedChange = { confirmed = it },
                        colors = CheckboxDefaults.colors(checkedColor = OpsEmerald, checkmarkColor = OpsObsidian)
                    )
                    Text(
                        text = "I confirm this return date and time are accurate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsWhite
                    )
                }
                if (!canConfirm && (dateIn.isNotBlank() || timeIn.isNotBlank())) {
                    val hint = when {
                        !dateValid -> "Enter a valid return date (dd/MM/yyyy or yyyy-MM-dd)."
                        !timeValid -> "Enter Time In with AM/PM (e.g. 05:30 PM)."
                        !spareCountValid -> "Enter a valid number of returned keys (0–99)."
                        !confirmed -> "Tick the confirmation box above to proceed."
                        else -> ""
                    }
                    if (hint.isNotEmpty()) {
                        Text(hint, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                    }
                }
            }
        },
        confirmButton = {
            SpringButton(
                onClick = { onConfirm(entry.returnedBy.trim(), parsedDateIn.value, timeIn.trim(), effectiveSpareReturn) },
                enabled = canConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                modifier = Modifier.testTag("confirm_mark_returned")
            ) {
                Text("Confirm Return")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = OpsSteel) }
        }
    )

    if (showDatePicker) {
        OpsCalendarDatePickerDialog(
            currentDateInput = dateIn,
            titleText = "Select Return Date",
            onDismiss = { showDatePicker = false },
            onDateSelected = { selected -> dateIn = selected }
        )
    }
}
