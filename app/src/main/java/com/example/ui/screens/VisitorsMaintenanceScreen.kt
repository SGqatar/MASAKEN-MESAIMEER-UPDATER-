package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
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
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.produceState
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
import com.example.data.OpsDateTime
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStage
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.IngestTarget
import com.example.ui.MonthlyVisitorSummary
import com.example.ui.components.AnimatedIntCounter
import com.example.ui.components.MaskedSensitiveText
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsGlidingPillTabs
import com.example.ui.components.OpsSheetHeader
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionBar
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.OpsTabItem
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringFloatingActionButton
import com.example.ui.components.SpringListItemContainer
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.springPressScale
import kotlinx.coroutines.launch
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisitorsMaintenanceScreen(
    visitors: List<VisitorDayEntity>,
    maintenance: List<MaintenanceRequestEntity>,
    visitorQuery: String,
    maintenanceQuery: String,
    onVisitorQueryChange: (String) -> Unit,
    onMaintenanceQueryChange: (String) -> Unit,
    onPlusOneVisitor: () -> Unit,
    onPlusOneViewing: (String) -> Unit,
    onSaveVisitorDay: (VisitorDayEntity) -> Unit,
    onSaveMaintenance: (MaintenanceRequestEntity) -> Unit,
    onDeleteMaintenance: (Int) -> Unit,
    canDeleteRecords: Boolean = false,
    canEditRecords: Boolean = true,
    onOpenLiveIngest: (IngestTarget) -> Unit,
    onExportVisitorsCsv: () -> Unit,
    onExportMaintenanceCsv: () -> Unit,
    onRevealPii: (String, String, String) -> Unit = { _, _, _ -> },
    workOrders: List<WorkOrderEntity> = emptyList(),
    allWorkOrders: List<WorkOrderEntity> = workOrders,
    allKeys: List<KeyRegisterEntity> = emptyList(),
    allMaintenanceForLink: List<MaintenanceRequestEntity> = maintenance,
    workOrderQuery: String = "",
    workOrderStageFilter: WorkOrderStage = WorkOrderStage.ALL,
    onWorkOrderQueryChange: (String) -> Unit = {},
    onWorkOrderStageFilterChange: (WorkOrderStage) -> Unit = {},
    onAllocateNextWorkOrderSn: suspend () -> Int = { 0 },
    onSaveWorkOrder: (WorkOrderEntity) -> Unit = {},
    onDeleteWorkOrder: (Int) -> Unit = {},
    onExportWorkOrdersCsv: () -> Unit = {},
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) } // 0 = Visitors, 1 = Maintenance, 2 = Work Orders
    var selectedMonthKey by remember { mutableStateOf<String?>(null) }
    var showMonthlyRollupSheet by remember { mutableStateOf(false) }
    var showAddViewingDialog by remember { mutableStateOf(false) }
    var editingVisitorDay by remember { mutableStateOf<VisitorDayEntity?>(null) }
    var editingMaintenance by remember { mutableStateOf<MaintenanceRequestEntity?>(null) }
    var editingWorkOrder by remember { mutableStateOf<WorkOrderEntity?>(null) }
    var linkedWorkOrderDialog by remember { mutableStateOf<WorkOrderEntity?>(null) }

    BackHandler(enabled = activeTab != 0) {
        activeTab = 0
    }

    val todayIso = remember { OpsDateTime.todayIso() }
    val todayDisplay = remember { OpsDateTime.todayDisplay() }
    val currentYear = remember { OpsDateTime.currentYear() }
    val visibleVisitors = remember(visitors, todayIso) {
        visitors.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
    }
    val todayRecord = remember(visibleVisitors, todayIso) { visibleVisitors.firstOrNull { it.dateIso == todayIso } }
    val monthlySummaries = remember(visibleVisitors) {
        visibleVisitors.groupBy { it.monthKey }
            .entries
            .sortedByDescending { it.key }
            .map { (key, list) ->
                MonthlyVisitorSummary(
                    monthKey = key,
                    monthLabel = OpsDateTime.formatMonthSummaryLabel(key),
                    totalVisitors = list.sumOf { it.visitorCount },
                    totalViewings = list.sumOf { it.viewingCount },
                    daysLogged = list.size
                )
            }
    }
    val displayedVisitors = remember(visibleVisitors, selectedMonthKey, visitorQuery) {
        val m = selectedMonthKey
        val q = visitorQuery.trim().lowercase()
        visibleVisitors
            .filter { day ->
                val matchesMonth = m == null || day.monthKey == m
                if (!matchesMonth) return@filter false
                if (q.isBlank()) return@filter true
                day.dateIso.lowercase().contains(q) ||
                    day.displayDate.lowercase().contains(q) ||
                    day.flatDetails.lowercase().contains(q) ||
                    day.notes.lowercase().contains(q) ||
                    OpsDateTime.formatForDisplay(day.dateIso).lowercase().contains(q)
            }
            .sortedByDescending { it.dateIso }
    }
    val displayedMaintenance = remember(maintenance) {
        maintenance.sortedWithLatestDateFirst()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = OpsObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (canEditRecords) {
                SpringFloatingActionButton(
                    onClick = {
                        when (activeTab) {
                            0 -> {
                                val nowIso = OpsDateTime.todayIso()
                                editingVisitorDay = VisitorDayEntity(
                                    dateIso = nowIso,
                                    displayDate = OpsDateTime.todayDisplay(),
                                    monthKey = OpsDateTime.currentMonthKey(),
                                    visitorCount = 0,
                                    viewingCount = 0,
                                    flatDetails = ""
                                )
                            }
                            1 -> {
                                editingMaintenance = MaintenanceRequestEntity(
                                    sn = 0,
                                    date = OpsDateTime.todayIso(),
                                    names = "",
                                    phoneNumber = "",
                                    workOrderNumber = "",
                                    qidNumber = "",
                                    flatDetails = "",
                                    requestDetails = ""
                                )
                            }
                            else -> {
                                scope.launch {
                                    val nextSn = onAllocateNextWorkOrderSn()
                                    editingWorkOrder = WorkOrderEntity(
                                        sn = 0,
                                        workOrderNumber = if (nextSn > 0) "WO-${1000 + nextSn}" else "",
                                        requestDate = OpsDateTime.todayIso(),
                                        category = WorkOrderCategory.OTHER,
                                        requestedVia = "Waseef Landline",
                                        pmRepName = WorkOrderReps.MR_SHAJITH,
                                        handedToName = WorkOrderReps.MR_SANDEEP
                                    )
                                }
                            }
                        }
                    },
                    containerColor = when (activeTab) {
                        0 -> OpsCyan
                        1 -> OpsAmber
                        else -> OpsEmerald
                    },
                    contentColor = OpsObsidian,
                    modifier = Modifier.testTag("fab_visitors_maintenance")
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = when (activeTab) {
                            0 -> "Add Visitor Day"
                            1 -> "New Maintenance Request"
                            else -> "New Work Order"
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        val reducedMotion = LocalReducedMotion.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PM Visitors & Maintenance",
                        style = MaterialTheme.typography.headlineMedium,
                        color = OpsWhite,
                        modifier = Modifier.weight(1f)
                    )
                    if (!canEditRecords) {
                        Spacer(Modifier.width(8.dp))
                        OpsStatusPill(
                            label = "VIEW-ONLY",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = when (activeTab) {
                            0 -> onExportVisitorsCsv
                            1 -> onExportMaintenanceCsv
                            else -> onExportWorkOrdersCsv
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_vm_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "Export CSV", tint = OpsAmber)
                    }
                }

                OpsGlidingPillTabs(
                    tabs = listOf(
                        OpsTabItem(
                            label = "Visitors ($currentYear)",
                            badge = "${displayedVisitors.size}",
                            testTag = "tab_pm_visitors"
                        ),
                        OpsTabItem(
                            label = "Maintenance",
                            badge = "${maintenance.size}",
                            testTag = "tab_maintenance_log"
                        ),
                        OpsTabItem(
                            label = "Work Orders",
                            badge = "${allWorkOrders.size}",
                            testTag = "tab_work_orders"
                        )
                    ),
                    selectedIndex = activeTab,
                    onSelect = { activeTab = it },
                    activeAccent = when (activeTab) {
                        0 -> OpsCyan
                        1 -> OpsAmber
                        else -> OpsEmerald
                    },
                    activeContainer = when (activeTab) {
                        0 -> OpsCyanDeep
                        1 -> OpsAmberDeep
                        else -> OpsEmeraldDeep
                    }
                )
            }

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val forward = targetState > initialState
                        val enterOffset = if (forward) 1 else -1
                        val exitOffset = -enterOffset
                        (slideInHorizontally(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            initialOffsetX = { it * enterOffset / 3 }
                        ) + fadeIn(tween(180))) togetherWith (slideOutHorizontally(
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            targetOffsetX = { it * exitOffset / 4 }
                        ) + fadeOut(tween(140)))
                    }
                },
                modifier = Modifier.weight(1f),
                label = "visitorsMaintenanceTabTransition"
            ) { tab ->
                if (tab == 0) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Today's Quick Actions (+1 Visitor / +1 Viewing)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.4f)),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Today: ${todayRecord?.let { OpsDateTime.formatForDisplay(it.dateIso).ifBlank { it.displayDate } } ?: todayDisplay}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OpsWhite,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                OpsStatusPill(
                                    label = if (canEditRecords) "QUICK LOG" else "TODAY SUMMARY",
                                    containerColor = if (canEditRecords) OpsCyanDeep else OpsAmberDeep,
                                    contentColor = if (canEditRecords) OpsCyan else OpsAmber
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Visitors", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                    AnimatedIntCounter(
                                        targetValue = todayRecord?.visitorCount ?: 0,
                                        color = OpsCyan
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Viewings", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                    AnimatedIntCounter(
                                        targetValue = todayRecord?.viewingCount ?: 0,
                                        color = OpsAmber
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Flats Viewed: ${todayRecord?.flatDetails ?: "-"}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsSteel
                            )
                            if (canEditRecords) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    SpringButton(
                                        onClick = onPlusOneVisitor,
                                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("plus_one_visitor_button")
                                    ) {
                                        Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("+1 Visitor", fontWeight = FontWeight.Bold)
                                    }
                                    SpringOutlinedButton(
                                        onClick = { showAddViewingDialog = true },
                                        border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("plus_one_viewing_button")
                                    ) {
                                        Icon(Icons.Filled.HomeWork, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("+1 Viewing", color = OpsAmber)
                                    }
                                }
                            }
                        }
                    }
                }

                // Compact Bubble Tools (Monthly Roll-Ups Sheet & Import .xlsx)
                item {
                    val activeSummary = remember(monthlySummaries, selectedMonthKey) {
                        monthlySummaries.firstOrNull { it.monthKey == selectedMonthKey }
                    }
                    FlowRow(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OpsBubbleChip(
                            title = if (activeSummary != null) activeSummary.monthLabel else "Monthly Roll-Ups",
                            subtitle = if (activeSummary != null) {
                                "${activeSummary.totalVisitors} vis • ${activeSummary.totalViewings} view"
                            } else {
                                "Tap to filter by month"
                            },
                            icon = Icons.Filled.CalendarMonth,
                            accentColor = OpsCyan,
                            badgeText = "${monthlySummaries.size}",
                            highlighted = selectedMonthKey != null,
                            onClick = { showMonthlyRollupSheet = true },
                            testTag = "bubble_monthly_rollups"
                        )
                        if (canEditRecords) {
                            OpsBubbleChip(
                                title = "Import .xlsx",
                                subtitle = "Visitors & Maint sheet",
                                icon = Icons.Filled.UploadFile,
                                accentColor = OpsAmber,
                                onClick = { onOpenLiveIngest(IngestTarget.VISITORS) },
                                testTag = "bubble_vm_import_xlsx"
                            )
                        }
                        if (selectedMonthKey != null) {
                            OpsBubbleChip(
                                title = "Clear Month",
                                subtitle = "Show all months",
                                icon = Icons.Filled.Close,
                                accentColor = OpsEmerald,
                                onClick = { selectedMonthKey = null },
                                testTag = "bubble_clear_month_filter"
                            )
                        }
                    }
                }

                // Search & Quick Date/Unit Chips for PM Visitors
                item {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = visitorQuery,
                            onValueChange = onVisitorQueryChange,
                            placeholder = { Text("Filter visitors by date or flat (e.g. M-C13-16)...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("visitor_search_input")
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = visitorQuery.isBlank(),
                                onClick = { onVisitorQueryChange("") },
                                label = { Text("All") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = OpsConsole,
                                    labelColor = OpsSteel,
                                    selectedContainerColor = OpsCyanDeep,
                                    selectedLabelColor = OpsCyan
                                ),
                                modifier = Modifier.testTag("visitor_chip_all")
                            )
                            listOf(todayDisplay, "M-C13-16", "M-C15-21", "M-F30-18", "M-D18-41").forEach { tag ->
                                val selectedTag = visitorQuery.equals(tag, ignoreCase = true)
                                FilterChip(
                                    selected = selectedTag,
                                    onClick = { onVisitorQueryChange(if (selectedTag) "" else tag) },
                                    label = { Text(tag) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = OpsConsole,
                                        labelColor = OpsSteel,
                                        selectedContainerColor = if (tag == todayDisplay) OpsAmberDeep else OpsCyanDeep,
                                        selectedLabelColor = if (tag == todayDisplay) OpsAmber else OpsCyan
                                    ),
                                    modifier = Modifier.testTag(if (tag == todayDisplay) "visitor_chip_today" else "visitor_chip_$tag")
                                )
                            }
                        }
                    }
                }

                // Daily Visitor Rows
                itemsIndexed(
                    items = displayedVisitors,
                    key = { _, day -> day.dateIso },
                    contentType = { _, _ -> "visitor_row" }
                ) { index, day ->
                    SpringListItemContainer(itemKey = day.dateIso, index = index) {
                        val rowInteraction = remember { MutableInteractionSource() }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("visitor_row_${day.dateIso}")
                                .clickable(
                                    interactionSource = rowInteraction,
                                    indication = androidx.compose.material3.ripple()
                                ) { editingVisitorDay = day }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = OpsDateTime.formatForDisplay(day.dateIso).ifBlank { day.displayDate },
                                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsWhite
                                        )
                                        if (day.hasReviewFlag) {
                                            OpsStatusPill(
                                                label = if (day.dateNeedsReview) "DATE NEEDS REVIEW" else "NEEDS REVIEW",
                                                containerColor = OpsAmberDeep,
                                                contentColor = OpsAmber
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Flats: ${day.flatDetails.ifBlank { "-" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsSteel
                                    )
                                    if (day.notes.isNotBlank()) {
                                        Text(
                                            text = day.notes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsSteel.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    OpsStatusPill(
                                        label = "${day.visitorCount} VIS",
                                        containerColor = OpsCyanDeep,
                                        contentColor = OpsCyan
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    OpsStatusPill(
                                        label = "${day.viewingCount} VIEW",
                                        containerColor = OpsEmeraldDeep,
                                        contentColor = OpsEmerald
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    RecordSyncBadge(
                                        syncStatus = day.syncStatus,
                                        syncError = day.syncError
                                    )
                                }
                            }
                        }
                    }
                }
                    }
                } else if (tab == 1) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                // Maintenance Utility Bubble Strip + Search
                item {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (canEditRecords) {
                                OpsBubbleChip(
                                    title = "Import .xlsx",
                                    subtitle = "Update Maint log",
                                    icon = Icons.Filled.UploadFile,
                                    accentColor = OpsAmber,
                                    onClick = { onOpenLiveIngest(IngestTarget.MAINTENANCE) },
                                    testTag = "bubble_maint_import_xlsx"
                                )
                            }
                            OpsBubbleChip(
                                title = "Export CSV",
                                subtitle = "${maintenance.size} requests",
                                icon = Icons.Filled.Download,
                                accentColor = OpsCyan,
                                onClick = onExportMaintenanceCsv,
                                testTag = "bubble_maint_export_csv"
                            )
                        }
                        OutlinedTextField(
                            value = maintenanceQuery,
                            onValueChange = onMaintenanceQueryChange,
                            placeholder = { Text("Search WO#, QID, flat, resident, or issue...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("maintenance_search_input")
                        )
                    }
                }

                itemsIndexed(
                    items = displayedMaintenance,
                    key = { _, item -> item.sn },
                    contentType = { _, _ -> "maintenance_row" }
                ) { index, item ->
                    SpringListItemContainer(itemKey = item.sn, index = index) {
                        val maintInteraction = remember { MutableInteractionSource() }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("maintenance_row_${item.sn}")
                                .clickable(
                                    interactionSource = maintInteraction,
                                    indication = androidx.compose.material3.ripple()
                                ) { editingMaintenance = item }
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
                                        Icon(Icons.Filled.Build, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(18.dp))
                                        val yearTag = OpsDateTime.yearOf(item.date)?.toString() ?: ""
                                        val displaySn = if (yearTag.isNotEmpty()) "$yearTag #${item.sn}" else "SN #${item.sn}"
                                        Text(
                                            text = "$displaySn • ${item.workOrderNumber}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = OpsTabularFontFamily),
                                            color = OpsAmber
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (item.hasReviewFlag) {
                                            OpsStatusPill(
                                                label = if (item.dateNeedsReview) "DATE NEEDS REVIEW" else "NEEDS REVIEW",
                                                containerColor = OpsAmberDeep,
                                                contentColor = OpsAmber
                                            )
                                        }
                                        OpsStatusPill(
                                            label = item.flatDetails.ifBlank { "-" },
                                            containerColor = OpsCyanDeep,
                                            contentColor = OpsCyan
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = item.requestDetails,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OpsWhite
                                )
                                Spacer(Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${OpsDateTime.formatForDisplay(item.date)}  |  ${item.names.ifBlank { "-" }}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsSteel,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                    MaskedSensitiveText(
                                        labelPrefix = "Tel: ",
                                        rawValue = item.phoneNumber,
                                        onReveal = { onRevealPii("MAINTENANCE", item.sn.toString(), "phoneNumber") },
                                        testTag = "mask_maint_phone_${item.sn}"
                                    )
                                    MaskedSensitiveText(
                                        labelPrefix = "QID: ",
                                        rawValue = item.qidNumber,
                                        onReveal = { onRevealPii("MAINTENANCE", item.sn.toString(), "qidNumber") },
                                        testTag = "mask_maint_qid_${item.sn}"
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                val linkedWo = remember(item.workOrderNumber, allWorkOrders) {
                                    WorkOrderLinker.findLinkedWorkOrderForMaintenance(item, allWorkOrders)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (linkedWo != null) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (linkedWo.tenantSigned) OpsEmeraldDeep else OpsAmberDeep,
                                            border = BorderStroke(
                                                1.dp,
                                                (if (linkedWo.tenantSigned) OpsEmerald else OpsAmber).copy(alpha = 0.6f)
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { linkedWorkOrderDialog = linkedWo }
                                                .testTag("maint_linked_wo_${item.sn}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Link,
                                                    contentDescription = "Open linked Work Order approval",
                                                    tint = if (linkedWo.tenantSigned) OpsEmerald else OpsAmber,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = "${linkedWo.workOrderNumber} • ${linkedWo.lifecycleStage.label}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (linkedWo.tenantSigned) OpsEmerald else OpsAmber
                                                )
                                            }
                                        }
                                    } else {
                                        Spacer(Modifier.width(1.dp))
                                    }
                                    RecordSyncBadge(
                                        syncStatus = item.syncStatus,
                                        syncError = item.syncError
                                    )
                                }
                            }
                        }
                    }
                }
                    }
                } else {
                    WorkOrdersTabContent(
                        filteredWorkOrders = workOrders,
                        allWorkOrders = allWorkOrders,
                        allKeys = allKeys,
                        allMaintenance = allMaintenanceForLink,
                        searchQuery = workOrderQuery,
                        stageFilter = workOrderStageFilter,
                        onSearchQueryChange = onWorkOrderQueryChange,
                        onStageFilterChange = onWorkOrderStageFilterChange,
                        canEditRecords = canEditRecords,
                        onOpenImportXlsx = { onOpenLiveIngest(IngestTarget.WORK_ORDERS) },
                        onExportCsv = onExportWorkOrdersCsv,
                        onEditWorkOrder = { wo -> editingWorkOrder = wo },
                        onRevealPii = onRevealPii
                    )
                }
            }
        }
    }

    if (canEditRecords && showAddViewingDialog) {
        var flatCode by remember { mutableStateOf("") }
        val viewingUnitSuggestions = remember(flatCode, visitors, maintenance) {
            OpsSuggestionEngine.suggestUnits(
                query = flatCode,
                allKeys = emptyList(),
                maintenance = maintenance,
                visitorDays = visitors
            )
        }
        AlertDialog(
            onDismissRequest = { showAddViewingDialog = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Log Apartment Viewing (+1)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = flatCode,
                        onValueChange = { flatCode = OpsSuggestionEngine.toUpperCaps(it) },
                        label = { Text("Flat Details (e.g. M-C16-04)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("viewing_flat_input")
                    )
                    OpsSuggestionBar(
                        suggestions = viewingUnitSuggestions,
                        label = "Flat / Unit Suggestions",
                        onSelect = { flatCode = it },
                        testTagPrefix = "viewing_flat_suggestion"
                    )
                }
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onPlusOneViewing(flatCode.trim())
                        showAddViewingDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                    modifier = Modifier.testTag("confirm_plus_one_viewing")
                ) {
                    Text("Save Viewing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddViewingDialog = false }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }

    editingVisitorDay?.let { target ->
        VisitorDayEditSheet(
            initial = target,
            allMaintenance = maintenance,
            allVisitors = visitors,
            canEdit = canEditRecords,
            onDismiss = { editingVisitorDay = null },
            onSave = { updated ->
                onSaveVisitorDay(updated)
                editingVisitorDay = null
            }
        )
    }

    editingMaintenance?.let { target ->
        MaintenanceEditSheet(
            initial = target,
            allMaintenance = maintenance,
            allVisitors = visitors,
            allWorkOrders = allWorkOrders,
            canEdit = canEditRecords,
            onDismiss = { editingMaintenance = null },
            onSave = { updated ->
                onSaveMaintenance(updated)
                editingMaintenance = null
            },
            onDelete = if (canEditRecords && canDeleteRecords && target.sn > 0) {
                {
                    onDeleteMaintenance(target.sn)
                    editingMaintenance = null
                }
            } else null
        )
    }

    editingWorkOrder?.let { target ->
        WorkOrderEditSheet(
            initial = target,
            allKeys = allKeys,
            allMaintenance = allMaintenanceForLink,
            allVisitors = visitors,
            canEdit = canEditRecords,
            onDismiss = { editingWorkOrder = null },
            onSave = { updated ->
                onSaveWorkOrder(updated)
                editingWorkOrder = null
            },
            onDelete = if (canEditRecords && canDeleteRecords && target.sn > 0) {
                {
                    onDeleteWorkOrder(target.sn)
                    editingWorkOrder = null
                }
            } else null
        )
    }

    linkedWorkOrderDialog?.let { wo ->
        WorkOrderSignOffSummaryDialog(
            workOrder = wo,
            onDismiss = { linkedWorkOrderDialog = null },
            onJumpToWorkOrders = {
                onWorkOrderQueryChange(wo.workOrderNumber)
                onWorkOrderStageFilterChange(WorkOrderStage.ALL)
                linkedWorkOrderDialog = null
                activeTab = 2
            }
        )
    }

    if (showMonthlyRollupSheet) {
        MonthlyRollupSheet(
            monthlySummaries = monthlySummaries,
            selectedMonthKey = selectedMonthKey,
            onSelectMonth = { monthKey ->
                selectedMonthKey = monthKey
                showMonthlyRollupSheet = false
            },
            onDismiss = { showMonthlyRollupSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthlyRollupSheet(
    monthlySummaries: List<MonthlyVisitorSummary>,
    selectedMonthKey: String?,
    onSelectMonth: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var monthSearch by remember { mutableStateOf("") }
    val filtered = remember(monthlySummaries, monthSearch) {
        val q = monthSearch.trim().lowercase()
        if (q.isBlank()) monthlySummaries
        else monthlySummaries.filter {
            it.monthLabel.lowercase().contains(q) || it.monthKey.lowercase().contains(q)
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OpsSheetHeader(
                title = "Monthly Visitor Roll-Ups",
                subtitle = "${monthlySummaries.size} logged months • Tap to filter",
                icon = Icons.Filled.CalendarMonth,
                accentColor = OpsCyan,
                onDismiss = onDismiss,
                closeTestTag = "close_monthly_rollup_sheet"
            )

            OutlinedTextField(
                value = monthSearch,
                onValueChange = { monthSearch = it },
                placeholder = { Text("Search month or year (e.g. Nov 2026)...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                trailingIcon = {
                    if (monthSearch.isNotEmpty()) {
                        IconButton(onClick = { monthSearch = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("monthly_rollup_search_input")
            )

            if (selectedMonthKey != null) {
                SpringOutlinedButton(
                    onClick = { onSelectMonth(null) },
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("show_all_months_button")
                ) {
                    Text("Show All Months", color = OpsEmerald, fontWeight = FontWeight.SemiBold)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filtered.forEach { sum ->
                    val isSelected = selectedMonthKey == sum.monthKey
                    val cardInteraction = remember { MutableInteractionSource() }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) OpsCyanDeep else OpsConsole
                        ),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) OpsCyan else OpsBorder
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .springPressScale(cardInteraction, pressedScale = 0.98f)
                            .clickable(
                                interactionSource = cardInteraction,
                                indication = androidx.compose.material3.ripple()
                            ) {
                                onSelectMonth(if (isSelected) null else sum.monthKey)
                            }
                            .testTag("monthly_rollup_item_${sum.monthKey}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sum.monthLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isSelected) OpsCyan else OpsAmber
                                )
                                Text(
                                    text = "${sum.daysLogged} days logged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OpsStatusPill(
                                    label = "${sum.totalVisitors} VIS",
                                    containerColor = OpsCyanDeep,
                                    contentColor = OpsCyan
                                )
                                OpsStatusPill(
                                    label = "${sum.totalViewings} VIEW",
                                    containerColor = OpsEmeraldDeep,
                                    contentColor = OpsEmerald
                                )
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        text = "No matching months found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OpsSteel,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VisitorDayEditSheet(
    initial: VisitorDayEntity,
    allMaintenance: List<MaintenanceRequestEntity> = emptyList(),
    allVisitors: List<VisitorDayEntity> = emptyList(),
    canEdit: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (VisitorDayEntity) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var focusedField by remember(initial) { mutableStateOf<String?>("FLATS") }
    var displayDate by remember(initial) {
        mutableStateOf(OpsDateTime.formatForDisplay(initial.dateIso).ifBlank { initial.displayDate })
    }
    var visitorsText by remember(initial) { mutableStateOf(initial.visitorCount.toString()) }
    var viewingsText by remember(initial) { mutableStateOf(initial.viewingCount.toString()) }
    var flats by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.flatDetails)) }
    var notes by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.notes)) }

    val flatSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        flats,
        allMaintenance,
        allVisitors
    ) {
        value = if (canEdit && focusedField == "FLATS") {
            withContext(Dispatchers.Default) {
                val lastToken = flats.substringAfterLast(',').trim()
                OpsSuggestionEngine.suggestUnits(
                    query = lastToken,
                    allKeys = emptyList(),
                    maintenance = allMaintenance,
                    visitorDays = allVisitors
                )
            }
        } else emptyList()
    }

    val parsedDate = remember(displayDate) { OpsDateTime.parseFormDateToIso(displayDate.trim()) }
    val dateValid = displayDate.isNotBlank() && parsedDate.isIso && !parsedDate.needsReview
    val visCount = visitorsText.trim().toIntOrNull()
    val viewCount = viewingsText.trim().toIntOrNull()
    val countsValid = visCount != null && visCount >= 0 && viewCount != null && viewCount >= 0
    val lengthsValid = flats.trim().length <= 160 && notes.trim().length <= 240
    val canSave = dateValid && countsValid && lengthsValid

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = OpsSlate) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (canEdit) "Edit PM Visitor Day" else "PM Visitor Day Details",
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (!canEdit) {
                    OpsStatusPill("VIEW-ONLY", OpsAmberDeep, OpsAmber)
                }
            }
            OutlinedTextField(
                value = displayDate,
                onValueChange = { if (canEdit) displayDate = it },
                readOnly = !canEdit,
                label = { Text("Date (dd/MM/yyyy)") },
                isError = canEdit && displayDate.isNotBlank() && !dateValid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = visitorsText,
                    onValueChange = { if (canEdit) visitorsText = it },
                    readOnly = !canEdit,
                    label = { Text("Visitors") },
                    isError = canEdit && (visCount == null || visCount < 0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = viewingsText,
                    onValueChange = { if (canEdit) viewingsText = it },
                    readOnly = !canEdit,
                    label = { Text("Viewings") },
                    isError = canEdit && (viewCount == null || viewCount < 0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = flats,
                onValueChange = { if (canEdit) flats = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Flat Details (max 160)") },
                isError = canEdit && flats.trim().length > 160,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "FLATS" }
            )
            if (canEdit && focusedField == "FLATS") {
                OpsSuggestionBar(
                    suggestions = flatSuggestions,
                    label = "Unit Suggestions",
                    onSelect = { selected ->
                        val prefix = flats.substringBeforeLast(',', missingDelimiterValue = "").trim()
                        flats = if (prefix.isNotEmpty() && flats.contains(',')) {
                            "$prefix, $selected"
                        } else {
                            selected
                        }
                    },
                    testTagPrefix = "visitor_flat_suggestion"
                )
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { if (canEdit) notes = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Notes (max 240)") },
                isError = canEdit && notes.trim().length > 240,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "NOTES" }
            )
            if (canEdit && !canSave) {
                val hint = when {
                    !dateValid -> "Enter a valid date (dd/MM/yyyy or yyyy-MM-dd)."
                    !countsValid -> "Visitors and Viewings must be 0 or greater."
                    else -> "Flat Details or Notes exceed the maximum allowed length."
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SpringOutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(if (canEdit) "Cancel" else "Close", color = OpsSteel)
                }
                if (canEdit) {
                    SpringButton(
                        onClick = {
                            val nextIso = parsedDate.value
                            onSave(
                                initial.copy(
                                    dateIso = nextIso,
                                    displayDate = OpsDateTime.formatForDisplay(nextIso),
                                    monthKey = OpsDateTime.monthKeyOf(nextIso) ?: initial.monthKey,
                                    visitorCount = visCount ?: 0,
                                    viewingCount = viewCount ?: 0,
                                    flatDetails = flats.trim(),
                                    notes = notes.trim(),
                                    dateNeedsReview = false,
                                    needsReview = false
                                )
                            )
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Day", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaintenanceEditSheet(
    initial: MaintenanceRequestEntity,
    allMaintenance: List<MaintenanceRequestEntity> = emptyList(),
    allVisitors: List<VisitorDayEntity> = emptyList(),
    allWorkOrders: List<WorkOrderEntity> = emptyList(),
    canEdit: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (MaintenanceRequestEntity) -> Unit,
    onDelete: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDeleteConfirm by remember(initial) { mutableStateOf(false) }
    var focusedField by remember(initial) { mutableStateOf<String?>("FLAT") }
    var date by remember(initial) { mutableStateOf(OpsDateTime.formatForDisplay(initial.date)) }
    var names by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.names)) }
    var phone by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.phoneNumber)) }
    var wo by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.workOrderNumber)) }
    var qid by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.qidNumber)) }
    var flat by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.flatDetails)) }
    var details by remember(initial) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.requestDetails)) }

    val flatSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        flat,
        allMaintenance,
        allVisitors,
        allWorkOrders
    ) {
        value = if (canEdit && focusedField == "FLAT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestUnits(
                    query = flat,
                    allKeys = emptyList(),
                    maintenance = allMaintenance,
                    visitorDays = allVisitors,
                    workOrders = allWorkOrders
                )
            }
        } else emptyList()
    }
    val nameSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        names,
        allMaintenance
    ) {
        value = if (canEdit && focusedField == "NAMES") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestMaintenanceNames(names, allMaintenance)
            }
        } else emptyList()
    }
    val phoneSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        phone,
        flat,
        names,
        allMaintenance
    ) {
        value = if (canEdit && focusedField == "PHONE") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestMaintenancePhones(phone, flat, names, allMaintenance)
            }
        } else emptyList()
    }
    val qidSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        qid,
        flat,
        names,
        allMaintenance
    ) {
        value = if (canEdit && focusedField == "QID") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestMaintenanceQids(qid, flat, names, allMaintenance)
            }
        } else emptyList()
    }
    val woSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        wo,
        flat,
        allMaintenance,
        allWorkOrders
    ) {
        value = if (canEdit && focusedField == "WO") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestMaintenanceWorkOrders(
                    query = wo,
                    flatUnit = flat,
                    allMaintenance = allMaintenance,
                    workOrders = allWorkOrders
                )
            }
        } else emptyList()
    }

    val parsedDate = remember(date) { OpsDateTime.parseFormDateToIso(date.trim()) }
    val dateValid = date.isNotBlank() && parsedDate.isIso && !parsedDate.needsReview
    val lengthsValid = names.trim().length <= 80 &&
        phone.trim().length <= 40 &&
        wo.trim().length <= 40 &&
        qid.trim().length <= 40 &&
        flat.trim().length <= 40 &&
        details.trim().length <= 240
    val canSave = dateValid && names.trim().isNotEmpty() && details.trim().isNotEmpty() && lengthsValid

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = OpsSlate) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val editLabel = when {
                    !canEdit -> "Work Order #${initial.sn}"
                    initial.sn == 0 -> "New Maintenance Request"
                    else -> "Edit Request #${initial.sn}"
                }
                Text(
                    text = editLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (canEdit && onDelete != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_maintenance_button_${initial.sn}")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete request", tint = OpsCrimson)
                    }
                } else if (!canEdit) {
                    OpsStatusPill("VIEW-ONLY", OpsAmberDeep, OpsAmber)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = date,
                    onValueChange = { if (canEdit) date = it },
                    readOnly = !canEdit,
                    label = { Text("Date (dd/MM/yyyy)") },
                    isError = canEdit && date.isNotBlank() && !dateValid,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = flat,
                    onValueChange = { if (canEdit) flat = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Flat Details (max 40)") },
                    isError = canEdit && flat.trim().length > 40,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "FLAT" }
                )
            }
            if (canEdit && focusedField == "FLAT") {
                OpsSuggestionBar(
                    suggestions = flatSuggestions,
                    label = "Unit / Flat Suggestions",
                    onSelect = { flat = it },
                    testTagPrefix = "maint_flat_suggestion"
                )
            }
            OutlinedTextField(
                value = names,
                onValueChange = { if (canEdit) names = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Names (required, max 80)") },
                isError = canEdit && names.trim().length > 80,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "NAMES" }
            )
            if (canEdit && focusedField == "NAMES") {
                OpsSuggestionBar(
                    suggestions = nameSuggestions,
                    label = "Resident / Name Suggestions",
                    onSelect = { selected ->
                        names = selected
                        if (phone.isBlank()) {
                            OpsSuggestionEngine.suggestMaintenancePhones("", flat, selected, allMaintenance, 1)
                                .firstOrNull()?.let { phone = it }
                        }
                        if (qid.isBlank()) {
                            OpsSuggestionEngine.suggestMaintenanceQids("", flat, selected, allMaintenance, limit = 1)
                                .firstOrNull()?.let { qid = it }
                        }
                    },
                    testTagPrefix = "maint_name_suggestion"
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { if (canEdit) phone = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Phone Number (max 40)") },
                    isError = canEdit && phone.trim().length > 40,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "PHONE" }
                )
                OutlinedTextField(
                    value = qid,
                    onValueChange = { if (canEdit) qid = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Q.I.D Number (max 40)") },
                    isError = canEdit && qid.trim().length > 40,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "QID" }
                )
            }
            if (canEdit && focusedField == "PHONE") {
                OpsSuggestionBar(
                    suggestions = phoneSuggestions,
                    label = "Phone Number Guesses",
                    onSelect = { phone = it },
                    testTagPrefix = "maint_phone_suggestion"
                )
            } else if (canEdit && focusedField == "QID") {
                OpsSuggestionBar(
                    suggestions = qidSuggestions,
                    label = "QID Number Guesses",
                    onSelect = { qid = it },
                    testTagPrefix = "maint_qid_suggestion"
                )
            }
            OutlinedTextField(
                value = wo,
                onValueChange = { if (canEdit) wo = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Work Order Number (max 40)") },
                isError = canEdit && wo.trim().length > 40,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "WO" }
            )
            if (canEdit && focusedField == "WO") {
                OpsSuggestionBar(
                    suggestions = woSuggestions,
                    label = "Work Order # Guesses",
                    onSelect = { wo = it },
                    testTagPrefix = "maint_wo_suggestion"
                )
            }
            OutlinedTextField(
                value = details,
                onValueChange = { if (canEdit) details = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Maintenance Request Details (required, max 240)") },
                isError = canEdit && details.trim().length > 240,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "DETAILS" }
            )
            if (canEdit && !canSave) {
                val hint = when {
                    !dateValid -> "Enter a valid date (dd/MM/yyyy or yyyy-MM-dd)."
                    names.trim().isEmpty() || details.trim().isEmpty() -> "Names and Request Details are required."
                    else -> "One or more fields exceed the maximum allowed length."
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SpringOutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(if (canEdit) "Cancel" else "Close", color = OpsSteel)
                }
                if (canEdit) {
                    SpringButton(
                        onClick = {
                            onSave(
                                initial.copy(
                                    date = parsedDate.value,
                                    names = names.trim(),
                                    phoneNumber = phone.trim(),
                                    workOrderNumber = wo.trim(),
                                    qidNumber = qid.trim(),
                                    flatDetails = flat.trim(),
                                    requestDetails = details.trim(),
                                    dateNeedsReview = false,
                                    needsReview = false
                                )
                            )
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Request", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Work Order?") },
            text = { Text("Soft-delete Maintenance Request #${initial.sn} (${initial.flatDetails.ifBlank { initial.workOrderNumber }})? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_maintenance_button")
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
}
