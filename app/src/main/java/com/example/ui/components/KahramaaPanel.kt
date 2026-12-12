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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WaterDrop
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
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.KahramaaAccountEntity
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

private enum class KahramaaFilterMode(val label: String) {
    ALL("All"),
    COMPLETE("Complete"),
    ACTIVE("Active"),
    DISCONNECTED("Disconnected"),
    VERIFY("Verify")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KahramaaPanel(
    accounts: List<KahramaaAccountEntity>,
    searchQuery: String = "",
    canDeleteRecords: Boolean,
    canEditRecords: Boolean = true,
    onSaveKahramaa: (KahramaaAccountEntity) -> Unit,
    onDeleteKahramaa: (String) -> Unit,
    onOpenLiveIngest: () -> Unit = {},
    onExportCsv: () -> Unit = {},
    onRetrySync: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var sheetOpen by remember { mutableStateOf(false) }
    var sheetSearchQuery by remember { mutableStateOf(searchQuery) }
    var filterMode by remember { mutableStateOf(KahramaaFilterMode.ALL) }
    var showEditDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<KahramaaAccountEntity?>(null) }

    val displayableAccounts = remember(accounts) {
        accounts.filter { it.unitCode.isNotBlank() }.sortedBy { it.unitCode }
    }
    val elecCount = remember(displayableAccounts) {
        displayableAccounts.count { it.electricityMeterNumber.isNotBlank() }
    }
    val waterCount = remember(displayableAccounts) {
        displayableAccounts.count { it.waterMeterNumber.isNotBlank() }
    }
    val completeCount = remember(displayableAccounts) {
        displayableAccounts.count {
            it.kahramaaNumber.isNotBlank() &&
                it.electricityMeterNumber.isNotBlank() &&
                it.waterMeterNumber.isNotBlank()
        }
    }
    val reviewCount = remember(displayableAccounts) {
        displayableAccounts.count { it.hasReviewFlag }
    }
    val outerMatchCount = remember(displayableAccounts, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) displayableAccounts.size
        else displayableAccounts.count { matchesKahramaaQuery(it, q) }
    }

    val bubbleSubtitle = if (searchQuery.trim().isNotBlank()) {
        "$outerMatchCount match \"${searchQuery.trim()}\""
    } else {
        "${displayableAccounts.size} flats • E:$elecCount W:$waterCount"
    }
    val bubbleBadge = when {
        reviewCount > 0 -> "$reviewCount VERIFY"
        completeCount > 0 -> "$completeCount FULL"
        else -> "${displayableAccounts.size} UNITS"
    }
    val bubbleBadgeColor = when {
        reviewCount > 0 -> OpsAmber
        completeCount > 0 -> OpsEmerald
        else -> OpsSteel
    }

    OpsBubbleChip(
        title = "Kahramaa",
        subtitle = bubbleSubtitle,
        icon = Icons.Filled.ElectricBolt,
        accentColor = OpsAmber,
        badgeText = bubbleBadge,
        badgeColor = bubbleBadgeColor,
        compactDual = true,
        onClick = {
            if (searchQuery.isNotBlank()) sheetSearchQuery = searchQuery
            sheetOpen = true
        },
        testTag = "kahramaa_panel",
        modifier = modifier
            .fillMaxWidth()
            .testTag("kahramaa_toggle")
    )

    if (sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val filteredInSheet = remember(displayableAccounts, sheetSearchQuery, filterMode) {
            val q = sheetSearchQuery.trim()
            displayableAccounts.filter { item ->
                val matchesMode = when (filterMode) {
                    KahramaaFilterMode.ALL -> true
                    KahramaaFilterMode.COMPLETE ->
                        item.kahramaaNumber.isNotBlank() &&
                            item.electricityMeterNumber.isNotBlank() &&
                            item.waterMeterNumber.isNotBlank()
                    KahramaaFilterMode.ACTIVE ->
                        item.status.contains("active", ignoreCase = true) ||
                            item.status.contains("connect", ignoreCase = true) ||
                            item.status.contains("occupied", ignoreCase = true)
                    KahramaaFilterMode.DISCONNECTED ->
                        item.status.contains("disconnect", ignoreCase = true) ||
                            item.status.contains("inactive", ignoreCase = true) ||
                            item.status.contains("vacant", ignoreCase = true)
                    KahramaaFilterMode.VERIFY -> item.hasReviewFlag
                }
                matchesMode && (q.isBlank() || matchesKahramaaQuery(item, q))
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
                    .testTag("kahramaa_sheet"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OpsSheetHeader(
                    title = "Kahramaa Utilities",
                    subtitle = "${displayableAccounts.size} flat${if (displayableAccounts.size == 1) "" else "s"} • $elecCount Elec • $waterCount Water",
                    icon = Icons.Filled.ElectricBolt,
                    accentColor = OpsAmber,
                    onDismiss = { sheetOpen = false },
                    closeTestTag = "close_kahramaa_sheet"
                )

                OutlinedTextField(
                    value = sheetSearchQuery,
                    onValueChange = { sheetSearchQuery = it },
                    placeholder = { Text("Search flat (M-A04-16), Kahramaa No., Elec or Water meter...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsAmber) },
                    trailingIcon = {
                        if (sheetSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { sheetSearchQuery = "" },
                                modifier = Modifier.testTag("clear_kahramaa_search")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_sheet_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KahramaaFilterMode.entries.forEach { mode ->
                        val countLabel = when (mode) {
                            KahramaaFilterMode.ALL -> displayableAccounts.size
                            KahramaaFilterMode.COMPLETE -> completeCount
                            KahramaaFilterMode.ACTIVE -> displayableAccounts.count {
                                it.status.contains("active", true) || it.status.contains("connect", true) || it.status.contains("occupied", true)
                            }
                            KahramaaFilterMode.DISCONNECTED -> displayableAccounts.count {
                                it.status.contains("disconnect", true) || it.status.contains("inactive", true) || it.status.contains("vacant", true)
                            }
                            KahramaaFilterMode.VERIFY -> reviewCount
                        }
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = { Text("${mode.label} ($countLabel)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsAmberDeep,
                                selectedLabelColor = OpsAmber
                            ),
                            modifier = Modifier.testTag("kahramaa_filter_${mode.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canEditRecords) {
                        SpringButton(
                            onClick = {
                                editingAccount = null
                                showEditDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("sheet_add_kahramaa_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Flat", fontWeight = FontWeight.Bold)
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
                                .testTag("sheet_upload_kahramaa_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Upload .xlsx", color = OpsCyan)
                        }
                    } else {
                        OpsStatusPill(
                            label = "VIEW-ONLY",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    IconButton(
                        onClick = onExportCsv,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sheet_export_kahramaa_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "Export Kahramaa CSV", tint = OpsAmber)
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
                            Icon(Icons.Filled.ElectricBolt, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(28.dp))
                            Text(
                                text = if (displayableAccounts.isEmpty()) {
                                    "No Kahramaa flat records uploaded yet."
                                } else {
                                    "No Kahramaa records match the current filter."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                            Text(
                                text = "Tap \"Upload .xlsx\" to import your Kahramaa meter sheet for all flats, or tap \"Add Flat\" to enter one manually.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsSteel
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 430.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        items(filteredInSheet, key = { it.unitCode }) { item ->
                            KahramaaUnitCard(
                                item = item,
                                onClick = {
                                    editingAccount = item
                                    showEditDialog = true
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
        KahramaaEditDialog(
            initial = editingAccount,
            canDelete = canDeleteRecords && editingAccount != null,
            canEdit = canEditRecords,
            onDismiss = {
                showEditDialog = false
                editingAccount = null
            },
            onSave = { entity ->
                onSaveKahramaa(entity)
                showEditDialog = false
                editingAccount = null
            },
            onDelete = editingAccount?.let { target ->
                {
                    onDeleteKahramaa(target.unitCode)
                    showEditDialog = false
                    editingAccount = null
                }
            }
        )
    }
}

private fun matchesKahramaaQuery(item: KahramaaAccountEntity, q: String): Boolean =
    item.unitCode.contains(q, ignoreCase = true) ||
        item.kahramaaNumber.contains(q, ignoreCase = true) ||
        item.electricityMeterNumber.contains(q, ignoreCase = true) ||
        item.waterMeterNumber.contains(q, ignoreCase = true) ||
        item.accountHolderName.contains(q, ignoreCase = true) ||
        item.status.contains(q, ignoreCase = true) ||
        item.notes.contains(q, ignoreCase = true)

@Composable
private fun KahramaaUnitCard(
    item: KahramaaAccountEntity,
    onClick: () -> Unit,
    onRetrySync: () -> Unit
) {
    val isDisconnected = item.status.contains("disconnect", true) || item.status.contains("inactive", true)
    val needsVerify = item.hasReviewFlag
    val borderColor = when {
        isDisconnected -> OpsCrimson.copy(alpha = 0.7f)
        needsVerify -> OpsAmber.copy(alpha = 0.7f)
        else -> OpsBorder
    }
    val statusBg = when {
        isDisconnected -> OpsCrimsonSurface
        needsVerify -> OpsAmberDeep
        item.status.isNotBlank() -> OpsEmeraldDeep
        else -> OpsCyanDeep
    }
    val statusFg = when {
        isDisconnected -> OpsCrimsonText
        needsVerify -> OpsAmber
        item.status.isNotBlank() -> OpsEmerald
        else -> OpsCyan
    }
    val statusLabel = when {
        item.status.isNotBlank() && needsVerify -> "${item.status.uppercase()} • VERIFY"
        item.status.isNotBlank() -> item.status.uppercase()
        needsVerify -> "VERIFY METERS"
        else -> "METER RECORDED"
    }

    val interaction = remember { MutableInteractionSource() }
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("kahramaa_row_${item.unitCode}")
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
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                OpsStatusPill(
                    label = statusLabel,
                    containerColor = statusBg,
                    contentColor = statusFg
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("KAHRAMAA NO.", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                    Text(
                        text = item.kahramaaNumber.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                        color = OpsWhite
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Filled.ElectricBolt, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(12.dp))
                        Text("ELEC METER", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                    }
                    Text(
                        text = item.electricityMeterNumber.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                        color = OpsAmber
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Filled.WaterDrop, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(12.dp))
                        Text("WATER METER", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                    }
                    Text(
                        text = item.waterMeterNumber.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                        color = OpsCyan
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val metaText = listOfNotNull(
                    item.accountHolderName.takeIf { it.isNotBlank() },
                    item.notes.takeIf { it.isNotBlank() },
                    item.updatedAtMillis.takeIf { it > 0L }?.let { "Updated ${OpsDateTime.todayDisplay(it)}" }
                ).joinToString(" • ").ifBlank { "Tap to edit utility details" }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpsSteel,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                RecordSyncBadge(
                    syncStatus = item.syncStatus,
                    syncError = item.syncError,
                    onRetrySync = onRetrySync
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KahramaaEditDialog(
    initial: KahramaaAccountEntity?,
    canDelete: Boolean,
    canEdit: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (KahramaaAccountEntity) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var unitCode by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.unitCode.orEmpty())) }
    var kahramaaNumber by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.kahramaaNumber.orEmpty())) }
    var electricityMeter by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.electricityMeterNumber.orEmpty())) }
    var waterMeter by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.waterMeterNumber.orEmpty())) }
    var accountHolder by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.accountHolderName.orEmpty())) }
    var status by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.status.orEmpty())) }
    var notes by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial?.notes.orEmpty())) }
    var confirmDelete by remember { mutableStateOf(false) }

    val normalizedUnit = normalizeSpareUnitCode(unitCode)
    val canSave = normalizedUnit.isNotEmpty() && notes.trim().length <= 500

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
                    text = if (initial == null) "Add Kahramaa Details" else "Kahramaa • ${initial.unitCode}",
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (canDelete && onDelete != null) {
                    IconButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.testTag("delete_kahramaa_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Kahramaa record", tint = OpsCrimson)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = unitCode,
                    onValueChange = { unitCode = OpsSuggestionEngine.toUpperCaps(it) },
                    enabled = initial == null,
                    label = { Text("Flat / Unit Code (e.g. M-A04-16)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_unit_input")
                )
                OutlinedTextField(
                    value = kahramaaNumber,
                    onValueChange = { kahramaaNumber = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Kahramaa No. / Account No.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_no_input")
                )
                OutlinedTextField(
                    value = electricityMeter,
                    onValueChange = { electricityMeter = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Electricity Meter No.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_elec_input")
                )
                OutlinedTextField(
                    value = waterMeter,
                    onValueChange = { waterMeter = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Water Meter No.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_water_input")
                )
                OutlinedTextField(
                    value = accountHolder,
                    onValueChange = { accountHolder = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Account Holder / Tenant") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_holder_input")
                )
                OutlinedTextField(
                    value = status,
                    onValueChange = { status = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Status (e.g. Active / Disconnected)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_status_input")
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("ACTIVE", "TENANT", "COMPANY", "DISCONNECTED").forEach { preset ->
                        FilterChip(
                            selected = status.equals(preset, ignoreCase = true),
                            onClick = { status = preset },
                            label = { Text(preset) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            )
                        )
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = OpsSuggestionEngine.toUpperCaps(it) },
                    label = { Text("Notes / Premises ID / Remarks") },
                    isError = notes.trim().length > 500,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kahramaa_notes_input")
                )
            }
        },
        confirmButton = {
            if (canEdit) {
                SpringButton(
                    onClick = {
                        if (normalizedUnit.isNotEmpty()) {
                            onSave(
                                KahramaaAccountEntity(
                                    unitCode = normalizedUnit,
                                    kahramaaNumber = kahramaaNumber.trim(),
                                    electricityMeterNumber = electricityMeter.trim(),
                                    waterMeterNumber = waterMeter.trim(),
                                    accountHolderName = accountHolder.trim(),
                                    status = status.trim(),
                                    notes = notes.trim()
                                )
                            )
                        }
                    },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                    modifier = Modifier.testTag("save_kahramaa_button")
                ) {
                    Text("Save Kahramaa", fontWeight = FontWeight.Bold)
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
            title = { Text("Delete Kahramaa Record?") },
            text = { Text("Soft-delete Kahramaa utility record for ${initial?.unitCode}? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_kahramaa_button")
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
