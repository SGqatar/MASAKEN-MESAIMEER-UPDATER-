package com.example.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MasakenOpsApp
import com.example.notifications.OpsNotificationHelper
import kotlinx.coroutines.CancellationException

class DailyChangeDigestWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MasakenOpsApp ?: return Result.failure()
        if (!app.ensureFirebaseInitialized()) return Result.failure()
        val user = app.firebaseAuth.currentUser ?: return Result.success()
        if (!user.isEmailVerified) return Result.success()

        return try {
            app.firestoreSyncRepository.startSessionSync()
            when (val outcome = DailyChangeDigestManager.dispatchDailyDigest(app)) {
                is DigestDispatchOutcome.Sent -> {
                    OpsNotificationHelper.showDailyDigestPromptNotification(
                        context = app,
                        title = "7:00 PM Daily Summary Sent",
                        message = "${outcome.report.shortSummary} emailed to ${
                            app.firestoreSyncRepository.digestConfig.value?.recipientEmail
                                ?: DailyChangeDigestManager.DEFAULT_RECIPIENT
                        }.",
                        alreadySent = true
                    )
                    Result.success()
                }
                is DigestDispatchOutcome.NeedsUserUnlock -> {
                    OpsNotificationHelper.showDailyDigestPromptNotification(
                        context = app,
                        title = "7:00 PM Daily Change Summary Ready",
                        message = outcome.message,
                        alreadySent = false
                    )
                    Result.success()
                }
                is DigestDispatchOutcome.AlreadySentToday,
                DigestDispatchOutcome.Disabled -> Result.success()
                is DigestDispatchOutcome.Failed -> Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_DIGEST_WORK = "masaken_daily_digest_1900_once"

        fun enqueueNow(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = OneTimeWorkRequestBuilder<DailyChangeDigestWorker>()
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_DIGEST_WORK,
                    ExistingWorkPolicy.REPLACE,
                    req
                )
            } catch (e: IllegalStateException) {
                android.util.Log.w("DailyChangeDigestWorker", "WorkManager unavailable in current context", e)
            }
        }
    }
}
