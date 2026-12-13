package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.OpsDateTime
import com.example.data.ai.ParsedBookingDraft
import com.example.data.db.SportsBookingEntity
import com.example.ui.AiVisionUiState
import com.example.ui.SportFilter
import com.example.ui.components.AnimatedDecimalCounter
import com.example.ui.components.AnimatedIntCounter
import com.example.ui.components.LivePulseBeacon
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsGlidingPillTabs
import com.example.ui.components.OpsSheetHeader
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.OpsTabItem
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringFloatingActionButton
import com.example.ui.components.SpringListItemContainer
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.springPressScale
import com.example.ui.theme.OpsTabularFontFamily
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
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SportsBookingScreen(
    allBookings: List<SportsBookingEntity>,
    filteredBookings: List<SportsBookingEntity>,
    selectedFilter: SportFilter,
    selectedDateFilter: String,
    searchQuery: String,
    aiVisionState: AiVisionUiState,
    onSelectFilter: (SportFilter) -> Unit,
    onSelectDateFilter: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onParseTextOffline: (String, String?) -> ParsedBookingDraft,
    onSavePickedPhoto: suspend (android.net.Uri) -> String?,
    onExtractWithGeminiVision: (String, String) -> Unit,
    onResetAiVision: () -> Unit,
    onSaveBooking: (SportsBookingEntity) -> Unit,
    onDeleteBooking: (Int) -> Unit,
    canDeleteRecords: Boolean = false,
    canEditRecords: Boolean = true,
    onOpenLiveIngest: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editingBooking by remember { mutableStateOf<SportsBookingEntity?>(null) }
    var showQuickParserSheet by remember { mutableStateOf(false) }
    var showUnitFilterSheet by remember { mutableStateOf(false) }

    val todayIso = remember { OpsDateTime.todayIso() }
    val todayDisplay = remember { OpsDateTime.todayDisplay() }
    val yesterdayIso = remember { OpsDateTime.yesterdayIso() }
    val yesterdayDisplay = remember { OpsDateTime.yesterdayDisplay() }
    val monthUpper = remember { OpsDateTime.currentMonthLabel().uppercase(Locale.ROOT) }
    val footballList = remember(allBookings) { allBookings.filter { it.sport.equals("FOOTBALL", true) } }
    val padelList = remember(allBookings) { allBookings.filter { it.sport.equals("PADEL", true) } }
    val footballHours = remember(footballList) { footballList.sumOf { it.durationPlayed } }
    val padelHours = remember(padelList) { padelList.sumOf { it.durationPlayed } }
    val activeHours = remember(filteredBookings) { filteredBookings.sumOf { it.durationPlayed } }
    val hasToday = remember(allBookings, todayIso) {
        allBookings.any { OpsDateTime.matchesDate(it.date, todayIso) }
    }
    val hasYesterday = remember(allBookings, yesterdayIso) {
        allBookings.any { OpsDateTime.matchesDate(it.date, yesterdayIso) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = OpsObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (canEditRecords) {
                SpringFloatingActionButton(
                    onClick = {
                        onResetAiVision()
                        showQuickParserSheet = true
                    },
                    containerColor = OpsAmber,
                    contentColor = OpsObsidian,
                    modifier = Modifier.testTag("fab_quick_parse_sport")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Quick Parse & Log Booking")
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Worksheet Header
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
                            text = "Padel & Football Log",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OpsWhite
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpsStatusPill(
                                label = "$monthUpper SHEET",
                                containerColor = OpsAmberDeep,
                                contentColor = OpsAmber
                            )
                            val freeCount = remember(allBookings) {
                                allBookings.count { it.discount.equals("FREE", ignoreCase = true) }
                            }
                            OpsStatusPill(
                                label = "$freeCount FREE",
                                containerColor = OpsEmeraldDeep,
                                contentColor = OpsEmerald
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
                            .testTag("export_sports_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "Export Padel & Football CSV", tint = OpsAmber)
                    }
                }
            }

            // Live Animated Roll-Up Bar (Single-Page Combined Totals)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.4f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("SHOWING (${selectedFilter.label.uppercase()})", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AnimatedIntCounter(
                                        targetValue = filteredBookings.size,
                                        color = OpsWhite,
                                        style = MaterialTheme.typography.headlineMedium
                                    )
                                    AnimatedDecimalCounter(
                                        targetValue = activeHours,
                                        suffix = " hrs",
                                        color = OpsAmber,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Football: ${footballList.size} (${String.format(Locale.US, "%.1fh", footballHours)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OpsCyan
                                )
                                Text(
                                    text = "Padel: ${padelList.size} (${String.format(Locale.US, "%.1fh", padelHours)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OpsEmerald
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (hasToday) OpsEmeraldDeep else OpsAmberDeep)
                                .clickable(enabled = canEditRecords) {
                                    onResetAiVision()
                                    showQuickParserSheet = true
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                LivePulseBeacon(color = if (hasToday) OpsEmerald else OpsAmber, size = 7.dp)
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.Filled.Schedule,
                                    contentDescription = null,
                                    tint = if (hasToday) OpsEmerald else OpsAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (hasToday) {
                                        "Today ($todayDisplay) logged • Next-day ~07:40 AM routine logging for prior day's court bookings"
                                    } else {
                                        "Today ($todayDisplay) pending next-day entry (~07:40 AM routine check)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                            if (canEditRecords) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (hasToday) "+ ADD" else "LOG",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (hasToday) OpsEmerald else OpsAmber
                                )
                            }
                        }
                    }
                }
            }

            // Gliding Sport Tabs + Bubble Tool Strip + Search
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val tabAccent = when (selectedFilter) {
                        SportFilter.ALL -> OpsAmber
                        SportFilter.FOOTBALL -> OpsCyan
                        SportFilter.PADEL -> OpsEmerald
                    }
                    val tabContainer = when (selectedFilter) {
                        SportFilter.ALL -> OpsAmberDeep
                        SportFilter.FOOTBALL -> OpsCyanDeep
                        SportFilter.PADEL -> OpsEmeraldDeep
                    }
                    OpsGlidingPillTabs(
                        tabs = listOf(
                            OpsTabItem("All", "${allBookings.size}", "sport_chip_all"),
                            OpsTabItem("Football", "${footballList.size}", "sport_chip_football"),
                            OpsTabItem("Padel", "${padelList.size}", "sport_chip_padel")
                        ),
                        selectedIndex = selectedFilter.ordinal,
                        onSelect = { idx ->
                            SportFilter.entries.getOrNull(idx)?.let(onSelectFilter)
                        },
                        activeAccent = tabAccent,
                        activeContainer = tabContainer
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OpsBubbleChip(
                            title = "Yesterday",
                            subtitle = if (hasYesterday) yesterdayDisplay else "$yesterdayDisplay (None)",
                            icon = Icons.Filled.Today,
                            accentColor = OpsAmber,
                            highlighted = selectedDateFilter == "YESTERDAY",
                            onClick = { onSelectDateFilter(if (selectedDateFilter == "YESTERDAY") "ALL" else "YESTERDAY") },
                            testTag = "sport_date_yesterday"
                        )
                        OpsBubbleChip(
                            title = "Today",
                            subtitle = todayDisplay,
                            icon = Icons.Filled.Today,
                            accentColor = OpsCyan,
                            highlighted = selectedDateFilter == "TODAY",
                            onClick = { onSelectDateFilter(if (selectedDateFilter == "TODAY") "ALL" else "TODAY") },
                            testTag = "sport_date_today"
                        )
                        if (canEditRecords) {
                            OpsBubbleChip(
                                title = "AI Photo / Text",
                                subtitle = "Parse booking",
                                icon = Icons.Filled.AutoAwesome,
                                accentColor = OpsAmber,
                                onClick = {
                                    onResetAiVision()
                                    showQuickParserSheet = true
                                },
                                testTag = "bubble_sports_quick_parse"
                            )
                        }
                        OpsBubbleChip(
                            title = "Unit Filter",
                            subtitle = if (searchQuery.isNotBlank()) searchQuery else "Quick pick",
                            icon = Icons.Filled.HomeWork,
                            accentColor = OpsEmerald,
                            highlighted = searchQuery.isNotBlank(),
                            onClick = { showUnitFilterSheet = true },
                            testTag = "bubble_sports_unit_filter"
                        )
                        if (canEditRecords) {
                            OpsBubbleChip(
                                title = "Import .xlsx",
                                subtitle = "Monthly sheet",
                                icon = Icons.Filled.UploadFile,
                                accentColor = OpsCyan,
                                onClick = onOpenLiveIngest,
                                testTag = "bubble_sports_import_xlsx"
                            )
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search name, unit, T-code, date, or SN...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sports_search_input")
                    )
                }
            }

            itemsIndexed(
                items = filteredBookings,
                key = { _, booking -> booking.sn },
                contentType = { _, _ -> "sports_row" }
            ) { index, booking ->
                SpringListItemContainer(itemKey = booking.sn, index = index) {
                    SportsBookingRowCard(
                        booking = booking,
                        onClick = {
                            onResetAiVision()
                            editingBooking = booking
                        }
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (canEditRecords && showQuickParserSheet) {
        SportsQuickEntrySheet(
            initialBooking = SportsBookingEntity(
                sn = 0,
                sport = "",
                date = "",
                time = "",
                name = "",
                unitDetails = "",
                discount = "",
                referenceNo = "",
                durationPlayed = 0.0,
                remarks = ""
            ),
            allBookings = allBookings,
            aiVisionState = aiVisionState,
            canEdit = true,
            onParseTextOffline = onParseTextOffline,
            onSavePickedPhoto = onSavePickedPhoto,
            onExtractWithGeminiVision = onExtractWithGeminiVision,
            onDismiss = { showQuickParserSheet = false },
            onSave = {
                onSaveBooking(it)
                showQuickParserSheet = false
            },
            onDelete = null
        )
    }

    editingBooking?.let { target ->
        SportsQuickEntrySheet(
            initialBooking = target,
            allBookings = allBookings,
            aiVisionState = aiVisionState,
            canEdit = canEditRecords,
            onParseTextOffline = onParseTextOffline,
            onSavePickedPhoto = onSavePickedPhoto,
            onExtractWithGeminiVision = onExtractWithGeminiVision,
            onDismiss = { editingBooking = null },
            onSave = {
                onSaveBooking(it)
                editingBooking = null
            },
            onDelete = if (canEditRecords && canDeleteRecords) {
                {
                    onDeleteBooking(target.sn)
                    editingBooking = null
                }
            } else null
        )
    }

    if (showUnitFilterSheet) {
        SportsUnitFilterSheet(
            allBookings = allBookings,
            activeQuery = searchQuery,
            onSelectUnit = { unitCode ->
                onSearchQueryChange(unitCode)
                showUnitFilterSheet = false
            },
            onDismiss = { showUnitFilterSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SportsUnitFilterSheet(
    allBookings: List<SportsBookingEntity>,
    activeQuery: String,
    onSelectUnit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var unitSearch by remember { mutableStateOf("") }
    val allUnits = remember(allBookings) {
        val defaults = listOf("MM-A01-22", "MM-E25-22", "MM-A02-17", "MM-D17-33", "MM-F27-37")
        val dynamic = allBookings.mapNotNull { it.unitDetails.trim().uppercase().takeIf { u -> u.isNotBlank() } }
        (defaults + dynamic).distinct()
    }
    val visibleUnits = remember(allUnits, unitSearch) {
        val q = unitSearch.trim().lowercase()
        if (q.isBlank()) allUnits else allUnits.filter { it.lowercase().contains(q) }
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
                title = "Unit Quick Filter",
                subtitle = "${allUnits.size} units logged • Tap to filter",
                icon = Icons.Filled.HomeWork,
                accentColor = OpsEmerald,
                onDismiss = onDismiss,
                closeTestTag = "close_sports_unit_sheet"
            )
            OutlinedTextField(
                value = unitSearch,
                onValueChange = { unitSearch = it },
                placeholder = { Text("Search unit code (e.g. MM-A01)...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sports_unit_sheet_search")
            )
            if (activeQuery.isNotBlank()) {
                SpringOutlinedButton(
                    onClick = { onSelectUnit("") },
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Clear Active Filter ($activeQuery)", color = OpsAmber)
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                visibleUnits.forEach { unitCode ->
                    val selected = activeQuery.equals(unitCode, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectUnit(if (selected) "" else unitCode) },
                        label = { Text(unitCode) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        ),
                        modifier = Modifier.testTag("sport_unit_chip_$unitCode")
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsBookingRowCard(
    booking: SportsBookingEntity,
    onClick: () -> Unit
) {
    val isFootball = booking.sport.equals("FOOTBALL", ignoreCase = true)
    val sportColor = if (isFootball) OpsCyan else OpsEmerald
    val sportDeep = if (isFootball) OpsCyanDeep else OpsEmeraldDeep

    val cardInteraction = remember { MutableInteractionSource() }
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsole),
        border = BorderStroke(1.dp, OpsBorder),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sports_row_${booking.sn}")
            .clickable(
                interactionSource = cardInteraction,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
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
                    Icon(
                        imageVector = if (isFootball) Icons.Filled.SportsSoccer else Icons.Filled.SportsTennis,
                        contentDescription = booking.sport,
                        tint = sportColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "SN ${booking.sn} • ${booking.sport}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                        color = sportColor
                    )
                    if (!booking.attachmentPath.isNullOrBlank()) {
                        Icon(Icons.Filled.Image, contentDescription = "Has photo attachment", tint = OpsAmber, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (booking.hasReviewFlag) {
                        OpsStatusPill(
                            label = if (booking.dateNeedsReview) "DATE REVIEW" else "NEEDS REVIEW",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    if (booking.discount.isNotBlank()) {
                        OpsStatusPill(
                            label = booking.discount,
                            containerColor = OpsEmeraldDeep,
                            contentColor = OpsEmerald
                        )
                    }
                    OpsStatusPill(
                        label = String.format(Locale.US, "%.1fh", booking.durationPlayed),
                        containerColor = sportDeep,
                        contentColor = sportColor
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${booking.name.ifBlank { "-" }} (${booking.unitDetails.ifBlank { "-" }})",
                style = MaterialTheme.typography.titleMedium,
                color = OpsWhite
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${OpsDateTime.formatForDisplay(booking.date)}  |  ${OpsDateTime.formatTimeAmPm(booking.time)}  |  Ref: ${booking.referenceNo.ifBlank { "-" }}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                color = OpsSteel
            )
            if (booking.remarks.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = booking.remarks,
                    style = MaterialTheme.typography.bodySmall,
                    color = OpsSteel.copy(alpha = 0.85f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                RecordSyncBadge(
                    syncStatus = booking.syncStatus,
                    syncError = booking.syncError
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportsQuickEntrySheet(
    initialBooking: SportsBookingEntity,
    allBookings: List<SportsBookingEntity> = emptyList(),
    aiVisionState: AiVisionUiState,
    canEdit: Boolean = true,
    onParseTextOffline: (String, String?) -> ParsedBookingDraft,
    onSavePickedPhoto: suspend (android.net.Uri) -> String?,
    onExtractWithGeminiVision: (String, String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (SportsBookingEntity) -> Unit,
    onDelete: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember(initialBooking) { mutableStateOf(false) }
    var focusedField by remember(initialBooking) { mutableStateOf<String?>(null) }

    var rawPasteText by remember(initialBooking) { mutableStateOf("") }
    var attachmentPath by remember(initialBooking) { mutableStateOf(initialBooking.attachmentPath) }
    var sport by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.sport)) }
    var date by remember(initialBooking) { mutableStateOf(OpsDateTime.formatForDisplay(initialBooking.date)) }
    var time by remember(initialBooking) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(OpsDateTime.formatTimeAmPm(initialBooking.time)))
    }
    var name by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.name)) }
    var unit by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.unitDetails)) }
    var discount by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.discount)) }
    var refNo by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.referenceNo)) }
    var durationStr by remember(initialBooking) {
        mutableStateOf(
            if (initialBooking.durationPlayed > 0.0) initialBooking.durationPlayed.toString() else ""
        )
    }
    var remarks by remember(initialBooking) { mutableStateOf(OpsSuggestionEngine.toUpperCaps(initialBooking.remarks)) }

    val nameSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        name,
        allBookings
    ) {
        value = if (canEdit && focusedField == "NAME") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestSportsNames(name, allBookings)
            }
        } else emptyList()
    }
    val unitSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        unit,
        name,
        allBookings
    ) {
        value = if (canEdit && focusedField == "UNIT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestSportsUnits(unit, name, allBookings)
            }
        } else emptyList()
    }
    val discountSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        discount,
        allBookings
    ) {
        value = if (canEdit && focusedField == "DISCOUNT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestSportsDiscounts(discount, allBookings)
            }
        } else emptyList()
    }

    val parsedDate = remember(date) { OpsDateTime.parseFormDateToIso(date) }
    val dateValid = date.isNotBlank() && parsedDate.isIso && !parsedDate.needsReview
    val parsedDuration = durationStr.trim().toDoubleOrNull()
    val durationValid = parsedDuration != null && parsedDuration > 0.0 && parsedDuration <= 24.0
    val sportValid = sport.equals("FOOTBALL", true) || sport.equals("PADEL", true)
    val lengthsValid = time.trim().length <= 40 &&
        name.trim().length <= 80 &&
        unit.trim().length <= 40 &&
        discount.trim().length <= 30 &&
        refNo.trim().length <= 60 &&
        remarks.trim().length <= 240
    val canSave = sportValid &&
        dateValid &&
        time.trim().isNotEmpty() &&
        name.trim().isNotEmpty() &&
        durationValid &&
        lengthsValid

    var isImportingPhoto by remember(initialBooking) { mutableStateOf(false) }
    var photoImportError by remember(initialBooking) { mutableStateOf<String?>(null) }
    var autoExtractOnAttach by remember(initialBooking) { mutableStateOf(true) }

    fun importAndOptionallyExtractPhoto(uri: android.net.Uri) {
        scope.launch {
            isImportingPhoto = true
            photoImportError = null
            try {
                val localPath = onSavePickedPhoto(uri)
                if (localPath != null) {
                    attachmentPath = localPath
                    if (autoExtractOnAttach && canEdit && aiVisionState !is AiVisionUiState.Extracting) {
                        onExtractWithGeminiVision(localPath, rawPasteText)
                    }
                } else {
                    photoImportError = "Could not load selected photo. Choose a valid local image or download it from Drive first."
                }
            } finally {
                isImportingPhoto = false
            }
        }
    }

    val driveFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importAndOptionallyExtractPhoto(uri)
        }
    }

    fun launchDriveOrFilesPhotoPicker() {
        val mimes = arrayOf("image/*", "image/jpeg", "image/png", "image/webp", "image/heic")
        runCatching {
            driveFilePicker.launch(mimes)
        }.onFailure {
            photoImportError = "Could not open the device Drive / Files photo picker."
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            importAndOptionallyExtractPhoto(uri)
        }
    }

    LaunchedEffect(aiVisionState) {
        if (aiVisionState is AiVisionUiState.Extracted) {
            val d = aiVisionState.draft
            sport = OpsSuggestionEngine.toUpperCaps(d.sport)
            date = OpsDateTime.formatForDisplay(d.date).ifBlank { d.date }
            time = OpsSuggestionEngine.toUpperCaps(OpsDateTime.formatTimeAmPm(d.time))
            if (d.name.isNotBlank()) name = OpsSuggestionEngine.toUpperCaps(d.name)
            if (d.unitDetails.isNotBlank()) unit = OpsSuggestionEngine.toUpperCaps(d.unitDetails)
            discount = OpsSuggestionEngine.toUpperCaps(d.discount)
            if (d.referenceNo.isNotBlank()) refNo = OpsSuggestionEngine.toUpperCaps(d.referenceNo)
            durationStr = if (d.durationPlayed > 0.0) d.durationPlayed.toString() else ""
            if (d.remarks.isNotBlank()) remarks = OpsSuggestionEngine.toUpperCaps(d.remarks)
            if (d.attachmentPath != null) attachmentPath = d.attachmentPath
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = OpsSlate) {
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
                Text(
                    text = when {
                        !canEdit -> "Booking Details • SN ${initialBooking.sn}"
                        initialBooking.sn == 0 -> "Quick-Entry Text & Photo Parser"
                        else -> "Edit Booking SN ${initialBooking.sn}"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (canEdit && onDelete != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_booking_button_${initialBooking.sn}")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete booking", tint = OpsCrimson)
                    }
                } else if (!canEdit) {
                    OpsStatusPill("VIEW-ONLY", OpsAmberDeep, OpsAmber)
                }
            }

            if (!canEdit && !attachmentPath.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(OpsObsidian)
                ) {
                    AsyncImage(
                        model = File(attachmentPath!!),
                        contentDescription = "Attached booking photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (canEdit) {
                // Offline Text Paste Parser + Photo Attachment + Optional Gemini Vision
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = BorderStroke(1.dp, OpsBorder),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = rawPasteText,
                        onValueChange = { rawPasteText = it },
                        label = { Text("Paste WhatsApp / SMS booking text (optional)") },
                        placeholder = { Text("e.g. Padel ${OpsDateTime.todayDisplay()} 7:00 PM - 8:30 PM Resident Name Unit-ID") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sports_paste_text_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpringOutlinedButton(
                            onClick = {
                                val parsed = onParseTextOffline(rawPasteText, attachmentPath)
                                sport = OpsSuggestionEngine.toUpperCaps(parsed.sport)
                                date = OpsDateTime.formatForDisplay(parsed.date).ifBlank { parsed.date }
                                time = OpsSuggestionEngine.toUpperCaps(OpsDateTime.formatTimeAmPm(parsed.time))
                                if (parsed.name.isNotBlank()) name = OpsSuggestionEngine.toUpperCaps(parsed.name)
                                if (parsed.unitDetails.isNotBlank()) unit = OpsSuggestionEngine.toUpperCaps(parsed.unitDetails)
                                discount = OpsSuggestionEngine.toUpperCaps(parsed.discount)
                                if (parsed.referenceNo.isNotBlank()) refNo = OpsSuggestionEngine.toUpperCaps(parsed.referenceNo)
                                durationStr = if (parsed.durationPlayed > 0.0) parsed.durationPlayed.toString() else ""
                                if (parsed.remarks.isNotBlank()) remarks = OpsSuggestionEngine.toUpperCaps(parsed.remarks)
                            },
                            enabled = rawPasteText.isNotBlank(),
                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("parse_text_offline_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.TextSnippet, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Parse Offline", color = OpsCyan)
                        }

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
                            border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("pick_booking_photo_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (attachmentPath == null) "Attach Photo" else "Change Photo", color = OpsAmber)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpringOutlinedButton(
                            onClick = {
                                photoImportError = null
                                launchDriveOrFilesPhotoPicker()
                            },
                            enabled = !isImportingPhoto,
                            border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("pick_booking_drive_photo_button")
                        ) {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Drive / Files", color = OpsCyan)
                        }
                        FilterChip(
                            selected = autoExtractOnAttach,
                            onClick = { autoExtractOnAttach = !autoExtractOnAttach },
                            label = { Text("Auto-Read Photo") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsObsidian,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsEmeraldDeep,
                                selectedLabelColor = OpsEmerald
                            ),
                            modifier = Modifier.testTag("sports_auto_extract_chip")
                        )
                    }

                    if (isImportingPhoto) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsAmber, strokeWidth = 2.dp)
                            Text("Importing booking photo...", style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                        }
                    }

                    photoImportError?.let { errText ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                            border = BorderStroke(1.dp, OpsCrimson),
                            modifier = Modifier.testTag("sports_photo_import_error")
                        ) {
                            Text(
                                text = errText,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCrimsonText,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    attachmentPath?.let { path ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(OpsObsidian)
                        ) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "Attached booking photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        SpringButton(
                            onClick = { onExtractWithGeminiVision(path, rawPasteText) },
                            enabled = aiVisionState !is AiVisionUiState.Extracting,
                            colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("extract_gemini_vision_button")
                        ) {
                            if (aiVisionState is AiVisionUiState.Extracting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = OpsObsidian,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Extracting with Gemini Vision...")
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Extract with Gemini Vision (Online)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (aiVisionState is AiVisionUiState.Error) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                            border = BorderStroke(1.dp, OpsCrimson)
                        ) {
                            Text(
                                text = aiVisionState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsCrimsonText,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
                }
            }

            // Editable Worksheet Fields
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("FOOTBALL", "PADEL").forEachIndexed { idx, s ->
                    SegmentedButton(
                        selected = sport.equals(s, true),
                        enabled = canEdit,
                        onClick = { if (canEdit) sport = s },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = OpsAmberDeep,
                            activeContentColor = OpsAmber,
                            inactiveContainerColor = OpsConsole,
                            inactiveContentColor = OpsSteel
                        )
                    ) {
                        Text(s)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = date,
                    onValueChange = { if (canEdit) date = it },
                    readOnly = !canEdit,
                    label = { Text("DATE (dd/MM/yyyy)") },
                    isError = canEdit && date.isNotBlank() && !dateValid,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = time,
                    onValueChange = { if (canEdit) time = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("TIME (e.g. 06:00 PM - 07:00 PM)") },
                    isError = canEdit && time.trim().length > 40,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            if (canEdit) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = parsedDate.value == OpsDateTime.todayIso(),
                        onClick = { date = OpsDateTime.todayDisplay() },
                        label = { Text("USE TODAY") }
                    )
                    listOf("FREE", "PAID").forEach { tag ->
                        FilterChip(
                            selected = discount.equals(tag, true),
                            onClick = { discount = tag },
                            label = { Text(tag) }
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (canEdit) name = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("NAME (required)") },
                    isError = canEdit && name.trim().length > 80,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "NAME" }
                )
                OutlinedTextField(
                    value = unit,
                    onValueChange = { if (canEdit) unit = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("UNIT DETAILS") },
                    isError = canEdit && unit.trim().length > 40,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "UNIT" }
                )
            }
            if (canEdit && focusedField == "NAME") {
                OpsSuggestionBar(
                    suggestions = nameSuggestions,
                    label = "Player Name Suggestions",
                    onSelect = { selected ->
                        name = selected
                        if (unit.isBlank()) {
                            OpsSuggestionEngine.suggestSportsUnits("", selected, allBookings, 1)
                                .firstOrNull()?.let { unit = it }
                        }
                    },
                    testTagPrefix = "sports_name_suggestion"
                )
            } else if (canEdit && focusedField == "UNIT") {
                OpsSuggestionBar(
                    suggestions = unitSuggestions,
                    label = "Unit Suggestions",
                    onSelect = { unit = it },
                    testTagPrefix = "sports_unit_suggestion"
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = discount,
                    onValueChange = { if (canEdit) discount = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("DISCOUNT") },
                    isError = canEdit && discount.trim().length > 30,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "DISCOUNT" }
                )
                OutlinedTextField(
                    value = refNo,
                    onValueChange = { if (canEdit) refNo = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("REFERENCE NO") },
                    isError = canEdit && refNo.trim().length > 60,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "REF" }
                )
                OutlinedTextField(
                    value = durationStr,
                    onValueChange = { if (canEdit) durationStr = it },
                    readOnly = !canEdit,
                    label = { Text("HRS") },
                    isError = canEdit && durationStr.isNotBlank() && !durationValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(0.75f)
                )
            }
            if (canEdit && focusedField == "DISCOUNT") {
                OpsSuggestionBar(
                    suggestions = discountSuggestions,
                    label = "Discount Suggestions",
                    onSelect = { discount = it },
                    testTagPrefix = "sports_discount_suggestion"
                )
            }
            OutlinedTextField(
                value = remarks,
                onValueChange = { if (canEdit) remarks = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("REMARKS") },
                isError = canEdit && remarks.trim().length > 240,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (canEdit && it.isFocused) focusedField = "REMARKS" }
            )

            if (canEdit && !canSave) {
                val hint = when {
                    !sportValid -> "Select FOOTBALL or PADEL."
                    !dateValid -> "Enter a valid booking date (dd/MM/yyyy or yyyy-MM-dd)."
                    time.trim().isEmpty() -> "Enter booking time."
                    name.trim().isEmpty() -> "Enter player name."
                    !durationValid -> "Enter duration in hours (0.5 to 24.0)."
                    !lengthsValid -> "One or more fields exceed the maximum allowed length."
                    else -> ""
                }
                if (hint.isNotEmpty()) {
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = OpsAmber)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SpringOutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(if (canEdit) "Cancel" else "Close", color = OpsSteel)
                }
                if (canEdit) {
                    SpringButton(
                        onClick = {
                            onSave(
                                initialBooking.copy(
                                    sport = sport.uppercase(Locale.ROOT),
                                    date = parsedDate.value,
                                    time = OpsDateTime.formatTimeAmPm(time.trim()).ifBlank { time.trim() },
                                    name = name.trim(),
                                    unitDetails = unit.trim(),
                                    discount = discount.trim(),
                                    referenceNo = refNo.trim(),
                                    durationPlayed = parsedDuration ?: 0.0,
                                    remarks = remarks.trim(),
                                    attachmentPath = attachmentPath,
                                    dateNeedsReview = false,
                                    needsReview = false
                                )
                            )
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_sports_booking_button")
                    ) {
                        Text("Save Booking", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Booking?") },
            text = { Text("Soft-delete SN ${initialBooking.sn} (${initialBooking.sport} • ${initialBooking.name})? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_booking_button")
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
