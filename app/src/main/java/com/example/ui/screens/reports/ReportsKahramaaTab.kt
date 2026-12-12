package com.example.ui.screens.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.StaggeredMotionReveal
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsConsoleElevated
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportsKahramaaTab(
    kahramaaAccounts: List<KahramaaAccountEntity>,
    kahramaaReadings: List<KahramaaReadingEntity>,
    isGeneratingReport: Boolean,
    canEditRecords: Boolean = true,
    onOpenKahramaaForm: () -> Unit,
    onOpenKahramaaHistory: () -> Unit,
    onOpenKahramaaPdf: (KahramaaReadingEntity) -> Unit
) {
    val latestReading = kahramaaReadings.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Utility Bubbles
        item {
            StaggeredMotionReveal(
                delayMillis = 0,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canEditRecords) {
                        OpsBubbleChip(
                            title = "Meter Accounts",
                            subtitle = "${kahramaaAccounts.size} units linked",
                            icon = Icons.Filled.ElectricBolt,
                            accentColor = OpsAmber,
                            badgeText = "${kahramaaAccounts.size}",
                            onClick = onOpenKahramaaForm,
                            testTag = "bubble_kahramaa_accounts_shortcut"
                        )
                    }
                    OpsBubbleChip(
                        title = "Reading History",
                        subtitle = "${kahramaaReadings.size} saved PDFs",
                        icon = Icons.Filled.History,
                        accentColor = OpsCyan,
                        badgeText = "${kahramaaReadings.size}",
                        onClick = onOpenKahramaaHistory,
                        testTag = "bubble_kahramaa_history_shortcut"
                    )
                    if (latestReading != null && latestReading.pdfLocalPath.isNotBlank()) {
                        OpsBubbleChip(
                            title = "Latest PDF",
                            subtitle = latestReading.page2UnitLabel.ifBlank { latestReading.unitCode },
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            accentColor = OpsCyan,
                            onClick = { onOpenKahramaaPdf(latestReading) },
                            testTag = "bubble_kahramaa_latest_pdf"
                        )
                    }
                }
            }
        }

        // Kahramaa Move-In / Move-Out Meter Assignment Studio Card (WSF-MM-PMD-KMA)
        item {
            StaggeredMotionReveal(
                delayMillis = 25,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.5f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.testTag("kahramaa_report_card")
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
                                Icon(Icons.Filled.ElectricBolt, contentDescription = null, tint = OpsAmber)
                                Text(
                                    text = "Kahramaa Move-In / Move-Out PDF",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OpsWhite
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OpsStatusPill(
                                label = "WSF-MM-PMD-KMA",
                                containerColor = OpsAmberDeep,
                                contentColor = OpsAmber
                            )
                        }

                        Text(
                            text = "Snap Electric & Water meter photos or upload from Google Drive, let Gemini AI read the numbers, generate the 2-page Move-In/Out PDF matching your Waseef form, and send via Gmail.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )

                        if (latestReading != null) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                                border = BorderStroke(1.dp, OpsBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "LATEST RECORDED READING",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OpsSteel
                                        )
                                        Text(
                                            text = "${latestReading.page2UnitLabel.ifBlank { latestReading.unitCode }} • ${KahramaaMovementType.displayLabel(latestReading.movementType)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = OpsWhite
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Icon(Icons.Filled.ElectricBolt, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(14.dp))
                                                Text(
                                                    text = latestReading.electricReadingKwh.ifBlank { "-" },
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                                    color = OpsAmber
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Icon(Icons.Filled.WaterDrop, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(14.dp))
                                                Text(
                                                    text = latestReading.waterReadingM3.ifBlank { "-" },
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                                    color = OpsCyan
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = latestReading.readingDateOrdinal,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsSteel
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (canEditRecords) {
                                SpringButton(
                                    onClick = onOpenKahramaaForm,
                                    enabled = !isGeneratingReport,
                                    colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("open_kahramaa_form_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Move-In / Out PDF", fontWeight = FontWeight.Bold)
                                }
                            }
                            SpringOutlinedButton(
                                onClick = onOpenKahramaaHistory,
                                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("open_kahramaa_history_button")
                            ) {
                                Icon(Icons.Filled.History, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("History (${kahramaaReadings.size})", color = OpsCyan)
                            }
                        }
                    }
                }
            }
        }
    }
}
