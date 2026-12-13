package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStage
import com.example.data.db.WorkOrderStatusHelper
import com.example.ui.components.MaskedSensitiveText
import com.example.ui.components.OpsBubbleChip
import com.example.ui.components.OpsCalendarDatePickerDialog
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.OpsSuggestionBar
import com.example.ui.components.OpsSuggestionEngine
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringListItemContainer
import com.example.ui.components.SpringOutlinedButton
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

object WorkOrderLinker {
    fun findLinkedWorkOrderForKey(
        entry: KeyRegisterEntity,
        workOrders: List<WorkOrderEntity>
    ): WorkOrderEntity? {
        if (workOrders.isEmpty()) return null
        val explicit = WorkOrderNumberNormalizer.normalize(entry.workOrderNumber)
        if (explicit.isNotEmpty()) {
            workOrders.firstOrNull { WorkOrderNumberNormalizer.matches(it.workOrderNumber, explicit) }
                ?.let { return it }
        }
        val tokens = WorkOrderNumberNormalizer.extractWorkOrderTokens(
            entry.purpose,
            entry.qidOrNote,
            entry.remarks
        )
        if (tokens.isEmpty()) return null
        return workOrders.firstOrNull { wo ->
            tokens.any { tok -> WorkOrderNumberNormalizer.matches(wo.workOrderNumber, tok) }
        }
    }

    fun findLinkedWorkOrderForMaintenance(
        req: MaintenanceRequestEntity,
        workOrders: List<WorkOrderEntity>
    ): WorkOrderEntity? {
        if (workOrders.isEmpty() || req.workOrderNumber.isBlank()) return null
        return workOrders.firstOrNull {
            WorkOrderNumberNormalizer.matches(it.workOrderNumber, req.workOrderNumber)
        }
    }

    fun findLinkedKeysForWorkOrder(
        wo: WorkOrderEntity,
        keys: List<KeyRegisterEntity>
    ): List<KeyRegisterEntity> {
        val woNum = WorkOrderNumberNormalizer.normalize(wo.workOrderNumber)
        if (woNum.isEmpty()) return emptyList()
        return keys.filter { k ->
            WorkOrderNumberNormalizer.matches(k.workOrderNumber, woNum) ||
                WorkOrderNumberNormalizer.extractWorkOrderTokens(k.purpose, k.qidOrNote, k.remarks)
                    .any { tok -> WorkOrderNumberNormalizer.matches(tok, woNum) }
        }
    }

