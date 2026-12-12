package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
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
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KahramaaHistorySheet(
    readings: List<KahramaaReadingEntity>,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean = true,
    isBusy: Boolean,
    onOpenPdf: (KahramaaReadingEntity) -> Unit,
    onResendGmail: (KahramaaReadingEntity) -> Unit,
    onDeleteReading: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // "ALL" | "MOVE_OUT" | "MOVE_IN"
    var confirmDelete by remember { mutableStateOf<KahramaaReadingEntity?>(null) }

    val filtered = remember(readings, searchQuery, filterMode) {
        val q = searchQuery.trim()
        readings.filter { item ->
            val modeOk = filterMode == "ALL" || KahramaaMovementType.normalize(item.movementType) == filterMode
            val queryOk = q.isEmpty() ||
                item.unitCode.contains(q, ignoreCase = true) ||
                item.page2UnitLabel.contains(q, ignoreCase = true) ||
                item.electricMeterNumber.contains(q, ignoreCase = true) ||
                item.waterMeterNumber.contains(q, ignoreCase = true) ||
                item.representativeName.contains(q, ignoreCase = true)
            modeOk && queryOk
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Kahramaa Move-In/Out History",
                        style = MaterialTheme.typography.headlineSmall,
                        color = OpsWhite
                    )
                    Text(
                        text = "${readings.size} recorded form(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpsSteel
                    )
                }
                OpsStatusPill(
                    label = "${filtered.size} SHOWN",
                    containerColor = OpsCyanDeep,
                    contentColor = OpsCyan
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = OpsSuggestionEngine.toUpperCaps(it) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                placeholder = { Text("Search unit, meter no, or representative") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("km_history_search_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "ALL" to "All",
                    KahramaaMovementType.MOVE_OUT to "Move Out",
                    KahramaaMovementType.MOVE_IN to "Move In"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filterMode == key,
                        onClick = { filterMode = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        ),
                        modifier = Modifier.testTag("km_history_filter_${key.lowercase(Locale.US)}")
                    )
                }
            }

            if (filtered.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No Kahramaa Move-In/Out forms match the current filter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val isMoveIn = KahramaaMovementType.normalize(item.movementType) == KahramaaMovementType.MOVE_IN
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, if (isMoveIn) OpsEmerald.copy(alpha = 0.5f) else OpsAmber.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = item.page2UnitLabel.ifBlank { item.unitCode },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OpsWhite,
                                            fontWeight = FontWeight.Bold
                                        )
                                        OpsStatusPill(
                                            label = KahramaaMovementType.displayLabel(item.movementType).uppercase(Locale.US),
                                            containerColor = if (isMoveIn) OpsEmeraldDeep else OpsAmberDeep,
                                            contentColor = if (isMoveIn) OpsEmerald else OpsAmber
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RecordSyncBadge(syncStatus = item.syncStatus)
                                        if (canDeleteRecords) {
                                            IconButton(onClick = { confirmDelete = item }) {
                                                Icon(
                                                    Icons.Filled.DeleteOutline,
                                                    contentDescription = "Delete Kahramaa reading",
                                                    tint = OpsCrimson
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = "Date: ${item.readingDateOrdinal.ifBlank { item.readingDateIso }} • Cluster ${item.clusterArea} / ${item.buildingNo} / Apt ${item.apartmentNo}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsSteel
                                )
                                Text(
                                    text = "E-Meter ${item.electricMeterNumber.ifBlank { "-" }}: ${item.electricReadingKwh.ifBlank { "-" }} KWH  |  W-Meter ${item.waterMeterNumber.ifBlank { "-" }}: ${item.waterReadingM3.ifBlank { "-" }} m³",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                                    color = OpsWhite
                                )
                                if (item.representativeName.isNotBlank()) {
                                    Text(
                                        text = "Rep: ${item.representativeName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OpsCyan
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpringOutlinedButton(
                                        onClick = { onOpenPdf(item) },
                                        enabled = !isBusy,
                                        border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open PDF", color = OpsCyan)
                                    }
                                    if (canEditRecords) {
                                        SpringOutlinedButton(
                                            onClick = { onResendGmail(item) },
                                            enabled = !isBusy,
                                            border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Gmail", color = OpsEmerald)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    confirmDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Kahramaa Form?") },
            text = { Text("Remove ${entry.page2UnitLabel} (${entry.readingDateOrdinal}) from history? You can undo immediately after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onDeleteReading(entry.id)
                        confirmDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}
