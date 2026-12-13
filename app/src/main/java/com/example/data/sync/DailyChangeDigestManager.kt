package com.example.data.sync

import android.content.Context
import com.example.MasakenOpsApp
import com.example.data.OpsDateTime
import com.example.data.cloud.EmailAttachmentBytes
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.db.AuditLogEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyDigestReport(
    val dateIso: String,
    val displayDate: String,
    val totalChanges: Int,
    val keysChanges: Int,
    val visitorsChanges: Int,
    val maintenanceChanges: Int,
    val workOrdersChanges: Int = 0,
    val sportsChanges: Int,
    val otherChanges: Int,
    val actorCounts: Map<String, Int>,
    val lines: List<String>,
    val unreturnedKeysCount: Int,
    val moveInPendingCount: Int,
    val subject: String,
    val plainBody: String,
    val htmlBody: String,
    val shortSummary: String
)

sealed interface DigestDispatchOutcome {
    data class Sent(val report: DailyDigestReport, val dateIso: String) : DigestDispatchOutcome
    data class AlreadySentToday(val dateIso: String) : DigestDispatchOutcome
    data object Disabled : DigestDispatchOutcome
    data class NeedsUserUnlock(val report: DailyDigestReport, val message: String) : DigestDispatchOutcome
    data class Failed(val message: String) : DigestDispatchOutcome
}

object DailyChangeDigestManager {

    const val PREF_LAST_SENT_DATE_ISO = "last_daily_digest_sent_iso"
    const val DEFAULT_RECIPIENT = "mukuriac1@gmail.com"
    const val DIGEST_HOUR_QATAR = 19
    const val DIGEST_MINUTE_QATAR = 0

    fun isEligibleToAutoSend(
        nowMillis: Long,
        hourQatar: Int,
        minuteQatar: Int,
        todayIso: String,
        lastSentDateIso: String
    ): Boolean {
        if (lastSentDateIso == todayIso) return false
        val cal = Calendar.getInstance(OpsDateTime.QATAR_TZ, Locale.US).apply {
            timeInMillis = nowMillis
        }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        return hour > hourQatar || (hour == hourQatar && minute >= minuteQatar)
    }

