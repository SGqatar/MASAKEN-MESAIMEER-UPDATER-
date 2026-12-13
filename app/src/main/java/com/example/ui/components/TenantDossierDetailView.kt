package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderReps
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
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TenantDossierDetailView(
    dossier: TenantFlatDossier,
    onRevealPii: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.testTag("tenant_dossier_detail_list"),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Tenant Identity, Move-In & Contact Overview
        item {
            DossierSectionCard(
                title = "Tenant Identity & Move-In",
                icon = Icons.Filled.HomeWork,
                accentColor = OpsCyan
            ) {
                if (dossier.bedroomCount != null || dossier.buildingCode.isNotBlank()) {
                    val unitTypeValue = buildString {
                        if (dossier.buildingCode.isNotBlank()) append("Bldg ${dossier.buildingCode}")
                        dossier.bedroomCount?.let { br ->
                            if (isNotEmpty()) append(" • ")
                            append("$br-Bedroom Unit")
                        }
                    }
                    DossierFieldRow(
                        "Building / Unit Type",
                        unitTypeValue,
                        highlightColor = if (dossier.bedroomCount == 2) OpsAmber else OpsCyan
                    )
                }
                dossier.accessibilityRecord?.let { acc ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OpsStatusPill(
                            label = "Person with Disability (${acc.personWithDisabilityCount}) • Priority Unit",
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    if (acc.note.isNotBlank()) {
                        DossierFieldRow("Directory Note", acc.note, highlightColor = OpsSteel)
                    }
                }
                if (dossier.aliases.isNotEmpty()) {
                    DossierFieldRow("Flat / Unit Aliases", dossier.aliases.joinToString(", "))
                }
                DossierFieldRow(
                    "Tenant / Resident(s)",
                    dossier.tenantNames.joinToString(" • ")
                )
                if (dossier.tCodes.isNotEmpty()) {
                    DossierFieldRow("T-Code(s)", dossier.tCodes.joinToString(", "))
                }
                val moveInDisplay = if (dossier.moveInEntry != null) {
                    val dateStr = dossier.moveInDateDisplay.ifBlank { dossier.moveInEntry.dateOut }
                    val timeStr = OpsDateTime.formatTimeAmPm(dossier.moveInEntry.timeOut).ifBlank { "-" }
                    val siStr = "SI ${dossier.moveInEntry.si}"
                    val issuer = dossier.moveInEntry.issuedBy.takeIf { it.isNotBlank() }?.let { " • By $it" }.orEmpty()
                    "$dateStr $timeStr ($siStr$issuer)"
                } else {
                    "No Move-In entry logged yet"
                }
                DossierFieldRow("Move-In Date", moveInDisplay, highlightColor = if (dossier.moveInEntry != null) OpsEmerald else OpsSteel)
                if (dossier.moveOutDateDisplay.isNotBlank()) {
                    DossierFieldRow(
                        "Move-Out Date",
                        "${dossier.moveOutDateDisplay} (SI ${dossier.moveOutEntry?.si ?: "-"})",
                        highlightColor = OpsAmber
                    )
                }
                if (dossier.contactEntries.isNotEmpty()) {
                    HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Contacts, Email & QIDs (Tap to Reveal)",
                        style = MaterialTheme.typography.labelMedium,
                        color = OpsSteel
                    )
                    dossier.contactEntries.forEachIndexed { idx, entry ->
                        MaskedSensitiveText(
                            labelPrefix = "${entry.sourceLabel}: ",
                            rawValue = entry.value,
                            defaultRevealed = false,
                            onReveal = { onRevealPii(entry.entityType, entry.entityKey, entry.fieldLabel) },
                            testTag = "dossier_reveal_contact_$idx"
                        )
                    }
                }
            }
        }

        // 2. Keys Given, Returned & Office Spare Stock
        item {
            DossierSectionCard(
                title = "Keys Given & Office Spare Stock",
                icon = Icons.Filled.VpnKey,
                accentColor = if (dossier.unreturnedAlertCount > 0) OpsCrimson else OpsEmerald
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DossierMiniStat(
                        label = "Keys Given",
                        value = dossier.totalKeysGivenCount.toString(),
                        accent = OpsCyan,
                        modifier = Modifier.weight(1f)
                    )
                    DossierMiniStat(
                        label = "Move-In Keys",
                        value = dossier.moveInKeysGivenCount.toString(),
                        accent = OpsEmerald,
                        modifier = Modifier.weight(1f)
                    )
                    DossierMiniStat(
                        label = "Returned",
                        value = dossier.returnedKeysCount.toString(),
                        accent = OpsSteel,
                        modifier = Modifier.weight(1f)
                    )
                    DossierMiniStat(
                        label = "Office Spares",
                        value = dossier.spareKey?.officeKeyCount?.toString() ?: "—",
                        accent = when (dossier.spareKey?.officeKeyCount) {
                            0 -> OpsAmber
                            null -> OpsSteel
                            else -> OpsEmerald
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (dossier.keyCardTypes.isNotEmpty()) {
                    DossierFieldRow("Key / Card Types Issued", dossier.keyCardTypes.joinToString(", "))
                }
                DossierFieldRow(
                    "Active / Unreturned Qty",
                    "${dossier.currentlyOutKeysCount} key(s) out • ${dossier.unreturnedAlertCount} alert(s)",
                    highlightColor = if (dossier.unreturnedAlertCount > 0) OpsCrimsonText else OpsSteel
                )
                dossier.spareKey?.let { sp ->
                    HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                    val stockLabel = if (sp.officeKeyCount == 0) {
                        "NIL (0 keys left in office)"
                    } else {
                        "${sp.officeKeyCount} key(s) currently in office"
                    }
                    DossierFieldRow("Office Spare Stock", stockLabel, highlightColor = if (sp.officeKeyCount == 0) OpsAmber else OpsEmerald)
                    val deltaSign = if (sp.lastKeyDelta > 0) "+${sp.lastKeyDelta}" else sp.lastKeyDelta.toString()
                    val siSuffix = sp.lastRelatedKeySi?.let { " • Key SI $it" }.orEmpty()
                    DossierFieldRow(
                        "Last Spare Movement",
                        "${SpareKeyMovementType.displayLabel(sp.lastMovementType)} ($deltaSign)$siSuffix"
                    )
                    if (sp.notes.isNotBlank()) {
                        DossierFieldRow("Spare Notes", sp.notes)
                    }
                    DossierFieldRow(
                        "Spare Last Updated",
                        "${OpsDateTime.formatMillisDisplay(sp.updatedAtMillis)} ${sp.updatedBy.takeIf { it.isNotBlank() }?.let { "by $it" }.orEmpty()}"
                    )
                }
            }
        }

        // 3. Kahramaa Utilities
        item {
            DossierSectionCard(
                title = "Kahramaa Utilities",
                icon = Icons.Filled.ElectricBolt,
                accentColor = OpsAmber
            ) {
                val km = dossier.kahramaa
                if (km == null) {
                    Text(
                        text = "No Kahramaa account or meter numbers linked to ${dossier.flatUnitCode} yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OpsStatusPill(
                            label = km.status.ifBlank { "Recorded" },
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                        RecordSyncBadge(syncStatus = km.syncStatus, syncError = km.syncError)
                    }
                    DossierFieldRow("Kahramaa No.", km.kahramaaNumber.ifBlank { "-" }, highlightColor = OpsAmber)
                    DossierFieldRow("Electricity Meter #", km.electricityMeterNumber.ifBlank { "-" }, highlightColor = OpsCyan)
                    DossierFieldRow("Water Meter #", km.waterMeterNumber.ifBlank { "-" }, highlightColor = OpsCyan)
                    if (km.accountHolderName.isNotBlank()) {
                        DossierFieldRow("Account Holder", km.accountHolderName)
                    }
                    if (km.notes.isNotBlank()) {
                        DossierFieldRow("Kahramaa Notes", km.notes)
                    }
                    DossierFieldRow(
                        "Last Updated",
                        "${OpsDateTime.formatMillisDisplay(km.updatedAtMillis)} ${km.updatedBy.takeIf { it.isNotBlank() }?.let { "by $it" }.orEmpty()}"
                    )
                }
            }
        }

        // 4. Full Key Register History
        item {
            DossierSectionCard(
                title = "Key Register History (${dossier.keyEntries.size})",
                icon = Icons.Filled.Key,
                accentColor = OpsCyan
            ) {
                if (dossier.keyEntries.isEmpty()) {
                    Text(
                        text = "No Key Register log rows for this flat/tenant.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    dossier.keyEntries.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "SI ${entry.si} • ${entry.keyCardType.ifBlank { "Key/Card" }}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                    color = OpsWhite
                                )
                                OpsStatusPill(
                                    label = entry.status.ifBlank { "Recorded" },
                                    containerColor = if (entry.isUnreturnedAlert) OpsCrimsonSurface else OpsCyanDeep,
                                    contentColor = if (entry.isUnreturnedAlert) OpsCrimsonText else OpsCyan
                                )
                            }
                            DossierFieldRow("Issued To / Purpose", "${entry.issuedTo.ifBlank { "-" }} (${entry.purpose.ifBlank { "-" }})")
                            DossierFieldRow(
                                "Out",
                                "${OpsDateTime.formatForDisplay(entry.dateOut)} ${OpsDateTime.formatTimeAmPm(entry.timeOut)} ${entry.issuedBy.takeIf { it.isNotBlank() }?.let { "• by $it" }.orEmpty()}".trim()
                            )
                            if (entry.dateIn.isNotBlank() || entry.timeIn.isNotBlank() || entry.returnedBy.isNotBlank()) {
                                DossierFieldRow(
                                    "In",
                                    "${OpsDateTime.formatForDisplay(entry.dateIn)} ${OpsDateTime.formatTimeAmPm(entry.timeIn)} ${entry.returnedBy.takeIf { it.isNotBlank() }?.let { "• by $it" }.orEmpty()}".trim()
                                )
                            }
                            if (entry.qidOrNote.isNotBlank()) {
                                if (SensitiveMasking.containsSensitiveDigits(entry.qidOrNote)) {
                                    MaskedSensitiveText(
                                        labelPrefix = "QID / Ref: ",
                                        rawValue = entry.qidOrNote,
                                        defaultRevealed = false,
                                        onReveal = { onRevealPii("KEY", entry.si.toString(), "qidOrNote") }
                                    )
                                } else {
                                    DossierFieldRow("QID / Ref", entry.qidOrNote)
                                }
                            }
                            if (entry.remarks.isNotBlank()) {
                                DossierFieldRow("Remarks", entry.remarks)
                            }
                        }
                    }
                }
            }
        }

        // 4b. Work Orders (PM Sign -> Tenant Sign -> Mr. Sandeep Handover)
        item {
            DossierSectionCard(
                title = "Work Orders (${dossier.workOrders.size})",
                icon = Icons.Filled.Assignment,
                accentColor = OpsAmber
            ) {
                if (dossier.workOrders.isEmpty()) {
                    Text(
                        text = "No PM Work Orders recorded for this flat/tenant.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    dossier.workOrders.forEachIndexed { idx, wo ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${wo.workOrderNumber.ifBlank { "SN ${wo.sn}" }} • ${wo.category.ifBlank { WorkOrderCategory.OTHER }} • ${OpsDateTime.formatForDisplay(wo.requestDate)} • ${wo.lifecycleStage.label}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                color = if (wo.isClosed) OpsEmerald else OpsAmber
                            )
                            if (wo.tenantName.isNotBlank()) DossierFieldRow("Tenant", wo.tenantName)
                            DossierFieldRow("Description", wo.description.ifBlank { "-" })
                            val pmSignText = if (wo.pmSigned) {
                                "${wo.pmRepName.ifBlank { WorkOrderReps.MR_SHAJITH }} Signed (${OpsDateTime.formatForDisplay(wo.pmSignedDate).ifBlank { "Yes" }})"
                            } else {
                                "PM Sign Pending (${wo.pmRepName.ifBlank { WorkOrderReps.MR_SHAJITH }})"
                            }
                            val tenantSignText = if (wo.tenantSigned) {
                                "Tenant Signed (${OpsDateTime.formatForDisplay(wo.tenantSignedDate).ifBlank { "Yes" }})"
                            } else {
                                "Awaiting Tenant Sign"
                            }
                            val handoverText = if (wo.handedOver) {
                                "Handed Over to ${wo.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }} (${OpsDateTime.formatForDisplay(wo.handedOverDate).ifBlank { "Yes" }})"
                            } else {
                                "Handover Pending (${wo.handedToName.ifBlank { WorkOrderReps.MR_SANDEEP }})"
                            }
                            DossierFieldRow(
                                "Approval Flow",
                                "$pmSignText  |  $tenantSignText  |  $handoverText",
                                highlightColor = if (wo.isClosed) OpsEmerald else OpsAmber
                            )
                            if (wo.phoneNumber.isNotBlank()) {
                                MaskedSensitiveText(
                                    labelPrefix = "Phone: ",
                                    rawValue = wo.phoneNumber,
                                    defaultRevealed = false,
                                    onReveal = { onRevealPii("WORK_ORDER", wo.sn.toString(), "phoneNumber") }
                                )
                            }
                            if (wo.qidNumber.isNotBlank()) {
                                MaskedSensitiveText(
                                    labelPrefix = "QID: ",
                                    rawValue = wo.qidNumber,
                                    defaultRevealed = false,
                                    onReveal = { onRevealPii("WORK_ORDER", wo.sn.toString(), "qidNumber") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Maintenance Requests
        item {
            DossierSectionCard(
                title = "Maintenance & Work Orders (${dossier.maintenanceRequests.size})",
                icon = Icons.Filled.Build,
                accentColor = OpsEmerald
            ) {
                if (dossier.maintenanceRequests.isEmpty()) {
                    Text(
                        text = "No maintenance requests linked to this flat/tenant.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    dossier.maintenanceRequests.forEachIndexed { idx, req ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "SN ${req.sn} • WO ${req.workOrderNumber.ifBlank { "-" }} • ${OpsDateTime.formatForDisplay(req.date)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsEmerald
                            )
                            if (req.names.isNotBlank()) DossierFieldRow("Resident", req.names)
                            DossierFieldRow("Details", req.requestDetails.ifBlank { "-" })
                            if (req.phoneNumber.isNotBlank()) {
                                MaskedSensitiveText(
                                    labelPrefix = "Phone: ",
                                    rawValue = req.phoneNumber,
                                    defaultRevealed = false,
                                    onReveal = { onRevealPii("MAINTENANCE", req.sn.toString(), "phoneNumber") }
                                )
                            }
                            if (req.qidNumber.isNotBlank()) {
                                MaskedSensitiveText(
                                    labelPrefix = "QID: ",
                                    rawValue = req.qidNumber,
                                    defaultRevealed = false,
                                    onReveal = { onRevealPii("MAINTENANCE", req.sn.toString(), "qidNumber") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. PM Viewings & Visitor Log
        item {
            DossierSectionCard(
                title = "PM Viewings & Visitor Log (${dossier.visitorDays.size})",
                icon = Icons.Filled.Groups,
                accentColor = OpsCyan
            ) {
                if (dossier.visitorDays.isEmpty()) {
                    Text(
                        text = "No PM visitor or viewing entries mention this flat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    dossier.visitorDays.forEachIndexed { idx, v ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "${v.displayDate} • ${v.visitorCount} visitors, ${v.viewingCount} viewings",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsWhite
                            )
                            if (v.flatDetails.isNotBlank()) DossierFieldRow("Flats Viewed", v.flatDetails)
                            if (v.notes.isNotBlank()) DossierFieldRow("Notes", v.notes)
                        }
                    }
                }
            }
        }

        // 7. Sports Bookings
        item {
            DossierSectionCard(
                title = "Sports Bookings (${dossier.sportsBookings.size})",
                icon = Icons.Filled.SportsSoccer,
                accentColor = OpsAmber
            ) {
                if (dossier.sportsBookings.isEmpty()) {
                    Text(
                        text = "No Padel or Football bookings linked to this flat/tenant.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel
                    )
                } else {
                    dossier.sportsBookings.forEachIndexed { idx, s ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "SN ${s.sn} • ${s.sport} • ${OpsDateTime.formatForDisplay(s.date)} ${OpsDateTime.formatTimeAmPm(s.time)} (${String.format(Locale.US, "%.1f", s.durationPlayed)} hrs)",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsAmber
                            )
                            DossierFieldRow("Booked By / Unit", "${s.name.ifBlank { "-" }} (${s.unitDetails.ifBlank { "-" }})")
                            if (s.referenceNo.isNotBlank() || s.discount.isNotBlank()) {
                                DossierFieldRow("Ref / Discount", "${s.referenceNo.ifBlank { "-" }} • ${s.discount.ifBlank { "No discount" }}")
                            }
                            if (s.remarks.isNotBlank()) DossierFieldRow("Remarks", s.remarks)
                        }
                    }
                }
            }
        }

        // 8. Audit History
        if (dossier.auditLogs.isNotEmpty()) {
            item {
                DossierSectionCard(
                    title = "Audit Trail (${dossier.auditLogs.size})",
                    icon = Icons.Filled.History,
                    accentColor = OpsSteel
                ) {
                    dossier.auditLogs.take(20).forEachIndexed { idx, log ->
                        if (idx > 0) HorizontalDivider(color = OpsBorder, modifier = Modifier.padding(vertical = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${log.action} ${log.entityType} (${log.entityKey}) • ${OpsDateTime.formatMillisDisplay(log.timestampMillis)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                color = OpsCyan
                            )
                            Text(
                                text = "${log.summary.ifBlank { "-" }} • by ${log.actorLabel.ifBlank { "Operator" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OpsSteel
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DossierSectionCard(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsole),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OpsWhite
                )
            }
            content()
        }
    }
}

@Composable
private fun DossierFieldRow(
    label: String,
    value: String,
    highlightColor: Color = OpsWhite
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = OpsSteel,
            modifier = Modifier.weight(0.36f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = OpsTabularFontFamily),
            color = highlightColor,
            modifier = Modifier.weight(0.64f)
        )
    }
}

@Composable
private fun DossierMiniStat(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = OpsSteel,
                maxLines = 1
            )
        }
    }
}
