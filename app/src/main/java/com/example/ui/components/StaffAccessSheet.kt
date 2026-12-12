package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Shield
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.OpsDateTime
import com.example.data.cloud.AllowedStaffRecord
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.cloud.OpsAuthPolicy
import com.example.data.cloud.WorkspaceMemberRecord
import com.example.data.db.AuditLogEntity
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AdminSheetSection(val label: String) {
    ALLOWLIST("Gmail List"),
    MEMBERS("Members"),
    AUDIT("Access Log")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffAccessSheet(
    allowedStaff: List<AllowedStaffRecord>,
    members: List<WorkspaceMemberRecord>,
    auditLogs: List<AuditLogEntity>,
    isBusy: Boolean,
    onUpsertStaff: (email: String, role: String, note: String) -> Unit,
    onRemoveStaff: (email: String) -> Unit,
    onUpdateMemberRoleOrRevoke: (uid: String, newRole: String) -> Unit,
    onRefreshCloudSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var section by remember { mutableStateOf(AdminSheetSection.ALLOWLIST) }

    var emailInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("operator") }
    var confirmDeleteEmail by remember { mutableStateOf<String?>(null) }

    val sanitizedEmail = remember(emailInput) {
        GoogleWorkspaceService.sanitizeEmailAddress(emailInput)
    }
    val emailFormatError = emailInput.isNotBlank() && sanitizedEmail == null

    val accessLogs = remember(auditLogs) {
        auditLogs.filter { it.entityType.equals("ACCESS", ignoreCase = true) }.take(50)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpsSlate,
        modifier = Modifier.testTag("staff_access_sheet")
    ) {
        val memberFmt = remember {
            SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).apply {
                timeZone = OpsDateTime.QATAR_TZ
            }
        }
        val auditFmt = remember {
            SimpleDateFormat("dd/MM hh:mm a", Locale.US).apply {
                timeZone = OpsDateTime.QATAR_TZ
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = OpsAmber,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = "Owner Admin Access",
                                style = MaterialTheme.typography.titleLarge,
                                color = OpsWhite
                            )
                            Text(
                                text = "Exclusive to mukuriac1@gmail.com & charlesmacharia9999@gmail.com",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpsAmber
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefreshCloudSync,
                        enabled = !isBusy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_refresh_sync_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = OpsCyan,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudSync,
                                contentDescription = "Refresh cloud sync",
                                tint = OpsCyan
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_close_sheet_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close admin panel", tint = OpsSteel)
                    }
                }
            }

            // Summary KPIs
            item(key = "kpis") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AdminMiniStat(
                        label = "Authorized Gmails",
                        value = allowedStaff.count { it.role != "revoked" }.toString(),
                        accent = OpsCyan,
                        modifier = Modifier.weight(1f)
                    )
                    AdminMiniStat(
                        label = "Suspended",
                        value = allowedStaff.count { it.role == "revoked" }.toString(),
                        accent = OpsAmber,
                        modifier = Modifier.weight(1f)
                    )
                    AdminMiniStat(
                        label = "Active Members",
                        value = members.size.toString(),
                        accent = OpsEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Add Authorized Gmail Staff Card
            item(key = "add_staff_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = OpsAmber, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Authorize New Gmail Staff Member",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                        }

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = { emailInput = it },
                            label = { Text("Authorized Gmail Address") },
                            placeholder = { Text("staffmember@gmail.com") },
                            isError = emailFormatError,
                            supportingText = {
                                if (emailFormatError) {
                                    Text("Enter a valid Gmail address (e.g. name@gmail.com).", color = OpsCrimsonText)
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_add_email_input")
                        )

                        OutlinedTextField(
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            label = { Text("Staff Name / Role Note (optional)") },
                            placeholder = { Text("e.g. Security Shift B / Concierge") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_add_note_input")
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Role:", style = MaterialTheme.typography.labelMedium, color = OpsSteel)
                            listOf("operator", "viewer").forEach { roleChoice ->
                                FilterChip(
                                    selected = selectedRole == roleChoice,
                                    onClick = { selectedRole = roleChoice },
                                    label = { Text(roleChoice.uppercase(Locale.US)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = OpsConsoleElevated,
                                        labelColor = OpsSteel,
                                        selectedContainerColor = OpsAmberDeep,
                                        selectedLabelColor = OpsAmber
                                    ),
                                    modifier = Modifier.testTag("admin_role_chip_$roleChoice")
                                )
                            }
                        }
                        Text(
                            text = if (selectedRole == "operator") {
                                "Operator: create & edit logs, spare keys, Kahramaa PDFs, inspections, reports & Drive pull/mirror (cannot delete, restore backups, or manage staff)."
                            } else {
                                "Viewer: read-only access to browse, search, preview digests/backlogs, and export files (cannot create, edit, delete, sync, or send)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = OpsSteel
                        )

                        SpringButton(
                            onClick = {
                                if (sanitizedEmail != null) {
                                    onUpsertStaff(sanitizedEmail, selectedRole, noteInput)
                                    emailInput = ""
                                    noteInput = ""
                                }
                            },
                            enabled = !isBusy && sanitizedEmail != null,
                            colors = ButtonDefaults.buttonColors(containerColor = OpsAmber, contentColor = OpsObsidian),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("admin_grant_access_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Authorize Gmail Account",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Directory Sub-Tabs
            item(key = "section_tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AdminSheetSection.entries.forEach { tab ->
                        val count = when (tab) {
                            AdminSheetSection.ALLOWLIST -> allowedStaff.size
                            AdminSheetSection.MEMBERS -> members.size
                            AdminSheetSection.AUDIT -> accessLogs.size
                        }
                        FilterChip(
                            selected = section == tab,
                            onClick = { section = tab },
                            label = { Text("${tab.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = OpsConsole,
                                labelColor = OpsSteel,
                                selectedContainerColor = OpsCyanDeep,
                                selectedLabelColor = OpsCyan
                            ),
                            modifier = Modifier.testTag("admin_section_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            when (section) {
                AdminSheetSection.ALLOWLIST -> {
                    item(key = "allowlist_header") {
                        Text(
                            text = "Authorized Gmail Accounts (${allowedStaff.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = OpsCyan
                        )
                    }
                    items(allowedStaff, key = { "allow_${it.email}" }) { entry ->
                        val isProtectedOwner = OpsAuthPolicy.isOwnerAdminEmail(entry.email)
                        val isRevoked = entry.role == "revoked"
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isRevoked) OpsCrimsonSurface else OpsConsole
                            ),
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isProtectedOwner -> OpsAmber.copy(alpha = 0.65f)
                                    isRevoked -> OpsCrimsonBorder
                                    else -> OpsBorder
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.email,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = OpsWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (entry.note.isNotBlank()) {
                                            Text(
                                                text = entry.note,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsSteel
                                            )
                                        }
                                    }
                                    OpsStatusPill(
                                        label = if (isProtectedOwner) "PRIMARY OWNER" else entry.role.uppercase(Locale.US),
                                        containerColor = when {
                                            isProtectedOwner -> OpsAmberDeep
                                            isRevoked -> OpsCrimsonSurface
                                            else -> OpsCyanDeep
                                        },
                                        contentColor = when {
                                            isProtectedOwner -> OpsAmber
                                            isRevoked -> OpsCrimsonText
                                            else -> OpsCyan
                                        }
                                    )
                                }

                                if (!isProtectedOwner) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf("operator", "viewer").forEach { targetRole ->
                                            FilterChip(
                                                selected = entry.role == targetRole,
                                                enabled = !isBusy,
                                                onClick = { onUpsertStaff(entry.email, targetRole, entry.note) },
                                                label = { Text(targetRole.uppercase(Locale.US)) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    containerColor = OpsConsoleElevated,
                                                    labelColor = OpsSteel,
                                                    selectedContainerColor = OpsCyanDeep,
                                                    selectedLabelColor = OpsCyan
                                                )
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(
                                            onClick = {
                                                onUpsertStaff(
                                                    entry.email,
                                                    if (isRevoked) "operator" else "revoked",
                                                    entry.note
                                                )
                                            },
                                            enabled = !isBusy,
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = if (isRevoked) Icons.Filled.CheckCircle else Icons.Filled.Block,
                                                contentDescription = null,
                                                tint = if (isRevoked) OpsEmerald else OpsAmber,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (isRevoked) "Restore" else "Suspend",
                                                color = if (isRevoked) OpsEmerald else OpsAmber
                                            )
                                        }
                                        IconButton(
                                            onClick = { confirmDeleteEmail = entry.email },
                                            enabled = !isBusy,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("remove_staff_${entry.email}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Remove ${entry.email}",
                                                tint = OpsCrimson
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AdminSheetSection.MEMBERS -> {
                    item(key = "members_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.People, contentDescription = null, tint = OpsEmerald, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Active Workspace Profiles (${members.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                        }
                    }
                    if (members.isEmpty()) {
                        item(key = "members_empty") {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                border = BorderStroke(1.dp, OpsBorder)
                            ) {
                                Text(
                                    text = "Signed-in staff appear here automatically once they verify with Google.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    } else {
                        items(members, key = { "member_${it.uid}" }) { member ->
                            val isOwner = OpsAuthPolicy.isOwnerAdminEmail(member.email)
                            val isRevoked = member.role == "revoked"
                            val primaryId = member.email.ifBlank { member.uid }
                            val lastSeen = if (member.lastSignInAtMillis > 0L) {
                                memberFmt.format(Date(member.lastSignInAtMillis))
                            } else {
                                "Active"
                            }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isRevoked) OpsCrimsonSurface else OpsConsole
                                ),
                                border = BorderStroke(1.dp, if (isOwner) OpsAmber.copy(alpha = 0.6f) else OpsBorder)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = member.displayName.ifBlank { primaryId },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = OpsWhite
                                            )
                                            Text(
                                                text = primaryId,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OpsCyan
                                            )
                                            Text(
                                                text = "Method: ${member.authProvider.ifBlank { "google" }.uppercase(Locale.US)} • Last sign-in: $lastSeen",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OpsSteel
                                            )
                                        }
                                        OpsStatusPill(
                                            label = if (isOwner) "OWNER ADMIN" else member.role.uppercase(Locale.US),
                                            containerColor = if (isOwner) OpsAmberDeep else if (isRevoked) OpsCrimsonSurface else OpsEmeraldDeep,
                                            contentColor = if (isOwner) OpsAmber else if (isRevoked) OpsCrimsonText else OpsEmerald
                                        )
                                    }

                                    if (!isOwner) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                onClick = {
                                                    onUpdateMemberRoleOrRevoke(
                                                        member.uid,
                                                        if (isRevoked) "operator" else "revoked"
                                                    )
                                                },
                                                enabled = !isBusy
                                            ) {
                                                Text(
                                                    text = if (isRevoked) "Reactivate Access" else "Suspend Immediately",
                                                    color = if (isRevoked) OpsEmerald else OpsCrimsonText
                                                )
                                            }
                                            if (!isRevoked) {
                                                val toggleRole = if (member.role == "viewer") "operator" else "viewer"
                                                TextButton(
                                                    onClick = { onUpdateMemberRoleOrRevoke(member.uid, toggleRole) },
                                                    enabled = !isBusy
                                                ) {
                                                    Text("Switch to ${toggleRole.uppercase(Locale.US)}", color = OpsCyan)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AdminSheetSection.AUDIT -> {
                    item(key = "audit_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.History, contentDescription = null, tint = OpsCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Recent Access Control Audit (${accessLogs.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = OpsWhite
                            )
                        }
                    }
                    if (accessLogs.isEmpty()) {
                        item(key = "audit_empty") {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                border = BorderStroke(1.dp, OpsBorder)
                            ) {
                                Text(
                                    text = "Access invitations, role updates, suspensions, and removals are logged here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    } else {
                        items(accessLogs, key = { "audit_${it.id}" }) { log ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                                border = BorderStroke(1.dp, OpsBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = log.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OpsWhite
                                        )
                                        Text(
                                            text = "By ${log.actorLabel.ifBlank { "Owner" }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OpsSteel
                                        )
                                    }
                                    Text(
                                        text = auditFmt.format(Date(log.timestampMillis)),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = OpsTabularFontFamily),
                                        color = OpsCyan
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    confirmDeleteEmail?.let { targetEmail ->
        AlertDialog(
            onDismissRequest = { confirmDeleteEmail = null },
            containerColor = OpsSlate,
            titleContentColor = OpsWhite,
            textContentColor = OpsSteel,
            icon = { Icon(Icons.Filled.Shield, contentDescription = null, tint = OpsCrimson) },
            title = { Text("Remove Authorized Access?") },
            text = {
                Text(
                    "Permanently remove $targetEmail from authorized Masaken Mesaimeer users and delete their member profile? They will be blocked immediately."
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        onRemoveStaff(targetEmail)
                        confirmDeleteEmail = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpsCrimson, contentColor = OpsWhite),
                    modifier = Modifier.testTag("confirm_remove_staff_button")
                ) {
                    Text("Remove User")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteEmail = null }) {
                    Text("Cancel", color = OpsSteel)
                }
            }
        )
    }
}

@Composable
private fun AdminMiniStat(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OpsConsoleElevated),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = OpsTabularFontFamily),
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = OpsSteel
            )
        }
    }
}