    fun findLinkedMaintenanceForWorkOrder(
        wo: WorkOrderEntity,
        maintenance: List<MaintenanceRequestEntity>
    ): List<MaintenanceRequestEntity> {
        val woNum = WorkOrderNumberNormalizer.normalize(wo.workOrderNumber)
        if (woNum.isEmpty()) return emptyList()
        return maintenance.filter { m ->
            WorkOrderNumberNormalizer.matches(m.workOrderNumber, woNum)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkOrdersTabContent(
    filteredWorkOrders: List<WorkOrderEntity>,
    allWorkOrders: List<WorkOrderEntity>,
    allKeys: List<KeyRegisterEntity>,
    allMaintenance: List<MaintenanceRequestEntity>,
    searchQuery: String,
    stageFilter: WorkOrderStage,
    onSearchQueryChange: (String) -> Unit,
    onStageFilterChange: (WorkOrderStage) -> Unit,
    canEditRecords: Boolean,
    onOpenImportXlsx: () -> Unit,
    onExportCsv: () -> Unit,
    onEditWorkOrder: (WorkOrderEntity) -> Unit,
    onRevealPii: (String, String, String) -> Unit
) {
    var linkedDialogTarget by remember { mutableStateOf<WorkOrderEntity?>(null) }

    val stageCounts = remember(allWorkOrders) {
        val counts = mutableMapOf<WorkOrderStage, Int>()
        WorkOrderStage.entries.forEach { counts[it] = 0 }
        counts[WorkOrderStage.ALL] = allWorkOrders.size
        allWorkOrders.forEach { wo ->
            val st = wo.lifecycleStage
            counts[st] = (counts[st] ?: 0) + 1
        }
        counts
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("work_orders_list"),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                            title = "Import .xlsx / Photo",
                            subtitle = "Work orders sheet",
                            icon = Icons.Filled.UploadFile,
                            accentColor = OpsAmber,
                            onClick = onOpenImportXlsx,
                            testTag = "bubble_wo_import_xlsx"
                        )
                    }
                    OpsBubbleChip(
                        title = "Export CSV",
                        subtitle = "${allWorkOrders.size} work orders",
                        icon = Icons.Filled.Download,
                        accentColor = OpsCyan,
                        onClick = onExportCsv,
                        testTag = "bubble_wo_export_csv"
                    )
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search WO#, flat, tenant, Shajith/Rodel/Sandeep, category...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OpsSteel) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("work_order_clear_search")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OpsSteel)
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("work_order_search_field")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkOrderStage.entries.forEach { stage ->
                        val count = stageCounts[stage] ?: 0
                        val selected = stageFilter == stage
                        FilterChip(
                            selected = selected,
                            onClick = { onStageFilterChange(stage) },
                            label = { Text("${stage.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = when (stage) {
                                    WorkOrderStage.COMPLETED -> OpsEmeraldDeep
                                    WorkOrderStage.AWAITING_TENANT, WorkOrderStage.AWAITING_PM -> OpsAmberDeep
                                    else -> OpsCyanDeep
                                },
                                selectedLabelColor = when (stage) {
                                    WorkOrderStage.COMPLETED -> OpsEmerald
                                    WorkOrderStage.AWAITING_TENANT, WorkOrderStage.AWAITING_PM -> OpsAmber
                                    else -> OpsCyan
                                }
                            ),
                            modifier = Modifier.testTag("wo_stage_chip_${stage.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (filteredWorkOrders.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsBorder),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Assignment,
                            contentDescription = null,
                            tint = OpsCyan,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = if (allWorkOrders.isEmpty()) "No Work Orders Recorded Yet" else "No Matching Work Orders",
                            style = MaterialTheme.typography.titleMedium,
                            color = OpsWhite
                        )
                        Text(
                            text = "Track requests from Waseef landline through PM Sign (Mr. Shajith / Mr. Rodel), Tenant Signature, and Handover to Mr. Sandeep.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsSteel
                        )
                        if (searchQuery.isNotBlank() || stageFilter != WorkOrderStage.ALL) {
                            SpringOutlinedButton(
                                onClick = {
                                    onSearchQueryChange("")
                                    onStageFilterChange(WorkOrderStage.ALL)
                                },
                                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.7f)),
                                modifier = Modifier.testTag("wo_reset_filters_button")
                            ) {
                                Text("Reset Filters", color = OpsCyan)
                            }
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                items = filteredWorkOrders,
                key = { _, item -> item.sn },
                contentType = { _, _ -> "work_order_row" }
            ) { index, wo ->
                val linkedKeys = remember(wo.workOrderNumber, allKeys) {
                    WorkOrderLinker.findLinkedKeysForWorkOrder(wo, allKeys)
                }
                val linkedMaint = remember(wo.workOrderNumber, allMaintenance) {
                    WorkOrderLinker.findLinkedMaintenanceForWorkOrder(wo, allMaintenance)
                }
                SpringListItemContainer(itemKey = wo.sn, index = index) {
                    WorkOrderCard(
                        wo = wo,
                        linkedKeys = linkedKeys,
                        linkedMaintCount = linkedMaint.size,
                        onClick = { onEditWorkOrder(wo) },
                        onOpenLinkedRecords = { linkedDialogTarget = wo },
                        onRevealPii = onRevealPii
                    )
                }
            }
        }
    }

