package com.example.ui.components

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Accessible
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.data.SiteUnitCatalog
import com.example.data.db.AuditLogEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderEntity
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
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite

private enum class DossierFilterMode(val label: String) {
    ALL("All"),
    MOVE_IN("Move-In"),
    UNRETURNED("Unreturned"),
    KAHRAMAA("Kahramaa"),
    WORK_ORDERS("Work Orders"),
    MAINTENANCE("Maint."),
    ACCESSIBLE("Disability"),
    TWO_BR("2BR"),
    THREE_BR("3BR")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TenantDossierSheet(
    keys: List<KeyRegisterEntity>,
    spareKeys: List<SpareKeyInventoryEntity>,
    kahramaaAccounts: List<KahramaaAccountEntity>,
    visitors: List<VisitorDayEntity>,
    maintenanceRequests: List<MaintenanceRequestEntity>,
    sportsBookings: List<SportsBookingEntity>,
    auditLogs: List<AuditLogEntity>,
    onRevealPii: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
    workOrders: List<WorkOrderEntity> = emptyList()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(DossierFilterMode.ALL) }
    var selectedDossierId by remember { mutableStateOf<String?>(null) }
    var showBuildingGuide by remember { mutableStateOf(false) }

    var allDossiers by remember { mutableStateOf<List<TenantFlatDossier>>(emptyList()) }
    var isBuildingDossiers by remember { mutableStateOf(true) }
    var filterCounts by remember { mutableStateOf<Map<DossierFilterMode, Int>>(emptyMap()) }
    var filteredDossiers by remember { mutableStateOf<List<TenantFlatDossier>>(emptyList()) }

    LaunchedEffect(
        keys,
        spareKeys,
        kahramaaAccounts,
        visitors,
        maintenanceRequests,
        sportsBookings,
        auditLogs,
        workOrders
    ) {
        isBuildingDossiers = allDossiers.isEmpty()
        val (built, counts) = withContext(Dispatchers.Default) {
            val dossiers = TenantDossierAggregator.buildDossiers(
                keys = keys,
                spareKeys = spareKeys,
                kahramaaAccounts = kahramaaAccounts,
                visitors = visitors,
                maintenanceRequests = maintenanceRequests,
                sportsBookings = sportsBookings,
                auditLogs = auditLogs,
                accessibilityRecords = SiteUnitCatalog.ACCESSIBILITY_RESIDENTS,
                workOrders = workOrders
            )
            var moveIn = 0
            var unreturned = 0
            var kahramaa = 0
            var wo = 0
            var maint = 0
            var accessible = 0
            var twoBr = 0
            var threeBr = 0
            dossiers.forEach { d ->
                if (d.moveInEntry != null || d.moveInKeysGivenCount > 0) moveIn++
                if (d.unreturnedAlertCount > 0) unreturned++
                if (d.kahramaa != null) kahramaa++
                if (d.workOrders.isNotEmpty()) wo++
                if (d.maintenanceRequests.isNotEmpty()) maint++
                if (d.accessibilityRecord != null) accessible++
                when (d.bedroomCount) {
                    2 -> twoBr++
                    3 -> threeBr++
                }
            }
            val map = mapOf(
                DossierFilterMode.ALL to dossiers.size,
                DossierFilterMode.MOVE_IN to moveIn,
                DossierFilterMode.UNRETURNED to unreturned,
                DossierFilterMode.KAHRAMAA to kahramaa,
                DossierFilterMode.WORK_ORDERS to wo,
                DossierFilterMode.MAINTENANCE to maint,
                DossierFilterMode.ACCESSIBLE to accessible,
                DossierFilterMode.TWO_BR to twoBr,
                DossierFilterMode.THREE_BR to threeBr
            )
            dossiers to map
        }
        allDossiers = built
        filterCounts = counts
        isBuildingDossiers = false
    }

    val selectedDossier = remember(allDossiers, selectedDossierId) {
        selectedDossierId?.let { id -> allDossiers.firstOrNull { it.id == id } }
    }

    LaunchedEffect(allDossiers, searchQuery, filterMode) {
        filteredDossiers = withContext(Dispatchers.Default) {
            allDossiers.filter { d ->
                val filterOk = when (filterMode) {
                    DossierFilterMode.ALL -> true
                    DossierFilterMode.MOVE_IN -> d.moveInEntry != null || d.moveInKeysGivenCount > 0
                    DossierFilterMode.UNRETURNED -> d.unreturnedAlertCount > 0
                    DossierFilterMode.KAHRAMAA -> d.kahramaa != null
                    DossierFilterMode.WORK_ORDERS -> d.workOrders.isNotEmpty()
                    DossierFilterMode.MAINTENANCE -> d.maintenanceRequests.isNotEmpty()
                    DossierFilterMode.ACCESSIBLE -> d.accessibilityRecord != null
                    DossierFilterMode.TWO_BR -> d.bedroomCount == 2
                    DossierFilterMode.THREE_BR -> d.bedroomCount == 3
                }
                filterOk && d.matchesQuery(searchQuery)
            }
        }
    }

