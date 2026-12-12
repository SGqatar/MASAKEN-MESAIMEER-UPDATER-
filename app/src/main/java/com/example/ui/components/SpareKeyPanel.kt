package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VpnKey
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.normalizeSpareUnitCode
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

private enum class SpareKeySheetFilter(val label: String) {
    ALL("All"),
    STOCKED("Stocked (2+)"),
    LOW("Low (1)"),
    NIL("NIL (0)"),
    VERIFY("Verify")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OfficeSpareKeysPanel(
    spareKeys: List<SpareKeyInventoryEntity>,
    searchQuery: String,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean = true,
    onSaveSpareKey: (String, Int, String) -> Unit,
    onDeleteSpareKey: (String) -> Unit,
    onResetZeroXlsxSpareKeys: () -> Unit = {},
    onOpenLiveIngest: () -> Unit = {},
    onRetrySync: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var sheetOpen by remember { mutableStateOf(false) }
    var sheetSearchQuery by remember { mutableStateOf(searchQuery) }
    var filterMode by remember { mutableStateOf(SpareKeySheetFilter.ALL) }
    var showEditDialog by remember { mutableStateOf(false) }
    var editingSpareKey by remember { mutableStateOf<SpareKeyInventoryEntity?>(null) }
    var confirmResetZeroXlsx by remember { mutableStateOf(false) }

    val q = searchQuery.trim()
    val displayableSpareKeys = remember(spareKeys) {
        spareKeys.filter { it.unitCode.isNotBlank() }.sortedBy { it.unitCode }
    }
    val outerFilteredCount = remember(displayableSpareKeys, q) {
        if (q.isBlank()) displayableSpareKeys.size
        else displayableSpareKeys.count { matchesSpareQuery(it, q) }
    }

    val totalOfficeKeys = remember(displayableSpareKeys) { displayableSpareKeys.sumOf { it.officeKeyCount } }
    val nilUnits = remember(displayableSpareKeys) { displayableSpareKeys.count { it.officeKeyCount <= 0 } }
    val lowStockUnits = remember(displayableSpareKeys) { displayableSpareKeys.count { it.officeKeyCount == 1 } }
    val stockedUnits = remember(displayableSpareKeys) { displayableSpareKeys.count { it.officeKeyCount >= 2 } }
    val reviewUnits = remember(displayableSpareKeys) { displayableSpareKeys.count { it.hasReviewFlag } }
    val zeroXlsxCount = remember(spareKeys) {
        spareKeys.count {
            (it.officeKeyCount <= 0 && it.lastMovementType == SpareKeyMovementType.XLSX_IMPORT) ||
                it.unitCode.isBlank()
        }
    }

    val bubbleSubtitle = if (q.isNotBlank()) {
        "$outerFilteredCount match \"$q\""
    } else {
        "${displayableSpareKeys.size} flats • $totalOfficeKeys keys"
    }
    val bubbleBadge = when {
        reviewUnits > 0 -> "$reviewUnits VERIFY"
        lowStockUnits > 0 -> "$lowStockUnits LOW"
        stockedUnits > 0 -> "$stockedUnits STOCKED"
        else -> "$nilUnits NIL"
    }
    val bubbleBadgeColor = when {
        reviewUnits > 0 || lowStockUnits > 0 -> OpsAmber
        stockedUnits > 0 -> OpsEmerald
        else -> OpsSteel
    }

    OpsBubbleChip(
        title = "Office Spare Keys",
        subtitle = bubbleSubtitle,
        icon = Icons.Filled.VpnKey,
        accentColor = OpsCyan,
        badgeText = bubbleBadge,
        badgeColor = bubbleBadgeColor,
        compactDual = true,
        onClick = {
            if (searchQuery.isNotBlank()) sheetSearchQuery = searchQuery
            sheetOpen = true
        },
        testTag = "office_spare_keys_panel",
        modifier = modifier
            .fillMaxWidth()
            .testTag("spare_keys_toggle")
    )

    if (sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val filteredInSheet = remember(displayableSpareKeys, sheetSearchQuery, filterMode) {
            val innerQ = sheetSearchQuery.trim()
            displayableSpareKeys.filter { item ->
                val matchesMode = when (filterMode) {
                    SpareKeySheetFilter.ALL -> true
                    SpareKeySheetFilter.STOCKED -> item.officeKeyCount >= 2
                    SpareKeySheetFilter.LOW -> item.officeKeyCount == 1
                    SpareKeySheetFilter.NIL -> item.officeKeyCount <= 0
                    SpareKeySheetFilter.VERIFY -> item.hasReviewFlag
                }
                matchesMode && (innerQ.isBlank() || matchesSpareQuery(item, innerQ))
            }
        }

        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = sheetState,
            containerColor = OpsSlate,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("office_spare_keys_sheet"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OpsSheetHeader(
                    title = "Office Spare Keys",
                    subtitle = "${displayableSpareKeys.size} flat${if (displayableSpareKeys.size == 1) "" else "s"} • $totalOfficeKeys key${if (totalOfficeKeys == 1) "" else "s"} in office",
                    icon = Icons.Filled.VpnKey,
                    accentColor = OpsCyan,
                    onDismiss = { sheetOpen = false },
                    closeTestTag = "close_spare_keys_sheet"
                )

                OutlinedTextField(
                    value = sheetSearchQuery,
                    onValueChange = { sheetSearchQuery = it },
                    placeholder = { Text("Search apartment (e.g. M-A04-16), notes, or SI...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsCyan) },
                    trailingIcon = {
                        if (sheetSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { sheetSearchQuery = "" },
                                modifier = Modifier.testTag("clear_spare_key_search")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spare_key_sheet_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpareKeySheetFilter.entries.forEach { mode ->
                        val countBadge = when (mode) {
                            SpareKeySheetFilter.ALL -> displayableSpareKeys.size
                            SpareKeySheetFilter.STOCKED -> stockedUnits
                            SpareKeySheetFilter.LOW -> lowStockUnits
                            SpareKeySheetFilter.NIL -> nilUnits
                            SpareKeySheetFilter.VERIFY -> reviewUnits
                        }
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = { Text("${mode.label} ($countBadge)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            ),
                            modifier = Modifier.testTag("spare_filter_${mode.name.lowercase()}")
                        )
                    }
                }

                if (canEditRecords) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpringButton(
                            onClick = {
                                editingSpareKey = null
                                showEditDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("sheet_add_spare_key_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Set Flat", fontWeight = FontWeight.Bold)
                        }
                        SpringOutlinedButton(
                            onClick = {
                                sheetOpen = false
                                onOpenLiveIngest()
                            },
                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("sheet_upload_spare_key_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Upload .xlsx", color = OpsCyan)
                        }
                    }
                } else {
                    OpsStatusPill(
                        label = "VIEW-ONLY • SPARE KEY STOCK",
                        containerColor = OpsAmberDeep,
                        contentColor = OpsAmber
                    )
                }

                if (canDeleteRecords && canEditRecords && zeroXlsxCount > 0) {
                    SpringOutlinedButton(
                        onClick = { confirmResetZeroXlsx = true },
                        border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("sheet_reset_zero_xlsx_spare_keys_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset $zeroXlsxCount 0-Key XLSX Placeholders", color = OpsAmber)
                    }
                }

                if (filteredInSheet.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(28.dp))
                            Text(
                                text = if (displayableSpareKeys.isEmpty()) {
                                    "No office spare key baselines recorded yet."
                                } else {
                                    "No spare key flats match \"${sheetSearchQuery.trim()}\"."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                            Text(
                                text = "Tap \"Set Flat\" to enter keys held in office, or tap \"Upload .xlsx\" to import a sheet.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsSteel
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        items(filteredInSheet, key = { it.unitCode }) { item ->
                            SpareKeyUnitCard(
                                item = item,
                                canEdit = canEditRecords,
                                onClick = {
                                    editingSpareKey = item
                                    showEditDialog = true
                                },
                                onQuickAdjust = { delta ->
                                    val next = (item.officeKeyCount + delta).coerceIn(0, 99)
                                    onSaveSpareKey(item.unitCode, next, item.notes)
                                },
                                onRetrySync = onRetrySync
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        SpareKeyEditDialog(
            initial = editingSpareKey,
            canDelete = canDeleteRecords && editingSpareKey != null,
            canEdit = canEditRecords,
            onDismiss = {
                showEditDialog = false
                editingSpareKey = null
            },
            onSave = { unitCode, count, notes ->
                onSaveSpareKey(unitCode, count, notes)
                showEditDialog = false
                editingSpareKey = null
                sheetOpen = true
            },
            onDelete = editingSpareKey?.let { target ->
                {
                    onDeleteSpareKey(target.unitCode)
                    showEditDialog = false
                    editingSpareKey = null
                }
            }
        )
    }
    if (confirmResetZeroXlsx) {
        AlertDialog(
            onDismissRequest = { confirmResetZeroXlsx = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Reset 0-Key XLSX Rows?") },
            text = {
                Text(
                    "Remove $zeroXlsxCount auto-imported XLSX row(s) showing 0 keys? Any manual counts, stocked flats, or Move-In / Move-Out updates are kept, and an automatic safety backup is created first."
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmResetZeroXlsx = false
                        onResetZeroXlsxSpareKeys()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                    modifier = Modifier.testTag("confirm_reset_zero_xlsx_spare_keys_button")
                ) {
                    Text("Reset Placeholders", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetZeroXlsx = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}

private fun matchesSpareQuery(item: SpareKeyInventoryEntity, q: String): Boolean =
    item.unitCode.contains(q, ignoreCase = true) ||
        item.notes.contains(q, ignoreCase = true) ||
        item.lastMovementType.contains(q, ignoreCase = true) ||
        item.lastRelatedKeySi?.toString()?.contains(q) == true

@Composable
private fun SpareKeyUnitCard(
    item: SpareKeyInventoryEntity,
    canEdit: Boolean = true,
    onClick: () -> Unit,
    onQuickAdjust: (Int) -> Unit,
    onRetrySync: () -> Unit
) {
    val isNil = item.officeKeyCount <= 0
    val isLow = item.officeKeyCount == 1
    val needsVerify = item.hasReviewFlag
    val borderColor = when {
        needsVerify -> OpsAmber.copy(alpha = 0.75f)
        isLow -> OpsAmber.copy(alpha = 0.65f)
        else -> OpsBorder
    }
    val containerColor = OpsConsoleElevated
    val countBg = when {
        needsVerify -> OpsAmberDeep
        isNil -> OpsSlate
        isLow -> OpsAmberDeep
        else -> OpsEmeraldDeep
    }
    val countFg = when {
        needsVerify -> OpsAmber
        isNil -> OpsSteel
        isLow -> OpsAmber
        else -> OpsEmerald
    }
    val countLabel = when {
        isNil && needsVerify -> "NIL • VERIFY"
        isNil -> "NIL • 0 KEYS"
        needsVerify -> "${item.officeKeyCount} IN OFFICE • VERIFY"
        else -> "${item.officeKeyCount} IN OFFICE"
    }

    val interaction = remember { MutableInteractionSource() }
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("spare_key_row_${item.unitCode}")
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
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
                    Text(
                        text = item.unitCode,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = OpsTabularFontFamily),
                        color = OpsWhite
                    )
                    SiteUnitCatalog.bedroomCountForUnit(item.unitCode)?.let { br ->
                        OpsStatusPill(
                            label = "${br}BR",
                            containerColor = if (br == 2) OpsAmberDeep else OpsCrimsonSurface,
                            contentColor = if (br == 2) OpsAmber else OpsCrimsonText
                        )
                    }
                    if (SiteUnitCatalog.accessibilityForUnit(item.unitCode) != null) {
                        OpsStatusPill(
                            label = "PWD",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (canEdit) {
                        IconButton(
                            onClick = { onQuickAdjust(-1) },
                            enabled = item.officeKeyCount > 0,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("spare_key_quick_minus_${item.unitCode}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = "Take 1 spare key for ${item.unitCode}",
                                tint = if (item.officeKeyCount > 0) OpsAmber else OpsSteel,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    OpsStatusPill(
                        label = countLabel,
                        containerColor = countBg,
                        contentColor = countFg
                    )
                    if (canEdit) {
                        IconButton(
                            onClick = { onQuickAdjust(1) },
                            enabled = item.officeKeyCount < 99,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("spare_key_quick_plus_${item.unitCode}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Add 1 spare key for ${item.unitCode}",
                                tint = OpsEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val movementLabel = SpareKeyMovementType.displayLabel(item.lastMovementType)
                val deltaText = when {
                    item.lastKeyDelta > 0 -> " (+${item.lastKeyDelta})"
                    item.lastKeyDelta < 0 -> " (${item.lastKeyDelta})"
                    else -> ""
                }
                val siText = item.lastRelatedKeySi?.let { " • SI $it" }.orEmpty()
                Text(
                    text = "$movementLabel$deltaText$siText",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                    color = OpsCyan
                )
                RecordSyncBadge(
                    syncStatus = item.syncStatus,
                    syncError = item.syncError,
                    onRetrySync = onRetrySync
                )
            }
            if (item.notes.isNotBlank() || item.updatedAtMillis > 0L) {
                val datePart = if (item.updatedAtMillis > 0L) {
                    OpsDateTime.todayDisplay(item.updatedAtMillis)
                } else ""
                val details = listOfNotNull(
                    item.notes.takeIf { it.isNotBlank() },
                    datePart.takeIf { it.isNotBlank() }?.let { "Updated $it" }
                ).joinToString(" • ")
                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpsSteel
                    )
                }
            }
        }
    }
}

@Composable
fun SpareKeyEditDialog(
    initial: SpareKeyInventoryEntity?,
    canDelete: Boolean,
    canEdit: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (String, Int, String) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var unitCode by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.unitCode.orEmpty())) }
    var countText by remember(initial) { mutableStateOf((initial?.officeKeyCount ?: 1).toString()) }
    var notes by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.notes.orEmpty())) }
    var confirmDelete by remember { mutableStateOf(false) }

    val normalizedUnit = normalizeSpareUnitCode(unitCode)
    val parsedCount = countText.trim().toIntOrNull()
    val countValid = parsedCount != null && parsedCount in 0..99
    val canSave = normalizedUnit.isNotEmpty() && countValid && notes.trim().length <= 500

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpsSlate,
        titleContentColor = OpsWhite,
        textContentColor = OpsSteel,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (initial == null) "Set Office Spare Keys" else "Update ${initial.unitCode}",
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (canDelete && onDelete != null) {
                    IconButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.testTag("delete_spare_key_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete spare key record", tint = OpsCrimson)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Track physical spare keys currently kept in the office for this flat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsSteel
                )
                OutlinedTextField(
                    value = unitCode,
                    onValueChange = { unitCode = OpsSuggestionEngine.toUpperCaps(it) },
                    enabled = initial == null,
                    label = { Text("Flat / Unit Code (e.g. M-A04-16)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spare_key_unit_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpringOutlinedButton(
                        onClick = {
                            val current = (countText.trim().toIntOrNull() ?: 0)
                            countText = maxOf(0, current - 1).toString()
                        },
                        border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("spare_key_minus_button")
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = "Decrease spare keys", tint = OpsAmber, modifier = Modifier.size(18.dp))
                    }
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { next ->
                            if (next.length <= 3 && next.all { it.isDigit() }) {
                                countText = next
                            }
                        },
                        label = { Text("Keys in Office") },
                        isError = countText.isNotBlank() && !countValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("spare_key_count_input")
                    )
                    SpringOutlinedButton(
                        onClick = {
                            val current = (countText.trim().toIntOrNull() ?: 0)
                            countText = minOf(99, current + 1).toString()
                        },
                        border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("spare_key_plus_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Increase spare keys", tint = OpsEmerald, modifier = Modifier.size(18.dp))
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Notes (e.g. duplicate cut / cabinet drawer)") },
                    isError = notes.trim().length > 500,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spare_key_notes_input")
                )
                if (parsedCount != null && parsedCount <= 1) {
                    Text(
                        text = if (parsedCount == 0) {
                            "Recorded as NIL (0 spare keys in office — none handed over or all issued)."
                        } else {
                            "Low stock note: 1 spare key remaining in the office."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (parsedCount == 0) OpsSteel else OpsAmber
                    )
                }
            }
        },
        confirmButton = {
            if (canEdit) {
                SpringButton(
                    onClick = {
                        if (parsedCount != null && normalizedUnit.isNotEmpty()) {
                            onSave(normalizedUnit, parsedCount, notes.trim())
                        }
                    },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                    modifier = Modifier.testTag("save_spare_key_button")
                ) {
                    Text("Save Stock", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (canEdit) "Cancel" else "Close", color = OpsSteel)
            }
        }
    )

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Spare Key Record?") },
            text = { Text("Soft-delete office spare key record for ${initial?.unitCode}? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_spare_key_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}