    linkedDialogTarget?.let { target ->
        val keys = WorkOrderLinker.findLinkedKeysForWorkOrder(target, allKeys)
        val maint = WorkOrderLinker.findLinkedMaintenanceForWorkOrder(target, allMaintenance)
        WorkOrderLinkedRecordsDialog(
            workOrder = target,
            linkedKeys = keys,
            linkedMaintenance = maint,
            onDismiss = { linkedDialogTarget = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkOrderCard(
    wo: WorkOrderEntity,
    linkedKeys: List<KeyRegisterEntity>,
    linkedMaintCount: Int,
    onClick: () -> Unit,
    onOpenLinkedRecords: () -> Unit,
    onRevealPii: (String, String, String) -> Unit
) {
    val stage = wo.lifecycleStage
    val borderAccent = when (stage) {
        WorkOrderStage.COMPLETED -> OpsEmerald.copy(alpha = 0.55f)
        WorkOrderStage.READY_FOR_SANDEEP -> OpsCyan.copy(alpha = 0.55f)
        WorkOrderStage.AWAITING_TENANT -> OpsAmber.copy(alpha = 0.55f)
        else -> OpsBorder
    }
    val interaction = remember { MutableInteractionSource() }
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsole),
        border = BorderStroke(1.dp, borderAccent),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick
            )
            .testTag("work_order_card_${wo.sn}")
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
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OpsStatusPill(
                        label = wo.workOrderNumber.ifBlank { "SN #${wo.sn}" },
                        containerColor = if (stage == WorkOrderStage.COMPLETED) OpsEmeraldDeep else OpsAmberDeep,
                        contentColor = if (stage == WorkOrderStage.COMPLETED) OpsEmerald else OpsAmber
                    )
                    OpsStatusPill(
                        label = wo.category.ifBlank { WorkOrderCategory.OTHER },
                        containerColor = OpsConsoleElevated,
                        contentColor = OpsWhite
                    )
                    if (wo.isClosed) {
                        OpsStatusPill(
                            label = "DONE",
                            containerColor = OpsEmeraldDeep,
                            contentColor = OpsEmerald
                        )
                    }
                    if (wo.hasReviewFlag) {
                        OpsStatusPill(
                            label = if (wo.dateNeedsReview) "DATE NEEDS REVIEW" else "NEEDS REVIEW",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                OpsStatusPill(
                    label = wo.flatUnitLocation.ifBlank { "-" },
                    containerColor = OpsCyanDeep,
                    contentColor = OpsCyan
                )
            }

            Text(
                text = wo.description.ifBlank { wo.category },
                style = MaterialTheme.typography.bodyMedium,
                color = OpsWhite
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val dateLabel = OpsDateTime.formatForDisplay(wo.requestDate).ifBlank { "-" }
                val viaLabel = wo.requestedVia.ifBlank { "Waseef Landline" }
                Text(
                    text = "$dateLabel  |  ${wo.tenantName.ifBlank { "-" }}  |  $viaLabel",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
                    color = OpsSteel,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (wo.phoneNumber.isNotBlank()) {
                    MaskedSensitiveText(
                        labelPrefix = "Tel: ",
                        rawValue = wo.phoneNumber,
                        onReveal = { onRevealPii("WORK_ORDER", wo.sn.toString(), "phoneNumber") },
                        testTag = "mask_wo_phone_${wo.sn}"
                    )
                }
                if (wo.qidNumber.isNotBlank()) {
                    MaskedSensitiveText(
                        labelPrefix = "QID: ",
                        rawValue = wo.qidNumber,
                        onReveal = { onRevealPii("WORK_ORDER", wo.sn.toString(), "qidNumber") },
                        testTag = "mask_wo_qid_${wo.sn}"
                    )
                }
            }

            // 3-Step Approval & Handover Pipeline Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WorkOrderStepBadge(
                    stepLabel = wo.pmRepName.ifBlank { WorkOrderReps.MR_SHAJITH },
                    done = wo.pmSigned,
                    dateDisplay = OpsDateTime.formatForDisplay(wo.pmSignedDate),
                    modifier = Modifier.weight(1f)
                )
                WorkOrderStepBadge(
                    stepLabel = "TENANT SIGN",
                    done = wo.tenantSigned,
                    dateDisplay = OpsDateTime.formatForDisplay(wo.tenantSignedDate),
                    modifier = Modifier.weight(1f)
                )
                WorkOrderStepBadge(
                    stepLabel = wo.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP },
                    done = wo.handedOver,
                    dateDisplay = OpsDateTime.formatForDisplay(wo.handedOverDate),
                    doneFallback = "Done",
                    modifier = Modifier.weight(1f)
                )
            }

            if (wo.isClosed) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OpsEmeraldDeep,
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wo_closed_banner_${wo.sn}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(15.dp))
                        Text(
                            text = "Closed • Everything Done (PM Sign, Tenant Sign & Handed to ${wo.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = OpsEmerald
                        )
                    }
                }
            } else if (wo.pmSigned && !wo.tenantSigned) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OpsAmberDeep,
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(15.dp))
                        Text(
                            text = "Awaiting Tenant Sign — Do Not Execute / Release Key",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = OpsAmber
                        )
                    }
                }
            } else if (wo.pmSigned && wo.tenantSigned && !wo.handedOver) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OpsCyanDeep,
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tenant Signed — Ready for Handover to ${wo.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = OpsCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            val totalLinked = linkedKeys.size + linkedMaintCount
            val hasUnreturnedKey = linkedKeys.any { it.isUnreturnedAlert }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (totalLinked > 0) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (hasUnreturnedKey) OpsCrimsonSurface else OpsCyanDeep,
                        border = BorderStroke(
                            1.dp,
                            if (hasUnreturnedKey) OpsCrimsonBorder else OpsCyan.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onOpenLinkedRecords() }
                            .testTag("wo_linked_records_${wo.sn}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Link,
                                contentDescription = "View linked key and maintenance records",
                                tint = if (hasUnreturnedKey) OpsCrimsonText else OpsCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Linked: ${linkedKeys.size} Key(s) • $linkedMaintCount Maint",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasUnreturnedKey) OpsCrimsonText else OpsCyan
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                RecordSyncBadge(
                    syncStatus = wo.syncStatus,
                    syncError = wo.syncError
                )
            }
        }
    }
}

