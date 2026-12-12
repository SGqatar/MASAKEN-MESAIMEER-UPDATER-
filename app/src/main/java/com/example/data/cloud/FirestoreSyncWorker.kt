package com.example.data.cloud

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MasakenOpsApp
import com.example.data.db.AuditLogEntity
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.SyncStatus
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderEntity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.concurrent.TimeUnit

interface CloudSyncPushGateway {
    suspend fun pushKey(entry: KeyRegisterEntity): Result<Unit>
    suspend fun pushSpareKey(item: SpareKeyInventoryEntity): Result<Unit> = Result.success(Unit)
    suspend fun pushKahramaa(item: KahramaaAccountEntity): Result<Unit> = Result.success(Unit)
    suspend fun pushVisitor(day: VisitorDayEntity): Result<Unit>
    suspend fun pushMaintenance(item: MaintenanceRequestEntity): Result<Unit>
    suspend fun pushWorkOrder(item: WorkOrderEntity): Result<Unit> = Result.success(Unit)
    suspend fun pushSports(booking: SportsBookingEntity): Result<Unit>
    suspend fun pushReminder(reminder: OpsReminderEntity): Result<Unit>
    suspend fun pushInspection(report: InspectionReportEntity): Result<Unit>
    suspend fun pushDispatch(dispatch: ReportDispatchEntity): Result<Unit>
    suspend fun pushAudit(entry: AuditLogEntity): Result<Unit>
    fun reportRejection(message: String)
}

class FirestoreSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MasakenOpsApp ?: return Result.failure()
        if (!app.ensureFirebaseInitialized()) {
            Log.w("FirestoreSyncWorker", "FirebaseApp is not initialized; retrying sync later.")
            return Result.retry()
        }
        return syncAllPending(
            db = app.database,
            auth = app.firebaseAuth,
            cloudSync = app.firestoreSyncRepository
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "masaken_firestore_offline_sync"

        fun enqueue(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = OneTimeWorkRequestBuilder<FirestoreSyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            } catch (e: IllegalStateException) {
                Log.w("FirestoreSyncWorker", "WorkManager unavailable in current context", e)
            }
        }

        suspend fun syncAllPending(
            db: MasakenDatabase,
            auth: FirebaseAuth,
            cloudSync: FirestoreSyncRepository
        ): Result {
            val user = auth.currentUser
            if (user == null || !user.isEmailVerified) {
                return Result.failure()
            }
            if (cloudSync.accessStatus.value !is WorkspaceAccessStatus.Authorized) {
                cloudSync.startSessionSync().onFailure { err ->
                    return if (err is UnauthorizedStaffException || isPermanentRejection(err)) {
                        Result.failure()
                    } else {
                        Result.retry()
                    }
                }
            }
            return cloudSync.syncPendingRecordsBatch(includeFailed = false).fold(
                onSuccess = { Result.success() },
                onFailure = { err ->
                    if (err is UnauthorizedStaffException || isPermanentRejection(err)) {
                        Result.failure()
                    } else {
                        Result.retry()
                    }
                }
            )
        }

        internal suspend fun syncAllPendingWithGateway(
            db: MasakenDatabase,
            gateway: CloudSyncPushGateway
        ): Result {
            var needsRetry = false

            suspend fun handleFailure(
                label: String,
                err: Throwable,
                markStatus: suspend (String, String) -> Unit
            ) {
                val msg = err.localizedMessage ?: err.javaClass.simpleName
                if (isPermanentRejection(err)) {
                    markStatus(SyncStatus.FAILED, msg)
                    gateway.reportRejection("$label rejected: $msg")
                } else {
                    markStatus(SyncStatus.PENDING, msg)
                    needsRetry = true
                }
            }

            db.keyRegisterDao().getPendingSyncOnce().forEach { entry ->
                gateway.pushKey(entry).fold(
                    onSuccess = { db.keyRegisterDao().updateSyncState(entry.si, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Key SI ${entry.si}", err) { s, m ->
                            db.keyRegisterDao().updateSyncState(entry.si, s, m)
                        }
                    }
                )
            }

            db.spareKeyDao().getPendingSyncOnce().forEach { spare ->
                gateway.pushSpareKey(spare).fold(
                    onSuccess = { db.spareKeyDao().updateSyncState(spare.unitCode, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Spare Keys ${spare.unitCode}", err) { s, m ->
                            db.spareKeyDao().updateSyncState(spare.unitCode, s, m)
                        }
                    }
                )
            }

            db.kahramaaDao().getPendingSyncOnce().forEach { km ->
                gateway.pushKahramaa(km).fold(
                    onSuccess = { db.kahramaaDao().updateSyncState(km.unitCode, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Kahramaa ${km.unitCode}", err) { s, m ->
                            db.kahramaaDao().updateSyncState(km.unitCode, s, m)
                        }
                    }
                )
            }

            db.visitorDayDao().getPendingSyncOnce().forEach { day ->
                gateway.pushVisitor(day).fold(
                    onSuccess = { db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Visitor ${day.dateIso}", err) { s, m ->
                            db.visitorDayDao().updateSyncState(day.dateIso, s, m)
                        }
                    }
                )
            }

            db.maintenanceRequestDao().getPendingSyncOnce().forEach { req ->
                gateway.pushMaintenance(req).fold(
                    onSuccess = { db.maintenanceRequestDao().updateSyncState(req.sn, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Maintenance SN ${req.sn}", err) { s, m ->
                            db.maintenanceRequestDao().updateSyncState(req.sn, s, m)
                        }
                    }
                )
            }

            db.workOrderDao().getPendingSyncOnce().forEach { wo ->
                gateway.pushWorkOrder(wo).fold(
                    onSuccess = { db.workOrderDao().updateSyncState(wo.sn, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Work Order SN ${wo.sn}", err) { s, m ->
                            db.workOrderDao().updateSyncState(wo.sn, s, m)
                        }
                    }
                )
            }

            db.sportsBookingDao().getPendingSyncOnce().forEach { booking ->
                gateway.pushSports(booking).fold(
                    onSuccess = { db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Sports SN ${booking.sn}", err) { s, m ->
                            db.sportsBookingDao().updateSyncState(booking.sn, s, m)
                        }
                    }
                )
            }

            db.opsReminderDao().getPendingSyncOnce().forEach { reminder ->
                gateway.pushReminder(reminder).fold(
                    onSuccess = { db.opsReminderDao().updateSyncState(reminder.id, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Reminder ${reminder.id}", err) { s, m ->
                            db.opsReminderDao().updateSyncState(reminder.id, s, m)
                        }
                    }
                )
            }

            db.inspectionReportDao().getPendingSyncOnce().forEach { report ->
                gateway.pushInspection(report).fold(
                    onSuccess = { db.inspectionReportDao().updateSyncState(report.id, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Inspection ${report.buildingName}", err) { s, m ->
                            db.inspectionReportDao().updateSyncState(report.id, s, m)
                        }
                    }
                )
            }

            db.reportDispatchDao().getPendingSyncOnce().forEach { dispatch ->
                gateway.pushDispatch(dispatch).fold(
                    onSuccess = { db.reportDispatchDao().updateSyncState(dispatch.id, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Dispatch ${dispatch.reportType}", err) { s, m ->
                            db.reportDispatchDao().updateSyncState(dispatch.id, s, m)
                        }
                    }
                )
            }

            db.auditLogDao().getPendingSyncOnce().forEach { audit ->
                gateway.pushAudit(audit).fold(
                    onSuccess = { db.auditLogDao().updateSyncState(audit.id, SyncStatus.SYNCED, "") },
                    onFailure = { err ->
                        handleFailure("Audit ${audit.entityKey}", err) { s, m ->
                            db.auditLogDao().updateSyncState(audit.id, s, m)
                        }
                    }
                )
            }

            return if (needsRetry) Result.retry() else Result.success()
        }

        internal fun isPermanentRejection(err: Throwable): Boolean {
            if (err is IllegalArgumentException) return true
            val fsEx = generateSequence(err) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            return when (fsEx?.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
                FirebaseFirestoreException.Code.INVALID_ARGUMENT,
                FirebaseFirestoreException.Code.FAILED_PRECONDITION,
                FirebaseFirestoreException.Code.OUT_OF_RANGE,
                FirebaseFirestoreException.Code.UNAUTHENTICATED -> true
                else -> false
            }
        }
    }
}
