package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MasakenOpsApp
import java.util.concurrent.TimeUnit

class DailyBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val app = applicationContext as? MasakenOpsApp ?: return Result.failure()
            if (!app.ensureFirebaseInitialized() || app.firebaseAuth.currentUser == null) {
                // Only back up when Firebase is configured and a session is active
                return Result.success()
            }
            val manager = BackupRestoreManager(applicationContext, app.database)
            val created = manager.createBackup(reason = "daily_auto", isPreImport = false)
            Log.d("DailyBackupWorker", "Daily backup created: ${created.jsonFile.name}")
            Result.success()
        } catch (e: Exception) {
            Log.w("DailyBackupWorker", "Daily backup failed, will retry", e)
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "masaken_daily_auto_backup"

        fun scheduleDaily(context: Context) {
            try {
                val request = PeriodicWorkRequestBuilder<DailyBackupWorker>(24, TimeUnit.HOURS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (e: IllegalStateException) {
                Log.w("DailyBackupWorker", "WorkManager unavailable in current test/process context", e)
            }
        }
    }
}
