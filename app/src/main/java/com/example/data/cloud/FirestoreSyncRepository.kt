package com.example.data.cloud

import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.Keep
import androidx.room.withTransaction
import com.example.data.OpsDateTime
import com.example.data.db.AuditLogEntity
import com.example.data.db.InspectionReportEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.OpsReminderEntity
import com.example.data.db.ReminderType
import com.example.data.db.ReportDispatchEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.SportsBookingEntity
import com.example.data.db.SyncStatus
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStatusHelper
import com.example.data.db.normalizeSpareUnitCode
import com.example.data.sync.TestRecordFilter
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.concurrent.Executors

sealed interface CloudSyncState {
    data object SignedOut : CloudSyncState
    data object Syncing : CloudSyncState
    data class Synced(val uid: String, val lastSyncedAtMillis: Long) : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

sealed interface WorkspaceAccessStatus {
    data object Checking : WorkspaceAccessStatus
    data class Authorized(
        val identifier: String,
        val role: String,
        val isOwner: Boolean,
        val authProvider: String
    ) : WorkspaceAccessStatus
    data class AccessDenied(
        val identifier: String,
        val reason: String
    ) : WorkspaceAccessStatus
}

@Keep
data class AllowedStaffRecord(
    val email: String = "",
    val role: String = "operator",
    val note: String = "",
    val addedBy: String = "",
    val updatedAtMillis: Long = 0L
)

@Keep
data class WorkspaceMemberRecord(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val authProvider: String = "",
    val role: String = "operator",
    val lastSignInAtMillis: Long = 0L
)

class UnauthorizedStaffException(
    val identifier: String,
    message: String
) : SecurityException(message)

@Keep
@IgnoreExtraProperties
data class FirestoreUserProfile(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "operator"
)

@Keep
data class DriveMasterConfig(
    val folderId: String = "",
    val folderName: String = GoogleWorkspaceService.DRIVE_ROOT_FOLDER,
    val masterFileId: String = "",
    val masterFileName: String = "",
    val webViewLink: String = "",
    val headRevisionId: String = "",
    val driveModifiedTime: String = "",
    val uploaderEmail: String = "",
    val rowFingerprint: String = "",
    val autoMirrorEnabled: Boolean = true,
    val lastUpdatedByEmail: String = "",
    val lastUpdatedAtMillis: Long = 0L
)

@Keep
data class DigestConfig(
    val enabled: Boolean = true,
    val hourQatar: Int = 19,
    val minuteQatar: Int = 0,
    val recipientEmail: String = "mukuriac1@gmail.com",
    val includeXlsxAttachment: Boolean = true,
    val lastSentDateIso: String = "",
    val lastSentAtMillis: Long = 0L,
    val lastSummary: String = "",
    val updatedByEmail: String = ""
)

class FirestoreSyncRepository(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val db: MasakenDatabase,
    private val workspaceId: String = DEFAULT_WORKSPACE_ID,
    private val onRemindersSynced: suspend (List<OpsReminderEntity>) -> Unit = {},
    private val prefsProvider: () -> SharedPreferences? = { null }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val snapshotExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MasakenFirestoreSnap").apply { isDaemon = true }
    }
    private val listeners = Collections.synchronizedList(mutableListOf<ListenerRegistration>())

    private val knownKeyIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownSpareKeyIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownKahramaaIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownKahramaaReadingIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownVisitorIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownMaintenanceIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownWorkOrderIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownSportsIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownReminderIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownInspectionIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownDispatchIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val knownAuditIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val prefetchedCollections = Collections.synchronizedSet(mutableSetOf<String>())
    private val syncBatchMutex = Mutex()
    @Volatile
    private var autoSyncDebounceJob: Job? = null

    @Volatile
    private var activeUid: String? = null

    private val _syncState = MutableStateFlow<CloudSyncState>(CloudSyncState.SignedOut)
    val syncState: StateFlow<CloudSyncState> = _syncState.asStateFlow()

    private val _workspaceRole = MutableStateFlow(ROLE_OPERATOR)
    val workspaceRole: StateFlow<String> = _workspaceRole.asStateFlow()

    private val _isOwnerAdmin = MutableStateFlow(false)
    val isOwnerAdmin: StateFlow<Boolean> = _isOwnerAdmin.asStateFlow()

    private val _accessStatus = MutableStateFlow<WorkspaceAccessStatus>(WorkspaceAccessStatus.Checking)
    val accessStatus: StateFlow<WorkspaceAccessStatus> = _accessStatus.asStateFlow()

    private val _allowedStaffList = MutableStateFlow<List<AllowedStaffRecord>>(emptyList())
    val allowedStaffList: StateFlow<List<AllowedStaffRecord>> = _allowedStaffList.asStateFlow()

    private val _workspaceMembersList = MutableStateFlow<List<WorkspaceMemberRecord>>(emptyList())
    val workspaceMembersList: StateFlow<List<WorkspaceMemberRecord>> = _workspaceMembersList.asStateFlow()

    private val _driveMasterConfig = MutableStateFlow<DriveMasterConfig?>(null)
    val driveMasterConfig: StateFlow<DriveMasterConfig?> = _driveMasterConfig.asStateFlow()

    private val _digestConfig = MutableStateFlow<DigestConfig?>(null)
    val digestConfig: StateFlow<DigestConfig?> = _digestConfig.asStateFlow()

    private val _rejectedSyncErrors = MutableStateFlow<List<String>>(emptyList())
    val rejectedSyncErrors: StateFlow<List<String>> = _rejectedSyncErrors.asStateFlow()

    fun recordRejectedSyncError(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val current = _rejectedSyncErrors.value
        if (!current.contains(clean)) {
            _rejectedSyncErrors.value = (listOf(clean) + current).take(20)
        }
    }

    fun dismissRejectedSyncError(message: String) {
        _rejectedSyncErrors.value = _rejectedSyncErrors.value.filterNot { it == message }
    }

    fun clearRejectedSyncErrorPrefix(prefix: String) {
        val clean = prefix.trim()
        if (clean.isEmpty()) return
        val current = _rejectedSyncErrors.value
        val filtered = current.filterNot { it.startsWith(clean) }
        if (filtered.size != current.size) {
            _rejectedSyncErrors.value = filtered
        }
    }

    fun clearRejectedSyncErrors() {
        _rejectedSyncErrors.value = emptyList()
    }

    private data class VerifiedStaffIdentity(
        val uid: String,
        val emailLower: String,
        val authProvider: String,
        val isOwner: Boolean
    ) {
        val primaryIdentifier: String get() = emailLower
    }

    private fun resolveUserEmail(user: com.google.firebase.auth.FirebaseUser): String {
        val primary = user.email?.takeIf { it.isNotBlank() }
        val fallback = user.providerData.firstNotNullOfOrNull { info ->
            info.email?.takeIf { it.isNotBlank() }
        }
        return OpsAuthPolicy.normalizeEmail(primary ?: fallback)
    }

    private fun requireVerifiedIdentity(): VerifiedStaffIdentity {
        val user = auth.currentUser
            ?: throw IllegalStateException("Authentication required before accessing Firestore")
        val uid = user.uid.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Invalid user ID.")

        val emailLower = resolveUserEmail(user)
        if (emailLower.isBlank()) {
            throw UnauthorizedStaffException(
                identifier = "",
                message = "A verified Gmail account is required to sign in."
            )
        }
        val usedGoogle = user.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
        val isOwner = OpsAuthPolicy.isOwnerAdminEmail(emailLower)
        if (!user.isEmailVerified && !usedGoogle) {
            throw UnauthorizedStaffException(
                identifier = emailLower,
                message = "Please verify your Gmail address before accessing workspace data."
            )
        }
        return VerifiedStaffIdentity(
            uid = uid,
            emailLower = emailLower,
            authProvider = if (usedGoogle) "google" else "email_link",
            isOwner = isOwner
        )
    }

    private fun requireVerifiedUser(): Pair<String, String> {
        val id = requireVerifiedIdentity()
        return id.uid to id.primaryIdentifier
    }

    // Shared Workspace Document & Collections (/workspaces/{workspaceId}/...)
    private fun workspaceDoc() = firestore.collection("workspaces").document(workspaceId)
    private fun membersCol() = workspaceDoc().collection("members")
    private fun allowedStaffCol() = workspaceDoc().collection("allowedStaff")
    private fun keysCol() = workspaceDoc().collection("keys")
    private fun spareKeysCol() = workspaceDoc().collection("spareKeys")
    private fun kahramaaCol() = workspaceDoc().collection("kahramaaAccounts")
    private fun kahramaaReadingsCol() = workspaceDoc().collection("kahramaaReadings")
    private fun visitorsCol() = workspaceDoc().collection("visitorDays")
    private fun maintenanceCol() = workspaceDoc().collection("maintenanceRequests")
    private fun workOrdersCol() = workspaceDoc().collection("workOrders")
    private fun sportsCol() = workspaceDoc().collection("sportsBookings")
    private fun remindersCol() = workspaceDoc().collection("reminders")
    private fun inspectionsCol() = workspaceDoc().collection("inspectionReports")
    private fun dispatchesCol() = workspaceDoc().collection("reportDispatches")
    private fun auditLogCol() = workspaceDoc().collection("auditLog")
    private fun driveSyncDoc() = workspaceDoc().collection("driveSync").document("master")
    private fun digestConfigDoc() = workspaceDoc().collection("digestConfig").document("daily1900")

    // Legacy user-scoped collections (read-only migration source)
    private fun legacyUserDoc(uid: String) = firestore.collection("users").document(uid)

