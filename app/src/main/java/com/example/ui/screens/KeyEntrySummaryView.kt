package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.WorkOrderEntity
import com.example.data.db.normalizeSpareUnitCode
import com.example.ui.components.LivePulseBeacon
import com.example.ui.components.MaskedSensitiveText
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.RecordSyncBadge
import com.example.ui.components.SensitiveMasking
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.TenantDossierAggregator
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
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyEntrySummaryView(
    entry: KeyRegisterEntity,
    spareKeys: List<SpareKeyInventoryEntity>,
    canEdit: Boolean,
    onRevealPii: (String, String, String) -> Unit,
    onRetrySync: () -> Unit,
    onQuickReturn: () -> Unit,
    onEditDetails: () -> Unit,
    onRequestDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    workOrders: List<WorkOrderEntity> = emptyList(),
    onOpenWorkOrderDialog: ((WorkOrderEntity) -> Unit)? = null
) {
    val isAlert = entry.isUnreturnedAlert
    val isReturned = entry.status.equals(KeyStatus.RETURNED, ignoreCase = true)
    val isMoveOut = entry.status.equals(KeyStatus.MOVE_OUT, ignoreCase = true)
    val isSettledReturn = isReturned || isMoveOut
    val isTenantIssued = entry.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
        entry.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true) ||
        (!isSettledReturn && KeyStatus.isMoveInPurpose(entry.purpose))

    val unitCode = normalizeSpareUnitCode(entry.flatUnitLocation)
    val officeStock = spareKeys.firstOrNull { it.unitCode == unitCode }?.officeKeyCount
    val fieldPolicy = KeyWorkflowRules.buildFieldPolicy(entry.status, entry.purpose, entry.status)
    val entryTCodes = remember(entry) {
        TenantDossierAggregator.extractTCodes(entry.issuedTo, entry.qidOrNote, entry.remarks)
    }
    val linkedWo = remember(entry, workOrders) {
        WorkOrderLinker.findLinkedWorkOrderForKey(entry, workOrders)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("key_summary_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (canEdit) "Key Summary • SI ${entry.si}" else "Key Entry Details • SI ${entry.si}",
                    style = MaterialTheme.typography.titleLarge,
                    color = OpsWhite
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = fieldPolicy.modeBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isAlert) OpsCrimsonText else OpsCyan
                )
            }
            if (canEdit && onRequestDelete != null) {
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier.testTag("delete_key_button_${entry.si}")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete key entry", tint = OpsCrimson)
                }
            } else if (!canEdit) {
                OpsStatusPill(label = "VIEW-ONLY", containerColor = OpsAmberDeep, contentColor = OpsAmber)
            }
        }

        // Hero Status & Unit Banner
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isAlert) OpsCrimsonSurface else OpsConsoleElevated
            ),
            border = BorderStroke(
                1.dp,
                when {
                    isAlert -> OpsCrimsonBorder
                    isTenantIssued -> OpsCyan.copy(alpha = 0.55f)
                    isSettledReturn -> OpsEmerald.copy(alpha = 0.55f)
                    else -> OpsBorder
                }
            ),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isAlert) {
                            LivePulseBeacon(color = OpsCrimson, size = 8.dp, animate = false)
                        } else {
                            Icon(
                                imageVector = if (isTenantIssued) Icons.Filled.HomeWork else Icons.Filled.Key,
                                contentDescription = null,
                                tint = if (isSettledReturn) OpsEmerald else OpsCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = entry.flatUnitLocation.ifBlank { "Unit Not Specified" },
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                            color = OpsWhite
                        )
                    }
                    val statusLabel = when {
                        entry.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true) ||
                            entry.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) -> "MOVE IN • NEW TENANT"
                        entry.status.equals(KeyStatus.MOVE_OUT, ignoreCase = true) -> "MOVE OUT • TENANT LEAVING"
                        entry.status.isBlank() -> "UNSPECIFIED"
                        else -> entry.status.trim().uppercase()
                    }
                    OpsStatusPill(
                        label = statusLabel,
                        containerColor = when {
                            isAlert -> OpsCrimsonBorder.copy(alpha = 0.45f)
                            isTenantIssued -> OpsCyanDeep
                            isSettledReturn -> OpsEmeraldDeep
                            else -> OpsConsole
                        },
                        contentColor = when {
                            isAlert -> OpsCrimsonText
                            isTenantIssued -> OpsCyan
                            isSettledReturn -> OpsEmerald
                            else -> OpsSteel
                        }
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.purpose.isNotBlank()) {
                        OpsStatusPill(
                            label = entry.purpose.uppercase(),
                            containerColor = OpsConsole,
                            contentColor = OpsWhite
                        )
                    }
                    if (entry.keyCardType.isNotBlank()) {
                        OpsStatusPill(
                            label = entry.keyCardType.uppercase(),
                            containerColor = OpsConsole,
                            contentColor = OpsCyan
                        )
                    }
                    if (entryTCodes.isNotEmpty()) {
                        OpsStatusPill(
                            label = "T-CODE: ${entryTCodes.joinToString(", ")}",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    if (officeStock != null) {
                        OpsStatusPill(
                            label = "Office Spare Stock: $officeStock",
                            containerColor = OpsConsole,
                            contentColor = if (officeStock <= 0) OpsCrimsonText else OpsEmerald
                        )
                    }
                    if (entry.hasReviewFlag) {
                        OpsStatusPill(
                            label = if (entry.dateNeedsReview) "DATE NEEDS REVIEW" else "NEEDS REVIEW",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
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
                                .clickable(enabled = onOpenWorkOrderDialog != null) {
                                    onOpenWorkOrderDialog?.invoke(linkedWo)
                                }
                                .testTag("summary_linked_wo_${entry.si}")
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
                    } else if (entry.workOrderNumber.isNotBlank()) {
                        OpsStatusPill(
                            label = "WO: ${entry.workOrderNumber}",
                            containerColor = OpsConsole,
                            contentColor = OpsAmber
                        )
                    }
                }
                if (linkedWo != null && !linkedWo.tenantSigned) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = OpsAmberDeep,
                        border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("summary_key_wo_unsigned_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = OpsAmber,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Awaiting Tenant Sign on ${linkedWo.workOrderNumber} (${linkedWo.pmRepName.ifBlank { "PM" }} signed: ${if (linkedWo.pmSigned) "Yes" else "No"}).",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = OpsAmber
                            )
                        }
                    }
                }
                RecordSyncBadge(
                    syncStatus = entry.syncStatus,
                    syncError = entry.syncError,
                    onRetrySync = onRetrySync
                )
            }
        }

        // Section 1: Checkout Details
        Card(
            colors = CardDefaults.cardColors(containerColor = OpsConsole),
            border = BorderStroke(1.dp, OpsBorder),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "CHECKOUT & RECIPIENT DETAILS",
                    style = MaterialTheme.typography.labelMedium,
                    color = OpsCyan
                )
                SummaryDetailRow(
                    label = fieldPolicy.issuedToLabel.substringBefore(" ("),
                    value = entry.issuedTo.ifBlank { "-" }
                )
                if (SensitiveMasking.containsSensitiveDigits(entry.qidOrNote)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = fieldPolicy.qidLabel.substringBefore(" ("),
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsSteel
                        )
                        MaskedSensitiveText(
                            labelPrefix = "",
                            rawValue = entry.qidOrNote,
                            onReveal = { onRevealPii("KEY", entry.si.toString(), "qidOrNote") },
                            color = OpsWhite,
                            testTag = "summary_mask_key_qid_${entry.si}"
                        )
                    }
                } else {
                    SummaryDetailRow(
                        label = fieldPolicy.qidLabel.substringBefore(" ("),
                        value = entry.qidOrNote.ifBlank { "-" }
                    )
                }
                if (entryTCodes.isNotEmpty()) {
                    SummaryDetailRow(
                        label = "Tenant T-Code",
                        value = entryTCodes.joinToString(", ")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SummaryDetailRow(
                        label = fieldPolicy.issuedByLabel.substringBefore(" ("),
                        value = entry.issuedBy.ifBlank { "-" },
                        modifier = Modifier.weight(1f)
                    )
                    SummaryDetailRow(
                        label = "Date & Time Out",
                        value = listOf(
                            OpsDateTime.formatForDisplay(entry.dateOut).ifBlank { "-" },
                            OpsDateTime.formatTimeAmPm(entry.timeOut).ifBlank { "-" }
                        ).joinToString(" • "),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (entry.remarks.isNotBlank()) {
                    SummaryDetailRow(
                        label = "Remarks",
                        value = entry.remarks
                    )
                }
            }
        }

        // Section 2: Return / Settlement Status
        Card(
            colors = CardDefaults.cardColors(
                containerColor = when {
                    isSettledReturn -> OpsEmeraldDeep.copy(alpha = 0.45f)
                    isTenantIssued -> OpsCyanDeep.copy(alpha = 0.45f)
                    else -> OpsConsole
                }
            ),
            border = BorderStroke(
                1.dp,
                when {
                    isSettledReturn -> OpsEmerald.copy(alpha = 0.5f)
                    isTenantIssued -> OpsCyan.copy(alpha = 0.45f)
                    else -> OpsCrimsonBorder
                }
            ),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = when {
                        isMoveOut -> "MOVE-OUT • TENANT LEAVING"
                        isReturned -> "RETURN & SETTLEMENT"
                        isTenantIssued -> "MOVE IN • NEW TENANT HANDOVER"
                        else -> "PENDING RETURN VERIFICATION"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        isSettledReturn -> OpsEmerald
                        isTenantIssued -> OpsCyan
                        else -> OpsCrimsonText
                    }
                )
                if (isSettledReturn || entry.dateIn.isNotBlank() || entry.timeIn.isNotBlank() || entry.returnedBy.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SummaryDetailRow(
                            label = "Date & Time In",
                            value = listOf(
                                OpsDateTime.formatForDisplay(entry.dateIn).ifBlank { "-" },
                                OpsDateTime.formatTimeAmPm(entry.timeIn).ifBlank { "-" }
                            ).joinToString(" • "),
                            modifier = Modifier.weight(1f)
                        )
                        if (entry.returnedBy.isNotBlank()) {
                            SummaryDetailRow(
                                label = "Returned By",
                                value = entry.returnedBy,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else if (isTenantIssued) {
                    Text(
                        text = "Move In (New Tenant) handover — exempt from daily unreturned key alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    Text(
                        text = "Key is still checked out. Use Quick Return once the key comes back to the desk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsCrimsonText
                    )
                }
            }
        }

        // Action Footer
        if (canEdit) {
            val showQuickReturn = !isSettledReturn && !entry.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) &&
                !entry.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SpringOutlinedButton(
                    onClick = onEditDetails,
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("key_summary_edit_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Edit Details", color = OpsCyan, fontWeight = FontWeight.SemiBold)
                }
                if (showQuickReturn) {
                    SpringButton(
                        onClick = onQuickReturn,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsEmerald, contentColor = OpsObsidian),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("key_summary_quick_return_button")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Quick Return", fontWeight = FontWeight.Bold)
                    }
                } else {
                    SpringOutlinedButton(
                        onClick = onDismiss,
                        border = BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("key_summary_close_button")
                    ) {
                        Text("Close", color = OpsSteel)
                    }
                }
            }
        } else {
            SpringOutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, OpsBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("key_summary_close_button")
            ) {
                Text("Close", color = OpsSteel)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SummaryDetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = OpsSteel
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = OpsTabularFontFamily),
            color = OpsWhite
        )
    }
}
