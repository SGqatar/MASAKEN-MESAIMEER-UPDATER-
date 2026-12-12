package com.example

import android.app.Application
import com.example.data.OperationsRepository
import com.example.data.ai.BookingParserService
import com.example.data.ai.InspectionAiService
import com.example.data.ai.KahramaaMeterAiService
import com.example.data.ai.UniversalPhotoIngestService
import com.example.data.cloud.CloudAttachmentStorage
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.FirestoreSyncWorker
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.cloud.RealtimeDbMirrorService
import com.example.data.db.MasakenDatabase
import com.example.data.sync.BackupRestoreManager
import com.example.data.sync.DailyBackupWorker
import com.example.data.sync.DocxTemplateLogoExtractor
import com.example.data.sync.KahramaaPdfGenerator
import com.example.data.sync.LocalFolderArchiveManager
import com.example.data.sync.WorkbookSyncManager
import com.example.notifications.OpsNotificationHelper
import com.example.notifications.OpsReminderScheduler
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MasakenOpsApp : Application() {
    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MasakenDatabase by lazy { MasakenDatabase.getInstance(this) }
    val reminderScheduler: OpsReminderScheduler by lazy { OpsReminderScheduler(this) }

    val firebaseAuth: FirebaseAuth by lazy { Firebase.auth }
    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
    }
    val firestoreSyncRepository: FirestoreSyncRepository by lazy {
        FirestoreSyncRepository(
            firestore = firestore,
            auth = firebaseAuth,
            db = database,
            onRemindersSynced = { list -> reminderScheduler.syncAll(list) },
            prefsProvider = { getSharedPreferences("masaken_session", MODE_PRIVATE) }
        )
    }
    val cloudAttachmentStorage: CloudAttachmentStorage by lazy {
        CloudAttachmentStorage(firebaseAuth, this)
    }
    val backupRestoreManager: BackupRestoreManager by lazy {
        BackupRestoreManager(this, database)
    }

    @Volatile
    var cloudSyncQueueHandler: () -> Unit = {
        appInitScope.launch {
            if (ensureFirebaseInitialized()) {
                runCatching {
                    firestoreSyncRepository.requestAutoSync()
                    FirestoreSyncWorker.enqueue(this@MasakenOpsApp)
                }
            }
        }
    }

    val repository: OperationsRepository by lazy {
        OperationsRepository(
            db = database,
            scheduler = reminderScheduler,
            actorProvider = {
                val u = if (ensureFirebaseInitialized()) runCatching { firebaseAuth.currentUser }.getOrNull() else null
                val uid = u?.uid.orEmpty()
                val label = u?.displayName?.takeIf { it.isNotBlank() }
                    ?: u?.email?.takeIf { it.isNotBlank() }
                    ?: "Operator"
                uid to label
            },
            onQueueCloudSync = { cloudSyncQueueHandler.invoke() }
        )
    }
    val workbookAiAnalyzer: com.example.data.ai.WorkbookAiAnalyzer by lazy {
        com.example.data.ai.WorkbookAiAnalyzer(this)
    }
    val workbookSyncManager: WorkbookSyncManager by lazy {
        WorkbookSyncManager(this, database, workbookAiAnalyzer)
    }
    val localFolderArchiveManager: LocalFolderArchiveManager by lazy { LocalFolderArchiveManager(this) }
    val googleWorkspaceService: GoogleWorkspaceService by lazy { GoogleWorkspaceService() }
    val realtimeDbMirrorService: RealtimeDbMirrorService by lazy {
        RealtimeDbMirrorService(
            context = this,
            auth = firebaseAuth,
            roleProvider = { firestoreSyncRepository.workspaceRole.value }
        )
    }
    val bookingParserService: BookingParserService by lazy { BookingParserService(this) }
    val universalPhotoIngestService: UniversalPhotoIngestService by lazy { UniversalPhotoIngestService(this) }
    val inspectionAiService: InspectionAiService by lazy { InspectionAiService(this) }
    val docxTemplateLogoExtractor: DocxTemplateLogoExtractor by lazy { DocxTemplateLogoExtractor(this) }
    val kahramaaMeterAiService: KahramaaMeterAiService by lazy { KahramaaMeterAiService(this) }
    val kahramaaPdfGenerator: KahramaaPdfGenerator by lazy {
        KahramaaPdfGenerator(this, docxTemplateLogoExtractor)
    }

    fun ensureFirebaseInitialized(): Boolean {
        return try {
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                true
            } else {
                FirebaseApp.initializeApp(this) != null
            }
        } catch (t: Throwable) {
            android.util.Log.e("MasakenOpsApp", "FirebaseApp initialization failed", t)
            false
        }
    }

    override fun onCreate() {
        super.onCreate()
        appInitScope.launch {
            runCatching { OpsNotificationHelper.ensureChannels(this@MasakenOpsApp) }
            kotlinx.coroutines.delay(2800L)
            runCatching { DailyBackupWorker.scheduleDaily(this@MasakenOpsApp) }
            runCatching { reminderScheduler.scheduleDailyDigest1900() }
        }
    }
}
