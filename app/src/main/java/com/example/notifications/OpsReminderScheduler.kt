package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.OpsDateTime
import com.example.data.db.OpsReminderEntity
import java.util.concurrent.ConcurrentHashMap

class OpsReminderScheduler(private val context: Context) {

    private val alarmManager: AlarmManager
        get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    // Tracks the last target sent to AlarmManager per reminder ID:
    //  0L -> canceled/done, > 0L -> future triggerAt, < 0L -> -lastScheduledNow for past-due reminders.
    private val scheduledTargets = ConcurrentHashMap<String, Long>()

    fun scheduleReminder(reminder: OpsReminderEntity) {
        if (reminder.isDone || reminder.isDeleted) {
            cancelReminder(reminder.id)
            return
        }
        val rawTarget = reminder.snoozedUntilMillis ?: reminder.scheduledAtMillis
        val now = System.currentTimeMillis()
        val isFutureTarget = rawTarget > now + 5_000L
        val existing = scheduledTargets[reminder.id]
        if (isFutureTarget && existing == rawTarget) {
            return
        }
        if (!isFutureTarget && existing != null && existing < 0L && (now - (-existing)) < 30_000L) {
            return
        }

        val triggerAt = maxOf(rawTarget, now + 5_000L)
        val intent = Intent(context, OpsReminderReceiver::class.java).apply {
            action = OpsReminderReceiver.ACTION_TRIGGER
            putExtra(OpsReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            reminder.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Use Play-compliant setAndAllowWhileIdle without requiring SCHEDULE_EXACT_ALARM
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            pending
        )
        scheduledTargets[reminder.id] = if (isFutureTarget) rawTarget else -now
    }

    fun cancelReminder(reminderId: String) {
        if (scheduledTargets[reminderId] == 0L) return
        val intent = Intent(context, OpsReminderReceiver::class.java).apply {
            action = OpsReminderReceiver.ACTION_TRIGGER
            putExtra(OpsReminderReceiver.EXTRA_REMINDER_ID, reminderId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
        scheduledTargets[reminderId] = 0L
    }

    fun scheduleDailyDigest1900(fromMillis: Long = OpsDateTime.nowMillis()) {
        val triggerAt = OpsDateTime.nextDailyAt(19, 0, fromMillis)
        if (scheduledTargets[DAILY_DIGEST_CACHE_KEY] == triggerAt) return
        val intent = Intent(context, OpsReminderReceiver::class.java).apply {
            action = OpsReminderReceiver.ACTION_DAILY_DIGEST_1900
        }
        val pending = PendingIntent.getBroadcast(
            context,
            DAILY_DIGEST_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            pending
        )
        scheduledTargets[DAILY_DIGEST_CACHE_KEY] = triggerAt
    }

    fun syncAll(reminders: List<OpsReminderEntity>) {
        reminders.forEach { scheduleReminder(it) }
    }

    companion object {
        private const val DAILY_DIGEST_REQUEST_CODE = 19001
        private const val DAILY_DIGEST_CACHE_KEY = "__daily_digest_1900__"
    }
}