    BackHandler(enabled = selectedDossier != null) {
        selectedDossierId = null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsObsidian,
        contentColor = OpsWhite,
        modifier = Modifier.testTag("tenant_dossier_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Sheet Bar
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
                    if (selectedDossier != null) {
                        IconButton(
                            onClick = { selectedDossierId = null },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tenant_dossier_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to search results",
                                tint = OpsCyan
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PersonSearch,
                            contentDescription = "Tenant and flat dossier search",
                            tint = OpsCyan
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (selectedDossier != null) {
                                "${selectedDossier.flatUnitCode} • Full Dossier"
                            } else {
                                "Tenant & Flat Dossier Search"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = OpsWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (selectedDossier != null) {
                                val tenantPart = selectedDossier.primaryTenantTitle
                                if (tenantPart.isNotBlank()) {
                                    "$tenantPart • ${selectedDossier.totalRecordCount} linked records"
                                } else {
                                    "${selectedDossier.totalRecordCount} linked records"
                                }
                            } else {
                                "${allDossiers.size} flats & tenants • Keys, WO, Kahramaa, Maint & Sports"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (selectedDossier == null) {
                    IconButton(
                        onClick = { showBuildingGuide = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tenant_dossier_building_guide_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Apartment,
                            contentDescription = "View 31 buildings unit-type guide",
                            tint = OpsAmber
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tenant_dossier_close_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close tenant dossier", tint = OpsSteel)
                }
            }

            if (selectedDossier != null) {
                TenantDossierDetailView(
                    dossier = selectedDossier,
                    onRevealPii = onRevealPii,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
                // Search Bar + Filter Chips
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text("Search flat (M-A01-14), tenant, T-Code, QID, Kahramaa/meter, WO#...")
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsCyan) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tenant_dossier_clear_search")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tenant_dossier_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DossierFilterMode.entries.forEach { mode ->
                        val count = filterCounts[mode] ?: 0
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = { Text("${mode.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = when (mode) {
                                    DossierFilterMode.UNRETURNED -> OpsCrimsonSurface
                                    DossierFilterMode.KAHRAMAA, DossierFilterMode.ACCESSIBLE, DossierFilterMode.TWO_BR -> OpsAmberDeep
                                    else -> OpsCyanDeep
                                },
                                selectedLabelColor = when (mode) {
                                    DossierFilterMode.UNRETURNED -> OpsCrimsonText
                                    DossierFilterMode.KAHRAMAA, DossierFilterMode.ACCESSIBLE, DossierFilterMode.TWO_BR -> OpsAmber
                                    else -> OpsCyan
                                }
                            ),
                            modifier = Modifier.testTag("tenant_dossier_filter_${mode.name.lowercase()}")
                        )
                    }
                }

                if (isBuildingDossiers) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = OpsCyan,
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = "Indexing flat & tenant records...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = OpsSteel
                            )
                        }
                    }
                } else if (filteredDossiers.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel, modifier = Modifier.size(28.dp))
                            Text(
                                text = "No matching tenant or flat records",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                            Text(
                                text = "Try a flat code like M-A04-16, tenant name, T-Code, QID, or meter number.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = filteredDossiers,
                            key = { it.id }
                        ) { dossier ->
                            val interaction = remember { MutableInteractionSource() }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (dossier.unreturnedAlertCount > 0) {
                                        OpsCrimsonSurface
                                    } else {
                                        OpsConsoleElevated
                                    }
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        dossier.unreturnedAlertCount > 0 -> OpsCrimson.copy(alpha = 0.65f)
                                        dossier.kahramaa != null -> OpsAmber.copy(alpha = 0.38f)
                                        else -> OpsBorder
                                    }
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = interaction,
                                        indication = ripple()
                                    ) { selectedDossierId = dossier.id }
                                    .testTag("tenant_dossier_card_${dossier.flatUnitCode}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                            OpsStatusPill(
                                                label = dossier.flatUnitCode,
                                                containerColor = OpsCyanDeep,
                                                contentColor = OpsCyan
                                            )
                                            if (dossier.primaryTenantTitle.isNotBlank()) {
                                                Text(
                                                    text = dossier.primaryTenantTitle,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = OpsWhite,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (dossier.unreturnedAlertCount > 0) {
                                            OpsStatusPill(
                                                label = "${dossier.unreturnedAlertCount} ALERT",
                                                containerColor = OpsCrimson.copy(alpha = 0.25f),
                                                contentColor = OpsCrimsonText
                                            )
                                        } else {
                                            OpsStatusPill(
                                                label = "${dossier.totalRecordCount} REC",
                                                containerColor = OpsConsole,
                                                contentColor = OpsSteel
                                            )
                                        }
                                    }

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        dossier.bedroomCount?.let { br ->
                                            OpsStatusPill(
                                                label = "${br}BR",
                                                containerColor = if (br == 2) OpsAmberDeep else OpsCrimsonSurface,
                                                contentColor = if (br == 2) OpsAmber else OpsCrimsonText
                                            )
                                        }
                                        if (dossier.accessibilityRecord != null) {
                                            OpsStatusPill(
                                                label = "PWD Priority",
                                                containerColor = OpsAmberDeep,
                                                contentColor = OpsAmber
                                            )
                                        }
                                        if (dossier.moveInDateDisplay.isNotBlank()) {
                                            OpsStatusPill(
                                                label = "Move-In ${dossier.moveInDateDisplay}",
                                                containerColor = OpsEmeraldDeep,
                                                contentColor = OpsEmerald
                                            )
                                        }
                                        if (dossier.tCodes.isNotEmpty()) {
                                            OpsStatusPill(
                                                label = dossier.tCodes.joinToString(", "),
                                                containerColor = OpsConsole,
                                                contentColor = OpsCyan
                                            )
                                        }
                                        if (dossier.totalKeysGivenCount > 0) {
                                            OpsStatusPill(
                                                label = "${dossier.totalKeysGivenCount} Keys Given",
                                                containerColor = OpsConsole,
                                                contentColor = OpsWhite
                                            )
                                        }
                                        dossier.spareKey?.let { sp ->
                                            OpsStatusPill(
                                                label = if (sp.officeKeyCount == 0) "Office NIL (0)" else "Office ${sp.officeKeyCount} Spare",
                                                containerColor = if (sp.officeKeyCount == 0) OpsAmberDeep else OpsEmeraldDeep,
                                                contentColor = if (sp.officeKeyCount == 0) OpsAmber else OpsEmerald
                                            )
                                        }
                                        dossier.kahramaa?.let { km ->
                                            val kmShort = km.kahramaaNumber.ifBlank {
                                                km.electricityMeterNumber.ifBlank { "Linked" }
                                            }
                                            OpsStatusPill(
                                                label = "KM: $kmShort",
                                                containerColor = OpsAmberDeep,
                                                contentColor = OpsAmber
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Keys: ${dossier.keyEntries.size} • WO: ${dossier.workOrders.size} • Maint: ${dossier.maintenanceRequests.size} • Viewings: ${dossier.visitorDays.size} • Sports: ${dossier.sportsBookings.size}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsSteel,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (dossier.kahramaa != null) {
                                                Icon(Icons.Filled.ElectricBolt, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(14.dp))
                                            }
                                            Icon(Icons.Filled.Key, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = "Open",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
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

    if (showBuildingGuide) {
        SiteBuildingGuideDialog(
            onDismiss = { showBuildingGuide = false },
            onSelectBuilding = { bldgCode ->
                searchQuery = bldgCode
                filterMode = DossierFilterMode.ALL
                showBuildingGuide = false
            },
            onSelectAccessibility = {
                searchQuery = ""
                filterMode = DossierFilterMode.ACCESSIBLE
                showBuildingGuide = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteBuildingGuideDialog(
    onDismiss: () -> Unit,
    onSelectBuilding: (String) -> Unit,
    onSelectAccessibility: () -> Unit
) {
    val zones = listOf("A", "B", "C", "D", "E", "F")
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpsConsole,
        titleContentColor = OpsWhite,
        textContentColor = OpsSteel,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Apartment, contentDescription = null, tint = OpsAmber)
                Text("MM Buildings & Accessibility")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OpsStatusPill(
                        label = "2BR: ${SiteUnitCatalog.TWO_BEDROOM_BUILDINGS.size} Bldgs",
                        containerColor = OpsAmberDeep,
                        contentColor = OpsAmber
                    )
                    OpsStatusPill(
                        label = "3BR: ${SiteUnitCatalog.THREE_BEDROOM_BUILDINGS.size} Bldgs",
                        containerColor = OpsCrimsonSurface,
                        contentColor = OpsCrimsonText
                    )
                    OpsStatusPill(
                        label = "PWD: ${SiteUnitCatalog.ACCESSIBILITY_RESIDENTS.size} Units",
                        containerColor = OpsEmeraldDeep,
                        contentColor = OpsEmerald
                    )
                }
                Text(
                    text = "Tap any building to filter flats in Dossier Search:",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsSteel
                )
                zones.forEach { zone ->
                    val bldgs = SiteUnitCatalog.ALL_BUILDINGS.filter { it.zone == zone }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Zone $zone",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OpsSteel
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            bldgs.forEach { spec ->
                                val isTwoBr = spec.bedroomCount == 2
                                Surface(
                                    onClick = { onSelectBuilding(spec.buildingCode) },
                                    color = if (isTwoBr) OpsAmberDeep else OpsCrimsonSurface,
                                    contentColor = if (isTwoBr) OpsAmber else OpsCrimsonText,
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(
                                        1.dp,
                                        (if (isTwoBr) OpsAmber else OpsCrimson).copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("site_guide_bldg_${spec.buildingCode}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = spec.buildingCode,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = spec.shortBadge,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = OpsBorder)
                SpringButton(
                    onClick = onSelectAccessibility,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmberDeep, contentColor = OpsAmber),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("site_guide_open_accessibility")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Accessible, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View ${SiteUnitCatalog.ACCESSIBILITY_RESIDENTS.size} Person-w/-Disability Flats", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = OpsCyan)
            }
        }
    )
}