@Composable
private fun WorkOrderStepBadge(
    stepLabel: String,
    done: Boolean,
    dateDisplay: String,
    modifier: Modifier = Modifier,
    doneFallback: String = "Signed"
) {
    val bg = if (done) OpsEmeraldDeep else OpsConsoleElevated
    val accent = if (done) OpsEmerald else OpsSteel
    val border = if (done) OpsEmerald.copy(alpha = 0.55f) else OpsBorder
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (done) Icons.Filled.CheckCircle else Icons.Filled.Schedule,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = stepLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (done) OpsEmerald else OpsWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (done) dateDisplay.ifBlank { doneFallback } else "Pending",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun WorkOrderSignOffSummaryDialog(
    workOrder: WorkOrderEntity,
    onDismiss: () -> Unit,
    onJumpToWorkOrders: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpsSlate,
        titleContentColor = OpsWhite,
        textContentColor = OpsSteel,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Assignment, contentDescription = null, tint = OpsAmber)
                Text("Work Order ${workOrder.workOrderNumber.ifBlank { "#${workOrder.sn}" }}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OpsStatusPill(
                        label = workOrder.category.ifBlank { WorkOrderCategory.OTHER },
                        containerColor = OpsConsole,
                        contentColor = OpsWhite
                    )
                    if (workOrder.flatUnitLocation.isNotBlank()) {
                        OpsStatusPill(
                            label = workOrder.flatUnitLocation,
                            containerColor = OpsCyanDeep,
                            contentColor = OpsCyan
                        )
                    }
                }
                if (workOrder.tenantName.isNotBlank()) {
                    Text(
                        text = "Tenant: ${workOrder.tenantName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsWhite
                    )
                }
                if (workOrder.description.isNotBlank()) {
                    Text(
                        text = workOrder.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                }
                HorizontalDivider(color = OpsBorder)
                WorkOrderStepBadge(
                    stepLabel = "1. PM Sign (${workOrder.pmRepName.ifBlank { WorkOrderReps.MR_SHAJITH }})",
                    done = workOrder.pmSigned,
                    dateDisplay = OpsDateTime.formatForDisplay(workOrder.pmSignedDate),
                    modifier = Modifier.fillMaxWidth()
                )
                WorkOrderStepBadge(
                    stepLabel = "2. Tenant Sign (Authorization)",
                    done = workOrder.tenantSigned,
                    dateDisplay = OpsDateTime.formatForDisplay(workOrder.tenantSignedDate),
                    modifier = Modifier.fillMaxWidth()
                )
                WorkOrderStepBadge(
                    stepLabel = "3. Handover (${workOrder.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }})",
                    done = workOrder.handedOver,
                    dateDisplay = OpsDateTime.formatForDisplay(workOrder.handedOverDate),
                    doneFallback = "Done",
                    modifier = Modifier.fillMaxWidth()
                )
                if (workOrder.isClosed) {
                    Text(
                        text = "Closed: PM Sign, Tenant Sign & Mr. Sandeep handover are all done.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsEmerald,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (!workOrder.tenantSigned) {
                    Text(
                        text = "Warning: Tenant signature has not been recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsAmber,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            if (onJumpToWorkOrders != null) {
                SpringButton(
                    onClick = onJumpToWorkOrders,
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian)
                ) {
                    Text("Open Work Orders", fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = OpsCyan)
                }
            }
        },
        dismissButton = {
            if (onJumpToWorkOrders != null) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = OpsSteel)
                }
            }
        }
    )
}

