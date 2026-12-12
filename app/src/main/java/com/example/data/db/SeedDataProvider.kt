package com.example.data.db

import com.example.data.OpsDateTime
import com.example.data.sync.TestRecordFilter

object SeedDataProvider {
    // Fixed baseline timestamp (2024-12-01T00:00:00Z) so any real cloud-synced record or user edit
    // naturally wins LWW conflict resolution on fresh installs and hydrates as SYNCED immediately.
    const val BASELINE_SEED_MILLIS: Long = 1_733_011_200_000L

    fun buildKeyRegisterSeed(): List<KeyRegisterEntity> =
        TestRecordFilter.filterKeyRecords(KeyRegisterBacklogSeed.buildKeyRegisterBacklog()).map {
            it.copy(
                createdAtMillis = BASELINE_SEED_MILLIS,
                updatedAtMillis = BASELINE_SEED_MILLIS
            )
        }

    fun buildVisitorDaysSeed(): List<VisitorDayEntity> =
        VisitorsMaintenanceBacklogSeed.buildVisitorDays2026Backlog().map {
            it.copy(
                createdAtMillis = BASELINE_SEED_MILLIS,
                updatedAtMillis = BASELINE_SEED_MILLIS
            )
        }

    fun buildMaintenanceSeed(): List<MaintenanceRequestEntity> =
        VisitorsMaintenanceBacklogSeed.buildMaintenanceBacklog().map {
            it.copy(
                createdAtMillis = BASELINE_SEED_MILLIS,
                updatedAtMillis = BASELINE_SEED_MILLIS
            )
        }

    fun buildSportsBookingsSeed(): List<SportsBookingEntity> =
        SportsBacklogSeed.buildNovember2026Backlog().map {
            it.copy(
                createdAtMillis = BASELINE_SEED_MILLIS,
                updatedAtMillis = BASELINE_SEED_MILLIS
            )
        }

    fun buildInitialRemindersSeed(keys: List<KeyRegisterEntity>): List<OpsReminderEntity> {
        val daily0740 = OpsDateTime.nextDailyAt(7, 40)
        val daily1530 = OpsDateTime.nextDailyAt(15, 30)
        val satAudit = OpsDateTime.nextWeeklySaturday(9, 0)
        val weeklySat = OpsDateTime.nextWeeklySaturday(16, 0)
        val monthlyFirstDay = OpsDateTime.nextFirstOfMonth(9, 0)
        val nextDayKeyTime = OpsDateTime.nextDayAt(9, 0)

        val unreturnedCount = keys.count { it.isUnreturnedAlert }

        val reminders = mutableListOf(
            OpsReminderEntity(
                id = "daily_0740",
                type = ReminderType.DAILY_0740,
                title = "07:40 AM Daily Sports & Log Check",
                message = "Log prior-day Padel & Football bookings, reconcile Key Register returns, and verify PM Visitor counts.",
                scheduledAtMillis = daily0740,
                isDone = false,
                checklistMask = 0
            ),
            OpsReminderEntity(
                id = "daily_1530",
                type = ReminderType.DAILY_1530,
                title = "03:30 PM Daily Shift Briefing",
                message = "Review $unreturnedCount unreturned key(s) and summarize PM Visitors & Sports.",
                scheduledAtMillis = daily1530,
                isDone = false
            ),
            OpsReminderEntity(
                id = "sat_audit_weekly_0900",
                type = ReminderType.SAT_AUDIT_0900,
                title = "Saturday 09:00 AM — Unreturned Key Audit",
                message = "Weekly Saturday audit: follow up all unreturned keys in the register.",
                scheduledAtMillis = satAudit,
                isDone = false
            ),
            OpsReminderEntity(
                id = "weekly_report_fri",
                type = ReminderType.WEEKLY_REPORT_FRI,
                title = "Saturday Weekly Keys & Visitors Report Due",
                message = "Every Saturday: generate WSF-PMD-F-09 Weekly Key & Visitors XLSX report and prompt To/CC recipients for dispatch.",
                scheduledAtMillis = weeklySat,
                isDone = false
            ),
            OpsReminderEntity(
                id = "monthly_report_eom",
                type = ReminderType.MONTHLY_REPORT_EOM,
                title = "1st-of-Month Keys, Visitors & Sports Reports",
                message = "1st day of the month: compile monthly Key Register, PM Visitors, and Padel/Football XLSX bundle and dispatch.",
                scheduledAtMillis = monthlyFirstDay,
                isDone = false
            )
        )

        reminders.add(
            OpsReminderEntity(
                id = "open_check_a4_16_israel",
                type = ReminderType.KEY_NEXT_DAY,
                title = "Open Check — Verify A4-16 Key with Israel",
                message = "Follow up with Israel regarding the 1 key for M-A04-16 issued by Charles at 16:36 on 25/11/2026.",
                scheduledAtMillis = nextDayKeyTime,
                isDone = false
            )
        )

        keys.filter { it.isUnreturnedAlert }.forEach { key ->
            val displayOut = OpsDateTime.formatForDisplay(key.dateOut)
            reminders.add(
                OpsReminderEntity(
                    id = "key_next_day_${key.si}",
                    type = ReminderType.KEY_NEXT_DAY,
                    title = "Verify Key Return — SI ${key.si} (${key.flatUnitLocation})",
                    message = "${key.status} • Issued to ${key.issuedTo} on $displayOut (${key.timeOut})",
                    relatedKeySi = key.si,
                    scheduledAtMillis = nextDayKeyTime,
                    isDone = false
                )
            )
        }
        return reminders.map {
            it.copy(
                createdAtMillis = BASELINE_SEED_MILLIS,
                updatedAtMillis = BASELINE_SEED_MILLIS
            )
        }
    }
}
