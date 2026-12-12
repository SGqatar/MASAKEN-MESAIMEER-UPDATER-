package com.example.security

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.FirestoreSyncWorker
import com.example.data.cloud.RealtimeDbMirrorService
import com.example.data.db.MasakenDatabase
import com.example.data.sync.BackupRestoreManager
import com.example.data.sync.DailyBackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clears all locally persisted operational records, cached exports/photos, scheduled sync/backup work,
 * and session preferences upon sign-out or operator account switch so PII/ledger records never leak across sessions.
 */
object SessionWipeManager {
    const val PREFS_SESSION = "masaken_session"
    const val KEY_LAST_ACTIVE_UID = "last_active_uid"

    fun getLastActiveUid(context: Context): String? =
        context.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)
            .getString(KEY_LAST_ACTIVE_UID, null)
            ?.takeIf { it.isNotBlank() }

    fun setLastActiveUid(context: Context, uid: String?) {
        val editor = context.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE).edit()
        if (uid.isNullOrBlank()) {
            editor.remove(KEY_LAST_ACTIVE_UID)
        } else {
            editor.putString(KEY_LAST_ACTIVE_UID, uid)
        }
        editor.apply()
    }

    suspend fun wipeAllLocalSessionData(
        context: Context,
        database: MasakenDatabase,
        firestoreSync: FirestoreSyncRepository? = null,
        backupManager: BackupRestoreManager? = null,
        rtdbMirror: RealtimeDbMirrorService? = null,
        clearLastUid: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext

        runCatching { firestoreSync?.detachListeners() }
        runCatching {
            val wm = WorkManager.getInstance(appContext)
            wm.cancelUniqueWork(FirestoreSyncWorker.UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(DailyBackupWorker.UNIQUE_WORK_NAME)
        }
        runCatching { NotificationManagerCompat.from(appContext).cancelAll() }

        runCatching {
            database.clearAllTables()
        }

        runCatching { backupManager?.clearAllBackupsForWipe() }
        deleteDirContents(File(appContext.filesDir, "backups"))
        deleteDirContents(File(appContext.filesDir, "inspection_photos"))
        deleteDirContents(File(appContext.filesDir, "attachments"))
        deleteDirContents(File(appContext.filesDir, "kahramaa_branding"))
        deleteDirContents(File(appContext.filesDir, "Masaken Mesaimeer"))
        deleteDirContents(File(appContext.cacheDir, "exports"))

        appContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE).edit().apply {
            val savedUid = if (clearLastUid) null else getLastActiveUid(appContext)
            clear()
            if (!savedUid.isNullOrBlank()) {
                putString(KEY_LAST_ACTIVE_UID, savedUid)
            }
            commit()
        }
        appContext.getSharedPreferences(AppLockManager.PREFS_LOCK, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        if (rtdbMirror != null) {
            runCatching { rtdbMirror.clearForWipe() }
        } else {
            runCatching { File(appContext.filesDir, "datastore/masaken_rtdb_mirror.preferences_pb").delete() }
        }
    }

    private fun deleteDirContents(dir: File) {
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }
}