    fun compileDailyDigest(
        dateIso: String,
        auditLogs: List<AuditLogEntity>,
        keys: List<KeyRegisterEntity>,
        visitors: List<VisitorDayEntity>,
        maintenance: List<MaintenanceRequestEntity>,
        sports: List<SportsBookingEntity>
    ): DailyDigestReport {
        val displayDate = OpsDateTime.formatForDisplay(dateIso).ifBlank { dateIso }
        val dayEntries = auditLogs
            .filter { OpsDateTime.todayIso(it.timestampMillis) == dateIso }
            .sortedBy { it.timestampMillis }

        var keysChanges = 0
        var visitorsChanges = 0
        var maintenanceChanges = 0
        var workOrdersChanges = 0
        var sportsChanges = 0
        var otherChanges = 0
        val actorCounts = linkedMapOf<String, Int>()
        val hhmmFmt = SimpleDateFormat("hh:mm a", Locale.US).apply {
            timeZone = OpsDateTime.QATAR_TZ
        }

        val lines = dayEntries.map { entry ->
            when (entry.entityType.trim().uppercase(Locale.US)) {
                "KEY", "KEYS", "KEY_REGISTER" -> keysChanges++
                "VISITOR", "VISITORS", "VISITOR_DAY", "PM_VISITOR" -> visitorsChanges++
                "MAINTENANCE", "MAINTENANCE_REQUEST" -> maintenanceChanges++
                "WORK_ORDER", "WORK_ORDERS" -> workOrdersChanges++
                "SPORTS", "SPORTS_BOOKING" -> sportsChanges++
                else -> otherChanges++
            }
            val actor = entry.actorLabel.trim().ifBlank { "Staff" }
            actorCounts[actor] = (actorCounts[actor] ?: 0) + 1
            val timeStr = hhmmFmt.format(Date(entry.timestampMillis))
            val detail = entry.summary.trim().ifBlank { "${entry.action} ${entry.entityType} ${entry.entityKey}".trim() }
            "$timeStr Qatar • [$actor] $detail"
        }

        val totalChanges = dayEntries.size
        val unreturnedKeysCount = keys.count { it.isUnreturnedAlert && !it.isDeleted }
        val moveInPendingCount = keys.count { it.isMoveInPendingTCode && !it.isDeleted }
        val todayVisitor = visitors.firstOrNull { !it.isDeleted && it.dateIso == dateIso }
        val todayMaintCount = maintenance.count { !it.isDeleted && OpsDateTime.matchesDate(it.date, dateIso) }
        val todaySportsCount = sports.count { !it.isDeleted && OpsDateTime.matchesDate(it.date, dateIso) }

        val subject = "Masaken Mesaimeer — Daily Changes Summary ($displayDate)"
        val shortSummary = if (totalChanges == 0) {
            "No team changes recorded on $displayDate (Unreturned keys: $unreturnedKeysCount)"
        } else {
            "$totalChanges change(s): $keysChanges keys, $visitorsChanges visitors, $maintenanceChanges maint, $workOrdersChanges WO, $sportsChanges sports"
        }

        val plainBody = buildString {
            appendLine("Masaken Mesaimeer Operations — Daily 7:00 PM Change Digest")
            appendLine("Date (Asia/Qatar): $displayDate ($dateIso)")
            appendLine()
            appendLine("Summary of Changes Recorded Today: $totalChanges")
            appendLine("• Keys Register Updates: $keysChanges")
            appendLine("• PM Visitors / Viewings Updates: $visitorsChanges")
            appendLine("• Maintenance Request Updates: $maintenanceChanges")
            appendLine("• Work Orders Updates: $workOrdersChanges")
            appendLine("• Sports Court Updates: $sportsChanges")
            if (otherChanges > 0) appendLine("• Other Ops / Imports / Dispatches: $otherChanges")
            appendLine()
            appendLine("End-of-Day Operational Snapshot:")
            appendLine("• Unreturned Keys (Red Alert): $unreturnedKeysCount")
            appendLine("• Today PM Visitors / Viewings: ${todayVisitor?.visitorCount ?: 0} visitors / ${todayVisitor?.viewingCount ?: 0} viewings")
            appendLine("• Today Maintenance / Sports Entries: $todayMaintCount maint / $todaySportsCount sports")
            appendLine()
            if (actorCounts.isNotEmpty()) {
                appendLine("Updates by Team Member:")
                actorCounts.forEach { (actor, count) -> appendLine("• $actor: $count change(s)") }
                appendLine()
            }
            appendLine("Chronological Activity Log:")
            if (lines.isEmpty()) {
                appendLine("No operational changes logged today.")
            } else {
                lines.takeLast(120).forEach { appendLine("- $it") }
            }
        }

        val htmlBody = buildString {
            append("<div style=\"font-family:Calibri,Arial,sans-serif;font-size:14px;color:#0F172A;max-width:700px;\">")
            append("<h2 style=\"color:#0E7490;margin-bottom:4px;\">Masaken Mesaimeer — 7:00 PM Daily Change Digest</h2>")
            append("<p style=\"color:#475569;margin-top:0;\">Date: <b>${escapeHtml(displayDate)}</b> (Asia/Qatar)</p>")
            append("<table style=\"border-collapse:collapse;width:100%;margin:12px 0;\">")
            listOf(
                "Total Logged Changes Today" to totalChanges.toString(),
                "Keys Register Updates" to keysChanges.toString(),
                "PM Visitors Updates" to visitorsChanges.toString(),
                "Maintenance Request Updates" to maintenanceChanges.toString(),
                "Work Orders Updates" to workOrdersChanges.toString(),
                "Sports Court Updates" to sportsChanges.toString(),
                "Unreturned Keys Alert (Active)" to unreturnedKeysCount.toString(),
                "Today Visitors / Viewings" to "${todayVisitor?.visitorCount ?: 0} / ${todayVisitor?.viewingCount ?: 0}"
            ).forEach { (label, value) ->
                append("<tr>")
                append("<td style=\"border:1px solid #CBD5E1;padding:6px 10px;\">${escapeHtml(label)}</td>")
                append("<td style=\"border:1px solid #CBD5E1;padding:6px 10px;font-weight:bold;text-align:right;\">${escapeHtml(value)}</td>")
                append("</tr>")
            }
            append("</table>")
            if (actorCounts.isNotEmpty()) {
                append("<h3 style=\"margin-bottom:6px;\">Changes by Staff Member</h3><ul>")
                actorCounts.forEach { (actor, count) ->
                    append("<li><b>${escapeHtml(actor)}</b>: $count change(s)</li>")
                }
                append("</ul>")
            }
            append("<h3 style=\"margin-bottom:6px;\">Chronological Change Feed</h3>")
            if (lines.isEmpty()) {
                append("<p style=\"color:#64748B;\">No operational changes were logged today.</p>")
            } else {
                append("<ol style=\"padding-left:20px;line-height:1.45;\">")
                lines.takeLast(120).forEach { line ->
                    append("<li>${escapeHtml(line)}</li>")
                }
                append("</ol>")
            }
            append("<p style=\"color:#64748B;font-size:12px;\">Generated automatically by Masaken Mesaimeer Operations.</p>")
            append("</div>")
        }

        return DailyDigestReport(
            dateIso = dateIso,
            displayDate = displayDate,
            totalChanges = totalChanges,
            keysChanges = keysChanges,
            visitorsChanges = visitorsChanges,
            maintenanceChanges = maintenanceChanges,
            workOrdersChanges = workOrdersChanges,
            sportsChanges = sportsChanges,
            otherChanges = otherChanges,
            actorCounts = actorCounts,
            lines = lines,
            unreturnedKeysCount = unreturnedKeysCount,
            moveInPendingCount = moveInPendingCount,
            subject = subject,
            plainBody = plainBody,
            htmlBody = htmlBody,
            shortSummary = shortSummary
        )
    }

