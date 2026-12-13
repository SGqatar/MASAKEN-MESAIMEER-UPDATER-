package com.example.data.sync

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.db.AuditLogEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.OpsReminderEntity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupRecordInfo(
    val id: String,
    val jsonFile: File,
    val xlsxFile: File?,
    val createdAtMillis: Long,
    val displayTime: String,
    val reason: String,
    val isPreImport: Boolean,
    val sizeBytes: Long,
    val recordSummary: String
)

data class RestoreSummary(
    val restoredKeys: Int,
    val restoredVisitors: Int,
    val restoredMaintenance: Int,
    val restoredSports: Int,
    val restoredSpareKeys: Int = 0,
    val restoredKahramaa: Int = 0,
    val safetySnapshotPath: String,
    val restoredWorkOrders: Int = 0
)

/**
 * Manages daily and pre-import JSON + XLSX backups in app-private storage (`filesDir/backups`),
 * keeping the newest 30 daily/manual backups and up to 15 pre-import rollback snapshots.
 */
class BackupRestoreManager(
    private val context: Context,
    private val db: MasakenDatabase
) {
    val backupsDir: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    private fun stampFormatter() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).apply {
        timeZone = OpsDateTime.QATAR_TZ
    }

    private fun displayFormatter() = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).apply {
        timeZone = OpsDateTime.QATAR_TZ
    }

    suspend fun createBackup(
        reason: String = "manual",
        isPreImport: Boolean = false
    ): BackupRecordInfo = withContext(Dispatchers.IO) {
        val now = OpsDateTime.nowMillis()
        val stamp = stampFormatter().format(Date(now))
        val cleanReason = reason.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "backup" }
        val prefix = if (isPreImport) "pre_import" else "backup"
        val baseName = "${prefix}_${stamp}_$cleanReason"

        val keys = db.keyRegisterDao().getAllIncludingDeletedOnce()
        val visitors = db.visitorDayDao().getAllIncludingDeletedOnce()
        val maintenance = db.maintenanceRequestDao().getAllIncludingDeletedOnce()
        val workOrders = db.workOrderDao().getAllIncludingDeletedOnce()
        val sports = db.sportsBookingDao().getAllIncludingDeletedOnce()
        val reminders = db.opsReminderDao().getAllIncludingDeletedOnce()
        val spareKeys = db.spareKeyDao().getAllIncludingDeletedOnce()
        val kahramaaAccounts = db.kahramaaDao().getAllIncludingDeletedOnce()
        val kahramaaReadings = db.kahramaaReadingDao().getAllIncludingDeletedOnce()
        val auditLogs = db.auditLogDao().getAllOnce()

        val jsonRoot = JSONObject().apply {
            put("schemaVersion", 9)
            put("property", "Masaken Mesaimeer")
            put("reason", cleanReason)
            put("isPreImport", isPreImport)
            put("exportedAtMillis", now)
            put("keyRegister", JSONArray().apply {
                keys.forEach { k ->
                    put(JSONObject().apply {
                        put("si", k.si)
                        put("dateOut", k.dateOut)
                        put("timeOut", k.timeOut)
                        put("flatUnitLocation", k.flatUnitLocation)
                        put("keyCardType", k.keyCardType)
                        put("purpose", k.purpose)
                        put("issuedBy", k.issuedBy)
                        put("issuedTo", k.issuedTo)
                        put("qidOrNote", k.qidOrNote)
                        put("dateIn", k.dateIn)
                        put("timeIn", k.timeIn)
                        put("returnedBy", k.returnedBy)
                        put("remarks", k.remarks)
                        put("status", k.status)
                        put("workOrderNumber", k.workOrderNumber)
                        put("dateNeedsReview", k.dateNeedsReview)
                        put("needsReview", k.needsReview)
                        put("createdAtMillis", k.createdAtMillis)
                        put("updatedAtMillis", k.updatedAtMillis)
                        put("updatedBy", k.updatedBy)
                        put("isDeleted", k.isDeleted)
                        put("deletedAtMillis", k.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", k.deletedBy)
                    })
                }
            })
            put("pmVisitors", JSONArray().apply {
                visitors.forEach { v ->
                    put(JSONObject().apply {
                        put("dateIso", v.dateIso)
                        put("displayDate", v.displayDate)
                        put("monthKey", v.monthKey)
                        put("visitorCount", v.visitorCount)
                        put("viewingCount", v.viewingCount)
                        put("flatDetails", v.flatDetails)
                        put("notes", v.notes)
                        put("dateNeedsReview", v.dateNeedsReview)
                        put("needsReview", v.needsReview)
                        put("createdAtMillis", v.createdAtMillis)
                        put("updatedAtMillis", v.updatedAtMillis)
                        put("updatedBy", v.updatedBy)
                        put("isDeleted", v.isDeleted)
                        put("deletedAtMillis", v.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", v.deletedBy)
                    })
                }
            })
            put("maintenanceLog", JSONArray().apply {
                maintenance.forEach { m ->
                    put(JSONObject().apply {
                        put("sn", m.sn)
                        put("date", m.date)
                        put("names", m.names)
                        put("phoneNumber", m.phoneNumber)
                        put("workOrderNumber", m.workOrderNumber)
                        put("qidNumber", m.qidNumber)
                        put("flatDetails", m.flatDetails)
                        put("requestDetails", m.requestDetails)
                        put("dateNeedsReview", m.dateNeedsReview)
                        put("needsReview", m.needsReview)
                        put("createdAtMillis", m.createdAtMillis)
                        put("updatedAtMillis", m.updatedAtMillis)
                        put("updatedBy", m.updatedBy)
                        put("isDeleted", m.isDeleted)
                        put("deletedAtMillis", m.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", m.deletedBy)
                    })
                }
            })
            put("workOrders", JSONArray().apply {
                workOrders.forEach { wo ->
                    put(JSONObject().apply {
                        put("sn", wo.sn)
                        put("workOrderNumber", wo.workOrderNumber)
                        put("requestDate", wo.requestDate)
                        put("category", wo.category)
                        put("flatUnitLocation", wo.flatUnitLocation)
                        put("tenantName", wo.tenantName)
                        put("phoneNumber", wo.phoneNumber)
                        put("qidNumber", wo.qidNumber)
                        put("description", wo.description)
                        put("requestedVia", wo.requestedVia)
                        put("pmRepName", wo.pmRepName)
                        put("pmSigned", wo.pmSigned)
                        put("pmSignedDate", wo.pmSignedDate)
                        put("tenantSigned", wo.tenantSigned)
                        put("tenantSignedDate", wo.tenantSignedDate)
                        put("handedToName", wo.handedToName)
                        put("handedOver", wo.handedOver)
                        put("handedOverDate", wo.handedOverDate)
                        put("remarks", wo.remarks)
                        put("dateNeedsReview", wo.dateNeedsReview)
                        put("needsReview", wo.needsReview)
                        put("createdAtMillis", wo.createdAtMillis)
                        put("updatedAtMillis", wo.updatedAtMillis)
                        put("updatedBy", wo.updatedBy)
                        put("isDeleted", wo.isDeleted)
                        put("deletedAtMillis", wo.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", wo.deletedBy)
                    })
                }
            })
            put("padelFootball", JSONArray().apply {
                sports.forEach { s ->
                    put(JSONObject().apply {
                        put("sn", s.sn)
                        put("sport", s.sport)
                        put("date", s.date)
                        put("time", s.time)
                        put("name", s.name)
                        put("unitDetails", s.unitDetails)
                        put("discount", s.discount)
                        put("referenceNo", s.referenceNo)
                        put("durationPlayed", s.durationPlayed)
                        put("remarks", s.remarks)
                        put("attachmentPath", s.attachmentPath ?: "")
                        put("attachmentCloudPath", s.attachmentCloudPath)
                        put("dateNeedsReview", s.dateNeedsReview)
                        put("needsReview", s.needsReview)
                        put("createdAtMillis", s.createdAtMillis)
                        put("updatedAtMillis", s.updatedAtMillis)
                        put("updatedBy", s.updatedBy)
                        put("isDeleted", s.isDeleted)
                        put("deletedAtMillis", s.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", s.deletedBy)
                    })
                }
            })
            put("reminders", JSONArray().apply {
                reminders.forEach { r ->
                    put(JSONObject().apply {
                        put("id", r.id)
                        put("type", r.type)
                        put("title", r.title)
                        put("message", r.message)
                        put("relatedKeySi", r.relatedKeySi ?: JSONObject.NULL)
                        put("scheduledAtMillis", r.scheduledAtMillis)
                        put("snoozedUntilMillis", r.snoozedUntilMillis ?: JSONObject.NULL)
                        put("isDone", r.isDone)
                        put("checklistMask", r.checklistMask)
                        put("createdAtMillis", r.createdAtMillis)
                        put("updatedAtMillis", r.updatedAtMillis)
                        put("updatedBy", r.updatedBy)
                        put("isDeleted", r.isDeleted)
                    })
                }
            })
            put("spareKeys", JSONArray().apply {
                spareKeys.forEach { sp ->
                    put(JSONObject().apply {
                        put("unitCode", sp.unitCode)
                        put("officeKeyCount", sp.officeKeyCount)
                        put("lastMovementType", sp.lastMovementType)
                        put("lastKeyDelta", sp.lastKeyDelta)
                        put("lastRelatedKeySi", sp.lastRelatedKeySi ?: JSONObject.NULL)
                        put("notes", sp.notes)
                        put("createdAtMillis", sp.createdAtMillis)
                        put("updatedAtMillis", sp.updatedAtMillis)
                        put("updatedBy", sp.updatedBy)
                        put("isDeleted", sp.isDeleted)
                        put("deletedAtMillis", sp.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", sp.deletedBy)
                    })
                }
            })
            put("kahramaaAccounts", JSONArray().apply {
                kahramaaAccounts.forEach { km ->
                    put(JSONObject().apply {
                        put("unitCode", km.unitCode)
                        put("kahramaaNumber", km.kahramaaNumber)
                        put("electricityMeterNumber", km.electricityMeterNumber)
                        put("waterMeterNumber", km.waterMeterNumber)
                        put("accountHolderName", km.accountHolderName)
                        put("status", km.status)
                        put("notes", km.notes)
                        put("needsReview", km.needsReview)
                        put("createdAtMillis", km.createdAtMillis)
                        put("updatedAtMillis", km.updatedAtMillis)
                        put("updatedBy", km.updatedBy)
                        put("isDeleted", km.isDeleted)
                        put("deletedAtMillis", km.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", km.deletedBy)
                    })
                }
            })
            put("kahramaaReadings", JSONArray().apply {
                kahramaaReadings.forEach { kr ->
                    put(JSONObject().apply {
                        put("id", kr.id)
                        put("unitCode", kr.unitCode)
                        put("page2UnitLabel", kr.page2UnitLabel)
                        put("clusterArea", kr.clusterArea)
                        put("buildingNo", kr.buildingNo)
                        put("apartmentNo", kr.apartmentNo)
                        put("movementType", kr.movementType)
                        put("readingDateIso", kr.readingDateIso)
                        put("readingDateOrdinal", kr.readingDateOrdinal)
                        put("parentMeterNumber", kr.parentMeterNumber)
                        put("electricMeterNumber", kr.electricMeterNumber)
                        put("electricReadingKwh", kr.electricReadingKwh)
                        put("waterMeterNumber", kr.waterMeterNumber)
                        put("waterReadingM3", kr.waterReadingM3)
                        put("electricPhotoPath", kr.electricPhotoPath)
                        put("waterPhotoPath", kr.waterPhotoPath)
                        put("electricPhotoCloudPath", kr.electricPhotoCloudPath)
                        put("waterPhotoCloudPath", kr.waterPhotoCloudPath)
                        put("pdfLocalPath", kr.pdfLocalPath)
                        put("pdfCloudPath", kr.pdfCloudPath)
                        put("representativeName", kr.representativeName)
                        put("notes", kr.notes)
                        put("dateNeedsReview", kr.dateNeedsReview)
                        put("needsReview", kr.needsReview)
                        put("createdAtMillis", kr.createdAtMillis)
                        put("updatedAtMillis", kr.updatedAtMillis)
                        put("updatedBy", kr.updatedBy)
                        put("isDeleted", kr.isDeleted)
                        put("deletedAtMillis", kr.deletedAtMillis ?: JSONObject.NULL)
                        put("deletedBy", kr.deletedBy)
                    })
                }
            })
            put("auditLogCount", auditLogs.size)
        }

        val jsonFile = File(backupsDir, "$baseName.json")
        FileOutputStream(jsonFile).use { it.write(jsonRoot.toString(2).toByteArray(Charsets.UTF_8)) }

        var xlsxFile: File? = null
        if (!isPreImport) {
            val activeKeys = keys.filterNot { it.isDeleted }
            val activeVisitors = visitors.filterNot { it.isDeleted }
            val activeMaintenance = maintenance.filterNot { it.isDeleted }
            val activeWorkOrders = workOrders.filterNot { it.isDeleted }
            val activeSports = sports.filterNot { it.isDeleted }
            val activeSpareKeys = spareKeys.filterNot { it.isDeleted }
            val activeKahramaa = kahramaaAccounts.filterNot { it.isDeleted }
            val baos = ByteArrayOutputStream()
            XlsxEngine.writeAllWorkbooksXlsx(
                baos, activeKeys, activeVisitors, activeMaintenance, activeSports,
                activeSpareKeys, activeKahramaa, workOrders = activeWorkOrders
            )
            val xFile = File(backupsDir, "$baseName.xlsx")
            FileOutputStream(xFile).use { it.write(baos.toByteArray()) }
            xlsxFile = xFile
        }

        pruneBackups()

        val activeSummary = "${keys.count { !it.isDeleted }} Keys • ${workOrders.count { !it.isDeleted }} WOs • ${spareKeys.count { !it.isDeleted }} Spare Flats • ${kahramaaAccounts.count { !it.isDeleted }} Kahramaa • ${visitors.count { !it.isDeleted }} Days"
        BackupRecordInfo(
            id = baseName,
            jsonFile = jsonFile,
            xlsxFile = xlsxFile,
            createdAtMillis = now,
            displayTime = displayFormatter().format(Date(now)),
            reason = cleanReason,
            isPreImport = isPreImport,
            sizeBytes = jsonFile.length() + (xlsxFile?.length() ?: 0L),
            recordSummary = activeSummary
        )
    }

    suspend fun listBackups(): List<BackupRecordInfo> = withContext(Dispatchers.IO) {
        val files = backupsDir.listFiles()?.filter { it.isFile && it.extension.equals("json", true) }.orEmpty()
        files.map { jsonFile ->
            val baseName = jsonFile.nameWithoutExtension
            val xlsxFile = File(backupsDir, "$baseName.xlsx").takeIf { it.exists() }
            val isPreImport = baseName.startsWith("pre_import_")
            var reason = if (isPreImport) "pre_import" else "auto"
            var exportedAt = jsonFile.lastModified()
            var summary = ""
            try {
                val obj = JSONObject(jsonFile.readText(Charsets.UTF_8))
                reason = obj.optString("reason", reason)
                exportedAt = obj.optLong("exportedAtMillis", exportedAt)
                val k = obj.optJSONArray("keyRegister")?.length() ?: 0
                val wo = obj.optJSONArray("workOrders")?.length() ?: 0
                val v = obj.optJSONArray("pmVisitors")?.length() ?: 0
                val s = obj.optJSONArray("padelFootball")?.length() ?: 0
                summary = if (wo > 0) "$k Keys • $wo WOs • $v Days • $s Sports" else "$k Keys • $v Days • $s Sports"
            } catch (_: Exception) {
            }
            BackupRecordInfo(
                id = baseName,
                jsonFile = jsonFile,
                xlsxFile = xlsxFile,
                createdAtMillis = exportedAt,
                displayTime = displayFormatter().format(Date(exportedAt)),
                reason = reason,
                isPreImport = isPreImport,
                sizeBytes = jsonFile.length() + (xlsxFile?.length() ?: 0L),
                recordSummary = summary.ifBlank { "${jsonFile.length() / 1024} KB" }
            )
        }.sortedByDescending { it.createdAtMillis }
    }

    suspend fun restoreFromJsonFile(
        jsonFile: File,
        repository: OperationsRepository,
        isRollback: Boolean = false
    ): Result<RestoreSummary> = withContext(Dispatchers.IO) {
        try {
            if (!LocalFolderArchiveManager.isWithinAppStorage(context, jsonFile)) {
                return@withContext Result.failure(IllegalArgumentException("Blocked invalid backup file path."))
            }
            if (!jsonFile.exists() || !jsonFile.isFile) {
                return@withContext Result.failure(IllegalArgumentException("Backup file not found."))
            }
            if (jsonFile.length() > MAX_BACKUP_JSON_BYTES) {
                return@withContext Result.failure(IllegalArgumentException("Backup file exceeds maximum supported size."))
            }
            val text = jsonFile.readText(Charsets.UTF_8)
            restoreFromJsonText(text, repository, sourceLabel = jsonFile.name, isRollback = isRollback)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromJsonText(
        jsonText: String,
        repository: OperationsRepository,
        sourceLabel: String,
        isRollback: Boolean = false
    ): Result<RestoreSummary> = withContext(Dispatchers.IO) {
        try {
            val obj = JSONObject(jsonText)
            val safety = createBackup(reason = "pre_restore", isPreImport = true)

            val keys = parseKeys(obj.optJSONArray("keyRegister"))
            val visitors = parseVisitors(obj.optJSONArray("pmVisitors"))
            val maintenance = parseMaintenance(obj.optJSONArray("maintenanceLog"))
            val workOrders = parseWorkOrders(obj.optJSONArray("workOrders"))
            val sports = parseSports(obj.optJSONArray("padelFootball"))
            val reminders = parseReminders(obj.optJSONArray("reminders"))
            val spareKeys = parseSpareKeys(obj.optJSONArray("spareKeys"))
            val kahramaaAccounts = parseKahramaaAccounts(obj.optJSONArray("kahramaaAccounts"))
            val kahramaaReadings = parseKahramaaReadings(obj.optJSONArray("kahramaaReadings"))

            repository.restoreSnapshotTransaction(
                keys = keys,
                visitors = visitors,
                maintenance = maintenance,
                sports = sports,
                reminders = reminders,
                spareKeys = spareKeys,
                kahramaaAccounts = kahramaaAccounts,
                kahramaaReadings = kahramaaReadings,
                sourceLabel = sourceLabel,
                isRollback = isRollback,
                workOrders = workOrders
            )

            Result.success(
                RestoreSummary(
                    restoredKeys = keys.count { !it.isDeleted },
                    restoredVisitors = visitors.count { !it.isDeleted },
                    restoredMaintenance = maintenance.count { !it.isDeleted },
                    restoredSports = sports.count { !it.isDeleted },
                    restoredSpareKeys = spareKeys.count { !it.isDeleted },
                    restoredKahramaa = kahramaaAccounts.count { !it.isDeleted },
                    safetySnapshotPath = safety.jsonFile.absolutePath,
                    restoredWorkOrders = workOrders.count { !it.isDeleted }
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getShareUri(file: File): Uri? {
        if (!LocalFolderArchiveManager.isWithinAppStorage(context, file)) return null
        if (!file.exists() || !file.isFile) return null
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    companion object {
        private const val MAX_BACKUP_JSON_BYTES = 25L * 1024L * 1024L
    }

    fun pruneBackups(maxRegularBackups: Int = 30, maxPreImportSnapshots: Int = 15) {
        val allJson = backupsDir.listFiles()?.filter { it.isFile && it.extension.equals("json", true) }.orEmpty()
        val regular = allJson.filter { !it.name.startsWith("pre_import_") }.sortedByDescending { it.lastModified() }
        val preImport = allJson.filter { it.name.startsWith("pre_import_") }.sortedByDescending { it.lastModified() }

        regular.drop(maxRegularBackups).forEach { json ->
            val base = json.nameWithoutExtension
            json.delete()
            File(backupsDir, "$base.xlsx").delete()
        }
        preImport.drop(maxPreImportSnapshots).forEach { json ->
            json.delete()
        }
    }

    fun clearAllBackupsForWipe() {
        backupsDir.listFiles()?.forEach { it.delete() }
    }

    private fun parseKeys(arr: JSONArray?): List<KeyRegisterEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val outRes = OpsDateTime.normalizeLegacyDate(o.optString("dateOut"))
                val inRes = OpsDateTime.normalizeLegacyDate(o.optString("dateIn"))
                val rawStatus = o.optString("status").trim()
                val canonical = KeyStatus.canonicalOrNull(rawStatus) ?: rawStatus
                add(
                    KeyRegisterEntity(
                        si = o.optInt("si"),
                        dateOut = outRes.value,
                        timeOut = OpsDateTime.normalizeTime24h(o.optString("timeOut")),
                        flatUnitLocation = o.optString("flatUnitLocation"),
                        keyCardType = o.optString("keyCardType"),
                        purpose = o.optString("purpose"),
                        issuedBy = o.optString("issuedBy"),
                        issuedTo = o.optString("issuedTo"),
                        qidOrNote = o.optString("qidOrNote"),
                        dateIn = inRes.value,
                        timeIn = OpsDateTime.normalizeTime24h(o.optString("timeIn")),
                        returnedBy = o.optString("returnedBy"),
                        remarks = o.optString("remarks"),
                        status = canonical,
                        dateNeedsReview = outRes.needsReview || inRes.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false) || !KeyStatus.isKnownStatus(canonical),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING,
                        workOrderNumber = WorkOrderNumberNormalizer.normalize(o.optString("workOrderNumber"))
                    )
                )
            }
        }
    }

    private fun parseVisitors(arr: JSONArray?): List<VisitorDayEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawDate = o.optString("dateIso").ifBlank { o.optString("displayDate") }
                if (rawDate.isBlank()) continue
                val res = OpsDateTime.normalizeLegacyDate(rawDate)
                val iso = res.value.ifBlank { rawDate }
                add(
                    VisitorDayEntity(
                        dateIso = iso,
                        displayDate = if (res.isIso) OpsDateTime.formatForDisplay(iso) else o.optString("displayDate", iso),
                        monthKey = OpsDateTime.monthKeyOf(iso) ?: o.optString("monthKey"),
                        visitorCount = o.optInt("visitorCount", 0),
                        viewingCount = o.optInt("viewingCount", 0),
                        flatDetails = o.optString("flatDetails"),
                        notes = o.optString("notes"),
                        dateNeedsReview = res.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false) || res.needsReview,
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseMaintenance(arr: JSONArray?): List<MaintenanceRequestEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val res = OpsDateTime.normalizeLegacyDate(o.optString("date"))
                add(
                    MaintenanceRequestEntity(
                        sn = o.optInt("sn", i + 1),
                        date = res.value,
                        names = o.optString("names"),
                        phoneNumber = o.optString("phoneNumber"),
                        workOrderNumber = o.optString("workOrderNumber"),
                        qidNumber = o.optString("qidNumber"),
                        flatDetails = o.optString("flatDetails"),
                        requestDetails = o.optString("requestDetails"),
                        dateNeedsReview = res.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseWorkOrders(arr: JSONArray?): List<WorkOrderEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val res = OpsDateTime.normalizeLegacyDate(o.optString("requestDate"))
                val desc = o.optString("description")
                val rawWo = WorkOrderEntity(
                    sn = o.optInt("sn", i + 1),
                    workOrderNumber = WorkOrderNumberNormalizer.normalize(o.optString("workOrderNumber")),
                    requestDate = res.value,
                    category = o.optString("category").ifBlank { WorkOrderCategory.inferFromText(desc) },
                    flatUnitLocation = o.optString("flatUnitLocation"),
                    tenantName = o.optString("tenantName"),
                    phoneNumber = o.optString("phoneNumber"),
                    qidNumber = o.optString("qidNumber"),
                    description = desc,
                    requestedVia = o.optString("requestedVia").ifBlank { "Waseef Landline" },
                    pmRepName = WorkOrderReps.canonicalPmRep(o.optString("pmRepName")).ifBlank { WorkOrderReps.MR_SHAJITH },
                    pmSigned = o.optBoolean("pmSigned", false),
                    pmSignedDate = o.optString("pmSignedDate"),
                    tenantSigned = o.optBoolean("tenantSigned", false),
                    tenantSignedDate = o.optString("tenantSignedDate"),
                    handedToName = o.optString("handedToName").ifBlank { WorkOrderReps.MR_SANDEEP },
                    handedOver = o.optBoolean("handedOver", false),
                    handedOverDate = o.optString("handedOverDate"),
                    remarks = o.optString("remarks"),
                    dateNeedsReview = res.needsReview || o.optBoolean("dateNeedsReview", false),
                    needsReview = o.optBoolean("needsReview", false),
                    createdAtMillis = o.optLong("createdAtMillis", now),
                    updatedAtMillis = o.optLong("updatedAtMillis", now),
                    updatedBy = o.optString("updatedBy"),
                    isDeleted = o.optBoolean("isDeleted", false),
                    deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                    deletedBy = o.optString("deletedBy"),
                    syncStatus = SyncStatus.PENDING
                )
                add(
                    WorkOrderStatusHelper.applyClosedCompletion(
                        wo = rawWo,
                        statusText = o.optString("status", ""),
                        closedFlag = o.optBoolean("closed", false)
                    )
                )
            }
        }
    }

    private fun parseSports(arr: JSONArray?): List<SportsBookingEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val res = OpsDateTime.normalizeLegacyDate(o.optString("date"))
                add(
                    SportsBookingEntity(
                        sn = o.optInt("sn", i + 1),
                        sport = o.optString("sport").trim().uppercase(Locale.ROOT),
                        date = res.value,
                        time = o.optString("time"),
                        name = o.optString("name"),
                        unitDetails = o.optString("unitDetails"),
                        discount = o.optString("discount"),
                        referenceNo = o.optString("referenceNo"),
                        durationPlayed = if (o.has("durationPlayed")) o.optDouble("durationPlayed", 0.0) else 0.0,
                        remarks = o.optString("remarks"),
                        attachmentPath = o.optString("attachmentPath").takeIf { it.isNotBlank() },
                        attachmentCloudPath = o.optString("attachmentCloudPath"),
                        dateNeedsReview = res.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseReminders(arr: JSONArray?): List<OpsReminderEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id")
                if (id.isBlank()) continue
                add(
                    OpsReminderEntity(
                        id = id,
                        type = o.optString("type"),
                        title = o.optString("title"),
                        message = o.optString("message"),
                        relatedKeySi = if (o.isNull("relatedKeySi")) null else o.optInt("relatedKeySi"),
                        scheduledAtMillis = o.optLong("scheduledAtMillis", now),
                        snoozedUntilMillis = if (o.isNull("snoozedUntilMillis")) null else o.optLong("snoozedUntilMillis"),
                        isDone = o.optBoolean("isDone", false),
                        checklistMask = o.optInt("checklistMask", 0),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseSpareKeys(arr: JSONArray?): List<SpareKeyInventoryEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val unit = normalizeSpareUnitCode(o.optString("unitCode"))
                if (unit.isBlank()) continue
                add(
                    SpareKeyInventoryEntity(
                        unitCode = unit,
                        officeKeyCount = o.optInt("officeKeyCount", 0).coerceAtLeast(0),
                        lastMovementType = o.optString("lastMovementType").ifBlank { SpareKeyMovementType.MANUAL_ADJUST },
                        lastKeyDelta = o.optInt("lastKeyDelta", 0),
                        lastRelatedKeySi = if (o.isNull("lastRelatedKeySi")) null else o.optInt("lastRelatedKeySi"),
                        notes = o.optString("notes"),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseKahramaaAccounts(arr: JSONArray?): List<KahramaaAccountEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val unit = normalizeSpareUnitCode(o.optString("unitCode"))
                if (unit.isBlank()) continue
                val km = o.optString("kahramaaNumber").trim()
                val elec = o.optString("electricityMeterNumber").trim()
                val water = o.optString("waterMeterNumber").trim()
                add(
                    KahramaaAccountEntity(
                        unitCode = unit,
                        kahramaaNumber = km,
                        electricityMeterNumber = elec,
                        waterMeterNumber = water,
                        accountHolderName = o.optString("accountHolderName").trim(),
                        status = o.optString("status").trim(),
                        notes = o.optString("notes").trim(),
                        needsReview = o.optBoolean("needsReview", km.isBlank() && elec.isBlank() && water.isBlank()),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }

    private fun parseKahramaaReadings(arr: JSONArray?): List<KahramaaReadingEntity> {
        if (arr == null) return emptyList()
        val now = OpsDateTime.nowMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                val unit = normalizeSpareUnitCode(o.optString("unitCode"))
                if (id.isBlank() || unit.isBlank()) continue
                add(
                    KahramaaReadingEntity(
                        id = id,
                        unitCode = unit,
                        page2UnitLabel = o.optString("page2UnitLabel"),
                        clusterArea = o.optString("clusterArea"),
                        buildingNo = o.optString("buildingNo"),
                        apartmentNo = o.optString("apartmentNo"),
                        movementType = KahramaaMovementType.normalize(o.optString("movementType")),
                        readingDateIso = o.optString("readingDateIso"),
                        readingDateOrdinal = o.optString("readingDateOrdinal"),
                        parentMeterNumber = o.optString("parentMeterNumber"),
                        electricMeterNumber = o.optString("electricMeterNumber"),
                        electricReadingKwh = o.optString("electricReadingKwh"),
                        waterMeterNumber = o.optString("waterMeterNumber"),
                        waterReadingM3 = o.optString("waterReadingM3"),
                        electricPhotoPath = o.optString("electricPhotoPath"),
                        waterPhotoPath = o.optString("waterPhotoPath"),
                        electricPhotoCloudPath = o.optString("electricPhotoCloudPath"),
                        waterPhotoCloudPath = o.optString("waterPhotoCloudPath"),
                        pdfLocalPath = o.optString("pdfLocalPath"),
                        pdfCloudPath = o.optString("pdfCloudPath"),
                        representativeName = o.optString("representativeName"),
                        notes = o.optString("notes"),
                        dateNeedsReview = o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false),
                        createdAtMillis = o.optLong("createdAtMillis", now),
                        updatedAtMillis = o.optLong("updatedAtMillis", now),
                        updatedBy = o.optString("updatedBy"),
                        isDeleted = o.optBoolean("isDeleted", false),
                        deletedAtMillis = if (o.isNull("deletedAtMillis")) null else o.optLong("deletedAtMillis"),
                        deletedBy = o.optString("deletedBy"),
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }
    }
}