@Composable
private fun WorkOrderLinkedRecordsDialog(
    workOrder: WorkOrderEntity,
    linkedKeys: List<KeyRegisterEntity>,
    linkedMaintenance: List<MaintenanceRequestEntity>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpsSlate,
        titleContentColor = OpsWhite,
        textContentColor = OpsSteel,
        title = {
            Text("Linked Records • ${workOrder.workOrderNumber.ifBlank { "#${workOrder.sn}" }}")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (linkedKeys.isNotEmpty()) {
                    Text(
                        text = "Key Register (${linkedKeys.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = OpsCyan
                    )
                    linkedKeys.forEach { k ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (k.isUnreturnedAlert) OpsCrimsonSurface else OpsConsole
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (k.isUnreturnedAlert) OpsCrimsonBorder else OpsBorder
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "SI ${k.si} • ${k.flatUnitLocation} • ${k.status}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = OpsTabularFontFamily),
                                    color = if (k.isUnreturnedAlert) OpsCrimsonText else OpsWhite
                                )
                                Text(
                                    text = "${k.keyCardType.ifBlank { "-" }} • ${k.purpose.ifBlank { "-" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                                Text(
                                    text = "To: ${k.issuedTo.ifBlank { "-" }} • Out: ${OpsDateTime.formatForDisplay(k.dateOut)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpsSteel
                                )
                            }
                        }
                    }
                }
                if (linkedMaintenance.isNotEmpty()) {
                    Text(
                        text = "Maintenance Log (${linkedMaintenance.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = OpsAmber
                    )
                    linkedMaintenance.forEach { m ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = OpsConsole),
                            border = BorderStroke(1.dp, OpsBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "SN ${m.sn} • ${m.flatDetails.ifBlank { "-" }} • ${OpsDateTime.formatForDisplay(m.date)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = OpsTabularFontFamily),
                                    color = OpsAmber
                                )
                                Text(
                                    text = m.requestDetails,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsWhite
                                )
                            }
                        }
                    }
                }
                if (linkedKeys.isEmpty() && linkedMaintenance.isEmpty()) {
                    Text("No linked Key Register or Maintenance rows yet.")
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkOrderEditSheet(
    initial: WorkOrderEntity,
    allKeys: List<KeyRegisterEntity> = emptyList(),
    allMaintenance: List<MaintenanceRequestEntity> = emptyList(),
    allVisitors: List<VisitorDayEntity> = emptyList(),
    canEdit: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (WorkOrderEntity) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDeleteConfirm by remember(initial) { mutableStateOf(false) }
    var focusedField by remember(initial) { mutableStateOf<String?>("WO") }

    var workOrderNumber by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.workOrderNumber))
    }
    var requestDate by remember(initial) {
        mutableStateOf(OpsDateTime.formatForDisplay(initial.requestDate).ifBlank { OpsDateTime.todayDisplay() })
    }
    var showRequestDatePicker by remember(initial) { mutableStateOf(false) }
    var category by remember(initial) {
        mutableStateOf(initial.category.ifBlank { WorkOrderCategory.OTHER })
    }
    var requestedVia by remember(initial) {
        mutableStateOf(initial.requestedVia.ifBlank { "Waseef Landline" })
    }
    var flat by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.flatUnitLocation))
    }
    var tenantName by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.tenantName))
    }
    var phone by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.phoneNumber))
    }
    var qid by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.qidNumber))
    }
    var description by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.description))
    }
    var pmRepName by remember(initial) {
        mutableStateOf(initial.pmRepName.ifBlank { WorkOrderReps.MR_SHAJITH })
    }
    var pmSigned by remember(initial) { mutableStateOf(initial.pmSigned) }
    var pmSignedDate by remember(initial) {
        mutableStateOf(OpsDateTime.formatForDisplay(initial.pmSignedDate))
    }
    var tenantSigned by remember(initial) { mutableStateOf(initial.tenantSigned) }
    var tenantSignedDate by remember(initial) {
        mutableStateOf(OpsDateTime.formatForDisplay(initial.tenantSignedDate))
    }
    var handedToName by remember(initial) {
        mutableStateOf(initial.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP })
    }
    var handedOver by remember(initial) { mutableStateOf(initial.handedOver) }
    var handedOverDate by remember(initial) {
        mutableStateOf(OpsDateTime.formatForDisplay(initial.handedOverDate))
    }
    var remarks by remember(initial) {
        mutableStateOf(OpsSuggestionEngine.toUpperCaps(initial.remarks))
    }

    val flatSuggestions by produceState<List<String>>(
        initialValue = emptyList(),
        canEdit,
        focusedField,
        flat,
        allKeys,
        allMaintenance,
        allVisitors
    ) {
        value = if (canEdit && focusedField == "FLAT") {
            withContext(Dispatchers.Default) {
                OpsSuggestionEngine.suggestUnits(
                    query = flat,
                    allKeys = allKeys,
                    maintenance = allMaintenance,
                    visitorDays = allVisitors
                )
            }
        } else emptyList()
    }

    val parsedReqDate = remember(requestDate) { OpsDateTime.parseFormDateToIso(requestDate.trim()) }
    val reqDateValid = requestDate.isNotBlank() && parsedReqDate.isIso && !parsedReqDate.needsReview

    val parsedPmDate = remember(pmSignedDate) {
        if (pmSignedDate.isBlank()) null else OpsDateTime.parseFormDateToIso(pmSignedDate.trim())
    }
    val parsedTenantDate = remember(tenantSignedDate) {
        if (tenantSignedDate.isBlank()) null else OpsDateTime.parseFormDateToIso(tenantSignedDate.trim())
    }
    val parsedHandoverDate = remember(handedOverDate) {
        if (handedOverDate.isBlank()) null else OpsDateTime.parseFormDateToIso(handedOverDate.trim())
    }

    val signDatesValid = (parsedPmDate == null || (parsedPmDate.isIso && !parsedPmDate.needsReview)) &&
        (parsedTenantDate == null || (parsedTenantDate.isIso && !parsedTenantDate.needsReview)) &&
        (parsedHandoverDate == null || (parsedHandoverDate.isIso && !parsedHandoverDate.needsReview))

    val lengthsValid = workOrderNumber.trim().length <= 40 &&
        flat.trim().length <= 40 &&
        tenantName.trim().length <= 80 &&
        description.trim().length <= 320 &&
        remarks.trim().length <= 240

    val canSave = reqDateValid &&
        signDatesValid &&
        lengthsValid &&
        (description.isNotBlank() || workOrderNumber.isNotBlank())

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = OpsSlate) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val title = when {
                    !canEdit -> "Work Order ${initial.workOrderNumber.ifBlank { "#${initial.sn}" }}"
                    initial.sn == 0 -> "New Work Order"
                    else -> "Edit Work Order #${initial.sn}"
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                if (canEdit && onDelete != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("wo_delete_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Work Order", tint = OpsCrimson)
                    }
                } else if (!canEdit) {
                    OpsStatusPill("VIEW-ONLY", OpsAmberDeep, OpsAmber)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = workOrderNumber,
                    onValueChange = { if (canEdit) workOrderNumber = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Work Order # (WO-)") },
                    placeholder = { Text("WO-1042") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "WO" }
                        .testTag("wo_number_input")
                )
                OutlinedTextField(
                    value = requestDate,
                    onValueChange = { if (canEdit) requestDate = it },
                    readOnly = !canEdit,
                    label = { Text("Date (dd/MM/yyyy)") },
                    trailingIcon = if (canEdit) {
                        {
                            IconButton(onClick = { showRequestDatePicker = true }) {
                                Icon(Icons.Filled.CalendarToday, contentDescription = "Pick Date", tint = OpsCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    isError = canEdit && requestDate.isNotBlank() && !reqDateValid,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "WORK ORDER CATEGORY",
                style = MaterialTheme.typography.labelSmall,
                color = OpsSteel
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WorkOrderCategory.ALL_CATEGORIES.forEachIndexed { idx, cat ->
                    FilterChip(
                        selected = category.equals(cat, ignoreCase = true),
                        onClick = { if (canEdit) category = cat },
                        label = { Text(cat) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = OpsConsole,
                            labelColor = OpsSteel,
                            selectedContainerColor = OpsCyanDeep,
                            selectedLabelColor = OpsCyan
                        ),
                        modifier = Modifier.testTag("wo_category_chip_$idx")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = flat,
                    onValueChange = { if (canEdit) flat = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Flat / Unit / Location") },
                    placeholder = { Text("M-A04-16 or COMPOUND") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (canEdit && it.isFocused) focusedField = "FLAT" }
                        .testTag("wo_flat_input")
                )
                OutlinedTextField(
                    value = requestedVia,
                    onValueChange = { if (canEdit) requestedVia = it },
                    readOnly = !canEdit,
                    label = { Text("Requested Via") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            if (canEdit && focusedField == "FLAT") {
                OpsSuggestionBar(
                    suggestions = flatSuggestions,
                    label = "Unit / Flat Suggestions",
                    onSelect = { flat = it },
                    testTagPrefix = "wo_flat_suggestion"
                )
            }

            OutlinedTextField(
                value = tenantName,
                onValueChange = { if (canEdit) tenantName = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Tenant / Resident Name") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wo_tenant_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { if (canEdit) phone = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("Phone Number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = qid,
                    onValueChange = { if (canEdit) qid = OpsSuggestionEngine.toUpperCaps(it) },
                    readOnly = !canEdit,
                    label = { Text("QID Number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = description,
                onValueChange = { if (canEdit) description = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Work Order Description *") },
                placeholder = { Text("Describe key duplication, door opening, clubhouse, repair...") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wo_description_input")
            )

            // 3-Stage Sign-Off & Handover Card
            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
                border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "3-STAGE APPROVAL & HANDOVER",
                        style = MaterialTheme.typography.labelMedium,
                        color = OpsCyan
                    )

                    val isAllClosed = pmSigned && tenantSigned && handedOver
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isAllClosed) OpsEmeraldDeep else OpsConsole,
                        border = BorderStroke(
                            1.dp,
                            if (isAllClosed) OpsEmerald.copy(alpha = 0.65f) else OpsBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Work Order Closed • Marked as Done",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isAllClosed) OpsEmerald else OpsWhite
                                )
                                Text(
                                    text = "PM Sign, Tenant Sign & Handed to ${handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }} all done",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isAllClosed) OpsEmerald.copy(alpha = 0.9f) else OpsSteel
                                )
                            }
                            Switch(
                                checked = isAllClosed,
                                onCheckedChange = { checked ->
                                    if (canEdit) {
                                        if (checked) {
                                            val fallbackDate = requestDate.trim().ifBlank { OpsDateTime.todayDisplay() }
                                            pmSigned = true
                                            if (pmSignedDate.isBlank()) pmSignedDate = fallbackDate
                                            tenantSigned = true
                                            if (tenantSignedDate.isBlank()) tenantSignedDate = fallbackDate
                                            handedOver = true
                                            if (handedOverDate.isBlank()) handedOverDate = fallbackDate
                                        } else {
                                            handedOver = false
                                        }
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = OpsObsidian,
                                    checkedTrackColor = OpsEmerald
                                ),
                                modifier = Modifier.testTag("wo_closed_switch")
                            )
                        }
                    }

                    // Stage 1: PM Office Representative
                    Text(
                        text = "1. PM Office Sign",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpsWhite
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = pmRepName.contains("SHAJITH", ignoreCase = true),
                            onClick = { if (canEdit) pmRepName = WorkOrderReps.MR_SHAJITH },
                            label = { Text("Mr. Shajith") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            ),
                            modifier = Modifier.testTag("wo_pm_rep_shajith")
                        )
                        FilterChip(
                            selected = pmRepName.contains("RODEL", ignoreCase = true),
                            onClick = { if (canEdit) pmRepName = WorkOrderReps.MR_RODEL },
                            label = { Text("Mr. Rodel") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            ),
                            modifier = Modifier.testTag("wo_pm_rep_rodel")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("PM Rep Signed ($pmRepName)", style = MaterialTheme.typography.bodyMedium, color = OpsWhite)
                            Text("Signed before issuing work order to tenant", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                        }
                        Switch(
                            checked = pmSigned,
                            onCheckedChange = { checked ->
                                if (canEdit) {
                                    pmSigned = checked
                                    if (checked && pmSignedDate.isBlank()) {
                                        pmSignedDate = OpsDateTime.todayDisplay()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = OpsObsidian, checkedTrackColor = OpsEmerald),
                            modifier = Modifier.testTag("wo_pm_signed_switch")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pmRepName,
                            onValueChange = { if (canEdit) pmRepName = OpsSuggestionEngine.toUpperCaps(it) },
                            readOnly = !canEdit,
                            label = { Text("PM Rep") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pmSignedDate,
                            onValueChange = { if (canEdit) pmSignedDate = it },
                            readOnly = !canEdit,
                            label = { Text("PM Sign Date") },
                            placeholder = { Text("dd/MM/yyyy") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(color = OpsBorder)

                    // Stage 2: Tenant Sign
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("2. Tenant Signed", style = MaterialTheme.typography.bodyMedium, color = OpsWhite)
                            Text("Tenant signature authorizes action/key/booking", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                        }
                        Switch(
                            checked = tenantSigned,
                            onCheckedChange = { checked ->
                                if (canEdit) {
                                    tenantSigned = checked
                                    if (checked && tenantSignedDate.isBlank()) {
                                        tenantSignedDate = OpsDateTime.todayDisplay()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = OpsObsidian, checkedTrackColor = OpsEmerald),
                            modifier = Modifier.testTag("wo_tenant_signed_switch")
                        )
                    }
                    if (!tenantSigned) {
                        Text(
                            text = "Note: Do not duplicate keys, open apartment doors, or release access until Tenant Sign is marked.",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsAmber
                        )
                    }
                    OutlinedTextField(
                        value = tenantSignedDate,
                        onValueChange = { if (canEdit) tenantSignedDate = it },
                        readOnly = !canEdit,
                        label = { Text("Tenant Sign Date (dd/MM/yyyy)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider(color = OpsBorder)

                    // Stage 3: Handover to Mr. Sandeep
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("3. Handed Over to ${handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }}", style = MaterialTheme.typography.bodyMedium, color = OpsWhite)
                            Text("Recorded & submitted after tenant signature", style = MaterialTheme.typography.labelSmall, color = OpsSteel)
                        }
                        Switch(
                            checked = handedOver,
                            onCheckedChange = { checked ->
                                if (canEdit) {
                                    handedOver = checked
                                    if (checked && handedOverDate.isBlank()) {
                                        handedOverDate = OpsDateTime.todayDisplay()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = OpsObsidian, checkedTrackColor = OpsEmerald),
                            modifier = Modifier.testTag("wo_handed_over_switch")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = handedToName,
                            onValueChange = { if (canEdit) handedToName = OpsSuggestionEngine.toUpperCaps(it) },
                            readOnly = !canEdit,
                            label = { Text("Handed To") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = handedOverDate,
                            onValueChange = { if (canEdit) handedOverDate = it },
                            readOnly = !canEdit,
                            label = { Text("Handover Date") },
                            placeholder = { Text("dd/MM/yyyy") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = remarks,
                onValueChange = { if (canEdit) remarks = OpsSuggestionEngine.toUpperCaps(it) },
                readOnly = !canEdit,
                label = { Text("Remarks") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth()
            )

            if (canEdit && !canSave) {
                val hint = when {
                    !reqDateValid -> "Enter a valid request date (dd/MM/yyyy or yyyy-MM-dd)."
                    !signDatesValid -> "Verify PM Sign, Tenant Sign, or Handover date formats."
                    !lengthsValid -> "One or more fields exceed the maximum allowed length."
                    else -> "Enter a Work Order # or description."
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
                                WorkOrderStatusHelper.applyClosedCompletion(
                                    initial.copy(
                                        workOrderNumber = WorkOrderNumberNormalizer.normalize(workOrderNumber),
                                        requestDate = parsedReqDate.value,
                                        category = category.trim().ifBlank { WorkOrderCategory.OTHER },
                                        flatUnitLocation = flat.trim(),
                                        tenantName = tenantName.trim(),
                                        phoneNumber = phone.trim(),
                                        qidNumber = qid.trim(),
                                        description = description.trim(),
                                        requestedVia = requestedVia.trim().ifBlank { "Waseef Landline" },
                                        pmRepName = WorkOrderReps.canonicalPmRep(pmRepName),
                                        pmSigned = pmSigned,
                                        pmSignedDate = parsedPmDate?.value.orEmpty(),
                                        tenantSigned = tenantSigned,
                                        tenantSignedDate = parsedTenantDate?.value.orEmpty(),
                                        handedToName = handedToName.trim().ifBlank { WorkOrderReps.MR_SANDEEP },
                                        handedOver = handedOver,
                                        handedOverDate = parsedHandoverDate?.value.orEmpty(),
                                        remarks = remarks.trim(),
                                        dateNeedsReview = false,
                                        needsReview = false
                                    )
                                )
                            )
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wo_save_button")
                    ) {
                        Text("Save Work Order", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showRequestDatePicker) {
        OpsCalendarDatePickerDialog(
            currentDateInput = requestDate,
            titleText = "Select Work Order Date",
            onDismiss = { showRequestDatePicker = false },
            onDateSelected = { selected -> requestDate = selected }
        )
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            title = { Text("Delete Work Order?") },
            text = { Text("Soft-delete Work Order ${initial.workOrderNumber.ifBlank { "#${initial.sn}" }} (${initial.flatUnitLocation})? You can undo right after.") },
            confirmButton = {
                SpringButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_delete_work_order_button")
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
