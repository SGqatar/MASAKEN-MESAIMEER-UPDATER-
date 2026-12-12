package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.WeekPeriod
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.sync.LocalArchiveEntry
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsExpandableSection
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.SpringButton
import com.example.ui.components.StaggeredMotionReveal
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsConsoleElevated
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.util.Locale

@Composable
internal fun ReportsDispatchTab(
    keys: List<KeyRegisterEntity>,
    maintenance: List<MaintenanceRequestEntity>,
    sports: List<SportsBookingEntity>,
    localArchives: List<LocalArchiveEntry>,
    inspectionReports: List<InspectionReportEntity>,
    reportDispatches: List<ReportDispatchEntity>,
    recentWeeks: List<WeekPeriod>,
    lastTwelveMonths: List<Pair<String, String>>,
    weekNumberText: String,
    weekStartLabel: String,
    weekEndLabel: String,
    weekStartIso: String,
    weekEndIso: String,
    onWeekNumberChange: (String) -> Unit,
    onWeekStartLabelChange: (String) -> Unit,
    onWeekEndLabelChange: (String) -> Unit,
    onSelectWeekPeriod: (WeekPeriod) -> Unit,
    weekKeys: List<KeyRegisterEntity>,
    weekVisCount: Int,
    weekViewCount: Int,
    selectedMonthKey: String,
    selectedMonthLabel: String,
    onSelectMonth: (String, String) -> Unit,
    monthKeysCount: Int,
    monthVisCount: Int,
    monthViewCount: Int,
    monthSportsCount: Int,
    monthFbCount: Int,
    monthPdCount: Int,
    monthSportsHours: Double,
    isGeneratingReport: Boolean,
    canEditRecords: Boolean = true,
    defaultWeekNumber: Int,
    onOpenBacklogHub: () -> Unit,
    onOpenArchivesHub: () -> Unit,
    onPrepareWeeklyReport: (Int, String, String, String, String) -> Unit,
    onPrepareMonthlyReport: (String, String) -> Unit
) {
    var weeklyPeriodExpanded by remember { mutableStateOf(false) }
    var monthlyPeriodExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Dual Bubble Strip: Workbook Backlogs + Archives & History
        item {
            StaggeredMotionReveal(
                delayMillis = 0,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OpsBubbleChip(
                        title = "Workbook Backlogs",
                        subtitle = "${keys.size + sports.size + maintenance.size} rows",
                        icon = Icons.Filled.TableView,
                        accentColor = OpsCyan,
                        badgeText = "3 FILES",
                        compactDual = true,
                        onClick = onOpenBacklogHub,
                        testTag = "bubble_workbook_backlogs",
                        modifier = Modifier.weight(1f)
                    )
                    OpsBubbleChip(
                        title = "Archives & History",
                        subtitle = "${localArchives.size} files • ${reportDispatches.size} sent",
                        icon = Icons.Filled.FolderCopy,
                        accentColor = OpsAmber,
                        badgeText = "${localArchives.size + inspectionReports.size + reportDispatches.size}",
                        compactDual = true,
                        onClick = onOpenArchivesHub,
                        testTag = "bubble_archives_dispatches",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Weekly Keys Log Report (WSF-PMD-F-09)
        item {
            StaggeredMotionReveal(
                delayMillis = 25,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.42f)),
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
                                Icon(Icons.Filled.Assessment, contentDescription = null, tint = OpsAmber)
                                Text("Weekly Keys Log Report", style = MaterialTheme.typography.titleMedium, color = OpsWhite)
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(label = "SAT 4:00 PM", containerColor = OpsAmberDeep, contentColor = OpsAmber)
                        }

                        Text(
                            text = "Every Saturday: period-only WSF-PMD-F-09 Weekly Excel + visitor & viewing summary. Prompts To & CC before sending.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )

                        OpsExpandableSection(
                            title = "Reporting Week Range",
                            summary = "Week #$weekNumberText ($weekStartLabel – $weekEndLabel)",
                            expanded = weeklyPeriodExpanded,
                            onToggle = { weeklyPeriodExpanded = !weeklyPeriodExpanded },
                            accentColor = OpsAmber,
                            testTag = "expand_weekly_period"
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = weekNumberText,
                                    onValueChange = onWeekNumberChange,
                                    label = { Text("Week #") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.65f)
                                )
                                OutlinedTextField(
                                    value = weekStartLabel,
                                    onValueChange = onWeekStartLabelChange,
                                    label = { Text("Start") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = weekEndLabel,
                                    onValueChange = onWeekEndLabelChange,
                                    label = { Text("End") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                recentWeeks.forEach { period ->
                                    FilterChip(
                                        selected = weekStartIso == period.startIso,
                                        onClick = { onSelectWeekPeriod(period) },
                                        label = { Text(period.chipLabel) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = OpsConsoleElevated,
                                            labelColor = OpsSteel,
                                            selectedContainerColor = OpsAmberDeep,
                                            selectedLabelColor = OpsAmber
                                        )
                                    )
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("KEYS IN WEEK", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                    Text(
                                        text = "${weekKeys.size} rows",
                                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsAmber
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("VISITORS", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                    Text(
                                        text = "$weekVisCount",
                                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsCyan
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("VIEWINGS", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                                    Text(
                                        text = "$weekViewCount",
                                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsEmerald
                                    )
                                }
                            }
                        }

                        if (canEditRecords) {
                            SpringButton(
                                onClick = {
                                    onPrepareWeeklyReport(
                                        weekNumberText.toIntOrNull() ?: defaultWeekNumber,
                                        weekStartLabel.trim(),
                                        weekEndLabel.trim(),
                                        weekStartIso,
                                        weekEndIso
                                    )
                                },
                                enabled = !isGeneratingReport,
                                colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("generate_weekly_report_button")
                            ) {
                                if (isGeneratingReport) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = OpsObsidian,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Generating Weekly .xlsx...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Generate Weekly .xlsx & Prompt To/CC", fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Text(
                                text = "View-only access: generating or sending weekly dispatches is disabled.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsAmber
                            )
                        }
                    }
                }
            }
        }

        // Monthly Report Bundle (1st of Month)
        item {
            StaggeredMotionReveal(
                delayMillis = 50,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.42f)),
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
                                Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = OpsEmerald)
                                Text("Monthly Report Bundle (1st of Month)", style = MaterialTheme.typography.titleMedium, color = OpsWhite)
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(label = "1ST • 3 XLSX", containerColor = OpsEmeraldDeep, contentColor = OpsEmerald)
                        }

                        Text(
                            text = "Bundles period-strict $selectedMonthLabel Keys, PM Visitors, and Football & Padel Excel reports.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )

                        OpsExpandableSection(
                            title = "Target Month",
                            summary = selectedMonthLabel,
                            expanded = monthlyPeriodExpanded,
                            onToggle = { monthlyPeriodExpanded = !monthlyPeriodExpanded },
                            accentColor = OpsEmerald,
                            testTag = "expand_monthly_period"
                        ) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                lastTwelveMonths.forEach { (mk, ml) ->
                                    FilterChip(
                                        selected = selectedMonthKey == mk,
                                        onClick = { onSelectMonth(mk, ml) },
                                        label = { Text(ml) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = OpsConsoleElevated,
                                            labelColor = OpsSteel,
                                            selectedContainerColor = OpsEmeraldDeep,
                                            selectedLabelColor = OpsEmerald
                                        )
                                    )
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "$selectedMonthLabel Summary",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OpsWhite
                                )
                                Text(
                                    text = "Visitors: $monthVisCount  •  Viewings: $monthViewCount  •  Keys: $monthKeysCount rows",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                    color = OpsSteel
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Sports (%s): %d (%d FB / %d PD • %.1f hrs)",
                                        selectedMonthLabel,
                                        monthSportsCount,
                                        monthFbCount,
                                        monthPdCount,
                                        monthSportsHours
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                    color = OpsCyan
                                )
                            }
                        }

                        if (canEditRecords) {
                            SpringButton(
                                onClick = { onPrepareMonthlyReport(selectedMonthKey, selectedMonthLabel) },
                                enabled = !isGeneratingReport,
                                colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("generate_monthly_report_button")
                            ) {
                                if (isGeneratingReport) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = OpsObsidian,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Generating Monthly Bundle...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Generate Monthly Bundle & Prompt To/CC", fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Text(
                                text = "View-only access: generating or sending monthly bundles is disabled.",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsAmber
                            )
                        }
                    }
                }
            }
        }
    }
}