    suspend fun startSessionSync(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.currentUser?.let { u ->
                if (!u.isEmailVerified || u.email.isNullOrBlank()) {
                    runCatching {
                        withTimeoutOrNull(3_500L) {
                            u.reload().await()
                            u.getIdToken(true).await()
                        }
                    }
                }
            }
            val identity = requireVerifiedIdentity()
            if (activeUid == identity.uid && listeners.isNotEmpty() && _accessStatus.value is WorkspaceAccessStatus.Authorized) {
                return@withContext Result.success(Unit)
            }
            detachListenersInternal()
            activeUid = identity.uid
            _isOwnerAdmin.value = identity.isOwner
            _syncState.value = CloudSyncState.Syncing

            val cachedRole = getCachedRoleForUid(identity.uid)
            val optimisticRole = when {
                identity.isOwner -> ROLE_ADMIN
                cachedRole != null && cachedRole != ROLE_REVOKED -> cachedRole
                else -> null
            }
            if (optimisticRole != null) {
                _workspaceRole.value = optimisticRole
                _accessStatus.value = WorkspaceAccessStatus.Authorized(
                    identifier = identity.primaryIdentifier,
                    role = optimisticRole,
                    isOwner = identity.isOwner,
                    authProvider = identity.authProvider
                )
            } else {
                _accessStatus.value = WorkspaceAccessStatus.Checking
            }

            // Ensure local database has baseline operational records seeded first
            runCatching { MasakenDatabase.seedIfEmpty(db) }

            // Verify staff membership & role in shared /workspaces/{workspaceId}
            val role = try {
                withTimeout(12_000L) {
                    ensureWorkspaceMembership(identity)
                }
            } catch (timeout: TimeoutCancellationException) {
                if (identity.isOwner) {
                    ROLE_ADMIN
                } else if (cachedRole != null && cachedRole != ROLE_REVOKED) {
                    cachedRole
                } else {
                    val msg = "Timed out verifying workspace access for ${identity.primaryIdentifier}. Check your internet connection and tap Retry."
                    _accessStatus.value = WorkspaceAccessStatus.AccessDenied(
                        identifier = identity.primaryIdentifier,
                        reason = msg
                    )
                    _syncState.value = CloudSyncState.Error(msg)
                    return@withContext Result.failure(timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (unauth: UnauthorizedStaffException) {
                if (identity.isOwner) {
                    ROLE_ADMIN
                } else {
                    detachListenersInternal()
                    clearCachedAccessForUid(identity.uid)
                    _accessStatus.value = WorkspaceAccessStatus.AccessDenied(
                        identifier = unauth.identifier.ifBlank { identity.primaryIdentifier },
                        reason = unauth.message ?: "Access restricted."
                    )
                    _syncState.value = CloudSyncState.Error(unauth.message ?: "Access denied")
                    return@withContext Result.failure(unauth)
                }
            } catch (e: FirebaseFirestoreException) {
                if (identity.isOwner) {
                    logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId", auth)
                    ROLE_ADMIN
                } else if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    detachListenersInternal()
                    clearCachedAccessForUid(identity.uid)
                    val msg = "Your account (${identity.primaryIdentifier}) is not on the approved access list. Ask mukuriac1@gmail.com or charlesmacharia9999@gmail.com to grant access."
                    _accessStatus.value = WorkspaceAccessStatus.AccessDenied(
                        identifier = identity.primaryIdentifier,
                        reason = msg
                    )
                    _syncState.value = CloudSyncState.Error(msg)
                    return@withContext Result.failure(e)
                } else if (cachedRole != null && cachedRole != ROLE_REVOKED) {
                    cachedRole
                } else {
                    throw e
                }
            }

            if (role == ROLE_REVOKED && !identity.isOwner) {
                detachListenersInternal()
                clearCachedAccessForUid(identity.uid)
                val msg = "Access for ${identity.primaryIdentifier} has been suspended by an owner administrator."
                _accessStatus.value = WorkspaceAccessStatus.AccessDenied(identity.primaryIdentifier, msg)
                _syncState.value = CloudSyncState.Error(msg)
                return@withContext Result.failure(UnauthorizedStaffException(identity.primaryIdentifier, msg))
            }

            cacheRoleForUid(identity.uid, role)
            _workspaceRole.value = role
            _isOwnerAdmin.value = identity.isOwner
            _accessStatus.value = WorkspaceAccessStatus.Authorized(
                identifier = identity.primaryIdentifier,
                role = role,
                isOwner = identity.isOwner,
                authProvider = identity.authProvider
            )

            // One-time non-destructive migration from legacy /users/{uid} if present (email users only)
            if (identity.emailLower.isNotBlank()) {
                runCatching { migrateLegacyUserCollectionsIfNeeded(identity.uid) }
            }

            // Bootstrap empty shared workspace collections if operator/admin
            if (role != ROLE_VIEWER) {
                runCatching { bootstrapWorkspaceCollectionsIfEmpty() }
            }

            // Hydrate existing remote state before attaching realtime listeners and flushing pending changes,
            // so fresh installs do not re-push unchanged seed rows over the network.
            runCatching { pullInitialRemoteCollections() }

            // Attach live shared-workspace snapshot listeners (+ owner admin or self-revocation watch)
            attachRealtimeListeners(identity)

            // Flush any remaining pending local records quickly after session startup
            if (role != ROLE_VIEWER) {
                scope.launch {
                    syncPendingRecordsBatch(includeFailed = true)
                }
            }

            _syncState.value = CloudSyncState.Synced(identity.uid, OpsDateTime.nowMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errInfo = logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId", auth)
            _syncState.value = CloudSyncState.Error(errInfo.error)
            val fallbackId = auth.currentUser?.let(::resolveUserEmail).orEmpty()
            if (_accessStatus.value is WorkspaceAccessStatus.Checking) {
                if (OpsAuthPolicy.isOwnerAdminEmail(fallbackId)) {
                    _workspaceRole.value = ROLE_ADMIN
                    _isOwnerAdmin.value = true
                    _accessStatus.value = WorkspaceAccessStatus.Authorized(fallbackId, ROLE_ADMIN, true, "google")
                } else {
                    _accessStatus.value = WorkspaceAccessStatus.AccessDenied(
                        identifier = fallbackId,
                        reason = errInfo.error.ifBlank { "Unable to verify workspace membership." }
                    )
                }
            }
            recordRejectedSyncError("Workspace sync rejected: ${errInfo.error}")
            Result.failure(e)
        }
    }

    fun detachListeners() {
        autoSyncDebounceJob?.cancel()
        detachListenersInternal()
        activeUid = null
        _workspaceRole.value = ROLE_OPERATOR
        _isOwnerAdmin.value = false
        _accessStatus.value = WorkspaceAccessStatus.Checking
        _allowedStaffList.value = emptyList()
        _workspaceMembersList.value = emptyList()
        _driveMasterConfig.value = null
        _digestConfig.value = null
        _syncState.value = CloudSyncState.SignedOut
    }

    private fun getCachedRoleForUid(uid: String): String? =
        prefsProvider()?.getString("verified_role_$uid", null)?.takeIf { it in VALID_ROLES }

    private fun cacheRoleForUid(uid: String, role: String) {
        prefsProvider()?.edit()?.putString("verified_role_$uid", role)?.apply()
    }

    private fun clearCachedAccessForUid(uid: String) {
        prefsProvider()?.edit()?.remove("verified_role_$uid")?.apply()
    }

    private fun detachListenersInternal() {
        synchronized(listeners) {
            listeners.forEach { reg ->
                try {
                    reg.remove()
                } catch (_: Exception) {
                }
            }
            listeners.clear()
        }
        knownKeyIds.clear()
        knownSpareKeyIds.clear()
        knownKahramaaIds.clear()
        knownKahramaaReadingIds.clear()
        knownVisitorIds.clear()
        knownMaintenanceIds.clear()
        knownWorkOrderIds.clear()
        knownSportsIds.clear()
        knownReminderIds.clear()
        knownInspectionIds.clear()
        knownDispatchIds.clear()
        knownAuditIds.clear()
        prefetchedCollections.clear()
    }

    private suspend fun ensureWorkspaceMembership(identity: VerifiedStaffIdentity): String {
        val user = auth.currentUser
        val fallbackLabel = identity.emailLower.substringBefore('@').ifBlank { identity.emailLower }
        val displayName = requireMaxLen(
            "displayName",
            (user?.displayName?.takeIf { it.isNotBlank() } ?: fallbackLabel).trim(),
            120
        )
        val wsRef = workspaceDoc()
        val wsSnap = wsRef.get().await()
        if (!wsSnap.exists()) {
            if (!identity.isOwner) {
                throw UnauthorizedStaffException(
                    identity.primaryIdentifier,
                    "Workspace is not initialized yet. One of the authorized owners (mukuriac1@gmail.com or charlesmacharia9999@gmail.com) must sign in first."
                )
            }
            wsRef.set(
                mapOf(
                    "workspaceId" to workspaceId,
                    "name" to "Masaken Mesaimeer Operations",
                    "ownerUid" to identity.uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            OpsAuthPolicy.OWNER_ADMIN_EMAILS.forEach { ownerEmail ->
                allowedStaffCol().document(ownerEmail).set(
                    mapOf(
                        "email" to ownerEmail,
                        "role" to ROLE_ADMIN,
                        "note" to "Primary Owner",
                        "addedBy" to identity.primaryIdentifier,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            membersCol().document(identity.uid).set(
                mapOf(
                    "uid" to identity.uid,
                    "email" to identity.emailLower,
                    "displayName" to displayName,
                    "authProvider" to identity.authProvider,
                    "role" to ROLE_ADMIN,
                    "lastSignInAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            return ROLE_ADMIN
        }

        // Owners are always provisioned and kept at admin role; transient rule/doc errors must never lock an owner out
        if (identity.isOwner) {
            coroutineScope {
                OpsAuthPolicy.OWNER_ADMIN_EMAILS.map { ownerEmail ->
                    async {
                        runCatching {
                            val ref = allowedStaffCol().document(ownerEmail)
                            val snap = ref.get().await()
                            if (!snap.exists()) {
                                ref.set(
                                    mapOf(
                                        "email" to ownerEmail,
                                        "role" to ROLE_ADMIN,
                                        "note" to "Primary Owner",
                                        "addedBy" to identity.primaryIdentifier,
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).await()
                            } else if (snap.getString("role") != ROLE_ADMIN) {
                                val updateData = buildMap<String, Any> {
                                    put("email", ownerEmail)
                                    put("role", ROLE_ADMIN)
                                    put("note", snap.getString("note") ?: "Primary Owner")
                                    put("addedBy", snap.getString("addedBy")?.takeIf { it.isNotBlank() } ?: identity.primaryIdentifier)
                                    if (snap.getTimestamp("createdAt") == null) {
                                        put("createdAt", FieldValue.serverTimestamp())
                                    }
                                    put("updatedAt", FieldValue.serverTimestamp())
                                }
                                ref.update(updateData).await()
                            }
                        }.onFailure { err ->
                            Log.w("FirestoreSync", "Owner allowlist provisioning note", err)
                        }
                    }
                }.awaitAll()
            }
            runCatching {
                val memberRef = membersCol().document(identity.uid)
                val existingMember = memberRef.get().await()
                if (existingMember.exists()) {
                    val updateMap = buildMap<String, Any> {
                        put("email", identity.emailLower)
                        put("displayName", displayName)
                        put("authProvider", identity.authProvider)
                        put("role", ROLE_ADMIN)
                        put("lastSignInAt", FieldValue.serverTimestamp())
                        if (existingMember.getTimestamp("createdAt") == null) {
                            put("createdAt", FieldValue.serverTimestamp())
                        }
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    memberRef.update(updateMap).await()
                } else {
                    memberRef.set(
                        mapOf(
                            "uid" to identity.uid,
                            "email" to identity.emailLower,
                            "displayName" to displayName,
                            "authProvider" to identity.authProvider,
                            "role" to ROLE_ADMIN,
                            "lastSignInAt" to FieldValue.serverTimestamp(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }.onFailure { err ->
                Log.w("FirestoreSync", "Owner member profile sync note", err)
            }
            return ROLE_ADMIN
        }

        // Non-owner staff must actively exist on allowedStaff with non-revoked role
        val staffDoc = allowedStaffCol().document(identity.emailLower).get().await()
        if (!staffDoc.exists()) {
            throw UnauthorizedStaffException(
                identity.emailLower,
                "Gmail '${identity.emailLower}' is not on the authorized staff list. Contact mukuriac1@gmail.com or charlesmacharia9999@gmail.com."
            )
        }
        val allowlistRole = staffDoc.getString("role")?.trim().orEmpty()

        if (allowlistRole == ROLE_REVOKED || allowlistRole !in VALID_ROLES) {
            throw UnauthorizedStaffException(
                identity.primaryIdentifier,
                "Access for '${identity.primaryIdentifier}' has been suspended or revoked."
            )
        }

        val memberRef = membersCol().document(identity.uid)
        val existingMember = runCatching { memberRef.get().await() }.getOrNull()
        if (existingMember != null && existingMember.exists()) {
            val existingMemberRole = existingMember.getString("role").orEmpty()
            if (existingMemberRole == ROLE_REVOKED) {
                throw UnauthorizedStaffException(
                    identity.primaryIdentifier,
                    "Access for '${identity.primaryIdentifier}' is suspended."
                )
            }
            runCatching {
                val updateMap = buildMap<String, Any> {
                    put("email", identity.emailLower)
                    put("displayName", displayName)
                    put("authProvider", identity.authProvider)
                    put("lastSignInAt", FieldValue.serverTimestamp())
                    if (existingMember.getTimestamp("createdAt") == null) {
                        put("createdAt", FieldValue.serverTimestamp())
                    }
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                memberRef.update(updateMap).await()
            }.onFailure { err ->
                Log.w("FirestoreSync", "Non-fatal member profile update note", err)
            }
            return allowlistRole
        }

        runCatching {
            memberRef.set(
                mapOf(
                    "uid" to identity.uid,
                    "email" to identity.emailLower,
                    "displayName" to displayName,
                    "authProvider" to identity.authProvider,
                    "role" to allowlistRole,
                    "lastSignInAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }.onFailure { err ->
            Log.w("FirestoreSync", "Non-fatal member profile creation note", err)
        }
        return allowlistRole
    }

    private suspend fun migrateLegacyUserCollectionsIfNeeded(uid: String) {
        val prefs = prefsProvider()
        val migKey = "legacy_migrated_$uid"
        if (prefs?.getBoolean(migKey, false) == true) return

        val legacyRoot = legacyUserDoc(uid)
        val hasAnyLegacyKeys = try {
            !legacyRoot.collection("keys").limit(1).get().await().isEmpty ||
                !legacyRoot.collection("sportsBookings").limit(1).get().await().isEmpty ||
                !legacyRoot.collection("visitorDays").limit(1).get().await().isEmpty ||
                !legacyRoot.collection("maintenanceRequests").limit(1).get().await().isEmpty
        } catch (_: Exception) {
            false
        }

        if (!hasAnyLegacyKeys) {
            prefs?.edit()?.putBoolean(migKey, true)?.apply()
            return
        }

        val legacyKeys = runCatching {
            legacyRoot.collection("keys").get().await().documents.mapNotNull(::docToKeyEntity)
        }.getOrDefault(emptyList())
        val legacyVisitors = runCatching {
            legacyRoot.collection("visitorDays").get().await().documents.mapNotNull(::docToVisitorEntity)
        }.getOrDefault(emptyList())
        val legacyMaint = runCatching {
            legacyRoot.collection("maintenanceRequests").get().await().documents.mapNotNull(::docToMaintenanceEntity)
        }.getOrDefault(emptyList())
        val legacySports = runCatching {
            legacyRoot.collection("sportsBookings").get().await().documents.mapNotNull(::docToSportsEntity)
        }.getOrDefault(emptyList())
        val legacyReminders = runCatching {
            legacyRoot.collection("reminders").get().await().documents.mapNotNull(::docToReminderEntity)
        }.getOrDefault(emptyList())
        val legacyInspections = runCatching {
            legacyRoot.collection("inspectionReports").get().await().documents.mapNotNull(::docToInspectionEntity)
        }.getOrDefault(emptyList())
        val legacyDispatches = runCatching {
            legacyRoot.collection("reportDispatches").get().await().documents.mapNotNull(::docToDispatchEntity)
        }.getOrDefault(emptyList())

        db.withTransaction {
            legacyKeys.forEach { remote ->
                val local = db.keyRegisterDao().getBySiIncludingDeleted(remote.si)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.keyRegisterDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacyVisitors.forEach { remote ->
                val local = db.visitorDayDao().getByDateIsoIncludingDeleted(remote.dateIso)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.visitorDayDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacyMaint.forEach { remote ->
                val local = db.maintenanceRequestDao().getBySnIncludingDeleted(remote.sn)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.maintenanceRequestDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacySports.forEach { remote ->
                val local = db.sportsBookingDao().getBySnIncludingDeleted(remote.sn)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.sportsBookingDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacyReminders.forEach { remote ->
                val local = db.opsReminderDao().getByIdIncludingDeleted(remote.id)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.opsReminderDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacyInspections.forEach { remote ->
                val local = db.inspectionReportDao().getByIdIncludingDeleted(remote.id)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.inspectionReportDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
            legacyDispatches.forEach { remote ->
                val local = db.reportDispatchDao().getByIdIncludingDeleted(remote.id)
                if (local == null || remote.updatedAtMillis > local.updatedAtMillis) {
                    db.reportDispatchDao().upsertSafe(remote.copy(syncStatus = SyncStatus.PENDING))
                }
            }
        }
        prefs?.edit()?.putBoolean(migKey, true)?.apply()
        Log.d("FirestoreSync", "Migrated legacy user records into shared workspace queue")
    }

    private suspend fun bootstrapWorkspaceCollectionsIfEmpty() {
        if (keysCol().limit(1).get().await().isEmpty) {
            val allKeys = db.keyRegisterDao().getAllIncludingDeletedOnce()
                .filterNot { TestRecordFilter.isDeletedTestKeyRecord(it) }
                .filter { it.si >= 1 }
            bootstrapSafeCollection(
                items = allKeys,
                knownIds = knownKeyIds,
                docIdOf = { it.si.toString() },
                refOf = { keysCol().document(it.si.toString()) },
                mapper = ::keyToCreateMap,
                labelOf = { "Key SI ${it.si}" },
                markSynced = { db.keyRegisterDao().updateSyncState(it.si, SyncStatus.SYNCED, "") },
                markFailed = { k, msg -> db.keyRegisterDao().updateSyncState(k.si, SyncStatus.FAILED, msg) }
            )
        }

        if (spareKeysCol().limit(1).get().await().isEmpty) {
            val allSpares = db.spareKeyDao().getAllIncludingDeletedOnce()
                .filter { normalizeSpareUnitCode(it.unitCode).isNotBlank() }
            bootstrapSafeCollection(
                items = allSpares,
                knownIds = knownSpareKeyIds,
                docIdOf = { normalizeSpareUnitCode(it.unitCode) },
                refOf = { spareKeysCol().document(normalizeSpareUnitCode(it.unitCode)) },
                mapper = ::spareKeyToCreateMap,
                labelOf = { "Spare Keys ${it.unitCode}" },
                markSynced = { db.spareKeyDao().updateSyncState(it.unitCode, SyncStatus.SYNCED, "") },
                markFailed = { s, msg -> db.spareKeyDao().updateSyncState(s.unitCode, SyncStatus.FAILED, msg) }
            )
        }

        if (kahramaaCol().limit(1).get().await().isEmpty) {
            val allKahramaa = db.kahramaaDao().getAllIncludingDeletedOnce()
                .filter { normalizeSpareUnitCode(it.unitCode).isNotBlank() }
            bootstrapSafeCollection(
                items = allKahramaa,
                knownIds = knownKahramaaIds,
                docIdOf = { normalizeSpareUnitCode(it.unitCode) },
                refOf = { kahramaaCol().document(normalizeSpareUnitCode(it.unitCode)) },
                mapper = ::kahramaaToCreateMap,
                labelOf = { "Kahramaa ${it.unitCode}" },
                markSynced = { db.kahramaaDao().updateSyncState(it.unitCode, SyncStatus.SYNCED, "") },
                markFailed = { k, msg -> db.kahramaaDao().updateSyncState(k.unitCode, SyncStatus.FAILED, msg) }
            )
        }

        if (visitorsCol().limit(1).get().await().isEmpty) {
            val allVisitors = db.visitorDayDao().getAllIncludingDeletedOnce()
                .filter { Regex("""^\d{4}-\d{2}-\d{2}$""").matches(it.dateIso) }
            bootstrapSafeCollection(
                items = allVisitors,
                knownIds = knownVisitorIds,
                docIdOf = { it.dateIso },
                refOf = { visitorsCol().document(it.dateIso) },
                mapper = ::visitorToCreateMap,
                labelOf = { "Visitor ${it.dateIso}" },
                markSynced = { db.visitorDayDao().updateSyncState(it.dateIso, SyncStatus.SYNCED, "") },
                markFailed = { v, msg -> db.visitorDayDao().updateSyncState(v.dateIso, SyncStatus.FAILED, msg) }
            )
        }

        if (maintenanceCol().limit(1).get().await().isEmpty) {
            val allMaint = db.maintenanceRequestDao().getAllIncludingDeletedOnce().filter { it.sn >= 1 }
            bootstrapSafeCollection(
                items = allMaint,
                knownIds = knownMaintenanceIds,
                docIdOf = { it.sn.toString() },
                refOf = { maintenanceCol().document(it.sn.toString()) },
                mapper = ::maintenanceToCreateMap,
                labelOf = { "Maintenance SN ${it.sn}" },
                markSynced = { db.maintenanceRequestDao().updateSyncState(it.sn, SyncStatus.SYNCED, "") },
                markFailed = { m, msg -> db.maintenanceRequestDao().updateSyncState(m.sn, SyncStatus.FAILED, msg) }
            )
        }

        if (workOrdersCol().limit(1).get().await().isEmpty) {
            val allWorkOrders = db.workOrderDao().getAllIncludingDeletedOnce().filter { it.sn >= 1 }
            bootstrapSafeCollection(
                items = allWorkOrders,
                knownIds = knownWorkOrderIds,
                docIdOf = { it.sn.toString() },
                refOf = { workOrdersCol().document(it.sn.toString()) },
                mapper = ::workOrderToCreateMap,
                labelOf = { "Work Order SN ${it.sn}" },
                markSynced = { db.workOrderDao().updateSyncState(it.sn, SyncStatus.SYNCED, "") },
                markFailed = { w, msg -> db.workOrderDao().updateSyncState(w.sn, SyncStatus.FAILED, msg) }
            )
        }

        if (sportsCol().limit(1).get().await().isEmpty) {
            val allSports = db.sportsBookingDao().getAllIncludingDeletedOnce()
                .filter { it.sn >= 1 && (it.sport.equals("FOOTBALL", true) || it.sport.equals("PADEL", true)) }
            bootstrapSafeCollection(
                items = allSports,
                knownIds = knownSportsIds,
                docIdOf = { it.sn.toString() },
                refOf = { sportsCol().document(it.sn.toString()) },
                mapper = ::sportsToCreateMap,
                labelOf = { "Sports SN ${it.sn}" },
                markSynced = { db.sportsBookingDao().updateSyncState(it.sn, SyncStatus.SYNCED, "") },
                markFailed = { s, msg -> db.sportsBookingDao().updateSyncState(s.sn, SyncStatus.FAILED, msg) }
            )
        }

        if (remindersCol().limit(1).get().await().isEmpty) {
            val allReminders = db.opsReminderDao().getAllIncludingDeletedOnce().filter { it.id.isNotBlank() }
            bootstrapSafeCollection(
                items = allReminders,
                knownIds = knownReminderIds,
                docIdOf = { it.id },
                refOf = { remindersCol().document(it.id) },
                mapper = ::reminderToCreateMap,
                labelOf = { "Reminder ${it.id}" },
                markSynced = { db.opsReminderDao().updateSyncState(it.id, SyncStatus.SYNCED, "") },
                markFailed = { r, msg -> db.opsReminderDao().updateSyncState(r.id, SyncStatus.FAILED, msg) }
            )
        }
    }

    private suspend fun pullInitialRemoteCollections() = coroutineScope {
        val jobs = listOf(
            async {
                runCatching {
                    val snap = keysCol().get().await()
                    prefetchedCollections.add("keys")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownKeyIds.add(doc.id)
                        docToKeyEntity(doc)
                    }
                    mergeRemoteKeys(entities)
                }
            },
            async {
                runCatching {
                    val snap = spareKeysCol().get().await()
                    prefetchedCollections.add("spareKeys")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownSpareKeyIds.add(doc.id)
                        docToSpareKeyEntity(doc)
                    }
                    mergeRemoteSpareKeys(entities)
                }
            },
            async {
                runCatching {
                    val snap = kahramaaCol().get().await()
                    prefetchedCollections.add("kahramaaAccounts")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownKahramaaIds.add(doc.id)
                        docToKahramaaEntity(doc)
                    }
                    mergeRemoteKahramaa(entities)
                }
            },
            async {
                runCatching {
                    val snap = kahramaaReadingsCol().get().await()
                    prefetchedCollections.add("kahramaaReadings")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownKahramaaReadingIds.add(doc.id)
                        docToKahramaaReadingEntity(doc)
                    }
                    mergeRemoteKahramaaReadings(entities)
                }
            },
            async {
                runCatching {
                    val snap = visitorsCol().get().await()
                    prefetchedCollections.add("visitorDays")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownVisitorIds.add(doc.id)
                        docToVisitorEntity(doc)
                    }
                    mergeRemoteVisitors(entities)
                }
            },
            async {
                runCatching {
                    val snap = maintenanceCol().get().await()
                    prefetchedCollections.add("maintenanceRequests")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownMaintenanceIds.add(doc.id)
                        docToMaintenanceEntity(doc)
                    }
                    mergeRemoteMaintenance(entities)
                }
            },
            async {
                runCatching {
                    val snap = workOrdersCol().get().await()
                    prefetchedCollections.add("workOrders")
                    clearRejectedSyncErrorPrefix("workOrders sync rejected:")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownWorkOrderIds.add(doc.id)
                        docToWorkOrderEntity(doc)
                    }
                    mergeRemoteWorkOrders(entities)
                }
            },
            async {
                runCatching {
                    val snap = sportsCol().get().await()
                    prefetchedCollections.add("sportsBookings")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownSportsIds.add(doc.id)
                        docToSportsEntity(doc)
                    }
                    mergeRemoteSports(entities)
                }
            },
            async {
                runCatching {
                    val snap = remindersCol().get().await()
                    prefetchedCollections.add("reminders")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownReminderIds.add(doc.id)
                        docToReminderEntity(doc)
                    }
                    mergeRemoteReminders(entities)
                }
            },
            async {
                runCatching {
                    val snap = inspectionsCol().get().await()
                    prefetchedCollections.add("inspectionReports")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownInspectionIds.add(doc.id)
                        docToInspectionEntity(doc)
                    }
                    mergeRemoteInspections(entities)
                }
            },
            async {
                runCatching {
                    val snap = dispatchesCol().get().await()
                    prefetchedCollections.add("reportDispatches")
                    val entities = snap.documents.mapNotNull { doc ->
                        knownDispatchIds.add(doc.id)
                        docToDispatchEntity(doc)
                    }
                    mergeRemoteDispatches(entities)
                }
            }
        )
        jobs.awaitAll()
        Unit
    }

    private suspend fun <T> bootstrapSafeCollection(
        items: List<T>,
        knownIds: MutableSet<String>,
        docIdOf: (T) -> String,
        refOf: (T) -> DocumentReference,
        mapper: (T) -> Map<String, Any>,
        labelOf: (T) -> String,
        markSynced: suspend (T) -> Unit,
        markFailed: suspend (T, String) -> Unit
    ) {
        if (items.isEmpty()) return
        val validEntries = mutableListOf<Triple<T, DocumentReference, Map<String, Any>>>()
        for (item in items) {
            val mapped = runCatching { refOf(item) to mapper(item) }
            mapped.fold(
                onSuccess = { (ref, data) -> validEntries.add(Triple(item, ref, data)) },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Validation rejected"
                    markFailed(item, msg)
                    recordRejectedSyncError("${labelOf(item)} rejected: $msg")
                }
            )
        }
        for (chunk in validEntries.chunked(400)) {
            try {
                val batch = firestore.batch()
                chunk.forEach { (_, ref, data) -> batch.set(ref, data) }
                batch.commit().await()
                db.withTransaction {
                    chunk.forEach { (item, _, _) ->
                        knownIds.add(docIdOf(item))
                        markSynced(item)
                    }
                }
                chunk.forEach { (item, _, _) ->
                    clearRejectedSyncErrorPrefix("${labelOf(item)} rejected:")
                }
            } catch (chunkErr: CancellationException) {
                throw chunkErr
            } catch (_: Exception) {
                for ((item, ref, data) in chunk) {
                    try {
                        ref.set(data).await()
                        knownIds.add(docIdOf(item))
                        markSynced(item)
                        clearRejectedSyncErrorPrefix("${labelOf(item)} rejected:")
                    } catch (singleErr: CancellationException) {
                        throw singleErr
                    } catch (singleErr: Exception) {
                        if (FirestoreSyncWorker.isPermanentRejection(singleErr)) {
                            val msg = singleErr.localizedMessage ?: singleErr.javaClass.simpleName
                            markFailed(item, msg)
                            recordRejectedSyncError("${labelOf(item)} rejected: $msg")
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // LWW Merge Helpers (Never ignore empty snapshots; newest updatedAtMillis wins)
    // -------------------------------------------------------------------------
    suspend fun mergeRemoteKeys(remoteKeys: List<KeyRegisterEntity>): Boolean {
        if (remoteKeys.isEmpty()) return false
        val localBySi = db.keyRegisterDao().getAllIncludingDeletedOnce().associateBy { it.si }
        val toApply = remoteKeys.filter { remote ->
            shouldApplyRemote(localBySi[remote.si]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return false
        db.withTransaction {
            toApply.forEach { remote ->
                val local = localBySi[remote.si]
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (local == null) db.keyRegisterDao().insert(clean) else db.keyRegisterDao().update(clean)
            }
        }
        return true
    }

    suspend fun mergeRemoteSpareKeys(remoteSpares: List<SpareKeyInventoryEntity>) {
        if (remoteSpares.isEmpty()) return
        val localByUnit = db.spareKeyDao().getAllIncludingDeletedOnce().associateBy { it.unitCode }
        val toApply = remoteSpares.mapNotNull { remote ->
            val cleanUnit = normalizeSpareUnitCode(remote.unitCode)
            if (cleanUnit.isBlank()) return@mapNotNull null
            val local = localByUnit[cleanUnit]
            if (shouldApplyRemote(local?.updatedAtMillis, remote.updatedAtMillis)) {
                (local != null) to remote.copy(unitCode = cleanUnit, syncStatus = SyncStatus.SYNCED, syncError = "")
            } else null
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { (exists, entity) ->
                if (exists) db.spareKeyDao().update(entity) else db.spareKeyDao().insert(entity)
            }
        }
    }

    suspend fun mergeRemoteKahramaa(remoteItems: List<KahramaaAccountEntity>) {
        if (remoteItems.isEmpty()) return
        val localByUnit = db.kahramaaDao().getAllIncludingDeletedOnce().associateBy { it.unitCode }
        val toApply = remoteItems.mapNotNull { remote ->
            val cleanUnit = normalizeSpareUnitCode(remote.unitCode)
            if (cleanUnit.isBlank()) return@mapNotNull null
            val local = localByUnit[cleanUnit]
            if (shouldApplyRemote(local?.updatedAtMillis, remote.updatedAtMillis)) {
                (local != null) to remote.copy(unitCode = cleanUnit, syncStatus = SyncStatus.SYNCED, syncError = "")
            } else null
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { (exists, entity) ->
                if (exists) db.kahramaaDao().update(entity) else db.kahramaaDao().insert(entity)
            }
        }
    }

    suspend fun mergeRemoteKahramaaReadings(remoteReadings: List<KahramaaReadingEntity>) {
        if (remoteReadings.isEmpty()) return
        val localById = db.kahramaaReadingDao().getAllIncludingDeletedOnce().associateBy { it.id }
        val toApply = remoteReadings.filter { remote ->
            shouldApplyRemote(localById[remote.id]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localById[remote.id] == null) db.kahramaaReadingDao().insert(clean) else db.kahramaaReadingDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteVisitors(remoteDays: List<VisitorDayEntity>) {
        if (remoteDays.isEmpty()) return
        val localByDate = db.visitorDayDao().getAllIncludingDeletedOnce().associateBy { it.dateIso }
        val toApply = remoteDays.filter { remote ->
            shouldApplyRemote(localByDate[remote.dateIso]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localByDate[remote.dateIso] == null) db.visitorDayDao().insert(clean) else db.visitorDayDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteMaintenance(remoteItems: List<MaintenanceRequestEntity>) {
        if (remoteItems.isEmpty()) return
        val localBySn = db.maintenanceRequestDao().getAllIncludingDeletedOnce().associateBy { it.sn }
        val toApply = remoteItems.filter { remote ->
            shouldApplyRemote(localBySn[remote.sn]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localBySn[remote.sn] == null) db.maintenanceRequestDao().insert(clean) else db.maintenanceRequestDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteWorkOrders(remoteItems: List<WorkOrderEntity>) {
        if (remoteItems.isEmpty()) return
        val localBySn = db.workOrderDao().getAllIncludingDeletedOnce().associateBy { it.sn }
        val toApply = remoteItems.filter { remote ->
            shouldApplyRemote(localBySn[remote.sn]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localBySn[remote.sn] == null) db.workOrderDao().insert(clean) else db.workOrderDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteSports(remoteBookings: List<SportsBookingEntity>) {
        if (remoteBookings.isEmpty()) return
        val localBySn = db.sportsBookingDao().getAllIncludingDeletedOnce().associateBy { it.sn }
        val toApply = remoteBookings.filter { remote ->
            shouldApplyRemote(localBySn[remote.sn]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localBySn[remote.sn] == null) db.sportsBookingDao().insert(clean) else db.sportsBookingDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteReminders(remoteReminders: List<OpsReminderEntity>) {
        if (remoteReminders.isEmpty()) return
        val localById = db.opsReminderDao().getAllIncludingDeletedOnce().associateBy { it.id }
        val toApply = remoteReminders.filter { remote ->
            shouldApplyRemote(localById[remote.id]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localById[remote.id] == null) db.opsReminderDao().insert(clean) else db.opsReminderDao().update(clean)
            }
        }
        onRemindersSynced(db.opsReminderDao().getAllOnce())
    }

    suspend fun mergeRemoteInspections(remoteReports: List<InspectionReportEntity>) {
        if (remoteReports.isEmpty()) return
        val localById = db.inspectionReportDao().getAllIncludingDeletedOnce().associateBy { it.id }
        val toApply = remoteReports.filter { remote ->
            shouldApplyRemote(localById[remote.id]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localById[remote.id] == null) db.inspectionReportDao().insert(clean) else db.inspectionReportDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteDispatches(remoteDispatches: List<ReportDispatchEntity>) {
        if (remoteDispatches.isEmpty()) return
        val localById = db.reportDispatchDao().getAllIncludingDeletedOnce().associateBy { it.id }
        val toApply = remoteDispatches.filter { remote ->
            shouldApplyRemote(localById[remote.id]?.updatedAtMillis, remote.updatedAtMillis)
        }
        if (toApply.isEmpty()) return
        db.withTransaction {
            toApply.forEach { remote ->
                val clean = remote.copy(syncStatus = SyncStatus.SYNCED, syncError = "")
                if (localById[remote.id] == null) db.reportDispatchDao().insert(clean) else db.reportDispatchDao().update(clean)
            }
        }
    }

    suspend fun mergeRemoteAuditLogs(remoteLogs: List<AuditLogEntity>) {
        if (remoteLogs.isEmpty()) return
        val existingIds = db.auditLogDao().getAllOnce().map { it.id }.toHashSet()
        val toInsert = remoteLogs.filter { it.id !in existingIds }
        if (toInsert.isEmpty()) return
        db.withTransaction {
            toInsert.forEach { remote ->
                db.auditLogDao().insert(remote.copy(syncStatus = SyncStatus.SYNCED, syncError = ""))
            }
        }
    }

    private fun attachRealtimeListeners(identity: VerifiedStaffIdentity) {
        val uid = identity.uid
        val keysReg = keysCol()
            .orderBy("si", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/keys", auth)
                    _syncState.value = CloudSyncState.Error(err.localizedMessage ?: "Key sync error")
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("keys")
                val entities = snap.documents.mapNotNull { doc ->
                    knownKeyIds.add(doc.id)
                    docToKeyEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    val applied = mergeRemoteKeys(entities)
                    if (activeUid == uid && auth.currentUser?.uid == uid &&
                        (_syncState.value !is CloudSyncState.Synced || applied)
                    ) {
                        _syncState.value = CloudSyncState.Synced(uid, OpsDateTime.nowMillis())
                    }
                }
            }

        val spareKeysReg = spareKeysCol()
            .orderBy("unitCode", Query.Direction.ASCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/spareKeys", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("spareKeys")
                val entities = snap.documents.mapNotNull { doc ->
                    knownSpareKeyIds.add(doc.id)
                    docToSpareKeyEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteSpareKeys(entities)
                }
            }

        val kahramaaReg = kahramaaCol()
            .orderBy("unitCode", Query.Direction.ASCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/kahramaaAccounts", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("kahramaaAccounts")
                val entities = snap.documents.mapNotNull { doc ->
                    knownKahramaaIds.add(doc.id)
                    docToKahramaaEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteKahramaa(entities)
                }
            }

        val kahramaaReadingsReg = kahramaaReadingsCol()
            .orderBy("createdAtMillis", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/kahramaaReadings", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("kahramaaReadings")
                val entities = snap.documents.mapNotNull { doc ->
                    knownKahramaaReadingIds.add(doc.id)
                    docToKahramaaReadingEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteKahramaaReadings(entities)
                }
            }

        val visitorsReg = visitorsCol()
            .orderBy("dateIso", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/visitorDays", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("visitorDays")
                val entities = snap.documents.mapNotNull { doc ->
                    knownVisitorIds.add(doc.id)
                    docToVisitorEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteVisitors(entities)
                }
            }

        val maintReg = maintenanceCol()
            .orderBy("sn", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/maintenanceRequests", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("maintenanceRequests")
                val entities = snap.documents.mapNotNull { doc ->
                    knownMaintenanceIds.add(doc.id)
                    docToMaintenanceEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteMaintenance(entities)
                }
            }

        val workOrdersReg = workOrdersCol()
            .orderBy("sn", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/workOrders", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("workOrders")
                clearRejectedSyncErrorPrefix("workOrders sync rejected:")
                val entities = snap.documents.mapNotNull { doc ->
                    knownWorkOrderIds.add(doc.id)
                    docToWorkOrderEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteWorkOrders(entities)
                }
            }

        val sportsReg = sportsCol()
            .orderBy("sn", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/sportsBookings", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("sportsBookings")
                val entities = snap.documents.mapNotNull { doc ->
                    knownSportsIds.add(doc.id)
                    docToSportsEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteSports(entities)
                }
            }

        val remReg = remindersCol()
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/reminders", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("reminders")
                val entities = snap.documents.mapNotNull { doc ->
                    knownReminderIds.add(doc.id)
                    docToReminderEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteReminders(entities)
                }
            }

        val inspectionsReg = inspectionsCol()
            .orderBy("createdAtMillis", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/inspectionReports", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("inspectionReports")
                val entities = snap.documents.mapNotNull { doc ->
                    knownInspectionIds.add(doc.id)
                    docToInspectionEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteInspections(entities)
                }
            }

        val dispatchesReg = dispatchesCol()
            .orderBy("sentAtMillis", Query.Direction.DESCENDING)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/reportDispatches", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                prefetchedCollections.add("reportDispatches")
                val entities = snap.documents.mapNotNull { doc ->
                    knownDispatchIds.add(doc.id)
                    docToDispatchEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteDispatches(entities)
                }
            }

        val auditReg = auditLogCol()
            .orderBy("timestampMillis", Query.Direction.DESCENDING)
            .limit(300)
            .addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null) {
                    logFirestoreError(err, OperationType.LIST, "workspaces/$workspaceId/auditLog", auth)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val entities = snap.documents.mapNotNull { doc ->
                    knownAuditIds.add(doc.id)
                    docToAuditEntity(doc)
                }
                scope.launch {
                    if (activeUid != uid || auth.currentUser?.uid != uid) return@launch
                    mergeRemoteAuditLogs(entities)
                }
            }

        val digestConfigReg = digestConfigDoc().addSnapshotListener(snapshotExecutor) { snap, err ->
            if (err != null || snap == null) return@addSnapshotListener
            if (!snap.exists()) {
                _digestConfig.value = null
            } else {
                _digestConfig.value = docToDigestConfig(snap)
            }
        }

        listeners.addAll(
            listOf(
                keysReg, spareKeysReg, kahramaaReg, kahramaaReadingsReg, visitorsReg, maintReg, workOrdersReg, sportsReg, remReg, inspectionsReg, dispatchesReg, auditReg,
                digestConfigReg
            )
        )

        if (!identity.isOwner) {
            _driveMasterConfig.value = null
        }

        if (identity.isOwner) {
            val driveMasterReg = driveSyncDoc().addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                if (!snap.exists()) {
                    _driveMasterConfig.value = null
                } else {
                    _driveMasterConfig.value = docToDriveMasterConfig(snap)
                }
            }
            val staffReg = allowedStaffCol().addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                _allowedStaffList.value = snap.documents.mapNotNull { doc ->
                    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return@mapNotNull null
                    val email = (data["email"] as? String).orEmpty().ifBlank { doc.id }
                    AllowedStaffRecord(
                        email = email,
                        role = (data["role"] as? String).orEmpty().ifBlank { ROLE_OPERATOR },
                        note = (data["note"] as? String).orEmpty(),
                        addedBy = (data["addedBy"] as? String).orEmpty(),
                        updatedAtMillis = (data["updatedAt"] as? com.google.firebase.Timestamp)?.toDate()?.time ?: 0L
                    )
                }.sortedWith(
                    compareByDescending<AllowedStaffRecord> { OpsAuthPolicy.isOwnerAdminEmail(it.email) }
                        .thenBy { it.email }
                )
            }
            val membersReg = membersCol().addSnapshotListener(snapshotExecutor) { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                _workspaceMembersList.value = snap.documents.mapNotNull { doc ->
                    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return@mapNotNull null
                    WorkspaceMemberRecord(
                        uid = (data["uid"] as? String).orEmpty().ifBlank { doc.id },
                        email = (data["email"] as? String).orEmpty(),
                        displayName = (data["displayName"] as? String).orEmpty(),
                        authProvider = (data["authProvider"] as? String).orEmpty(),
                        role = (data["role"] as? String).orEmpty().ifBlank { ROLE_OPERATOR },
                        lastSignInAtMillis = (data["lastSignInAt"] as? com.google.firebase.Timestamp)?.toDate()?.time ?: 0L
                    )
                }.sortedByDescending { it.lastSignInAtMillis }
            }
            listeners.addAll(listOf(driveMasterReg, staffReg, membersReg))
        } else {
            val watchRef = allowedStaffCol().document(identity.emailLower)
            val selfWatchReg = watchRef.addSnapshotListener(snapshotExecutor) { snap, _ ->
                if (snap == null || snap.metadata.isFromCache) return@addSnapshotListener
                val role = snap.getString("role").orEmpty()
                if (!snap.exists() || role == ROLE_REVOKED || role !in VALID_ROLES) {
                    clearCachedAccessForUid(uid)
                    _accessStatus.value = WorkspaceAccessStatus.AccessDenied(
                        identifier = identity.primaryIdentifier,
                        reason = "Access for ${identity.primaryIdentifier} was revoked by an owner administrator."
                    )
                    detachListenersInternal()
                } else {
                    _workspaceRole.value = role
                    cacheRoleForUid(uid, role)
                    _accessStatus.value = WorkspaceAccessStatus.Authorized(
                        identifier = identity.primaryIdentifier,
                        role = role,
                        isOwner = false,
                        authProvider = identity.authProvider
                    )
                }
            }
            listeners.add(selfWatchReg)
        }
    }

    // -------------------------------------------------------------------------
    // Two-Owner Exclusive Access Management (mukuriac1@gmail.com & charlesmacharia9999@gmail.com)
    // -------------------------------------------------------------------------
    private fun requireOwnerIdentity(): VerifiedStaffIdentity {
        val identity = requireVerifiedIdentity()
        if (!identity.isOwner) {
            throw SecurityException(
                "Only mukuriac1@gmail.com or charlesmacharia9999@gmail.com can modify authorized users."
            )
        }
        return identity
    }

    suspend fun upsertAllowedStaff(
        rawEmail: String,
        role: String,
        note: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val sanitized = GoogleWorkspaceService.sanitizeEmailAddress(rawEmail)
                ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid Gmail/email address."))
            val emailLower = OpsAuthPolicy.normalizeEmail(sanitized)
            val cleanRole = role.trim().lowercase().takeIf { it in VALID_ROLES || it == ROLE_REVOKED }
                ?: return@withContext Result.failure(IllegalArgumentException("Unsupported role '$role'."))
            if (OpsAuthPolicy.isOwnerAdminEmail(emailLower) && cleanRole != ROLE_ADMIN) {
                return@withContext Result.failure(IllegalArgumentException("Primary owner accounts must remain admin."))
            }
            val cleanNote = requireMaxLen("note", note, 120)
            val docRef = allowedStaffCol().document(emailLower)
            val existingSnap = docRef.get().await()
            val actionName: String
            if (existingSnap.exists()) {
                actionName = if (cleanRole == ROLE_REVOKED) "REVOKE_STAFF" else "UPDATE_STAFF"
                docRef.update(
                    mapOf(
                        "role" to cleanRole,
                        "note" to cleanNote,
                        "addedBy" to owner.emailLower,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                actionName = "ALLOW_STAFF"
                docRef.set(
                    mapOf(
                        "email" to emailLower,
                        "role" to cleanRole,
                        "note" to cleanNote,
                        "addedBy" to owner.emailLower,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            // Keep matching member profile role synchronized
            val matchingMembers = runCatching {
                membersCol().whereEqualTo("email", emailLower).get().await().documents
            }.getOrDefault(emptyList())
            matchingMembers.forEach { m ->
                m.reference.update(
                    mapOf(
                        "role" to cleanRole,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            recordAccessAudit(owner, emailLower, actionName, "$actionName $emailLower -> $cleanRole")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun removeAllowedStaff(rawEmail: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val emailLower = OpsAuthPolicy.normalizeEmail(rawEmail)
            if (emailLower.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Email cannot be blank."))
            }
            if (OpsAuthPolicy.isOwnerAdminEmail(emailLower)) {
                return@withContext Result.failure(IllegalArgumentException("Primary owner accounts cannot be removed."))
            }
            allowedStaffCol().document(emailLower).delete().await()
            val matchingMembers = runCatching {
                membersCol().whereEqualTo("email", emailLower).get().await().documents
            }.getOrDefault(emptyList())
            matchingMembers.forEach { m ->
                m.reference.delete().await()
            }
            recordAccessAudit(owner, emailLower, "REMOVE_STAFF", "Removed $emailLower from workspace access")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateMemberRoleOrRevoke(targetUid: String, newRole: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val cleanRole = newRole.trim().lowercase().takeIf { it in VALID_ROLES || it == ROLE_REVOKED }
                ?: return@withContext Result.failure(IllegalArgumentException("Unsupported role '$newRole'."))
            val memberSnap = membersCol().document(targetUid).get().await()
            if (!memberSnap.exists()) {
                return@withContext Result.failure(IllegalArgumentException("Member profile not found."))
            }
            val memberEmail = OpsAuthPolicy.normalizeEmail(memberSnap.getString("email"))
            if (OpsAuthPolicy.isOwnerAdminEmail(memberEmail) && cleanRole != ROLE_ADMIN) {
                return@withContext Result.failure(IllegalArgumentException("Primary owner accounts cannot be suspended or downgraded."))
            }
            memberSnap.reference.update(
                mapOf(
                    "role" to cleanRole,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (memberEmail.isNotBlank()) {
                val staffRef = allowedStaffCol().document(memberEmail)
                if (staffRef.get().await().exists()) {
                    staffRef.update(
                        mapOf("role" to cleanRole, "addedBy" to owner.emailLower, "updatedAt" to FieldValue.serverTimestamp())
                    ).await()
                }
            }
            val targetId = memberEmail.ifBlank { targetUid }
            recordAccessAudit(owner, targetId, "MEMBER_ROLE", "Set member $targetId role to $cleanRole")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun recordAccessAudit(
        owner: VerifiedStaffIdentity,
        entityKey: String,
        action: String,
        summary: String
    ) {
        val now = OpsDateTime.nowMillis()
        val id = "audit_access_${now}_${entityKey.hashCode()}"
        val entry = AuditLogEntity(
            id = id.take(100),
            entityType = "ACCESS",
            entityKey = entityKey.trim().take(120),
            action = action.trim().take(40),
            actorUid = owner.uid,
            actorLabel = owner.emailLower.trim().take(160),
            timestampMillis = now,
            oldValueJson = "",
            newValueJson = summary.trim().take(4000),
            summary = summary.trim().take(500),
            syncStatus = SyncStatus.SYNCED
        )
        runCatching { db.auditLogDao().insert(entry) }
        runCatching { auditLogCol().document(entry.id).set(auditToCreateMap(entry, owner.uid)).await() }
    }

    // -------------------------------------------------------------------------
    // Fast Auto-Sync & Chunked Batch Sync
    // -------------------------------------------------------------------------
    fun requestAutoSync() {
        autoSyncDebounceJob?.cancel()
        autoSyncDebounceJob = scope.launch {
            delay(350L)
            syncPendingRecordsBatch(includeFailed = false)
        }
    }

    private data class PendingBatchOp(
        val label: String,
        val ref: DocumentReference,
        val knownIds: MutableSet<String>,
        val docId: String,
        val isCreate: Boolean,
        val payload: Map<String, Any>,
        val repairPayloadBuilder: ((DocumentSnapshot?) -> Map<String, Any>)? = null,
        val isAuditLog: Boolean = false,
        val markSynced: suspend () -> Unit,
        val markFailed: suspend (String) -> Unit
    )

    private fun buildCanonicalRepairMap(
        existingSnap: DocumentSnapshot?,
        createMap: Map<String, Any>,
        isOwner: Boolean
    ): Map<String, Any> = buildMap {
        putAll(createMap)
        if (existingSnap != null && existingSnap.exists()) {
            val existingCreatedAt = existingSnap.getTimestamp("createdAt")
            if (existingCreatedAt != null) {
                put("createdAt", existingCreatedAt)
            }
            val existingCreatedAtMillis = existingSnap.getLong("createdAtMillis")
            if (existingCreatedAtMillis != null && existingCreatedAtMillis >= 0L) {
                put("createdAtMillis", existingCreatedAtMillis)
            }
            if (!isOwner) {
                val existingDeleted = existingSnap.getBoolean("isDeleted") ?: false
                put("isDeleted", existingDeleted)
                val existingDeletedBy = existingSnap.getString("deletedBy").orEmpty()
                put("deletedBy", existingDeletedBy)
                val existingDeletedAt = existingSnap.getLong("deletedAtMillis")
                if (existingDeletedAt != null && existingDeletedAt >= 0L) {
                    put("deletedAtMillis", existingDeletedAt)
                } else {
                    remove("deletedAtMillis")
                }
            }
        }
    }

    private suspend fun ensureCollectionIdsKnown(
        colName: String,
        col: com.google.firebase.firestore.CollectionReference,
        knownIds: MutableSet<String>
    ): Boolean {
        if (prefetchedCollections.contains(colName)) {
            clearRejectedSyncErrorPrefix("$colName sync rejected:")
            return true
        }
        return try {
            val snap = col.get().await()
            snap.documents.forEach { knownIds.add(it.id) }
            prefetchedCollections.add(colName)
            clearRejectedSyncErrorPrefix("$colName sync rejected:")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            logFirestoreError(e, OperationType.LIST, "workspaces/$workspaceId/$colName", auth)
            if (FirestoreSyncWorker.isPermanentRejection(e)) {
                recordRejectedSyncError("$colName sync rejected: ${e.localizedMessage ?: e.code.name}")
            }
            false
        }
    }

    suspend fun syncPendingRecordsBatch(includeFailed: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        syncBatchMutex.withLock {
            val identity = runCatching { requireVerifiedIdentity() }.getOrElse {
                return@withContext Result.failure(it)
            }
            val currentRole = _workspaceRole.value
            if (currentRole == ROLE_VIEWER || currentRole == ROLE_REVOKED) {
                return@withContext Result.success(Unit)
            }

            try {
                fun keepRow(status: String): Boolean =
                    if (includeFailed) status != SyncStatus.SYNCED else status == SyncStatus.PENDING

                val pendingKeys = db.keyRegisterDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingSpareKeys = db.spareKeyDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingKahramaa = db.kahramaaDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingKahramaaReadings = db.kahramaaReadingDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingVisitors = db.visitorDayDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingMaint = db.maintenanceRequestDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingWorkOrders = db.workOrderDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingSports = db.sportsBookingDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingReminders = db.opsReminderDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingInspections = db.inspectionReportDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingDispatches = db.reportDispatchDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }
                val pendingAudits = db.auditLogDao().getPendingSyncOnce().filter { keepRow(it.syncStatus) }

                if (pendingKeys.isEmpty() && pendingSpareKeys.isEmpty() && pendingKahramaa.isEmpty() && pendingKahramaaReadings.isEmpty() &&
                    pendingVisitors.isEmpty() && pendingMaint.isEmpty() && pendingWorkOrders.isEmpty() && pendingSports.isEmpty() && pendingReminders.isEmpty() &&
                    pendingInspections.isEmpty() && pendingDispatches.isEmpty() && pendingAudits.isEmpty()
                ) {
                    return@withContext Result.success(Unit)
                }

                val keysReady = pendingKeys.isEmpty() || ensureCollectionIdsKnown("keys", keysCol(), knownKeyIds)
                val spareReady = pendingSpareKeys.isEmpty() || ensureCollectionIdsKnown("spareKeys", spareKeysCol(), knownSpareKeyIds)
                val kahramaaReady = pendingKahramaa.isEmpty() || ensureCollectionIdsKnown("kahramaaAccounts", kahramaaCol(), knownKahramaaIds)
                val kahramaaReadingsReady = pendingKahramaaReadings.isEmpty() || ensureCollectionIdsKnown("kahramaaReadings", kahramaaReadingsCol(), knownKahramaaReadingIds)
                val visitorsReady = pendingVisitors.isEmpty() || ensureCollectionIdsKnown("visitorDays", visitorsCol(), knownVisitorIds)
                val maintReady = pendingMaint.isEmpty() || ensureCollectionIdsKnown("maintenanceRequests", maintenanceCol(), knownMaintenanceIds)
                val workOrdersReady = pendingWorkOrders.isEmpty() || ensureCollectionIdsKnown("workOrders", workOrdersCol(), knownWorkOrderIds)
                val sportsReady = pendingSports.isEmpty() || ensureCollectionIdsKnown("sportsBookings", sportsCol(), knownSportsIds)
                val remindersReady = pendingReminders.isEmpty() || ensureCollectionIdsKnown("reminders", remindersCol(), knownReminderIds)
                val inspectionsReady = pendingInspections.isEmpty() || ensureCollectionIdsKnown("inspectionReports", inspectionsCol(), knownInspectionIds)
                val dispatchesReady = pendingDispatches.isEmpty() || ensureCollectionIdsKnown("reportDispatches", dispatchesCol(), knownDispatchIds)

                val ops = mutableListOf<PendingBatchOp>()

                if (keysReady) for (entry in pendingKeys) {
                    if (entry.si < 1 || TestRecordFilter.isDeletedTestKeyRecord(entry)) {
                        db.keyRegisterDao().updateSyncState(entry.si, SyncStatus.SYNCED, "")
                        continue
                    }
                    val docId = entry.si.toString()
                    val isCreate = !knownKeyIds.contains(docId)
                    val payloadRes = runCatching {
                        if (isCreate) keyToCreateMap(entry) else keyToUpdateMap(entry)
                    }
                    payloadRes.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Key SI ${entry.si}",
                                    ref = keysCol().document(docId),
                                    knownIds = knownKeyIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, keyToCreateMap(entry), isOwnerNow)
                                    },
                                    markSynced = { db.keyRegisterDao().updateSyncState(entry.si, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.keyRegisterDao().updateSyncState(entry.si, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.keyRegisterDao().updateSyncState(entry.si, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Key SI ${entry.si} rejected: $msg")
                        }
                    )
                }

                if (spareReady) for (spare in pendingSpareKeys) {
                    val docId = normalizeSpareUnitCode(spare.unitCode)
                    if (docId.isBlank()) {
                        db.spareKeyDao().updateSyncState(spare.unitCode, SyncStatus.FAILED, "Blank unitCode")
                        continue
                    }
                    val isCreate = !knownSpareKeyIds.contains(docId)
                    runCatching {
                        if (isCreate) spareKeyToCreateMap(spare) else spareKeyToUpdateMap(spare)
                    }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Spare Keys $docId",
                                    ref = spareKeysCol().document(docId),
                                    knownIds = knownSpareKeyIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, spareKeyToCreateMap(spare), isOwnerNow)
                                    },
                                    markSynced = { db.spareKeyDao().updateSyncState(spare.unitCode, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.spareKeyDao().updateSyncState(spare.unitCode, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.spareKeyDao().updateSyncState(spare.unitCode, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Spare Keys $docId rejected: $msg")
                        }
                    )
                }

                if (kahramaaReady) for (km in pendingKahramaa) {
                    val docId = normalizeSpareUnitCode(km.unitCode)
                    if (docId.isBlank()) {
                        db.kahramaaDao().updateSyncState(km.unitCode, SyncStatus.FAILED, "Blank unitCode")
                        continue
                    }
                    val isCreate = !knownKahramaaIds.contains(docId)
                    runCatching {
                        if (isCreate) kahramaaToCreateMap(km) else kahramaaToUpdateMap(km)
                    }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Kahramaa $docId",
                                    ref = kahramaaCol().document(docId),
                                    knownIds = knownKahramaaIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, kahramaaToCreateMap(km), isOwnerNow)
                                    },
                                    markSynced = { db.kahramaaDao().updateSyncState(km.unitCode, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.kahramaaDao().updateSyncState(km.unitCode, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.kahramaaDao().updateSyncState(km.unitCode, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Kahramaa $docId rejected: $msg")
                        }
                    )
                }

                if (kahramaaReadingsReady) for (reading in pendingKahramaaReadings) {
                    if (reading.id.isBlank()) continue
                    val docId = reading.id
                    val isCreate = !knownKahramaaReadingIds.contains(docId)
                    runCatching {
                        if (isCreate) kahramaaReadingToCreateMap(reading) else kahramaaReadingToUpdateMap(reading)
                    }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Kahramaa Reading ${reading.unitCode}",
                                    ref = kahramaaReadingsCol().document(docId),
                                    knownIds = knownKahramaaReadingIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, kahramaaReadingToCreateMap(reading), isOwnerNow)
                                    },
                                    markSynced = { db.kahramaaReadingDao().updateSyncState(reading.id, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.kahramaaReadingDao().updateSyncState(reading.id, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.kahramaaReadingDao().updateSyncState(reading.id, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Kahramaa Reading ${reading.unitCode} rejected: $msg")
                        }
                    )
                }

                if (visitorsReady) for (day in pendingVisitors) {
                    if (day.dateIso.isBlank()) {
                        db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.FAILED, "Blank dateIso")
                        continue
                    }
                    if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(day.dateIso.trim())) {
                        // Keep unreviewed / non-ISO visitor date rows queued locally until fixed
                        if (day.syncStatus != SyncStatus.PENDING || day.syncError.isNotEmpty()) {
                            db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.PENDING, "")
                        }
                        continue
                    }
                    val docId = day.dateIso.trim()
                    val isCreate = !knownVisitorIds.contains(docId)
                    runCatching { if (isCreate) visitorToCreateMap(day) else visitorToUpdateMap(day) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Visitor ${day.dateIso}",
                                    ref = visitorsCol().document(docId),
                                    knownIds = knownVisitorIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, visitorToCreateMap(day), isOwnerNow)
                                    },
                                    markSynced = { db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.visitorDayDao().updateSyncState(day.dateIso, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Visitor ${day.dateIso} rejected: $msg")
                        }
                    )
                }

                if (maintReady) for (req in pendingMaint) {
                    if (req.sn < 1) {
                        db.maintenanceRequestDao().updateSyncState(req.sn, SyncStatus.FAILED, "Invalid SN")
                        continue
                    }
                    val docId = req.sn.toString()
                    val isCreate = !knownMaintenanceIds.contains(docId)
                    runCatching { if (isCreate) maintenanceToCreateMap(req) else maintenanceToUpdateMap(req) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Maintenance SN ${req.sn}",
                                    ref = maintenanceCol().document(docId),
                                    knownIds = knownMaintenanceIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, maintenanceToCreateMap(req), isOwnerNow)
                                    },
                                    markSynced = { db.maintenanceRequestDao().updateSyncState(req.sn, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.maintenanceRequestDao().updateSyncState(req.sn, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.maintenanceRequestDao().updateSyncState(req.sn, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Maintenance SN ${req.sn} rejected: $msg")
                        }
                    )
                }

                if (workOrdersReady) for (wo in pendingWorkOrders) {
                    if (wo.sn < 1) {
                        db.workOrderDao().updateSyncState(wo.sn, SyncStatus.FAILED, "Invalid SN")
                        continue
                    }
                    val docId = wo.sn.toString()
                    val isCreate = !knownWorkOrderIds.contains(docId)
                    runCatching { if (isCreate) workOrderToCreateMap(wo) else workOrderToUpdateMap(wo) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Work Order SN ${wo.sn}",
                                    ref = workOrdersCol().document(docId),
                                    knownIds = knownWorkOrderIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, workOrderToCreateMap(wo), isOwnerNow)
                                    },
                                    markSynced = { db.workOrderDao().updateSyncState(wo.sn, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.workOrderDao().updateSyncState(wo.sn, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.workOrderDao().updateSyncState(wo.sn, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Work Order SN ${wo.sn} rejected: $msg")
                        }
                    )
                }

                if (sportsReady) for (booking in pendingSports) {
                    if (booking.sn < 1) {
                        db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.FAILED, "Invalid SN")
                        continue
                    }
                    if (booking.sport.isBlank()) {
                        // Keep unreviewed sports rows queued locally until operator assigns FOOTBALL or PADEL
                        if (booking.syncStatus != SyncStatus.PENDING || booking.syncError.isNotEmpty()) {
                            db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.PENDING, "")
                        }
                        continue
                    }
                    val docId = booking.sn.toString()
                    val isCreate = !knownSportsIds.contains(docId)
                    runCatching { if (isCreate) sportsToCreateMap(booking) else sportsToUpdateMap(booking) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Sports SN ${booking.sn}",
                                    ref = sportsCol().document(docId),
                                    knownIds = knownSportsIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, sportsToCreateMap(booking), isOwnerNow)
                                    },
                                    markSynced = { db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.sportsBookingDao().updateSyncState(booking.sn, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Sports SN ${booking.sn} rejected: $msg")
                        }
                    )
                }

                if (remindersReady) for (reminder in pendingReminders) {
                    if (reminder.id.isBlank()) continue
                    val docId = reminder.id
                    val isCreate = !knownReminderIds.contains(docId)
                    runCatching { if (isCreate) reminderToCreateMap(reminder) else reminderToUpdateMap(reminder) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Reminder ${reminder.id}",
                                    ref = remindersCol().document(docId),
                                    knownIds = knownReminderIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, reminderToCreateMap(reminder), isOwnerNow)
                                    },
                                    markSynced = { db.opsReminderDao().updateSyncState(reminder.id, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.opsReminderDao().updateSyncState(reminder.id, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.opsReminderDao().updateSyncState(reminder.id, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Reminder ${reminder.id} rejected: $msg")
                        }
                    )
                }

                if (inspectionsReady) for (report in pendingInspections) {
                    if (report.id.isBlank()) continue
                    val docId = report.id
                    val isCreate = !knownInspectionIds.contains(docId)
                    runCatching { if (isCreate) inspectionToCreateMap(report) else inspectionToUpdateMap(report) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Inspection ${report.buildingName}",
                                    ref = inspectionsCol().document(docId),
                                    knownIds = knownInspectionIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, inspectionToCreateMap(report), isOwnerNow)
                                    },
                                    markSynced = { db.inspectionReportDao().updateSyncState(report.id, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.inspectionReportDao().updateSyncState(report.id, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.inspectionReportDao().updateSyncState(report.id, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Inspection ${report.buildingName} rejected: $msg")
                        }
                    )
                }

                if (dispatchesReady) for (dispatch in pendingDispatches) {
                    if (dispatch.id.isBlank()) continue
                    val docId = dispatch.id
                    val isCreate = !knownDispatchIds.contains(docId)
                    runCatching { if (isCreate) dispatchToCreateMap(dispatch) else dispatchToUpdateMap(dispatch) }.fold(
                        onSuccess = { payload ->
                            val isOwnerNow = identity.isOwner
                            ops.add(
                                PendingBatchOp(
                                    label = "Dispatch ${dispatch.reportType}",
                                    ref = dispatchesCol().document(docId),
                                    knownIds = knownDispatchIds,
                                    docId = docId,
                                    isCreate = isCreate,
                                    payload = payload,
                                    repairPayloadBuilder = { snap ->
                                        buildCanonicalRepairMap(snap, dispatchToCreateMap(dispatch), isOwnerNow)
                                    },
                                    markSynced = { db.reportDispatchDao().updateSyncState(dispatch.id, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.reportDispatchDao().updateSyncState(dispatch.id, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.reportDispatchDao().updateSyncState(dispatch.id, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Dispatch ${dispatch.reportType} rejected: $msg")
                        }
                    )
                }

                for (audit in pendingAudits) {
                    if (audit.id.isBlank()) continue
                    if (knownAuditIds.contains(audit.id)) {
                        db.auditLogDao().updateSyncState(audit.id, SyncStatus.SYNCED, "")
                        continue
                    }
                    runCatching { auditToCreateMap(audit, identity.uid) }.fold(
                        onSuccess = { payload ->
                            ops.add(
                                PendingBatchOp(
                                    label = "Audit ${audit.entityKey}",
                                    ref = auditLogCol().document(audit.id),
                                    knownIds = knownAuditIds,
                                    docId = audit.id,
                                    isCreate = true,
                                    payload = payload,
                                    isAuditLog = true,
                                    markSynced = { db.auditLogDao().updateSyncState(audit.id, SyncStatus.SYNCED, "") },
                                    markFailed = { msg -> db.auditLogDao().updateSyncState(audit.id, SyncStatus.FAILED, msg) }
                                )
                            )
                        },
                        onFailure = { err ->
                            val msg = err.localizedMessage ?: "Validation rejected"
                            db.auditLogDao().updateSyncState(audit.id, SyncStatus.FAILED, msg)
                            recordRejectedSyncError("Audit ${audit.entityKey} rejected: $msg")
                        }
                    )
                }

                var firstTransientError: Throwable? = null
                for (chunk in ops.chunked(200)) {
                    try {
                        val batch = firestore.batch()
                        chunk.forEach { op ->
                            if (op.isCreate) {
                                batch.set(op.ref, op.payload)
                            } else {
                                batch.update(op.ref, op.payload)
                            }
                        }
                        batch.commit().await()
                        db.withTransaction {
                            chunk.forEach { op ->
                                op.knownIds.add(op.docId)
                                op.markSynced()
                            }
                        }
                        chunk.forEach { op ->
                            clearRejectedSyncErrorPrefix("${op.label} rejected:")
                        }
                    } catch (chunkErr: CancellationException) {
                        throw chunkErr
                    } catch (chunkErr: Exception) {
                        // Fallback to single-doc resolution when a batch hits a schema/permission rejection
                        for (op in chunk) {
                            try {
                                if (op.isAuditLog) {
                                    if (op.ref.get().await().exists()) {
                                        op.knownIds.add(op.docId)
                                        op.markSynced()
                                        clearRejectedSyncErrorPrefix("${op.label} rejected:")
                                        continue
                                    }
                                    op.ref.set(op.payload).await()
                                } else if (op.isCreate) {
                                    try {
                                        op.ref.set(op.payload).await()
                                    } catch (createErr: Exception) {
                                        val fsErr = createErr as? FirebaseFirestoreException
                                        val builder = op.repairPayloadBuilder
                                        if (builder != null && fsErr?.code in setOf(
                                                FirebaseFirestoreException.Code.PERMISSION_DENIED,
                                                FirebaseFirestoreException.Code.ALREADY_EXISTS,
                                                FirebaseFirestoreException.Code.INVALID_ARGUMENT
                                            )
                                        ) {
                                            val snap = op.ref.get().await()
                                            if (snap.exists()) {
                                                op.ref.set(builder(snap)).await()
                                            } else {
                                                throw createErr
                                            }
                                        } else {
                                            throw createErr
                                        }
                                    }
                                } else {
                                    try {
                                        op.ref.update(op.payload).await()
                                    } catch (updateErr: Exception) {
                                        val fsErr = updateErr as? FirebaseFirestoreException
                                        val builder = op.repairPayloadBuilder
                                        if (builder != null && fsErr?.code in setOf(
                                                FirebaseFirestoreException.Code.PERMISSION_DENIED,
                                                FirebaseFirestoreException.Code.NOT_FOUND,
                                                FirebaseFirestoreException.Code.INVALID_ARGUMENT
                                            )
                                        ) {
                                            val snap = op.ref.get().await()
                                            op.ref.set(builder(snap)).await()
                                        } else {
                                            throw updateErr
                                        }
                                    }
                                }
                                op.knownIds.add(op.docId)
                                op.markSynced()
                                clearRejectedSyncErrorPrefix("${op.label} rejected:")
                            } catch (singleErr: CancellationException) {
                                throw singleErr
                            } catch (singleErr: Exception) {
                                val msg = singleErr.localizedMessage ?: singleErr.javaClass.simpleName
                                if (FirestoreSyncWorker.isPermanentRejection(singleErr)) {
                                    op.markFailed(msg)
                                    recordRejectedSyncError("${op.label} rejected: $msg")
                                } else if (firstTransientError == null) {
                                    firstTransientError = singleErr
                                }
                            }
                        }
                    }
                }

                _syncState.value = CloudSyncState.Synced(identity.uid, OpsDateTime.nowMillis())
                return@withContext if (firstTransientError != null) {
                    Result.failure(firstTransientError)
                } else {
                    Result.success(Unit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId", auth)
                return@withContext Result.failure(e)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Shared Drive Master Workbook & 7 PM Daily Digest Sync
    // -------------------------------------------------------------------------
    suspend fun saveNewOrReplacedDriveMaster(
        meta: DriveMasterFileMetadata,
        folderId: String,
        rowFingerprint: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val ref = driveSyncDoc()
            val existing = ref.get().await()
            val now = OpsDateTime.nowMillis()
            if (existing.exists()) {
                val existingUploader = OpsAuthPolicy.normalizeEmail(existing.getString("uploaderEmail"))
                if (existingUploader.isNotBlank() && existingUploader != owner.emailLower) {
                    return@withContext Result.failure(
                        SecurityException("Only the original master uploader ($existingUploader) can replace or unlink this workbook.")
                    )
                }
                val uploader = existingUploader.ifBlank { owner.emailLower }
                ref.update(
                    mapOf(
                        "folderId" to requireMaxLen("folderId", folderId, 200),
                        "folderName" to GoogleWorkspaceService.DRIVE_ROOT_FOLDER,
                        "masterFileId" to requireMinMaxLen("masterFileId", meta.fileId, 1, 200),
                        "masterFileName" to requireMinMaxLen("masterFileName", meta.fileName, 1, 250),
                        "webViewLink" to requireMaxLen("webViewLink", meta.webViewLink, 500),
                        "headRevisionId" to requireMaxLen("headRevisionId", meta.headRevisionId, 120),
                        "driveModifiedTime" to requireMaxLen("driveModifiedTime", meta.modifiedTime, 60),
                        "uploaderEmail" to uploader,
                        "rowFingerprint" to requireMaxLen("rowFingerprint", rowFingerprint, 128),
                        "autoMirrorEnabled" to true,
                        "lastUpdatedByEmail" to owner.emailLower,
                        "lastUpdatedAtMillis" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "folderId" to requireMaxLen("folderId", folderId, 200),
                        "folderName" to GoogleWorkspaceService.DRIVE_ROOT_FOLDER,
                        "masterFileId" to requireMinMaxLen("masterFileId", meta.fileId, 1, 200),
                        "masterFileName" to requireMinMaxLen("masterFileName", meta.fileName, 1, 250),
                        "webViewLink" to requireMaxLen("webViewLink", meta.webViewLink, 500),
                        "headRevisionId" to requireMaxLen("headRevisionId", meta.headRevisionId, 120),
                        "driveModifiedTime" to requireMaxLen("driveModifiedTime", meta.modifiedTime, 60),
                        "uploaderEmail" to owner.emailLower,
                        "rowFingerprint" to requireMaxLen("rowFingerprint", rowFingerprint, 128),
                        "autoMirrorEnabled" to true,
                        "lastUpdatedByEmail" to owner.emailLower,
                        "lastUpdatedAtMillis" to now,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId/driveSync/master", auth)
            Result.failure(e)
        }
    }

    suspend fun updateDriveMirrorRevision(
        headRevisionId: String,
        driveModifiedTime: String,
        rowFingerprint: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val ref = driveSyncDoc()
            val snap = ref.get().await()
            if (!snap.exists()) {
                return@withContext Result.failure(IllegalStateException("Master Drive workbook link is not set."))
            }
            ref.update(
                mapOf(
                    "headRevisionId" to requireMaxLen("headRevisionId", headRevisionId, 120),
                    "driveModifiedTime" to requireMaxLen("driveModifiedTime", driveModifiedTime, 60),
                    "rowFingerprint" to requireMaxLen("rowFingerprint", rowFingerprint, 128),
                    "lastUpdatedByEmail" to owner.emailLower,
                    "lastUpdatedAtMillis" to OpsDateTime.nowMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId/driveSync/master", auth)
            Result.failure(e)
        }
    }

    suspend fun clearDriveMasterLink(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val ref = driveSyncDoc()
            val existing = ref.get().await()
            if (!existing.exists()) return@withContext Result.success(Unit)
            val uploader = OpsAuthPolicy.normalizeEmail(existing.getString("uploaderEmail"))
            if (uploader.isNotBlank() && uploader != owner.emailLower) {
                return@withContext Result.failure(
                    SecurityException("Only the main uploader ($uploader) can unlink or delete the master workbook.")
                )
            }
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.DELETE, "workspaces/$workspaceId/driveSync/master", auth)
            Result.failure(e)
        }
    }

    suspend fun saveDigestConfig(
        enabled: Boolean,
        recipientEmail: String,
        includeXlsx: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = requireOwnerIdentity()
            val cleanRecipient = GoogleWorkspaceService.sanitizeEmailAddress(recipientEmail)
                ?.let { OpsAuthPolicy.normalizeEmail(it) }
                ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid digest recipient email."))
            val ref = digestConfigDoc()
            val existing = ref.get().await()
            if (existing.exists()) {
                ref.update(
                    mapOf(
                        "enabled" to enabled,
                        "hourQatar" to 19,
                        "minuteQatar" to 0,
                        "recipientEmail" to cleanRecipient,
                        "includeXlsxAttachment" to includeXlsx,
                        "updatedByEmail" to owner.emailLower,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "enabled" to enabled,
                        "hourQatar" to 19,
                        "minuteQatar" to 0,
                        "recipientEmail" to cleanRecipient,
                        "includeXlsxAttachment" to includeXlsx,
                        "lastSentDateIso" to "",
                        "lastSentAtMillis" to 0L,
                        "lastSummary" to "",
                        "updatedByEmail" to owner.emailLower,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId/digestConfig/daily1900", auth)
            Result.failure(e)
        }
    }

    suspend fun markDigestSent(dateIso: String, summary: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val identity = requireVerifiedIdentity()
            val role = _workspaceRole.value
            if (role == ROLE_VIEWER || role == ROLE_REVOKED) {
                return@withContext Result.success(Unit)
            }
            val ref = digestConfigDoc()
            val existing = ref.get().await()
            val cleanSummary = requireMaxLen("lastSummary", summary, 500)
            val now = OpsDateTime.nowMillis()
            if (existing.exists()) {
                ref.update(
                    mapOf(
                        "lastSentDateIso" to requireMaxLen("lastSentDateIso", dateIso, 20),
                        "lastSentAtMillis" to now,
                        "lastSummary" to cleanSummary,
                        "updatedByEmail" to identity.emailLower,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else if (identity.isOwner) {
                ref.set(
                    mapOf(
                        "enabled" to true,
                        "hourQatar" to 19,
                        "minuteQatar" to 0,
                        "recipientEmail" to "mukuriac1@gmail.com",
                        "includeXlsxAttachment" to true,
                        "lastSentDateIso" to requireMaxLen("lastSentDateIso", dateIso, 20),
                        "lastSentAtMillis" to now,
                        "lastSummary" to cleanSummary,
                        "updatedByEmail" to identity.emailLower,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, "workspaces/$workspaceId/digestConfig/daily1900", auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Unified Create-or-Update Path (No Hard Deletes in Cloud)
    // -------------------------------------------------------------------------
    private suspend fun upsertWorkspaceDoc(
        ref: DocumentReference,
        knownIds: MutableSet<String>,
        docId: String,
        createMap: Map<String, Any>,
        updateMap: Map<String, Any>,
        uid: String,
        isOwner: Boolean = _isOwnerAdmin.value
    ): Result<Unit> {
        val snap = ref.get().await()
        val existsRemotely = snap.exists()
        knownIds.add(docId)
        if (existsRemotely) {
            try {
                ref.update(updateMap).await()
            } catch (err: Exception) {
                val fsErr = err as? FirebaseFirestoreException
                if (fsErr?.code in setOf(
                        FirebaseFirestoreException.Code.PERMISSION_DENIED,
                        FirebaseFirestoreException.Code.NOT_FOUND,
                        FirebaseFirestoreException.Code.INVALID_ARGUMENT
                    )
                ) {
                    ref.set(buildCanonicalRepairMap(snap, createMap, isOwner)).await()
                } else {
                    throw err
                }
            }
        } else {
            ref.set(createMap).await()
        }
        _syncState.value = CloudSyncState.Synced(uid, OpsDateTime.nowMillis())
        return Result.success(Unit)
    }

    suspend fun syncKey(entry: KeyRegisterEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = entry.si.toString()
        val path = "workspaces/$workspaceId/keys/$docId"
        try {
            if (entry.si < 1 || TestRecordFilter.isDeletedTestKeyRecord(entry)) {
                return@withContext Result.success(Unit)
            }
            upsertWorkspaceDoc(
                ref = keysCol().document(docId),
                knownIds = knownKeyIds,
                docId = docId,
                createMap = keyToCreateMap(entry),
                updateMap = keyToUpdateMap(entry),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncKahramaaReading(item: KahramaaReadingEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/kahramaaReadings/${item.id}"
        try {
            if (item.id.isBlank()) return@withContext Result.failure(IllegalArgumentException("Blank reading id"))
            upsertWorkspaceDoc(
                ref = kahramaaReadingsCol().document(item.id),
                knownIds = knownKahramaaReadingIds,
                docId = item.id,
                createMap = kahramaaReadingToCreateMap(item),
                updateMap = kahramaaReadingToUpdateMap(item),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSpareKey(item: SpareKeyInventoryEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = normalizeSpareUnitCode(item.unitCode)
        val path = "workspaces/$workspaceId/spareKeys/$docId"
        try {
            if (docId.isBlank()) return@withContext Result.failure(IllegalArgumentException("Blank unitCode"))
            upsertWorkspaceDoc(
                ref = spareKeysCol().document(docId),
                knownIds = knownSpareKeyIds,
                docId = docId,
                createMap = spareKeyToCreateMap(item),
                updateMap = spareKeyToUpdateMap(item),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncKahramaa(item: KahramaaAccountEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = normalizeSpareUnitCode(item.unitCode)
        val path = "workspaces/$workspaceId/kahramaaAccounts/$docId"
        try {
            if (docId.isBlank()) return@withContext Result.failure(IllegalArgumentException("Blank unitCode"))
            upsertWorkspaceDoc(
                ref = kahramaaCol().document(docId),
                knownIds = knownKahramaaIds,
                docId = docId,
                createMap = kahramaaToCreateMap(item),
                updateMap = kahramaaToUpdateMap(item),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncVisitorDay(day: VisitorDayEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/visitorDays/${day.dateIso}"
        try {
            upsertWorkspaceDoc(
                ref = visitorsCol().document(day.dateIso),
                knownIds = knownVisitorIds,
                docId = day.dateIso,
                createMap = visitorToCreateMap(day),
                updateMap = visitorToUpdateMap(day),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncMaintenance(item: MaintenanceRequestEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = item.sn.toString()
        val path = "workspaces/$workspaceId/maintenanceRequests/$docId"
        try {
            if (item.sn < 1) return@withContext Result.success(Unit)
            upsertWorkspaceDoc(
                ref = maintenanceCol().document(docId),
                knownIds = knownMaintenanceIds,
                docId = docId,
                createMap = maintenanceToCreateMap(item),
                updateMap = maintenanceToUpdateMap(item),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncWorkOrder(item: WorkOrderEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = item.sn.toString()
        val path = "workspaces/$workspaceId/workOrders/$docId"
        try {
            if (item.sn < 1) return@withContext Result.success(Unit)
            upsertWorkspaceDoc(
                ref = workOrdersCol().document(docId),
                knownIds = knownWorkOrderIds,
                docId = docId,
                createMap = workOrderToCreateMap(item),
                updateMap = workOrderToUpdateMap(item),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSportsBooking(booking: SportsBookingEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val docId = booking.sn.toString()
        val path = "workspaces/$workspaceId/sportsBookings/$docId"
        try {
            if (booking.sn < 1) return@withContext Result.success(Unit)
            upsertWorkspaceDoc(
                ref = sportsCol().document(docId),
                knownIds = knownSportsIds,
                docId = docId,
                createMap = sportsToCreateMap(booking),
                updateMap = sportsToUpdateMap(booking),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncReminder(reminder: OpsReminderEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/reminders/${reminder.id}"
        try {
            upsertWorkspaceDoc(
                ref = remindersCol().document(reminder.id),
                knownIds = knownReminderIds,
                docId = reminder.id,
                createMap = reminderToCreateMap(reminder),
                updateMap = reminderToUpdateMap(reminder),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncInspectionReport(report: InspectionReportEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/inspectionReports/${report.id}"
        try {
            upsertWorkspaceDoc(
                ref = inspectionsCol().document(report.id),
                knownIds = knownInspectionIds,
                docId = report.id,
                createMap = inspectionToCreateMap(report),
                updateMap = inspectionToUpdateMap(report),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncReportDispatch(dispatch: ReportDispatchEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/reportDispatches/${dispatch.id}"
        try {
            upsertWorkspaceDoc(
                ref = dispatchesCol().document(dispatch.id),
                knownIds = knownDispatchIds,
                docId = dispatch.id,
                createMap = dispatchToCreateMap(dispatch),
                updateMap = dispatchToUpdateMap(dispatch),
                uid = uid
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncAuditLog(entry: AuditLogEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val (uid, _) = runCatching { requireVerifiedUser() }.getOrElse { return@withContext Result.failure(it) }
        val path = "workspaces/$workspaceId/auditLog/${entry.id}"
        try {
            if (knownAuditIds.contains(entry.id)) {
                return@withContext Result.success(Unit)
            }
            val ref = auditLogCol().document(entry.id)
            if (ref.get().await().exists()) {
                knownAuditIds.add(entry.id)
                return@withContext Result.success(Unit)
            }
            knownAuditIds.add(entry.id)
            ref.set(auditToCreateMap(entry, uid)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.CREATE, path, auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Payload Mappers (Explicit validation aligned with firestore.rules)
    // -------------------------------------------------------------------------
    private fun requireMaxLen(field: String, value: String, maxLen: Int): String {
        val trimmed = value.trim()
        if (trimmed.length > maxLen) {
            throw IllegalArgumentException("$field exceeds maximum length ($maxLen characters).")
        }
        return trimmed
    }

    private fun requireMinMaxLen(field: String, value: String, minLen: Int, maxLen: Int): String {
        val trimmed = value.trim()
        if (trimmed.length < minLen || trimmed.length > maxLen) {
            throw IllegalArgumentException("$field must be $minLen..$maxLen characters.")
        }
        return trimmed
    }

    fun normalizeStatus(raw: String): String = Companion.normalizeStatus(raw)

    private fun normalizeSyncKeyStatus(raw: String): String {
        val canonical = normalizeStatus(raw)
        if (canonical.equals("Needs review", ignoreCase = true)) {
            throw IllegalArgumentException("Invalid status label 'Needs review'; choose a key status or clear it.")
        }
        return requireMaxLen("status", canonical, 80)
    }

    private fun MutableMap<String, Any>.putAuditFields(
        createdAtMillis: Long,
        updatedAtMillis: Long,
        updatedBy: String,
        isDeleted: Boolean,
        deletedAtMillis: Long?,
        deletedBy: String,
        isCreate: Boolean
    ) {
        if (isCreate) {
            put("createdAtMillis", createdAtMillis.coerceAtLeast(0L))
            put("createdAt", FieldValue.serverTimestamp())
        }
        put("updatedAtMillis", updatedAtMillis.coerceAtLeast(0L))
        put("updatedBy", requireMaxLen("updatedBy", updatedBy, 160))
        put("isDeleted", isDeleted)
        if (deletedAtMillis != null && deletedAtMillis >= 0L) {
            put("deletedAtMillis", deletedAtMillis)
        } else if (!isCreate) {
            put("deletedAtMillis", FieldValue.delete())
        }
        put("deletedBy", requireMaxLen("deletedBy", deletedBy, 160))
        put("updatedAt", FieldValue.serverTimestamp())
    }

    private fun keyToCreateMap(e: KeyRegisterEntity): Map<String, Any> = buildMap {
        put("si", e.si)
        put("dateOut", requireMaxLen("dateOut", e.dateOut, 40))
        put("timeOut", requireMaxLen("timeOut", e.timeOut, 40))
        put("flatUnitLocation", requireMaxLen("flatUnitLocation", e.flatUnitLocation, 120))
        put("keyCardType", requireMaxLen("keyCardType", e.keyCardType, 120))
        put("purpose", requireMaxLen("purpose", e.purpose, 500))
        put("issuedTo", requireMaxLen("issuedTo", e.issuedTo, 160))
        if (e.issuedBy.isNotBlank()) put("issuedBy", requireMaxLen("issuedBy", e.issuedBy, 160))
        put("qidOrNote", requireMaxLen("qidOrNote", e.qidOrNote, 200))
        put("dateIn", requireMaxLen("dateIn", e.dateIn, 40))
        put("timeIn", requireMaxLen("timeIn", e.timeIn, 40))
        put("returnedBy", requireMaxLen("returnedBy", e.returnedBy, 160))
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        put("status", normalizeSyncKeyStatus(e.status))
        if (e.workOrderNumber.isNotBlank()) put("workOrderNumber", requireMaxLen("workOrderNumber", e.workOrderNumber, 80))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun keyToUpdateMap(e: KeyRegisterEntity): Map<String, Any> = buildMap {
        put("dateOut", requireMaxLen("dateOut", e.dateOut, 40))
        put("timeOut", requireMaxLen("timeOut", e.timeOut, 40))
        put("flatUnitLocation", requireMaxLen("flatUnitLocation", e.flatUnitLocation, 120))
        put("keyCardType", requireMaxLen("keyCardType", e.keyCardType, 120))
        put("purpose", requireMaxLen("purpose", e.purpose, 500))
        put("issuedTo", requireMaxLen("issuedTo", e.issuedTo, 160))
        if (e.issuedBy.isNotBlank()) put("issuedBy", requireMaxLen("issuedBy", e.issuedBy, 160)) else put("issuedBy", FieldValue.delete())
        put("qidOrNote", requireMaxLen("qidOrNote", e.qidOrNote, 200))
        put("dateIn", requireMaxLen("dateIn", e.dateIn, 40))
        put("timeIn", requireMaxLen("timeIn", e.timeIn, 40))
        put("returnedBy", requireMaxLen("returnedBy", e.returnedBy, 160))
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        put("status", normalizeSyncKeyStatus(e.status))
        if (e.workOrderNumber.isNotBlank()) put("workOrderNumber", requireMaxLen("workOrderNumber", e.workOrderNumber, 80)) else put("workOrderNumber", FieldValue.delete())
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun spareKeyToCreateMap(e: SpareKeyInventoryEntity): Map<String, Any> = buildMap {
        val docId = normalizeSpareUnitCode(e.unitCode)
        put("unitCode", requireMinMaxLen("unitCode", docId, 1, 60))
        put("officeKeyCount", e.officeKeyCount.coerceAtLeast(0))
        put("lastMovementType", requireMaxLen("lastMovementType", e.lastMovementType, 40))
        put("lastKeyDelta", e.lastKeyDelta)
        e.lastRelatedKeySi?.takeIf { it >= 1 }?.let { put("lastRelatedKeySi", it) }
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun spareKeyToUpdateMap(e: SpareKeyInventoryEntity): Map<String, Any> = buildMap {
        val docId = normalizeSpareUnitCode(e.unitCode)
        put("unitCode", requireMinMaxLen("unitCode", docId, 1, 60))
        put("officeKeyCount", e.officeKeyCount.coerceAtLeast(0))
        put("lastMovementType", requireMaxLen("lastMovementType", e.lastMovementType, 40))
        put("lastKeyDelta", e.lastKeyDelta)
        val relSi = e.lastRelatedKeySi?.takeIf { it >= 1 }
        put("lastRelatedKeySi", relSi ?: FieldValue.delete())
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun kahramaaReadingToCreateMap(e: KahramaaReadingEntity): Map<String, Any> = buildMap {
        val cleanUnit = normalizeSpareUnitCode(e.unitCode)
        put("id", requireMinMaxLen("id", e.id, 1, 100))
        put("unitCode", requireMinMaxLen("unitCode", cleanUnit, 1, 80))
        put("page2UnitLabel", requireMaxLen("page2UnitLabel", e.page2UnitLabel, 80))
        put("clusterArea", requireMaxLen("clusterArea", e.clusterArea, 40))
        put("buildingNo", requireMaxLen("buildingNo", e.buildingNo, 60))
        put("apartmentNo", requireMaxLen("apartmentNo", e.apartmentNo, 40))
        put("movementType", KahramaaMovementType.normalize(e.movementType))
        put("readingDateIso", requireMaxLen("readingDateIso", e.readingDateIso, 40))
        put("readingDateOrdinal", requireMaxLen("readingDateOrdinal", e.readingDateOrdinal, 60))
        put("parentMeterNumber", requireMaxLen("parentMeterNumber", e.parentMeterNumber, 80))
        put("electricMeterNumber", requireMaxLen("electricMeterNumber", e.electricMeterNumber, 80))
        put("electricReadingKwh", requireMaxLen("electricReadingKwh", e.electricReadingKwh, 80))
        put("waterMeterNumber", requireMaxLen("waterMeterNumber", e.waterMeterNumber, 80))
        put("waterReadingM3", requireMaxLen("waterReadingM3", e.waterReadingM3, 80))
        if (e.electricPhotoPath.isNotBlank()) put("electricPhotoPath", requireMaxLen("electricPhotoPath", e.electricPhotoPath, 500))
        if (e.waterPhotoPath.isNotBlank()) put("waterPhotoPath", requireMaxLen("waterPhotoPath", e.waterPhotoPath, 500))
        put("electricPhotoCloudPath", requireMaxLen("electricPhotoCloudPath", e.electricPhotoCloudPath, 500))
        put("waterPhotoCloudPath", requireMaxLen("waterPhotoCloudPath", e.waterPhotoCloudPath, 500))
        if (e.pdfLocalPath.isNotBlank()) put("pdfLocalPath", requireMaxLen("pdfLocalPath", e.pdfLocalPath, 500))
        put("pdfCloudPath", requireMaxLen("pdfCloudPath", e.pdfCloudPath, 500))
        put("representativeName", requireMaxLen("representativeName", e.representativeName, 160))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun kahramaaReadingToUpdateMap(e: KahramaaReadingEntity): Map<String, Any> = buildMap {
        val cleanUnit = normalizeSpareUnitCode(e.unitCode)
        put("unitCode", requireMinMaxLen("unitCode", cleanUnit, 1, 80))
        put("page2UnitLabel", requireMaxLen("page2UnitLabel", e.page2UnitLabel, 80))
        put("clusterArea", requireMaxLen("clusterArea", e.clusterArea, 40))
        put("buildingNo", requireMaxLen("buildingNo", e.buildingNo, 60))
        put("apartmentNo", requireMaxLen("apartmentNo", e.apartmentNo, 40))
        put("movementType", KahramaaMovementType.normalize(e.movementType))
        put("readingDateIso", requireMaxLen("readingDateIso", e.readingDateIso, 40))
        put("readingDateOrdinal", requireMaxLen("readingDateOrdinal", e.readingDateOrdinal, 60))
        put("parentMeterNumber", requireMaxLen("parentMeterNumber", e.parentMeterNumber, 80))
        put("electricMeterNumber", requireMaxLen("electricMeterNumber", e.electricMeterNumber, 80))
        put("electricReadingKwh", requireMaxLen("electricReadingKwh", e.electricReadingKwh, 80))
        put("waterMeterNumber", requireMaxLen("waterMeterNumber", e.waterMeterNumber, 80))
        put("waterReadingM3", requireMaxLen("waterReadingM3", e.waterReadingM3, 80))
        put("electricPhotoPath", if (e.electricPhotoPath.isNotBlank()) requireMaxLen("electricPhotoPath", e.electricPhotoPath, 500) else FieldValue.delete())
        put("waterPhotoPath", if (e.waterPhotoPath.isNotBlank()) requireMaxLen("waterPhotoPath", e.waterPhotoPath, 500) else FieldValue.delete())
        put("electricPhotoCloudPath", requireMaxLen("electricPhotoCloudPath", e.electricPhotoCloudPath, 500))
        put("waterPhotoCloudPath", requireMaxLen("waterPhotoCloudPath", e.waterPhotoCloudPath, 500))
        put("pdfLocalPath", if (e.pdfLocalPath.isNotBlank()) requireMaxLen("pdfLocalPath", e.pdfLocalPath, 500) else FieldValue.delete())
        put("pdfCloudPath", requireMaxLen("pdfCloudPath", e.pdfCloudPath, 500))
        put("representativeName", requireMaxLen("representativeName", e.representativeName, 160))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun kahramaaToCreateMap(e: KahramaaAccountEntity): Map<String, Any> = buildMap {
        val docId = normalizeSpareUnitCode(e.unitCode)
        put("unitCode", requireMinMaxLen("unitCode", docId, 1, 80))
        put("kahramaaNumber", requireMaxLen("kahramaaNumber", e.kahramaaNumber, 80))
        put("electricityMeterNumber", requireMaxLen("electricityMeterNumber", e.electricityMeterNumber, 80))
        put("waterMeterNumber", requireMaxLen("waterMeterNumber", e.waterMeterNumber, 80))
        put("accountHolderName", requireMaxLen("accountHolderName", e.accountHolderName, 160))
        put("status", requireMaxLen("status", e.status, 60))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun kahramaaToUpdateMap(e: KahramaaAccountEntity): Map<String, Any> = buildMap {
        val docId = normalizeSpareUnitCode(e.unitCode)
        put("unitCode", requireMinMaxLen("unitCode", docId, 1, 80))
        put("kahramaaNumber", requireMaxLen("kahramaaNumber", e.kahramaaNumber, 80))
        put("electricityMeterNumber", requireMaxLen("electricityMeterNumber", e.electricityMeterNumber, 80))
        put("waterMeterNumber", requireMaxLen("waterMeterNumber", e.waterMeterNumber, 80))
        put("accountHolderName", requireMaxLen("accountHolderName", e.accountHolderName, 160))
        put("status", requireMaxLen("status", e.status, 60))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun visitorToCreateMap(e: VisitorDayEntity): Map<String, Any> = buildMap {
        put("dateIso", requireMinMaxLen("dateIso", e.dateIso, 1, 20))
        put("displayDate", requireMaxLen("displayDate", e.displayDate, 40))
        put("monthKey", requireMaxLen("monthKey", e.monthKey, 20))
        put("visitorCount", e.visitorCount.coerceAtLeast(0))
        put("viewingCount", e.viewingCount.coerceAtLeast(0))
        put("flatDetails", requireMaxLen("flatDetails", e.flatDetails, 500))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun visitorToUpdateMap(e: VisitorDayEntity): Map<String, Any> = buildMap {
        put("displayDate", requireMaxLen("displayDate", e.displayDate, 40))
        put("monthKey", requireMaxLen("monthKey", e.monthKey, 20))
        put("visitorCount", e.visitorCount.coerceAtLeast(0))
        put("viewingCount", e.viewingCount.coerceAtLeast(0))
        put("flatDetails", requireMaxLen("flatDetails", e.flatDetails, 500))
        put("notes", requireMaxLen("notes", e.notes, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun maintenanceToCreateMap(e: MaintenanceRequestEntity): Map<String, Any> = buildMap {
        put("sn", e.sn.coerceAtLeast(1))
        put("date", requireMaxLen("date", e.date, 40))
        put("names", requireMaxLen("names", e.names, 160))
        put("phoneNumber", requireMaxLen("phoneNumber", e.phoneNumber, 60))
        put("workOrderNumber", requireMaxLen("workOrderNumber", e.workOrderNumber, 80))
        put("qidNumber", requireMaxLen("qidNumber", e.qidNumber, 60))
        put("flatDetails", requireMaxLen("flatDetails", e.flatDetails, 120))
        put("requestDetails", requireMaxLen("requestDetails", e.requestDetails, 1000))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun maintenanceToUpdateMap(e: MaintenanceRequestEntity): Map<String, Any> = buildMap {
        put("date", requireMaxLen("date", e.date, 40))
        put("names", requireMaxLen("names", e.names, 160))
        put("phoneNumber", requireMaxLen("phoneNumber", e.phoneNumber, 60))
        put("workOrderNumber", requireMaxLen("workOrderNumber", e.workOrderNumber, 80))
        put("qidNumber", requireMaxLen("qidNumber", e.qidNumber, 60))
        put("flatDetails", requireMaxLen("flatDetails", e.flatDetails, 120))
        put("requestDetails", requireMaxLen("requestDetails", e.requestDetails, 1000))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun workOrderToCreateMap(e: WorkOrderEntity): Map<String, Any> = buildMap {
        put("sn", e.sn.coerceAtLeast(1))
        put("workOrderNumber", requireMaxLen("workOrderNumber", WorkOrderNumberNormalizer.normalize(e.workOrderNumber), 80))
        put("requestDate", requireMaxLen("requestDate", e.requestDate, 40))
        put("category", requireMaxLen("category", e.category, 80))
        put("flatUnitLocation", requireMaxLen("flatUnitLocation", e.flatUnitLocation, 120))
        put("tenantName", requireMaxLen("tenantName", e.tenantName, 160))
        put("phoneNumber", requireMaxLen("phoneNumber", e.phoneNumber, 60))
        put("qidNumber", requireMaxLen("qidNumber", e.qidNumber, 60))
        put("description", requireMaxLen("description", e.description, 1000))
        put("requestedVia", requireMaxLen("requestedVia", e.requestedVia, 80))
        put("pmRepName", requireMaxLen("pmRepName", e.pmRepName, 80))
        put("pmSigned", e.pmSigned)
        put("pmSignedDate", requireMaxLen("pmSignedDate", e.pmSignedDate, 40))
        put("tenantSigned", e.tenantSigned)
        put("tenantSignedDate", requireMaxLen("tenantSignedDate", e.tenantSignedDate, 40))
        put("handedToName", requireMaxLen("handedToName", e.handedToName, 80))
        put("handedOver", e.handedOver)
        put("handedOverDate", requireMaxLen("handedOverDate", e.handedOverDate, 40))
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun workOrderToUpdateMap(e: WorkOrderEntity): Map<String, Any> = buildMap {
        put("workOrderNumber", requireMaxLen("workOrderNumber", WorkOrderNumberNormalizer.normalize(e.workOrderNumber), 80))
        put("requestDate", requireMaxLen("requestDate", e.requestDate, 40))
        put("category", requireMaxLen("category", e.category, 80))
        put("flatUnitLocation", requireMaxLen("flatUnitLocation", e.flatUnitLocation, 120))
        put("tenantName", requireMaxLen("tenantName", e.tenantName, 160))
        put("phoneNumber", requireMaxLen("phoneNumber", e.phoneNumber, 60))
        put("qidNumber", requireMaxLen("qidNumber", e.qidNumber, 60))
        put("description", requireMaxLen("description", e.description, 1000))
        put("requestedVia", requireMaxLen("requestedVia", e.requestedVia, 80))
        put("pmRepName", requireMaxLen("pmRepName", e.pmRepName, 80))
        put("pmSigned", e.pmSigned)
        put("pmSignedDate", requireMaxLen("pmSignedDate", e.pmSignedDate, 40))
        put("tenantSigned", e.tenantSigned)
        put("tenantSignedDate", requireMaxLen("tenantSignedDate", e.tenantSignedDate, 40))
        put("handedToName", requireMaxLen("handedToName", e.handedToName, 80))
        put("handedOver", e.handedOver)
        put("handedOverDate", requireMaxLen("handedOverDate", e.handedOverDate, 40))
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun requireValidSport(raw: String): String = when {
        raw.trim().equals("FOOTBALL", ignoreCase = true) -> "FOOTBALL"
        raw.trim().equals("PADEL", ignoreCase = true) -> "PADEL"
        else -> throw IllegalArgumentException("Unknown sport '${raw.trim()}' must be FOOTBALL or PADEL.")
    }

    private fun sportsToCreateMap(e: SportsBookingEntity): Map<String, Any> = buildMap {
        put("sn", e.sn.coerceAtLeast(1))
        put("sport", requireValidSport(e.sport))
        put("date", requireMaxLen("date", e.date, 40))
        put("time", requireMaxLen("time", e.time, 40))
        put("name", requireMaxLen("name", e.name, 160))
        put("unitDetails", requireMaxLen("unitDetails", e.unitDetails, 120))
        put("discount", requireMaxLen("discount", e.discount, 60))
        put("referenceNo", requireMaxLen("referenceNo", e.referenceNo, 80))
        if (e.durationPlayed !in 0.0..24.0) throw IllegalArgumentException("durationPlayed must be 0..24.")
        put("durationPlayed", e.durationPlayed)
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        e.attachmentPath?.trim()?.takeIf { it.isNotBlank() }?.let { put("attachmentPath", requireMaxLen("attachmentPath", it, 500)) }
        put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun sportsToUpdateMap(e: SportsBookingEntity): Map<String, Any> = buildMap {
        put("sport", requireValidSport(e.sport))
        put("date", requireMaxLen("date", e.date, 40))
        put("time", requireMaxLen("time", e.time, 40))
        put("name", requireMaxLen("name", e.name, 160))
        put("unitDetails", requireMaxLen("unitDetails", e.unitDetails, 120))
        put("discount", requireMaxLen("discount", e.discount, 60))
        put("referenceNo", requireMaxLen("referenceNo", e.referenceNo, 80))
        if (e.durationPlayed !in 0.0..24.0) throw IllegalArgumentException("durationPlayed must be 0..24.")
        put("durationPlayed", e.durationPlayed)
        put("remarks", requireMaxLen("remarks", e.remarks, 500))
        val pathVal = e.attachmentPath?.trim()?.takeIf { it.isNotBlank() }?.let { requireMaxLen("attachmentPath", it, 500) }
        put("attachmentPath", pathVal ?: FieldValue.delete())
        put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun requireValidReminderType(raw: String): String = when (raw) {
        ReminderType.DAILY_0740,
        ReminderType.DAILY_1530,
        ReminderType.SAT_AUDIT_0900,
        ReminderType.WEEKLY_REPORT_FRI,
        ReminderType.MONTHLY_REPORT_EOM,
        ReminderType.KEY_NEXT_DAY -> raw
        else -> throw IllegalArgumentException("Unknown reminder type '$raw'.")
    }

    private fun reminderToCreateMap(e: OpsReminderEntity): Map<String, Any> = buildMap {
        put("id", requireMinMaxLen("id", e.id, 1, 100))
        put("type", requireValidReminderType(e.type))
        put("title", requireMinMaxLen("title", e.title, 1, 200))
        put("message", requireMaxLen("message", e.message, 500))
        e.relatedKeySi?.takeIf { it >= 1 }?.let { put("relatedKeySi", it) }
        put("scheduledAtMillis", e.scheduledAtMillis.coerceAtLeast(0L))
        e.snoozedUntilMillis?.takeIf { it >= 0L }?.let { put("snoozedUntilMillis", it) }
        put("done", e.isDone)
        put("checklistMask", e.checklistMask.coerceAtLeast(0))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun reminderToUpdateMap(e: OpsReminderEntity): Map<String, Any> = buildMap {
        put("title", requireMinMaxLen("title", e.title, 1, 200))
        put("message", requireMaxLen("message", e.message, 500))
        val keySi = e.relatedKeySi?.takeIf { it >= 1 }
        put("relatedKeySi", keySi ?: FieldValue.delete())
        put("scheduledAtMillis", e.scheduledAtMillis.coerceAtLeast(0L))
        val snoozed = e.snoozedUntilMillis?.takeIf { it >= 0L }
        put("snoozedUntilMillis", snoozed ?: FieldValue.delete())
        put("done", e.isDone)
        put("checklistMask", e.checklistMask.coerceAtLeast(0))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun inspectionToCreateMap(e: InspectionReportEntity): Map<String, Any> = buildMap {
        put("id", requireMinMaxLen("id", e.id, 1, 100))
        put("buildingName", requireMinMaxLen("buildingName", e.buildingName, 1, 160))
        put("inspectionDate", requireMinMaxLen("inspectionDate", e.inspectionDate, 1, 40))
        put("inspectorName", requireMinMaxLen("inspectorName", e.inspectorName, 1, 160))
        put("itemCount", e.itemCount.coerceAtLeast(0))
        put("summaryNote", requireMaxLen("summaryNote", e.summaryNote, 1000))
        put("localFilePath", requireMaxLen("localFilePath", e.localFilePath, 500))
        put("driveFileId", requireMaxLen("driveFileId", e.driveFileId, 200))
        put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
    }

    private fun inspectionToUpdateMap(e: InspectionReportEntity): Map<String, Any> = buildMap {
        put("buildingName", requireMinMaxLen("buildingName", e.buildingName, 1, 160))
        put("inspectionDate", requireMinMaxLen("inspectionDate", e.inspectionDate, 1, 40))
        put("inspectorName", requireMinMaxLen("inspectorName", e.inspectorName, 1, 160))
        put("itemCount", e.itemCount.coerceAtLeast(0))
        put("summaryNote", requireMaxLen("summaryNote", e.summaryNote, 1000))
        put("localFilePath", requireMaxLen("localFilePath", e.localFilePath, 500))
        put("driveFileId", requireMaxLen("driveFileId", e.driveFileId, 200))
        put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
        putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
    }

    private fun dispatchToCreateMap(e: ReportDispatchEntity): Map<String, Any> {
        val validReportType = e.reportType.takeIf { it in VALID_REPORT_TYPES }
            ?: throw IllegalArgumentException("Invalid reportType '${e.reportType}'.")
        val validChannel = e.dispatchChannel.takeIf { it in VALID_DISPATCH_CHANNELS }
            ?: throw IllegalArgumentException("Invalid dispatchChannel '${e.dispatchChannel}'.")
        return buildMap {
            put("id", requireMinMaxLen("id", e.id, 1, 100))
            put("reportType", validReportType)
            put("subject", requireMinMaxLen("subject", e.subject, 1, 300))
            put("periodLabel", requireMaxLen("periodLabel", e.periodLabel, 120))
            put("recipientsTo", requireMaxLen("recipientsTo", e.recipientsTo, 500))
            put("recipientsCc", requireMaxLen("recipientsCc", e.recipientsCc, 500))
            put("attachmentNames", requireMaxLen("attachmentNames", e.attachmentNames, 500))
            put("localPaths", requireMaxLen("localPaths", e.localPaths, 1000))
            put("driveStatus", requireMaxLen("driveStatus", e.driveStatus, 200))
            put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
            put("dispatchChannel", validChannel)
            put("sentAtMillis", e.sentAtMillis.coerceAtLeast(0L))
            putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = true)
        }
    }

    private fun dispatchToUpdateMap(e: ReportDispatchEntity): Map<String, Any> {
        val validReportType = e.reportType.takeIf { it in VALID_REPORT_TYPES }
            ?: throw IllegalArgumentException("Invalid reportType '${e.reportType}'.")
        val validChannel = e.dispatchChannel.takeIf { it in VALID_DISPATCH_CHANNELS }
            ?: throw IllegalArgumentException("Invalid dispatchChannel '${e.dispatchChannel}'.")
        return buildMap {
            put("reportType", validReportType)
            put("subject", requireMinMaxLen("subject", e.subject, 1, 300))
            put("periodLabel", requireMaxLen("periodLabel", e.periodLabel, 120))
            put("recipientsTo", requireMaxLen("recipientsTo", e.recipientsTo, 500))
            put("recipientsCc", requireMaxLen("recipientsCc", e.recipientsCc, 500))
            put("attachmentNames", requireMaxLen("attachmentNames", e.attachmentNames, 500))
            put("localPaths", requireMaxLen("localPaths", e.localPaths, 1000))
            put("driveStatus", requireMaxLen("driveStatus", e.driveStatus, 200))
            put("attachmentCloudPath", requireMaxLen("attachmentCloudPath", e.attachmentCloudPath, 500))
            put("dispatchChannel", validChannel)
            put("sentAtMillis", e.sentAtMillis.coerceAtLeast(0L))
            putAuditFields(e.createdAtMillis, e.updatedAtMillis, e.updatedBy, e.isDeleted, e.deletedAtMillis, e.deletedBy, isCreate = false)
        }
    }

    private fun auditToCreateMap(e: AuditLogEntity, uid: String): Map<String, Any> = mapOf(
        "id" to requireMinMaxLen("id", e.id, 1, 100),
        "entityType" to requireMinMaxLen("entityType", e.entityType, 1, 60),
        "entityKey" to requireMaxLen("entityKey", e.entityKey, 120),
        "action" to requireMinMaxLen("action", e.action, 1, 40),
        "actorUid" to uid,
        "actorLabel" to requireMaxLen("actorLabel", e.actorLabel, 160),
        "timestampMillis" to e.timestampMillis.coerceAtLeast(0L),
        "oldValueJson" to requireMaxLen("oldValueJson", e.oldValueJson, 4000),
        "newValueJson" to requireMaxLen("newValueJson", e.newValueJson, 4000),
        "summary" to requireMaxLen("summary", e.summary, 500),
        "createdAt" to FieldValue.serverTimestamp()
    )

    // -------------------------------------------------------------------------
    // Safe Deserializers (ESTIMATE ServerTimestampBehavior + soft-delete support)
    // -------------------------------------------------------------------------
    private fun docToKeyEntity(doc: DocumentSnapshot): KeyRegisterEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val si = (data["si"] as? Number)?.toInt() ?: doc.id.toIntOrNull() ?: return null
        val purpose = (data["purpose"] as? String).orEmpty()
        val rawStatus = (data["status"] as? String).orEmpty().trim()
        val normalizedStatus = if (rawStatus.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)) {
            KeyStatus.ISSUED_TO_TENANT
        } else {
            normalizeStatus(rawStatus)
        }
        val outRes = OpsDateTime.normalizeLegacyDate((data["dateOut"] as? String).orEmpty())
        val inRes = OpsDateTime.normalizeLegacyDate((data["dateIn"] as? String).orEmpty())
        val flat = (data["flatUnitLocation"] as? String).orEmpty()
        val issuedTo = (data["issuedTo"] as? String).orEmpty()
        val reviewNeeded = !KeyStatus.isKnownStatus(normalizedStatus) || flat.isBlank() || issuedTo.isBlank()
        return KeyRegisterEntity(
            si = si,
            dateOut = outRes.value,
            timeOut = OpsDateTime.normalizeTime24h((data["timeOut"] as? String).orEmpty()),
            flatUnitLocation = flat,
            keyCardType = (data["keyCardType"] as? String).orEmpty(),
            purpose = purpose,
            issuedTo = issuedTo,
            qidOrNote = (data["qidOrNote"] as? String).orEmpty(),
            dateIn = inRes.value,
            timeIn = OpsDateTime.normalizeTime24h((data["timeIn"] as? String).orEmpty()),
            returnedBy = (data["returnedBy"] as? String).orEmpty(),
            remarks = (data["remarks"] as? String).orEmpty(),
            status = normalizedStatus,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            issuedBy = (data["issuedBy"] as? String).orEmpty(),
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            dateNeedsReview = outRes.needsReview || inRes.needsReview,
            needsReview = reviewNeeded,
            syncStatus = SyncStatus.SYNCED,
            workOrderNumber = WorkOrderNumberNormalizer.normalize((data["workOrderNumber"] as? String).orEmpty())
        )
    }

    private fun docToSpareKeyEntity(doc: DocumentSnapshot): SpareKeyInventoryEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val unitCode = normalizeSpareUnitCode((data["unitCode"] as? String).orEmpty().ifBlank { doc.id })
        if (unitCode.isBlank()) return null
        return SpareKeyInventoryEntity(
            unitCode = unitCode,
            officeKeyCount = ((data["officeKeyCount"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            lastMovementType = (data["lastMovementType"] as? String).orEmpty().ifBlank { SpareKeyMovementType.MANUAL_ADJUST },
            lastKeyDelta = (data["lastKeyDelta"] as? Number)?.toInt() ?: 0,
            lastRelatedKeySi = (data["lastRelatedKeySi"] as? Number)?.toInt(),
            notes = (data["notes"] as? String).orEmpty(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToKahramaaReadingEntity(doc: DocumentSnapshot): KahramaaReadingEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val unitCode = normalizeSpareUnitCode((data["unitCode"] as? String).orEmpty())
        if (unitCode.isBlank()) return null
        val dateRes = OpsDateTime.normalizeLegacyDate((data["readingDateIso"] as? String).orEmpty())
        val elecMeter = (data["electricMeterNumber"] as? String).orEmpty().trim()
        val elecReading = (data["electricReadingKwh"] as? String).orEmpty().trim()
        val waterMeter = (data["waterMeterNumber"] as? String).orEmpty().trim()
        val waterReading = (data["waterReadingM3"] as? String).orEmpty().trim()
        return KahramaaReadingEntity(
            id = id,
            unitCode = unitCode,
            page2UnitLabel = (data["page2UnitLabel"] as? String).orEmpty().trim(),
            clusterArea = (data["clusterArea"] as? String).orEmpty().trim(),
            buildingNo = (data["buildingNo"] as? String).orEmpty().trim(),
            apartmentNo = (data["apartmentNo"] as? String).orEmpty().trim(),
            movementType = KahramaaMovementType.normalize((data["movementType"] as? String).orEmpty()),
            readingDateIso = dateRes.value,
            readingDateOrdinal = (data["readingDateOrdinal"] as? String).orEmpty().trim(),
            parentMeterNumber = (data["parentMeterNumber"] as? String).orEmpty().trim(),
            electricMeterNumber = elecMeter,
            electricReadingKwh = elecReading,
            waterMeterNumber = waterMeter,
            waterReadingM3 = waterReading,
            electricPhotoPath = (data["electricPhotoPath"] as? String).orEmpty(),
            waterPhotoPath = (data["waterPhotoPath"] as? String).orEmpty(),
            electricPhotoCloudPath = (data["electricPhotoCloudPath"] as? String).orEmpty(),
            waterPhotoCloudPath = (data["waterPhotoCloudPath"] as? String).orEmpty(),
            pdfLocalPath = (data["pdfLocalPath"] as? String).orEmpty(),
            pdfCloudPath = (data["pdfCloudPath"] as? String).orEmpty(),
            representativeName = (data["representativeName"] as? String).orEmpty().trim(),
            notes = (data["notes"] as? String).orEmpty().trim(),
            dateNeedsReview = dateRes.needsReview,
            needsReview = elecMeter.isBlank() || elecReading.isBlank() || waterMeter.isBlank() || waterReading.isBlank(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToKahramaaEntity(doc: DocumentSnapshot): KahramaaAccountEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val unitCode = normalizeSpareUnitCode((data["unitCode"] as? String).orEmpty().ifBlank { doc.id })
        if (unitCode.isBlank()) return null
        val km = (data["kahramaaNumber"] as? String).orEmpty().trim()
        val elec = (data["electricityMeterNumber"] as? String).orEmpty().trim()
        val water = (data["waterMeterNumber"] as? String).orEmpty().trim()
        return KahramaaAccountEntity(
            unitCode = unitCode,
            kahramaaNumber = km,
            electricityMeterNumber = elec,
            waterMeterNumber = water,
            accountHolderName = (data["accountHolderName"] as? String).orEmpty().trim(),
            status = (data["status"] as? String).orEmpty().trim(),
            notes = (data["notes"] as? String).orEmpty().trim(),
            dateNeedsReview = false,
            needsReview = km.isBlank() && elec.isBlank() && water.isBlank(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToVisitorEntity(doc: DocumentSnapshot): VisitorDayEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val rawDate = (data["dateIso"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val dateRes = OpsDateTime.normalizeLegacyDate(rawDate)
        val iso = dateRes.value.ifBlank { rawDate }
        val display = if (dateRes.isIso) {
            OpsDateTime.formatForDisplay(iso)
        } else {
            (data["displayDate"] as? String).orEmpty().ifBlank { iso }
        }
        return VisitorDayEntity(
            dateIso = iso,
            displayDate = display,
            monthKey = OpsDateTime.monthKeyOf(iso) ?: (data["monthKey"] as? String).orEmpty(),
            visitorCount = (data["visitorCount"] as? Number)?.toInt() ?: 0,
            viewingCount = (data["viewingCount"] as? Number)?.toInt() ?: 0,
            flatDetails = (data["flatDetails"] as? String).orEmpty(),
            notes = (data["notes"] as? String).orEmpty(),
            dateNeedsReview = dateRes.needsReview,
            needsReview = dateRes.needsReview,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToMaintenanceEntity(doc: DocumentSnapshot): MaintenanceRequestEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val sn = (data["sn"] as? Number)?.toInt() ?: doc.id.toIntOrNull() ?: return null
        val dateRes = OpsDateTime.normalizeLegacyDate((data["date"] as? String).orEmpty())
        val names = (data["names"] as? String).orEmpty()
        val details = (data["requestDetails"] as? String).orEmpty()
        return MaintenanceRequestEntity(
            sn = sn,
            date = dateRes.value,
            names = names,
            phoneNumber = (data["phoneNumber"] as? String).orEmpty(),
            workOrderNumber = (data["workOrderNumber"] as? String).orEmpty(),
            qidNumber = (data["qidNumber"] as? String).orEmpty(),
            flatDetails = (data["flatDetails"] as? String).orEmpty(),
            requestDetails = details,
            dateNeedsReview = dateRes.needsReview,
            needsReview = names.isBlank() || details.isBlank(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToWorkOrderEntity(doc: DocumentSnapshot): WorkOrderEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val sn = (data["sn"] as? Number)?.toInt() ?: doc.id.toIntOrNull() ?: return null
        val dateRes = OpsDateTime.normalizeLegacyDate((data["requestDate"] as? String).orEmpty())
        val woNum = WorkOrderNumberNormalizer.normalize((data["workOrderNumber"] as? String).orEmpty())
        val desc = (data["description"] as? String).orEmpty()
        val remarks = (data["remarks"] as? String).orEmpty()
        val category = (data["category"] as? String).orEmpty().ifBlank {
            WorkOrderCategory.inferFromText(desc, remarks)
        }
        val raw = WorkOrderEntity(
            sn = sn,
            workOrderNumber = woNum,
            requestDate = dateRes.value,
            category = category,
            flatUnitLocation = (data["flatUnitLocation"] as? String).orEmpty(),
            tenantName = (data["tenantName"] as? String).orEmpty(),
            phoneNumber = (data["phoneNumber"] as? String).orEmpty(),
            qidNumber = (data["qidNumber"] as? String).orEmpty(),
            description = desc,
            requestedVia = (data["requestedVia"] as? String).orEmpty().ifBlank { "Waseef Landline" },
            pmRepName = WorkOrderReps.canonicalPmRep((data["pmRepName"] as? String).orEmpty()).ifBlank { WorkOrderReps.MR_SHAJITH },
            pmSigned = (data["pmSigned"] as? Boolean) ?: false,
            pmSignedDate = (data["pmSignedDate"] as? String).orEmpty(),
            tenantSigned = (data["tenantSigned"] as? Boolean) ?: false,
            tenantSignedDate = (data["tenantSignedDate"] as? String).orEmpty(),
            handedToName = (data["handedToName"] as? String).orEmpty().ifBlank { WorkOrderReps.MR_SANDEEP },
            handedOver = (data["handedOver"] as? Boolean) ?: false,
            handedOverDate = (data["handedOverDate"] as? String).orEmpty(),
            remarks = remarks,
            dateNeedsReview = dateRes.needsReview,
            needsReview = woNum.isBlank(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
        return WorkOrderStatusHelper.applyClosedCompletion(
            wo = raw,
            statusText = (data["status"] as? String).orEmpty(),
            closedFlag = (data["closed"] as? Boolean) ?: (data["isClosed"] as? Boolean) ?: false
        )
    }

    private fun docToSportsEntity(doc: DocumentSnapshot): SportsBookingEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val sn = (data["sn"] as? Number)?.toInt() ?: doc.id.toIntOrNull() ?: return null
        val dateRes = OpsDateTime.normalizeLegacyDate((data["date"] as? String).orEmpty())
        val sport = (data["sport"] as? String).orEmpty().trim().uppercase()
        val duration = (data["durationPlayed"] as? Number)?.toDouble() ?: 0.0
        val nameVal = (data["name"] as? String).orEmpty()
        val validSport = sport == "FOOTBALL" || sport == "PADEL"
        return SportsBookingEntity(
            sn = sn,
            sport = sport,
            date = dateRes.value,
            time = (data["time"] as? String).orEmpty(),
            name = nameVal,
            unitDetails = (data["unitDetails"] as? String).orEmpty(),
            discount = (data["discount"] as? String).orEmpty(),
            referenceNo = (data["referenceNo"] as? String).orEmpty(),
            durationPlayed = duration,
            remarks = (data["remarks"] as? String).orEmpty(),
            attachmentPath = data["attachmentPath"] as? String,
            attachmentCloudPath = (data["attachmentCloudPath"] as? String).orEmpty(),
            dateNeedsReview = dateRes.needsReview,
            needsReview = !validSport || duration <= 0.0 || nameVal.isBlank(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToReminderEntity(doc: DocumentSnapshot): OpsReminderEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        return OpsReminderEntity(
            id = id,
            type = (data["type"] as? String).orEmpty().ifBlank { ReminderType.KEY_NEXT_DAY },
            title = (data["title"] as? String).orEmpty(),
            message = (data["message"] as? String).orEmpty(),
            relatedKeySi = (data["relatedKeySi"] as? Number)?.toInt(),
            scheduledAtMillis = (data["scheduledAtMillis"] as? Number)?.toLong() ?: OpsDateTime.nowMillis(),
            snoozedUntilMillis = (data["snoozedUntilMillis"] as? Number)?.toLong(),
            isDone = (data["done"] as? Boolean) ?: false,
            checklistMask = (data["checklistMask"] as? Number)?.toInt() ?: 0,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToInspectionEntity(doc: DocumentSnapshot): InspectionReportEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val dateRes = OpsDateTime.normalizeLegacyDate((data["inspectionDate"] as? String).orEmpty())
        return InspectionReportEntity(
            id = id,
            buildingName = (data["buildingName"] as? String).orEmpty(),
            inspectionDate = dateRes.value,
            inspectorName = (data["inspectorName"] as? String).orEmpty(),
            itemCount = (data["itemCount"] as? Number)?.toInt() ?: 0,
            summaryNote = (data["summaryNote"] as? String).orEmpty(),
            localFilePath = (data["localFilePath"] as? String).orEmpty(),
            driveFileId = (data["driveFileId"] as? String).orEmpty(),
            attachmentCloudPath = (data["attachmentCloudPath"] as? String).orEmpty(),
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            dateNeedsReview = dateRes.needsReview,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToDispatchEntity(doc: DocumentSnapshot): ReportDispatchEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        return ReportDispatchEntity(
            id = id,
            reportType = (data["reportType"] as? String).orEmpty().ifBlank { "WEEKLY" },
            subject = (data["subject"] as? String).orEmpty(),
            periodLabel = (data["periodLabel"] as? String).orEmpty(),
            recipientsTo = (data["recipientsTo"] as? String).orEmpty(),
            recipientsCc = (data["recipientsCc"] as? String).orEmpty(),
            attachmentNames = (data["attachmentNames"] as? String).orEmpty(),
            localPaths = (data["localPaths"] as? String).orEmpty(),
            driveStatus = (data["driveStatus"] as? String).orEmpty(),
            attachmentCloudPath = (data["attachmentCloudPath"] as? String).orEmpty(),
            dispatchChannel = (data["dispatchChannel"] as? String).orEmpty().ifBlank { "LOCAL_ARCHIVE" },
            sentAtMillis = (data["sentAtMillis"] as? Number)?.toLong() ?: 0L,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedBy = (data["updatedBy"] as? String).orEmpty(),
            isDeleted = (data["isDeleted"] as? Boolean) ?: false,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong(),
            deletedBy = (data["deletedBy"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToAuditEntity(doc: DocumentSnapshot): AuditLogEntity? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        val id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        return AuditLogEntity(
            id = id,
            entityType = (data["entityType"] as? String).orEmpty(),
            entityKey = (data["entityKey"] as? String).orEmpty(),
            action = (data["action"] as? String).orEmpty(),
            actorUid = (data["actorUid"] as? String).orEmpty(),
            actorLabel = (data["actorLabel"] as? String).orEmpty(),
            timestampMillis = (data["timestampMillis"] as? Number)?.toLong() ?: 0L,
            oldValueJson = (data["oldValueJson"] as? String).orEmpty(),
            newValueJson = (data["newValueJson"] as? String).orEmpty(),
            summary = (data["summary"] as? String).orEmpty(),
            syncStatus = SyncStatus.SYNCED
        )
    }

    private fun docToDriveMasterConfig(doc: DocumentSnapshot): DriveMasterConfig? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        return DriveMasterConfig(
            folderId = (data["folderId"] as? String).orEmpty(),
            folderName = (data["folderName"] as? String).orEmpty().ifBlank { GoogleWorkspaceService.DRIVE_ROOT_FOLDER },
            masterFileId = (data["masterFileId"] as? String).orEmpty(),
            masterFileName = (data["masterFileName"] as? String).orEmpty(),
            webViewLink = (data["webViewLink"] as? String).orEmpty(),
            headRevisionId = (data["headRevisionId"] as? String).orEmpty(),
            driveModifiedTime = (data["driveModifiedTime"] as? String).orEmpty(),
            uploaderEmail = (data["uploaderEmail"] as? String).orEmpty(),
            rowFingerprint = (data["rowFingerprint"] as? String).orEmpty(),
            autoMirrorEnabled = (data["autoMirrorEnabled"] as? Boolean) ?: true,
            lastUpdatedByEmail = (data["lastUpdatedByEmail"] as? String).orEmpty(),
            lastUpdatedAtMillis = (data["lastUpdatedAtMillis"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun docToDigestConfig(doc: DocumentSnapshot): DigestConfig? {
        val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
        return DigestConfig(
            enabled = (data["enabled"] as? Boolean) ?: true,
            hourQatar = (data["hourQatar"] as? Number)?.toInt() ?: 19,
            minuteQatar = (data["minuteQatar"] as? Number)?.toInt() ?: 0,
            recipientEmail = (data["recipientEmail"] as? String).orEmpty().ifBlank { "mukuriac1@gmail.com" },
            includeXlsxAttachment = (data["includeXlsxAttachment"] as? Boolean) ?: true,
            lastSentDateIso = (data["lastSentDateIso"] as? String).orEmpty(),
            lastSentAtMillis = (data["lastSentAtMillis"] as? Number)?.toLong() ?: 0L,
            lastSummary = (data["lastSummary"] as? String).orEmpty(),
            updatedByEmail = (data["updatedByEmail"] as? String).orEmpty()
        )
    }

    companion object {
        const val DEFAULT_WORKSPACE_ID = "masaken_mesaimeer_main"
        const val ROLE_ADMIN = "admin"
        const val ROLE_OPERATOR = "operator"
        const val ROLE_VIEWER = "viewer"
        const val ROLE_REVOKED = "revoked"
        val VALID_ROLES = setOf(ROLE_ADMIN, ROLE_OPERATOR, ROLE_VIEWER)
        val VALID_REPORT_TYPES = setOf("INSPECTION", "WEEKLY", "MONTHLY", "DAILY_DIGEST", "KAHRAMAA")
        val VALID_DISPATCH_CHANNELS = setOf(
            "GMAIL_API",
            "EMAIL_INTENT",
            "MAIL_APP_INTENT",
            "LOCAL_ARCHIVE",
            "DRIVE_ARCHIVE_ONLY"
        )

        fun normalizeStatus(raw: String): String =
            KeyStatus.canonicalOrNull(raw) ?: raw.trim()

        fun shouldApplyRemote(localUpdatedAtMillis: Long?, remoteUpdatedAtMillis: Long): Boolean =
            localUpdatedAtMillis == null || remoteUpdatedAtMillis >= localUpdatedAtMillis
    }
}
