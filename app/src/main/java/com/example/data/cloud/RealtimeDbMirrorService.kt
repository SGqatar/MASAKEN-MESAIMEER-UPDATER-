package com.example.data.cloud

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.OpsDateTime
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.rtdbDataStore by preferencesDataStore(name = "masaken_rtdb_mirror")

sealed interface RtdbSyncState {
    data object Unconfigured : RtdbSyncState
    data object Syncing : RtdbSyncState
    data class Synced(val lastSyncedLabel: String, val countsLabel: String) : RtdbSyncState
    data class Error(val message: String) : RtdbSyncState
}

/**
 * Mirrors Masaken Mesaimeer's operational datasets (`sportsBookings`, `keyRegister`, `pmVisitors`)
 * using the official Firebase Realtime Database SDK with authenticated verified sessions under
 * `/workspaces/masaken_mesaimeer_main/rtdbMirror`.
 */
class RealtimeDbMirrorService(
    private val context: Context,
    private val auth: FirebaseAuth,
    private val roleProvider: () -> String = { FirestoreSyncRepository.ROLE_OPERATOR }
) {
    companion object {
        private val KEY_RTDB_URL = stringPreferencesKey("rtdb_database_url")
        private val HOST_PATTERN = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+$")
        private const val WORKSPACE_ADMINS_PATH = "workspaces/${FirestoreSyncRepository.DEFAULT_WORKSPACE_ID}/admins"
        private const val WORKSPACE_MIRROR_PATH = "workspaces/${FirestoreSyncRepository.DEFAULT_WORKSPACE_ID}/rtdbMirror"

        fun isRoleAllowedToPush(role: String): Boolean {
            val normalized = role.trim().lowercase(Locale.ROOT)
            return normalized == FirestoreSyncRepository.ROLE_ADMIN ||
                normalized == FirestoreSyncRepository.ROLE_OPERATOR
        }

        fun validateRtdbUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) return null
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                val host = uri.host?.lowercase(Locale.ROOT)
                val path = uri.path.orEmpty()
                val isFirebaseHost = host != null &&
                    HOST_PATTERN.matches(host) &&
                    ((host.endsWith(".firebaseio.com") && host.length > ".firebaseio.com".length) ||
                        (host.endsWith(".firebasedatabase.app") && host.length > ".firebasedatabase.app".length))
                if (scheme == "https" &&
                    uri.userInfo == null &&
                    uri.port == -1 &&
                    uri.query == null &&
                    uri.fragment == null &&
                    (path.isEmpty() || path == "/") &&
                    isFirebaseHost
                ) {
                    "https://$host"
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    val rtdbUrlFlow: Flow<String> = context.rtdbDataStore.data.map { prefs ->
        prefs[KEY_RTDB_URL].orEmpty()
    }

    private val _syncState = MutableStateFlow<RtdbSyncState>(RtdbSyncState.Unconfigured)
    val syncState: StateFlow<RtdbSyncState> = _syncState.asStateFlow()

    suspend fun saveRtdbUrl(url: String): Result<Unit> {
        val raw = url.trim()
        if (raw.isBlank()) {
            context.rtdbDataStore.edit { prefs ->
                prefs[KEY_RTDB_URL] = ""
            }
            _syncState.value = RtdbSyncState.Unconfigured
            return Result.success(Unit)
        }
        val validated = validateRtdbUrl(raw)
            ?: return Result.failure(
                IllegalArgumentException("Enter a valid HTTPS Firebase Realtime Database URL (*.firebaseio.com or *.firebasedatabase.app).")
            )
        context.rtdbDataStore.edit { prefs ->
            prefs[KEY_RTDB_URL] = validated
        }
        return Result.success(Unit)
    }

    suspend fun clearForWipe() {
        context.rtdbDataStore.edit { it.clear() }
        _syncState.value = RtdbSyncState.Unconfigured
    }

    suspend fun pushAllDatasets(
        keys: List<KeyRegisterEntity>,
        visitors: List<VisitorDayEntity>,
        sports: List<SportsBookingEntity>
    ): Result<String> = withContext(Dispatchers.IO) {
        val storedUrl = rtdbUrlFlow.first().trim().trimEnd('/')
        if (storedUrl.isBlank()) {
            _syncState.value = RtdbSyncState.Unconfigured
            return@withContext Result.failure(
                IllegalStateException("Realtime Database URL not configured yet. Tap RTDB Settings on Home to link your .firebaseio.com URL.")
            )
        }
        val baseUrl = validateRtdbUrl(storedUrl)
        if (baseUrl == null) {
            val err = "Realtime Database URL must be a valid https://*.firebaseio.com or *.firebasedatabase.app host."
            _syncState.value = RtdbSyncState.Error(err)
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        val currentUser = auth.currentUser
        if (currentUser == null || !currentUser.isEmailVerified) {
            val err = "Verified staff sign-in is required to sync Realtime Database."
            _syncState.value = RtdbSyncState.Error(err)
            return@withContext Result.failure(IllegalStateException(err))
        }

        val role = roleProvider().trim().lowercase(Locale.ROOT)
        if (!isRoleAllowedToPush(role)) {
            val err = "Read-only viewers cannot push data to the Realtime Database mirror."
            _syncState.value = RtdbSyncState.Error(err)
            return@withContext Result.failure(SecurityException(err))
        }

        _syncState.value = RtdbSyncState.Syncing
        try {
            val nowMillis = OpsDateTime.nowMillis()
            val timeLabel = SimpleDateFormat("dd-MMM hh:mm a", Locale.US).apply {
                timeZone = OpsDateTime.QATAR_TZ
            }.format(Date(nowMillis))

            val payload = buildMirrorPayloadMap(
                nowMillis = nowMillis,
                timeLabel = timeLabel,
                keys = keys,
                visitors = visitors,
                sports = sports
            )

            val db = FirebaseDatabase.getInstance(baseUrl)
            if (role == FirestoreSyncRepository.ROLE_ADMIN) {
                val adminRef = db.getReference("$WORKSPACE_ADMINS_PATH/${currentUser.uid}")
                runCatching {
                    val adminsEmpty = !db.getReference(WORKSPACE_ADMINS_PATH).get().await().exists()
                    if (adminsEmpty) {
                        adminRef.setValue(true).await()
                    }
                }
            }

            db.getReference(WORKSPACE_MIRROR_PATH)
                .setValue(payload)
                .await()

            val summary = "${sports.size} Sports • ${keys.size} Keys • ${visitors.size} Visitor Days"
            _syncState.value = RtdbSyncState.Synced(lastSyncedLabel = timeLabel, countsLabel = summary)
            Result.success("Synced to Realtime DB ($summary)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Realtime DB sync failed (offline)."
            _syncState.value = RtdbSyncState.Error(msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    private fun buildMirrorPayloadMap(
        nowMillis: Long,
        timeLabel: String,
        keys: List<KeyRegisterEntity>,
        visitors: List<VisitorDayEntity>,
        sports: List<SportsBookingEntity>
    ): Map<String, Any> {
        val football = sports.filter { it.sport.equals("FOOTBALL", ignoreCase = true) }
        val padel = sports.filter { it.sport.equals("PADEL", ignoreCase = true) }

        val sportsItems = sports.sortedBy { it.sn }.associate { b ->
            b.sn.toString() to mapOf(
                "sn" to b.sn,
                "sport" to b.sport,
                "date" to b.date,
                "time" to b.time,
                "name" to b.name,
                "unitDetails" to b.unitDetails,
                "discount" to b.discount,
                "referenceNo" to b.referenceNo,
                "durationPlayed" to b.durationPlayed,
                "remarks" to b.remarks
            )
        }

        val keyItems = keys.sortedBy { it.si }.associate { k ->
            k.si.toString() to mapOf(
                "si" to k.si,
                "dateOut" to k.dateOut,
                "timeOut" to k.timeOut,
                "flatUnitLocation" to k.flatUnitLocation,
                "keyCardType" to k.keyCardType,
                "purpose" to k.purpose,
                "issuedBy" to k.issuedBy,
                "issuedTo" to k.issuedTo,
                "qidOrNote" to k.qidOrNote,
                "dateIn" to k.dateIn,
                "timeIn" to k.timeIn,
                "returnedBy" to k.returnedBy,
                "remarks" to k.remarks,
                "status" to k.status,
                "isUnreturnedAlert" to k.isUnreturnedAlert,
                "isCurrentMonthUnreturnedAlert" to k.isCurrentMonthUnreturnedAlert,
                "isMoveInPendingTCode" to k.isMoveInPendingTCode,
                "updatedAtMillis" to k.updatedAtMillis
            )
        }

        val visitorItems = visitors.sortedBy { it.dateIso }.associate { v ->
            v.dateIso to mapOf(
                "dateIso" to v.dateIso,
                "displayDate" to v.displayDate,
                "monthKey" to v.monthKey,
                "visitorCount" to v.visitorCount,
                "viewingCount" to v.viewingCount,
                "flatDetails" to v.flatDetails,
                "notes" to v.notes
            )
        }

        val updatedThrough = OpsDateTime.todayDisplay(nowMillis)
        return mapOf(
            "syncedAtMillis" to nowMillis,
            "syncedAtDisplay" to timeLabel,
            "sportsBookings" to mapOf(
                "summary" to mapOf(
                    "totalBookings" to sports.size,
                    "footballCount" to football.size,
                    "footballHours" to football.sumOf { it.durationPlayed },
                    "padelCount" to padel.size,
                    "padelHours" to padel.sumOf { it.durationPlayed },
                    "totalHours" to sports.sumOf { it.durationPlayed },
                    "updatedThrough" to updatedThrough
                ),
                "items" to sportsItems
            ),
            "keyRegister" to mapOf(
                "summary" to mapOf(
                    "totalRows" to keys.size,
                    "currentMonthRedAlertCount" to keys.count { it.isCurrentMonthUnreturnedAlert },
                    "backlogRedAlertCount" to keys.count { it.isUnreturnedAlert && !it.isCurrentMonthUnreturnedAlert },
                    "redAlertCount" to keys.count { it.isUnreturnedAlert },
                    "moveInPendingTCodeCount" to keys.count { it.isMoveInPendingTCode },
                    "updatedThrough" to updatedThrough
                ),
                "items" to keyItems
            ),
            "pmVisitors" to mapOf(
                "summary" to mapOf(
                    "daysLogged" to visitors.size,
                    "totalVisitors" to visitors.sumOf { it.visitorCount },
                    "totalViewings" to visitors.sumOf { it.viewingCount },
                    "updatedThrough" to updatedThrough
                ),
                "items" to visitorItems
            )
        )
    }
}
