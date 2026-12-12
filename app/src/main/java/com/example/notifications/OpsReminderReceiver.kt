package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.data.OpsDateTime
import com.example.data.db.MasakenDatabase
import com.example.data.db.ReminderType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class OpsReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, reminderId?.hashCode() ?: 0)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = MasakenDatabase.getInstance(context)
                val dao = db.opsReminderDao()
                val scheduler = OpsReminderScheduler(context)

                when (action) {
                    Intent.ACTION_BOOT_COMPLETED -> {
                        scheduler.syncAll(dao.getAllOnce())
                        scheduler.scheduleDailyDigest1900()
                    }
                    ACTION_DAILY_DIGEST_1900 -> {
                        com.example.data.sync.DailyChangeDigestWorker.enqueueNow(context)
                        scheduler.scheduleDailyDigest1900(OpsDateTime.nowMillis() + 60_000L)
                    }
                    ACTION_TRIGGER -> {
                        if (reminderId != null) {
                            val reminder = dao.getById(reminderId)
                            if (reminder != null && !reminder.isDone && !reminder.isDeleted) {
                                OpsNotificationHelper.showReminderNotification(context, reminder)
                                val nextBaseMillis = maxOf(
                                    OpsDateTime.nowMillis() + 5 * 60_000L,
                                    reminder.scheduledAtMillis + 60_000L
                                )
                                val nextTriggerMillis: Long? = when (reminder.type) {
                                    ReminderType.DAILY_0740 -> OpsDateTime.nextDailyAt(7, 40, nextBaseMillis)
                                    ReminderType.DAILY_1530 -> OpsDateTime.nextDailyAt(15, 30, nextBaseMillis)
                                    ReminderType.SAT_AUDIT_0900 -> OpsDateTime.nextWeeklySaturday(9, 0, nextBaseMillis)
                                    ReminderType.WEEKLY_REPORT_FRI -> OpsDateTime.nextWeeklySaturday(16, 0, nextBaseMillis)
                                    ReminderType.MONTHLY_REPORT_EOM -> OpsDateTime.nextFirstOfMonth(9, 0, nextBaseMillis)
                                    else -> null
                                }
                                if (nextTriggerMillis != null) {
                                    val updated = reminder.copy(
                                        scheduledAtMillis = nextTriggerMillis,
                                        snoozedUntilMillis = null,
                                        updatedAtMillis = OpsDateTime.nowMillis(),
                                        syncStatus = com.example.data.db.SyncStatus.PENDING,
                                        syncError = ""
                                    )
                                    dao.upsertSafe(updated)
                                    scheduler.scheduleReminder(updated)
                                    com.example.data.cloud.FirestoreSyncWorker.enqueue(context)
                                }
                            } else if (reminder?.isDeleted == true) {
                                scheduler.cancelReminder(reminder.id)
                            }
                        }
                    }
                    ACTION_SNOOZE -> {
                        if (reminderId != null) {
                            NotificationManagerCompat.from(context).cancel(notifId)
                            val reminder = dao.getById(reminderId)
                            if (reminder != null && !reminder.isDeleted) {
                                val snoozedUntil = System.currentTimeMillis() + 30 * 60 * 1000L
                                val updated = reminder.copy(
                                    snoozedUntilMillis = snoozedUntil,
                                    isDone = false,
                                    updatedAtMillis = OpsDateTime.nowMillis(),
                                    syncStatus = com.example.data.db.SyncStatus.PENDING,
                                    syncError = ""
                                )
                                dao.upsertSafe(updated)
                                scheduler.scheduleReminder(updated)
                                com.example.data.cloud.FirestoreSyncWorker.enqueue(context)
                            }
                        }
                    }
                    ACTION_MARK_DONE -> {
                        if (reminderId != null) {
                            NotificationManagerCompat.from(context).cancel(notifId)
                            val reminder = dao.getById(reminderId)
                            if (reminder != null && !reminder.isDeleted) {
                                val updated = reminder.copy(
                                    isDone = true,
                                    snoozedUntilMillis = null,
                                    updatedAtMillis = OpsDateTime.nowMillis(),
                                    syncStatus = com.example.data.db.SyncStatus.PENDING,
                                    syncError = ""
                                )
                                dao.upsertSafe(updated)
                                scheduler.cancelReminder(reminder.id)
                                com.example.data.cloud.FirestoreSyncWorker.enqueue(context)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("OpsReminderReceiver", "Reminder receiver failed for action=$action", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TRIGGER = "com.example.masaken.ACTION_TRIGGER_REMINDER"
        const val ACTION_SNOOZE = "com.example.masaken.ACTION_SNOOZE_REMINDER"
        const val ACTION_MARK_DONE = "com.example.masaken.ACTION_DONE_REMINDER"
        const val ACTION_DAILY_DIGEST_1900 = "com.example.masaken.ACTION_DAILY_DIGEST_1900"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}