    suspend fun dispatchDailyDigest(
        app: MasakenOpsApp,
        accessTokenOverride: String? = null,
        forceSend: Boolean = false
    ): DigestDispatchOutcome = withContext(Dispatchers.IO) {
        val db = app.database
        val prefs = app.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
        val digestConfig = app.firestoreSyncRepository.digestConfig.value
        val enabled = digestConfig?.enabled ?: true
        if (!enabled && !forceSend) {
            return@withContext DigestDispatchOutcome.Disabled
        }

        val todayIso = OpsDateTime.todayIso()
        val localSentIso = prefs.getString(PREF_LAST_SENT_DATE_ISO, "").orEmpty()
        val remoteSentIso = digestConfig?.lastSentDateIso.orEmpty()
        if (!forceSend && (localSentIso == todayIso || remoteSentIso == todayIso)) {
            return@withContext DigestDispatchOutcome.AlreadySentToday(todayIso)
        }

        val auditLogs = db.auditLogDao().getAllOnce()
        val keys = db.keyRegisterDao().getAllOnce()
        val visitors = db.visitorDayDao().getAllOnce()
        val maintenance = db.maintenanceRequestDao().getAllOnce()
        val sports = db.sportsBookingDao().getAllAscendingOnce()
        val report = compileDailyDigest(todayIso, auditLogs, keys, visitors, maintenance, sports)

        val token = accessTokenOverride ?: app.googleWorkspaceService.trySilentAccessToken(app)
        if (token.isNullOrBlank()) {
            return@withContext DigestDispatchOutcome.NeedsUserUnlock(
                report = report,
                message = "Tap to authorize Gmail & send today's 7:00 PM summary (${report.totalChanges} changes)."
            )
        }

        val recipient = digestConfig?.recipientEmail
            ?.takeIf { GoogleWorkspaceService.sanitizeEmailAddress(it) != null }
            ?: DEFAULT_RECIPIENT

        val includeXlsx = digestConfig?.includeXlsxAttachment ?: true
        val attachments = if (includeXlsx) {
            val xlsxBytes = app.workbookSyncManager.buildMasterWorkbookXlsxBytes()
            listOf(
                EmailAttachmentBytes(
                    fileName = "Masaken_Mesaimeer_Master_$todayIso.xlsx",
                    mimeType = GoogleWorkspaceService.MIME_XLSX,
                    bytes = xlsxBytes
                )
            )
        } else {
            emptyList()
        }

        val sendResult = app.googleWorkspaceService.sendEmailViaGmailApi(
            accessToken = token,
            toAddresses = listOf(recipient),
            ccAddresses = emptyList(),
            subject = report.subject,
            plainBody = report.plainBody,
            htmlBody = report.htmlBody,
            attachments = attachments
        )

        return@withContext sendResult.fold(
            onSuccess = {
                prefs.edit().putString(PREF_LAST_SENT_DATE_ISO, todayIso).apply()
                app.firestoreSyncRepository.markDigestSent(todayIso, report.shortSummary)
                runCatching {
                    app.repository.saveReportDispatch(
                        ReportDispatchEntity(
                            id = "digest_$todayIso",
                            reportType = "DAILY_DIGEST",
                            subject = report.subject,
                            periodLabel = report.displayDate,
                            recipientsTo = recipient,
                            recipientsCc = "",
                            attachmentNames = attachments.joinToString(", ") { it.fileName },
                            localPaths = "",
                            driveStatus = "Master Synced",
                            dispatchChannel = "GMAIL_API",
                            sentAtMillis = OpsDateTime.nowMillis()
                        )
                    )
                }
                DigestDispatchOutcome.Sent(report, todayIso)
            },
            onFailure = { err ->
                DigestDispatchOutcome.Failed(err.localizedMessage ?: "Failed to send 7:00 PM daily digest email.")
            }
        )
    }

    private fun escapeHtml(raw: String): String = buildString(raw.length) {
        raw.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
