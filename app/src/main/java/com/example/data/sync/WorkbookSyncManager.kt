package com.example.data.sync

import android.content.Context
import android.net.Uri
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.ai.AppContextDigest
import com.example.data.ai.WorkbookAiAnalyzer
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.MasakenDatabase
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.SportsBookingEntity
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
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale

enum class IngestTarget(val label: String) {
    AUTO("Auto-Detect"),
    KEYS("Key Register"),
    VISITORS("PM Visitors"),
    MAINTENANCE("Maintenance"),
    WORK_ORDERS("Work Orders"),
    SPORTS("Padel & Football"),
    SPARE_KEYS("Office Spare Keys"),
    KAHRAMAA("Kahramaa")
}

data class ImportDiffEntry(
    val kind: String, // "NEW" | "CHANGED"
    val label: String,
    val detail: String
)

data class ImportPreviewResult(
    val sourceLabel: String,
    val bundle: ImportedWorkbookBundle,
    val newKeysCount: Int,
    val updatedKeysCount: Int,
    val unchangedKeysCount: Int = 0,
    val visitorsUpsertCount: Int,
    val newVisitorsCount: Int = 0,
    val changedVisitorsCount: Int = 0,
    val unchangedVisitorsCount: Int = 0,
    val maintenanceUpsertCount: Int,
    val newMaintenanceCount: Int = 0,
    val changedMaintenanceCount: Int = 0,
    val unchangedMaintenanceCount: Int = 0,
    val sportsUpsertCount: Int,
    val newSportsCount: Int = 0,
    val changedSportsCount: Int = 0,
    val unchangedSportsCount: Int = 0,
    val spareKeysUpsertCount: Int = 0,
    val newSpareKeysCount: Int = 0,
    val changedSpareKeysCount: Int = 0,
    val unchangedSpareKeysCount: Int = 0,
    val kahramaaUpsertCount: Int = 0,
    val newKahramaaCount: Int = 0,
    val changedKahramaaCount: Int = 0,
    val unchangedKahramaaCount: Int = 0,
    val diffEntries: List<ImportDiffEntry> = emptyList(),
    val needsReviewCount: Int = 0,
    val reviewHighlights: List<String> = emptyList(),
    val correspondenceInsights: List<String> = emptyList(),
    val detectedTargetHint: IngestTarget = IngestTarget.AUTO,
    val workOrdersUpsertCount: Int = 0,
    val newWorkOrdersCount: Int = 0,
    val changedWorkOrdersCount: Int = 0,
    val unchangedWorkOrdersCount: Int = 0
) {
    val totalNewCount: Int
        get() = newKeysCount + newVisitorsCount + newMaintenanceCount + newWorkOrdersCount + newSportsCount + newSpareKeysCount + newKahramaaCount
    val totalChangedCount: Int
        get() = updatedKeysCount + changedVisitorsCount + changedMaintenanceCount + changedWorkOrdersCount + changedSportsCount + changedSpareKeysCount + changedKahramaaCount
    val totalUnchangedCount: Int
        get() = unchangedKeysCount + unchangedVisitorsCount + unchangedMaintenanceCount + unchangedWorkOrdersCount + unchangedSportsCount + unchangedSpareKeysCount + unchangedKahramaaCount
    val totalRows: Int
        get() = bundle.keys.size + bundle.visitors.size + bundle.maintenance.size + bundle.workOrders.size + bundle.sports.size + bundle.spareKeys.size + bundle.kahramaaAccounts.size
}

data class SyncResult(
    val message: String,
    val keysCount: Int = 0,
    val visitorsCount: Int = 0,
    val maintenanceCount: Int = 0,
    val sportsCount: Int = 0,
    val spareKeysCount: Int = 0,
    val kahramaaCount: Int = 0,
    val skippedTestCount: Int = 0,
    val preImportSnapshotPath: String? = null,
    val workOrdersCount: Int = 0
)

class WorkbookSyncManager(
    private val context: Context,
    private val db: MasakenDatabase,
    private val workbookAiAnalyzer: WorkbookAiAnalyzer? = WorkbookAiAnalyzer(context)
) {

    suspend fun exportXlsxToUri(uri: Uri): Result<SyncResult> = withContext(Dispatchers.IO) {
        try {
            val todayIso = OpsDateTime.todayIso()
            val keys = db.keyRegisterDao().getAllOnce()
            val visitors = db.visitorDayDao().getAllOnce().filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            val maintenance = db.maintenanceRequestDao().getAllOnce()
            val workOrders = db.workOrderDao().getAllOnce()
            val sports = db.sportsBookingDao().getAllAscendingOnce()
            val spareKeys = db.spareKeyDao().getAllOnce()
            val kahramaa = db.kahramaaDao().getAllOnce()

            val logoBytes = TemplateBrandingHelper.buildWaseefHeaderLogoJpeg(context)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                XlsxEngine.writeAllWorkbooksXlsx(
                    out, keys, visitors, maintenance, sports, spareKeys, kahramaa, logoBytes, workOrders
                )
            } ?: return@withContext Result.failure(IllegalStateException("Could not open output file."))

            Result.success(
                SyncResult(
                    message = "Exported .xlsx workbook (${keys.size} keys, ${spareKeys.size} spare flats, ${kahramaa.size} kahramaa, ${visitors.size} visitor days, ${maintenance.size} maint, ${workOrders.size} work orders, ${sports.size} sports).",
                    keysCount = keys.size,
                    visitorsCount = visitors.size,
                    maintenanceCount = maintenance.size,
                    sportsCount = sports.size,
                    spareKeysCount = spareKeys.size,
                    kahramaaCount = kahramaa.size,
                    workOrdersCount = workOrders.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun buildMasterWorkbookXlsxBytes(): ByteArray = withContext(Dispatchers.IO) {
        val todayIso = OpsDateTime.todayIso()
        val keys = db.keyRegisterDao().getAllOnce().sortedBy { it.si }
        val visitors = db.visitorDayDao().getAllOnce()
            .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            .sortedBy { it.dateIso }
        val maintenance = db.maintenanceRequestDao().getAllOnce().sortedBy { it.sn }
        val workOrders = db.workOrderDao().getAllOnce().sortedBy { it.sn }
        val sports = db.sportsBookingDao().getAllAscendingOnce()
        val spareKeys = db.spareKeyDao().getAllOnce().sortedBy { it.unitCode }
        val kahramaa = db.kahramaaDao().getAllOnce().sortedBy { it.unitCode }
        val logoBytes = TemplateBrandingHelper.buildWaseefHeaderLogoJpeg(context)
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeAllWorkbooksXlsx(baos, keys, visitors, maintenance, sports, spareKeys, kahramaa, logoBytes, workOrders)
        baos.toByteArray()
    }

    suspend fun computeWorkbookFingerprint(): String = withContext(Dispatchers.IO) {
        val todayIso = OpsDateTime.todayIso()
        val keys = db.keyRegisterDao().getAllOnce().sortedBy { it.si }
        val visitors = db.visitorDayDao().getAllOnce()
            .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            .sortedBy { it.dateIso }
        val maintenance = db.maintenanceRequestDao().getAllOnce().sortedBy { it.sn }
        val workOrders = db.workOrderDao().getAllOnce().sortedBy { it.sn }
        val sports = db.sportsBookingDao().getAllAscendingOnce()
        val spareKeys = db.spareKeyDao().getAllOnce().sortedBy { it.unitCode }
        val kahramaa = db.kahramaaDao().getAllOnce().sortedBy { it.unitCode }
        val payload = buildString {
            keys.forEach { k ->
                append("K|").append(k.si).append('|').append(k.dateOut).append('|').append(k.timeOut)
                    .append('|').append(k.flatUnitLocation).append('|').append(k.keyCardType)
                    .append('|').append(k.purpose).append('|').append(k.issuedBy).append('|').append(k.issuedTo)
                    .append('|').append(k.qidOrNote).append('|').append(k.dateIn).append('|').append(k.timeIn)
                    .append('|').append(k.returnedBy).append('|').append(k.remarks).append('|').append(k.status)
                    .append('|').append(k.workOrderNumber).append('\n')
            }
            visitors.forEach { v ->
                append("V|").append(v.dateIso).append('|').append(v.visitorCount).append('|').append(v.viewingCount)
                    .append('|').append(v.flatDetails).append('|').append(v.notes).append('\n')
            }
            maintenance.forEach { m ->
                append("M|").append(m.sn).append('|').append(m.date).append('|').append(m.names)
                    .append('|').append(m.phoneNumber).append('|').append(m.workOrderNumber)
                    .append('|').append(m.qidNumber).append('|').append(m.flatDetails)
                    .append('|').append(m.requestDetails).append('\n')
            }
            workOrders.forEach { wo ->
                append("WO|").append(wo.sn).append('|').append(wo.workOrderNumber).append('|').append(wo.requestDate)
                    .append('|').append(wo.category).append('|').append(wo.flatUnitLocation)
                    .append('|').append(wo.tenantName).append('|').append(wo.phoneNumber)
                    .append('|').append(wo.qidNumber).append('|').append(wo.description)
                    .append('|').append(wo.pmRepName).append('|').append(wo.pmSigned).append('|').append(wo.pmSignedDate)
                    .append('|').append(wo.tenantSigned).append('|').append(wo.tenantSignedDate)
                    .append('|').append(wo.handedToName).append('|').append(wo.handedOver).append('|').append(wo.handedOverDate)
                    .append('|').append(wo.remarks).append('\n')
            }
            sports.forEach { s ->
                append("S|").append(s.sn).append('|').append(s.sport).append('|').append(s.date)
                    .append('|').append(s.time).append('|').append(s.name).append('|').append(s.unitDetails)
                    .append('|').append(s.discount).append('|').append(s.referenceNo)
                    .append('|').append(s.durationPlayed).append('|').append(s.remarks).append('\n')
            }
            spareKeys.forEach { sp ->
                append("SP|").append(sp.unitCode).append('|').append(sp.officeKeyCount)
                    .append('|').append(sp.lastMovementType).append('|').append(sp.lastKeyDelta)
                    .append('|').append(sp.notes).append('\n')
            }
            kahramaa.forEach { km ->
                append("KM|").append(km.unitCode).append('|').append(km.kahramaaNumber)
                    .append('|').append(km.electricityMeterNumber).append('|').append(km.waterMeterNumber)
                    .append('|').append(km.accountHolderName).append('|').append(km.status)
                    .append('|').append(km.notes).append('\n')
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun exportCsvToUri(uri: Uri, targetWorkbook: String): Result<SyncResult> = withContext(Dispatchers.IO) {
        try {
            val csv = buildString {
                when (targetWorkbook) {
                    "keys" -> {
                        appendLine("SI,Date Out,Time Out,Flat / Unit / Location,Key / Card Type,Purpose,Issued By,Issued To (Q-Out),QID / ID or Note,Date In,Time In,Returned By (Q-In),Remarks,Status,Work Order No.")
                        db.keyRegisterDao().getAllOnce().sortedBy { it.si }.forEach { k ->
                            appendLine(csvRow(k.si, OpsDateTime.formatForDisplay(k.dateOut), OpsDateTime.formatTimeAmPm(k.timeOut), k.flatUnitLocation, k.keyCardType, k.purpose, k.issuedBy, k.issuedTo, k.qidOrNote, OpsDateTime.formatForDisplay(k.dateIn), OpsDateTime.formatTimeAmPm(k.timeIn), k.returnedBy, k.remarks, k.status, k.workOrderNumber))
                        }
                    }
                    "spare_keys" -> {
                        appendLine("Unit / Flat,Office Spare Keys,Last Movement,Last Delta,Related Key SI,Notes")
                        db.spareKeyDao().getAllOnce().sortedBy { it.unitCode }.forEach { sp ->
                            appendLine(csvRow(sp.unitCode, sp.officeKeyCount, sp.lastMovementType, sp.lastKeyDelta, sp.lastRelatedKeySi ?: "", sp.notes))
                        }
                    }
                    "kahramaa" -> {
                        appendLine("Unit / Flat,Kahramaa No.,Electricity Meter,Water Meter,Account Holder,Status,Notes")
                        db.kahramaaDao().getAllOnce().sortedBy { it.unitCode }.forEach { km ->
                            appendLine(csvRow(km.unitCode, km.kahramaaNumber, km.electricityMeterNumber, km.waterMeterNumber, km.accountHolderName, km.status, km.notes))
                        }
                    }
                    "visitors" -> {
                        val todayIso = OpsDateTime.todayIso()
                        appendLine("Date,Number of Visitors,Apartment Viewing,Flat Details,Notes")
                        db.visitorDayDao().getAllOnce()
                            .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
                            .sortedBy { it.dateIso }
                            .forEach { v ->
                                appendLine(csvRow(OpsDateTime.formatForDisplay(v.dateIso).ifBlank { v.displayDate }, v.visitorCount, v.viewingCount, v.flatDetails, v.notes))
                            }
                    }
                    "maintenance" -> {
                        appendLine("SN,Date,Names,Phone Number,Work Order Number,Q.I.D Number,Flat Details,Maintenance Request Details")
                        db.maintenanceRequestDao().getAllOnce().sortedBy { it.sn }.forEach { m ->
                            appendLine(csvRow(m.sn, OpsDateTime.formatForDisplay(m.date), m.names, m.phoneNumber, m.workOrderNumber, m.qidNumber, m.flatDetails, m.requestDetails))
                        }
                    }
                    "work_orders" -> {
                        appendLine("SN,WO No.,Date,Category,Flat / Unit,Tenant Name,Phone,QID,Description,Requested Via,PM Rep,PM Signed,PM Sign Date,Tenant Signed,Tenant Sign Date,Handed To,Handed Over,Handover Date,Status,Remarks")
                        db.workOrderDao().getAllOnce().sortedBy { it.sn }.forEach { wo ->
                            appendLine(
                                csvRow(
                                    wo.sn,
                                    wo.workOrderNumber,
                                    OpsDateTime.formatForDisplay(wo.requestDate),
                                    wo.category,
                                    wo.flatUnitLocation,
                                    wo.tenantName,
                                    wo.phoneNumber,
                                    wo.qidNumber,
                                    wo.description,
                                    wo.requestedVia,
                                    wo.pmRepName,
                                    if (wo.pmSigned) "YES" else "NO",
                                    OpsDateTime.formatForDisplay(wo.pmSignedDate),
                                    if (wo.tenantSigned) "YES" else "NO",
                                    OpsDateTime.formatForDisplay(wo.tenantSignedDate),
                                    wo.handedToName,
                                    if (wo.handedOver) "YES" else "NO",
                                    OpsDateTime.formatForDisplay(wo.handedOverDate),
                                    if (wo.isClosed) "DONE (CLOSED)" else wo.lifecycleStage.label.uppercase(Locale.US),
                                    wo.remarks
                                )
                            )
                        }
                    }
                    else -> {
                        appendLine("SN,SPORT,DATE,TIME,NAME,UNIT DETAILS,DISCOUNT,REFERENCE NO,DURATION PLAYED,REMARKS")
                        db.sportsBookingDao().getAllAscendingOnce().forEach { s ->
                            appendLine(csvRow(s.sn, s.sport, OpsDateTime.formatForDisplay(s.date), OpsDateTime.formatTimeAmPm(s.time), s.name, s.unitDetails, s.discount, s.referenceNo, s.durationPlayed, s.remarks))
                        }
                    }
                }
            }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(csv.toByteArray(Charsets.UTF_8))
            } ?: return@withContext Result.failure(IllegalStateException("Could not open CSV output."))

            Result.success(SyncResult("Exported $targetWorkbook CSV ledger successfully."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun buildFullSnapshotJsonBytes(): ByteArray = withContext(Dispatchers.IO) {
        val todayIso = OpsDateTime.todayIso()
        val keys = db.keyRegisterDao().getAllOnce()
        val visitors = db.visitorDayDao().getAllOnce().filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
        val maintenance = db.maintenanceRequestDao().getAllOnce()
        val workOrders = db.workOrderDao().getAllOnce()
        val sports = db.sportsBookingDao().getAllAscendingOnce()
        val spareKeys = db.spareKeyDao().getAllOnce()
        val kahramaa = db.kahramaaDao().getAllOnce()

        val root = JSONObject().apply {
            put("property", "Masaken Mesaimeer (Doha, Qatar)")
            put("exportedAtMillis", OpsDateTime.nowMillis())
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
                        put("dateNeedsReview", s.dateNeedsReview)
                        put("needsReview", s.needsReview)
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
                    })
                }
            })
            put("kahramaaAccounts", JSONArray().apply {
                kahramaa.forEach { km ->
                    put(JSONObject().apply {
                        put("unitCode", km.unitCode)
                        put("kahramaaNumber", km.kahramaaNumber)
                        put("electricityMeterNumber", km.electricityMeterNumber)
                        put("waterMeterNumber", km.waterMeterNumber)
                        put("accountHolderName", km.accountHolderName)
                        put("status", km.status)
                        put("notes", km.notes)
                    })
                }
            })
        }
        root.toString(2).toByteArray(Charsets.UTF_8)
    }

    suspend fun exportJsonSnapshotToUri(uri: Uri): Result<SyncResult> = withContext(Dispatchers.IO) {
        try {
            val bytes = buildFullSnapshotJsonBytes()
            val todayIso = OpsDateTime.todayIso()
            val keys = db.keyRegisterDao().getAllOnce()
            val visitors = db.visitorDayDao().getAllOnce().filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            val maintenance = db.maintenanceRequestDao().getAllOnce()
            val sports = db.sportsBookingDao().getAllAscendingOnce()

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
            } ?: return@withContext Result.failure(IllegalStateException("Could not open JSON output."))

            Result.success(
                SyncResult(
                    message = "Exported full JSON backup (${keys.size} keys, ${sports.size} sports bookings).",
                    keysCount = keys.size,
                    visitorsCount = visitors.size,
                    maintenanceCount = maintenance.size,
                    sportsCount = sports.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun generateKeyRegisterReportXlsxBytes(
        keysFilter: (KeyRegisterEntity) -> Boolean = { true },
        sheetTitle: String = "Key Register"
    ): ByteArray = withContext(Dispatchers.IO) {
        val keys = db.keyRegisterDao().getAllOnce().filter(keysFilter).sortedBy { it.si }
        val logoBytes = TemplateBrandingHelper.buildWaseefHeaderLogoJpeg(context)
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeKeyRegisterXlsx(baos, keys, sheetTitle, logoBytes)
        baos.toByteArray()
    }

    suspend fun generateVisitorsReportXlsxBytes(
        visitorsFilter: (VisitorDayEntity) -> Boolean = { true },
        sheetTitle: String = "PM VISITORS ${OpsDateTime.currentYear()}",
        summaryLabel: String = "SUM (All Months)"
    ): ByteArray = withContext(Dispatchers.IO) {
        val todayIso = OpsDateTime.todayIso()
        val visitors = db.visitorDayDao().getAllOnce()
            .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            .filter(visitorsFilter)
            .sortedBy { it.dateIso }
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeVisitorsXlsx(baos, visitors, sheetTitle, summaryLabel)
        baos.toByteArray()
    }

    suspend fun generateSportsReportXlsxBytes(
        sportsFilter: (SportsBookingEntity) -> Boolean = { true },
        sheetTitle: String = OpsDateTime.currentMonthLabel()
    ): ByteArray = withContext(Dispatchers.IO) {
        val sports = db.sportsBookingDao().getAllAscendingOnce().filter(sportsFilter)
        val logoBytes = TemplateBrandingHelper.buildWaseefHeaderLogoJpeg(context)
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeSportsXlsx(baos, sports, sheetTitle, logoBytes)
        baos.toByteArray()
    }

    suspend fun generateVisitorsAndMaintenanceReportXlsxBytes(): ByteArray = withContext(Dispatchers.IO) {
        val todayIso = OpsDateTime.todayIso()
        val visitors = db.visitorDayDao().getAllOnce()
            .filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
            .sortedBy { it.dateIso }
        val maintenance = db.maintenanceRequestDao().getAllOnce().sortedBy { it.sn }
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeVisitorsAndMaintenanceXlsx(baos, visitors, maintenance)
        baos.toByteArray()
    }

    private fun resolveUriDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
            ?: uri.toString().substringAfterLast('/')
    }

    private fun isZipXlsxBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    suspend fun previewImportFromUri(
        uri: Uri,
        targetHint: IngestTarget = IngestTarget.AUTO,
        sheetOverrides: Map<String, IngestTarget> = emptyMap(),
        ignoredSheetPaths: Set<String> = emptySet()
    ): Result<ImportPreviewResult> = withContext(Dispatchers.IO) {
        try {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val displayName = resolveUriDisplayName(uri)
            val lowerName = displayName.lowercase(Locale.ROOT)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val maxBytes = 25L * 1024L * 1024L
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > maxBytes) {
                        throw IllegalStateException("Selected workbook exceeds 25 MB limit.")
                    }
                    baos.write(buf, 0, r)
                }
                baos.toByteArray()
            } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file."))

            val isXlsx = isZipXlsxBytes(bytes) || mime.contains("spreadsheet") || lowerName.endsWith(".xlsx")
            val trimmedPrefix = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart()
            val isJson = !isXlsx && (mime.contains("json") || lowerName.endsWith(".json") || trimmedPrefix.startsWith("{") || trimmedPrefix.startsWith("["))

            val bundle = when {
                isXlsx -> readXlsxWithAi(displayName.ifBlank { "Workbook" }, bytes, targetHint, sheetOverrides, ignoredSheetPaths)
                isJson -> parseJsonBundle(bytes.toString(Charsets.UTF_8))
                else -> {
                    val lines = ByteArrayInputStream(bytes).use { stream ->
                        BufferedReader(InputStreamReader(stream)).readLines()
                    }
                    parseCsvBundle(lines, targetHint)
                }
            }

            Result.success(buildDiffPreview(sourceLabel = displayName.ifBlank { "Workbook" }, bundle = bundle, targetHint = targetHint))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun previewImportFromBytes(
        sourceLabel: String,
        bytes: ByteArray,
        targetHint: IngestTarget = IngestTarget.AUTO,
        sheetOverrides: Map<String, IngestTarget> = emptyMap(),
        ignoredSheetPaths: Set<String> = emptySet()
    ): Result<ImportPreviewResult> = withContext(Dispatchers.IO) {
        try {
            val isXlsx = isZipXlsxBytes(bytes) || sourceLabel.lowercase(Locale.ROOT).endsWith(".xlsx")
            val trimmedPrefix = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart()
            val isJson = !isXlsx && (sourceLabel.lowercase(Locale.ROOT).endsWith(".json") || trimmedPrefix.startsWith("{") || trimmedPrefix.startsWith("["))
            val bundle = when {
                isXlsx -> readXlsxWithAi(sourceLabel, bytes, targetHint, sheetOverrides, ignoredSheetPaths)
                isJson -> parseJsonBundle(bytes.toString(Charsets.UTF_8))
                else -> {
                    val lines = ByteArrayInputStream(bytes).use { stream ->
                        BufferedReader(InputStreamReader(stream)).readLines()
                    }
                    parseCsvBundle(lines, targetHint)
                }
            }
            Result.success(buildDiffPreview(sourceLabel = sourceLabel, bundle = bundle, targetHint = targetHint))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun buildAppContextDigest(): AppContextDigest {
        val keys = db.keyRegisterDao().getAllOnce()
        val kahramaa = db.kahramaaDao().getAllOnce()
        val spareKeys = db.spareKeyDao().getAllOnce()
        val visitors = db.visitorDayDao().getAllOnce()
        val maint = db.maintenanceRequestDao().getAllOnce()
        val workOrders = db.workOrderDao().getAllOnce()
        val sports = db.sportsBookingDao().getAllAscendingOnce()

        val openUnits = keys
            .filter { KeyStatus.isUnreturnedOrActive(it.status) && it.flatUnitLocation.isNotBlank() }
            .map { normalizeSpareUnitCode(it.flatUnitLocation) }
            .distinct()
        val moveInUnits = keys
            .filter {
                (it.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                    it.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)) &&
                    it.flatUnitLocation.isNotBlank()
            }
            .map { normalizeSpareUnitCode(it.flatUnitLocation) }
            .distinct()
        val staffNames = keys
            .map { it.issuedBy.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val unitSamples = (
            keys.map { it.flatUnitLocation } +
                kahramaa.map { it.unitCode } +
                spareKeys.map { it.unitCode }
            ).map(::normalizeSpareUnitCode)
            .filter { it.isNotBlank() }
            .distinct()
        val missingMeters = kahramaa
            .filter { it.electricityMeterNumber.isBlank() || it.waterMeterNumber.isBlank() }
            .map { it.unitCode }
        val latestVisitorIso = visitors
            .filterNot { it.isUnreachedEmptyFutureDay() }
            .maxOfOrNull { it.dateIso }
            .orEmpty()

        return AppContextDigest(
            totalKeys = keys.size,
            nextKeySi = (keys.maxOfOrNull { it.si } ?: 0) + 1,
            openUnreturnedUnits = openUnits,
            moveInUnits = moveInUnits,
            knownStaffNames = staffNames,
            knownUnitsSample = unitSamples,
            totalKahramaa = kahramaa.size,
            kahramaaMissingMeterUnits = missingMeters,
            totalSpareKeys = spareKeys.size,
            totalVisitors = visitors.size,
            latestVisitorDateIso = latestVisitorIso,
            totalMaintenance = maint.size,
            nextMaintenanceSn = (maint.maxOfOrNull { it.sn } ?: 0) + 1,
            totalSports = sports.size,
            nextSportsSn = (sports.maxOfOrNull { it.sn } ?: 0) + 1,
            totalWorkOrders = workOrders.size,
            nextWorkOrderSn = (workOrders.maxOfOrNull { it.sn } ?: 0) + 1
        )
    }

    private suspend fun readXlsxWithAi(
        sourceLabel: String,
        bytes: ByteArray,
        targetHint: IngestTarget,
        sheetOverrides: Map<String, IngestTarget> = emptyMap(),
        ignoredSheetPaths: Set<String> = emptySet()
    ): ImportedWorkbookBundle {
        val analyzer = workbookAiAnalyzer
            ?: return ByteArrayInputStream(bytes).use {
                XlsxEngine.readXlsx(
                    input = it,
                    targetHint = targetHint,
                    sheetTargetOverrides = sheetOverrides,
                    ignoredSheetPaths = ignoredSheetPaths
                )
            }
        val previews = runCatching { XlsxEngine.inspectXlsxBytes(bytes) }.getOrNull().orEmpty()
        if (previews.isEmpty()) {
            return ByteArrayInputStream(bytes).use {
                XlsxEngine.readXlsx(
                    input = it,
                    targetHint = targetHint,
                    sheetTargetOverrides = sheetOverrides,
                    ignoredSheetPaths = ignoredSheetPaths
                )
            }
        }
        if (!analyzer.isOnline()) {
            return ByteArrayInputStream(bytes).use {
                XlsxEngine.readXlsx(
                    input = it,
                    targetHint = targetHint,
                    aiAnalysisUsed = false,
                    aiStatusNotice = "Offline mode: parsed using smart local rules (connect to internet for Gemini AI inspection).",
                    sheetTargetOverrides = sheetOverrides,
                    ignoredSheetPaths = ignoredSheetPaths
                )
            }
        }
        val appContext = runCatching { buildAppContextDigest() }.getOrNull()
        return analyzer.analyzeWorkbook(sourceLabel, previews, targetHint, appContext).fold(
            onSuccess = { outcome ->
                val mergedInsights = (outcome.crossIntelligence + outcome.insights).distinct()
                ByteArrayInputStream(bytes).use {
                    XlsxEngine.readXlsx(
                        input = it,
                        targetHint = targetHint,
                        aiMappings = outcome.mappingsByPath,
                        aiInsights = mergedInsights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = outcome.statusNotice,
                        sheetTargetOverrides = sheetOverrides,
                        ignoredSheetPaths = ignoredSheetPaths
                    )
                }
            },
            onFailure = { err ->
                val errMsg = err.localizedMessage?.take(140) ?: "AI check failed"
                ByteArrayInputStream(bytes).use {
                    XlsxEngine.readXlsx(
                        input = it,
                        targetHint = targetHint,
                        aiAnalysisUsed = false,
                        aiStatusNotice = "Gemini AI notice ($errMsg) — parsed with smart local rules.",
                        sheetTargetOverrides = sheetOverrides,
                        ignoredSheetPaths = ignoredSheetPaths
                    )
                }
            }
        )
    }

    suspend fun buildDiffPreview(
        sourceLabel: String,
        bundle: ImportedWorkbookBundle,
        targetHint: IngestTarget = IngestTarget.AUTO
    ): ImportPreviewResult = withContext(Dispatchers.Default) {
        val existingKeys = db.keyRegisterDao().getAllOnce().associateBy { it.si }
        val existingVisitors = db.visitorDayDao().getAllOnce().associateBy { it.dateIso }
        val existingMaintenance = db.maintenanceRequestDao().getAllOnce().associateBy { it.sn }
        val existingWorkOrdersList = db.workOrderDao().getAllOnce()
        val existingWorkOrdersBySn = existingWorkOrdersList.associateBy { it.sn }
        val existingWorkOrdersByWo = existingWorkOrdersList
            .mapNotNull { wo -> WorkOrderNumberNormalizer.normalize(wo.workOrderNumber).takeIf { it.isNotBlank() }?.let { it to wo } }
            .toMap()
        val existingSports = db.sportsBookingDao().getAllAscendingOnce().associateBy { it.sn }
        val existingSpareKeys = db.spareKeyDao().getAllOnce().associateBy { it.unitCode }
        val existingKahramaa = db.kahramaaDao().getAllOnce().associateBy { it.unitCode }

        val maxDiffDetails = 400
        val diffEntries = mutableListOf<ImportDiffEntry>()
        fun addDiff(kind: String, label: String, detail: String) {
            if (diffEntries.size < maxDiffDetails) {
                diffEntries.add(ImportDiffEntry(kind, label, detail))
            }
        }

        var newKeys = 0
        var changedKeys = 0
        var unchangedKeys = 0
        bundle.keys.forEach { k ->
            val old = existingKeys[k.si]
            if (old == null) {
                newKeys++
                addDiff("NEW", "Key SI ${k.si}", "${k.flatUnitLocation} • ${k.status}")
            } else {
                val keyDiff = keyDiffText(old, k)
                if (keyDiff != null) {
                    changedKeys++
                    addDiff("CHANGED", "Key SI ${k.si}", keyDiff)
                } else {
                    unchangedKeys++
                }
            }
        }

        var newVis = 0
        var changedVis = 0
        var unchangedVis = 0
        val todayIso = OpsDateTime.todayIso()
        bundle.visitors.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }.forEach { v ->
            val old = existingVisitors[v.dateIso]
            when {
                old == null -> {
                    newVis++
                    addDiff("NEW", "Visitor ${v.displayDate}", "${v.visitorCount} visitors, ${v.viewingCount} viewings")
                }
                old.visitorCount != v.visitorCount || old.viewingCount != v.viewingCount || old.flatDetails != v.flatDetails -> {
                    changedVis++
                    addDiff(
                        "CHANGED",
                        "Visitor ${v.displayDate}",
                        "visitors ${old.visitorCount}->${v.visitorCount}, viewings ${old.viewingCount}->${v.viewingCount}"
                    )
                }
                else -> unchangedVis++
            }
        }

        var newMaint = 0
        var changedMaint = 0
        var unchangedMaint = 0
        bundle.maintenance.forEach { m ->
            val old = existingMaintenance[m.sn]
            when {
                old == null -> {
                    newMaint++
                    addDiff("NEW", "Maint SN ${m.sn}", "${m.flatDetails} • ${m.workOrderNumber}")
                }
                old.workOrderNumber != m.workOrderNumber ||
                    old.requestDetails != m.requestDetails ||
                    old.flatDetails != m.flatDetails ||
                    old.names != m.names ||
                    old.date != m.date ||
                    old.phoneNumber != m.phoneNumber -> {
                    changedMaint++
                    addDiff("CHANGED", "Maint SN ${m.sn}", "${m.flatDetails.ifBlank { old.flatDetails }} updated")
                }
                else -> unchangedMaint++
            }
        }

        var newSports = 0
        var changedSports = 0
        var unchangedSports = 0
        val existingSportsByDateAndSport = existingSports.values.groupBy {
            OpsDateTime.parseFormDateToIso(it.date).value to it.sport.trim().uppercase(Locale.ROOT)
        }
        bundle.sports.forEach { s ->
            val incomingMonth = OpsDateTime.monthKeyOf(s.date)
            val snCandidate = existingSports[s.sn]
            val snCandidateMonth = snCandidate?.let { OpsDateTime.monthKeyOf(it.date) }
            val collidesDifferentMonth = snCandidate != null &&
                incomingMonth != null &&
                snCandidateMonth != null &&
                snCandidateMonth != incomingMonth
            val old = if (collidesDifferentMonth) {
                val dateKey = OpsDateTime.parseFormDateToIso(s.date).value to s.sport.trim().uppercase(Locale.ROOT)
                existingSportsByDateAndSport[dateKey].orEmpty().firstOrNull { ex ->
                    ex.name.trim().equals(s.name.trim(), ignoreCase = true) &&
                        ex.unitDetails.trim().equals(s.unitDetails.trim(), ignoreCase = true) &&
                        ex.time.trim().equals(s.time.trim(), ignoreCase = true)
                }
            } else {
                snCandidate
            }
            when {
                old == null -> {
                    newSports++
                    addDiff("NEW", "${s.sport} ${OpsDateTime.formatForDisplay(s.date)}", "${s.name} • ${s.unitDetails} • ${s.durationPlayed}h")
                }
                old.sport != s.sport || !OpsDateTime.matchesDate(old.date, s.date) || old.time != s.time || old.durationPlayed != s.durationPlayed || old.name != s.name -> {
                    changedSports++
                    addDiff("CHANGED", "Sports SN ${s.sn}", "${old.sport}/${old.durationPlayed}h -> ${s.sport}/${s.durationPlayed}h")
                }
                else -> unchangedSports++
            }
        }

        var newSpare = 0
        var changedSpare = 0
        var unchangedSpare = 0
        bundle.spareKeys.forEach { sp ->
            val cleanUnit = normalizeSpareUnitCode(sp.unitCode)
            val old = existingSpareKeys[cleanUnit]
            when {
                old == null -> {
                    newSpare++
                    addDiff("NEW", "Spare Keys $cleanUnit", "${sp.officeKeyCount} key(s) in office")
                }
                old.officeKeyCount != sp.officeKeyCount || old.notes != sp.notes -> {
                    changedSpare++
                    addDiff("CHANGED", "Spare Keys $cleanUnit", "office keys ${old.officeKeyCount}->${sp.officeKeyCount}")
                }
                else -> unchangedSpare++
            }
        }

        var newKahramaa = 0
        var changedKahramaa = 0
        var unchangedKahramaa = 0
        bundle.kahramaaAccounts.forEach { km ->
            val cleanUnit = normalizeSpareUnitCode(km.unitCode)
            val old = existingKahramaa[cleanUnit]
            when {
                old == null -> {
                    newKahramaa++
                    addDiff(
                        "NEW",
                        "Kahramaa $cleanUnit",
                        "KM ${km.kahramaaNumber.ifBlank { "-" }} • E ${km.electricityMeterNumber.ifBlank { "-" }} • W ${km.waterMeterNumber.ifBlank { "-" }}"
                    )
                }
                old.kahramaaNumber != km.kahramaaNumber ||
                    old.electricityMeterNumber != km.electricityMeterNumber ||
                    old.waterMeterNumber != km.waterMeterNumber ||
                    old.accountHolderName != km.accountHolderName ||
                    old.status != km.status ||
                    old.notes != km.notes -> {
                    changedKahramaa++
                    addDiff(
                        "CHANGED",
                        "Kahramaa $cleanUnit",
                        "Meters / details updated (KM ${km.kahramaaNumber.ifBlank { old.kahramaaNumber.ifBlank { "-" } }})"
                    )
                }
                else -> unchangedKahramaa++
            }
        }

        var newWo = 0
        var changedWo = 0
        var unchangedWo = 0
        bundle.workOrders.forEach { wo ->
            val normWo = WorkOrderNumberNormalizer.normalize(wo.workOrderNumber)
            val old = (if (normWo.isNotBlank()) existingWorkOrdersByWo[normWo] else null) ?: existingWorkOrdersBySn[wo.sn]
            val woTitle = normWo.ifBlank { "WO SN ${wo.sn}" }
            when {
                old == null -> {
                    newWo++
                    addDiff("NEW", woTitle, "${wo.category} • ${wo.flatUnitLocation} • ${wo.lifecycleStage.label}")
                }
                old.workOrderNumber != normWo ||
                    old.category != wo.category ||
                    old.flatUnitLocation != wo.flatUnitLocation ||
                    old.tenantName != wo.tenantName ||
                    old.description != wo.description ||
                    old.pmSigned != wo.pmSigned ||
                    old.tenantSigned != wo.tenantSigned ||
                    old.handedOver != wo.handedOver ||
                    old.pmRepName != wo.pmRepName -> {
                    changedWo++
                    addDiff("CHANGED", woTitle, "${wo.flatUnitLocation.ifBlank { old.flatUnitLocation }} • ${wo.lifecycleStage.label}")
                }
                else -> unchangedWo++
            }
        }

        val (reviewCount, reviewHighlights) = buildReviewSummary(bundle)
        val crossInsights = buildCrossAppInsights(
            bundle = bundle,
            existingKeys = existingKeys,
            existingSpareKeys = existingSpareKeys,
            existingKahramaa = existingKahramaa
        )
        ImportPreviewResult(
            sourceLabel = sourceLabel,
            bundle = bundle,
            newKeysCount = newKeys,
            updatedKeysCount = changedKeys,
            unchangedKeysCount = unchangedKeys,
            visitorsUpsertCount = newVis + changedVis,
            newVisitorsCount = newVis,
            changedVisitorsCount = changedVis,
            unchangedVisitorsCount = unchangedVis,
            maintenanceUpsertCount = newMaint + changedMaint,
            newMaintenanceCount = newMaint,
            changedMaintenanceCount = changedMaint,
            unchangedMaintenanceCount = unchangedMaint,
            sportsUpsertCount = newSports + changedSports,
            newSportsCount = newSports,
            changedSportsCount = changedSports,
            unchangedSportsCount = unchangedSports,
            spareKeysUpsertCount = newSpare + changedSpare,
            newSpareKeysCount = newSpare,
            changedSpareKeysCount = changedSpare,
            unchangedSpareKeysCount = unchangedSpare,
            kahramaaUpsertCount = newKahramaa + changedKahramaa,
            newKahramaaCount = newKahramaa,
            changedKahramaaCount = changedKahramaa,
            unchangedKahramaaCount = unchangedKahramaa,
            diffEntries = diffEntries,
            needsReviewCount = reviewCount,
            reviewHighlights = reviewHighlights,
            correspondenceInsights = (crossInsights + bundle.aiInsights).distinct().take(10),
            detectedTargetHint = targetHint,
            workOrdersUpsertCount = newWo + changedWo,
            newWorkOrdersCount = newWo,
            changedWorkOrdersCount = changedWo,
            unchangedWorkOrdersCount = unchangedWo
        )
    }

    private fun buildCrossAppInsights(
        bundle: ImportedWorkbookBundle,
        existingKeys: Map<Int, KeyRegisterEntity>,
        existingSpareKeys: Map<String, SpareKeyInventoryEntity>,
        existingKahramaa: Map<String, KahramaaAccountEntity>
    ): List<String> {
        val insights = mutableListOf<String>()

        if (bundle.keys.isNotEmpty()) {
            val closedOpenKeys = bundle.keys.count { k ->
                val old = existingKeys[k.si]
                old != null && KeyStatus.isUnreturnedOrActive(old.status) && k.status.equals(KeyStatus.RETURNED, ignoreCase = true)
            }
            if (closedOpenKeys > 0) {
                insights.add("Closes $closedOpenKeys previously unreturned Key Register entry(ies) via SI return sync.")
            }
            val openNowUnits = bundle.keys
                .filter { KeyStatus.isUnreturnedOrActive(it.status) && it.flatUnitLocation.isNotBlank() }
                .map { normalizeSpareUnitCode(it.flatUnitLocation) }
                .distinct()
            val spareOverlap = openNowUnits.count { u -> (existingSpareKeys[u]?.officeKeyCount ?: 0) > 0 }
            if (spareOverlap > 0) {
                insights.add("$spareOverlap unreturned key unit(s) also have active spare keys recorded in Office Spare Keys.")
            }
        }

        if (bundle.kahramaaAccounts.isNotEmpty()) {
            var fillsMissingMeters = 0
            val conflicts = mutableListOf<String>()
            bundle.kahramaaAccounts.forEach { km ->
                val unit = normalizeSpareUnitCode(km.unitCode)
                val old = existingKahramaa[unit]
                if (old != null) {
                    val fillsElec = old.electricityMeterNumber.isBlank() && km.electricityMeterNumber.isNotBlank()
                    val fillsWater = old.waterMeterNumber.isBlank() && km.waterMeterNumber.isNotBlank()
                    if (fillsElec || fillsWater) fillsMissingMeters++
                    val elecConflict = old.electricityMeterNumber.isNotBlank() &&
                        km.electricityMeterNumber.isNotBlank() &&
                        !old.electricityMeterNumber.equals(km.electricityMeterNumber, ignoreCase = true)
                    val waterConflict = old.waterMeterNumber.isNotBlank() &&
                        km.waterMeterNumber.isNotBlank() &&
                        !old.waterMeterNumber.equals(km.waterMeterNumber, ignoreCase = true)
                    if (elecConflict || waterConflict) conflicts.add(unit)
                }
            }
            if (fillsMissingMeters > 0) {
                insights.add("Populates missing Electric/Water meter serials on $fillsMissingMeters existing Kahramaa unit(s).")
            }
            if (conflicts.isNotEmpty()) {
                insights.add("Meter serial conflict vs master DB on ${conflicts.size} unit(s): ${conflicts.take(4).joinToString(", ")}.")
            }
        }

        if (bundle.spareKeys.isNotEmpty()) {
            val moveInKeysByUnit = existingKeys.values
                .filter {
                    (it.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                        it.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)) &&
                        it.flatUnitLocation.isNotBlank()
                }
                .map { normalizeSpareUnitCode(it.flatUnitLocation) }
                .toSet()
            val tenantHandoverZero = bundle.spareKeys.count { sp ->
                sp.officeKeyCount == 0 && normalizeSpareUnitCode(sp.unitCode) in moveInKeysByUnit
            }
            if (tenantHandoverZero > 0) {
                insights.add("$tenantHandoverZero unit(s) with 0 office spare keys align with Move-In keys issued to tenants.")
            }
        }

        if (bundle.workOrders.isNotEmpty()) {
            val awaitingTenant = bundle.workOrders.count { it.pmSigned && !it.tenantSigned }
            val readyForSandeep = bundle.workOrders.count { it.pmSigned && it.tenantSigned && !it.handedOver }
            if (awaitingTenant > 0) {
                insights.add("$awaitingTenant Work Order(s) have PM signature and are awaiting Tenant signature.")
            }
            if (readyForSandeep > 0) {
                insights.add("$readyForSandeep Work Order(s) have Tenant signature and are ready to hand over to Mr. Sandeep.")
            }
            val openKeyWoMatches = bundle.workOrders.count { wo ->
                existingKeys.values.any { k ->
                    KeyStatus.isUnreturnedOrActive(k.status) &&
                        (WorkOrderNumberNormalizer.matches(k.workOrderNumber, wo.workOrderNumber) ||
                            (wo.flatUnitLocation.isNotBlank() && normalizeSpareUnitCode(k.flatUnitLocation) == normalizeSpareUnitCode(wo.flatUnitLocation)))
                }
            }
            if (openKeyWoMatches > 0) {
                insights.add("$openKeyWoMatches Work Order(s) match currently unreturned keys in Key Register.")
            }
        }

        val unitCandidates = buildList {
            bundle.keys.mapTo(this) { it.flatUnitLocation }
            bundle.kahramaaAccounts.mapTo(this) { it.unitCode }
            bundle.spareKeys.mapTo(this) { it.unitCode }
            bundle.maintenance.mapTo(this) { it.flatDetails }
            bundle.workOrders.mapTo(this) { it.flatUnitLocation }
        }.map(::normalizeSpareUnitCode).filter { it.isNotBlank() }.distinct()
        val unknownUnits = unitCandidates.filter { unit ->
            Regex("""^M[M]?-[A-F]\d{1,2}-\d+""", RegexOption.IGNORE_CASE).containsMatchIn(unit) &&
                SiteUnitCatalog.buildingSpecForUnit(unit) == null
        }
        if (unknownUnits.isNotEmpty()) {
            insights.add("${unknownUnits.size} unit code(s) use non-standard building codes vs MM site catalog: ${unknownUnits.take(3).joinToString(", ")}.")
        }

        val dateCandidates = (
            bundle.keys.map { it.dateOut } +
                bundle.visitors.map { it.dateIso } +
                bundle.maintenance.map { it.date } +
                bundle.workOrders.map { it.requestDate } +
                bundle.sports.map { it.date }
            ).filter { Regex("""^\d{4}-\d{2}-\d{2}$""").matches(it) }.sorted()
        if (dateCandidates.isNotEmpty()) {
            val minD = OpsDateTime.formatForDisplay(dateCandidates.first())
            val maxD = OpsDateTime.formatForDisplay(dateCandidates.last())
            val spanLabel = if (minD == maxD) minD else "$minD -> $maxD"
            insights.add("Workbook date span covered: $spanLabel.")
        }

        return insights
    }

    private fun keyDiffText(old: KeyRegisterEntity, new: KeyRegisterEntity): String? {
        val diffs = mutableListOf<String>()
        if (old.status != new.status) diffs.add("status '${old.status}'->'${new.status}'")
        if (old.dateIn != new.dateIn || old.timeIn != new.timeIn) diffs.add("returned ${new.dateIn} ${new.timeIn}")
        if (old.issuedTo != new.issuedTo) diffs.add("issuedTo '${old.issuedTo}'->'${new.issuedTo}'")
        if (old.qidOrNote != new.qidOrNote) diffs.add("note updated")
        if (old.remarks != new.remarks) diffs.add("remarks updated")
        return if (diffs.isEmpty()) null else diffs.joinToString(", ")
    }

    suspend fun commitBundle(
        bundle: ImportedWorkbookBundle,
        repository: OperationsRepository,
        sourceLabel: String = "manual_import"
    ): Result<SyncResult> = withContext(Dispatchers.IO) {
        try {
            val backupMgr = BackupRestoreManager(context, db)
            val preImportSnapshot = backupMgr.createBackup(reason = "pre_import", isPreImport = true)

            repository.commitImportedBundleTransaction(
                bundle = bundle,
                sourceLabel = sourceLabel,
                preImportSnapshotName = preImportSnapshot.jsonFile.name
            )

            val summary = buildString {
                append("Applied transaction update: ")
                val parts = mutableListOf<String>()
                if (bundle.keys.isNotEmpty()) parts.add("${bundle.keys.size} key(s)")
                if (bundle.spareKeys.isNotEmpty()) parts.add("${bundle.spareKeys.size} spare flat(s)")
                if (bundle.kahramaaAccounts.isNotEmpty()) parts.add("${bundle.kahramaaAccounts.size} kahramaa flat(s)")
                if (bundle.visitors.isNotEmpty()) parts.add("${bundle.visitors.size} visitor day(s)")
                if (bundle.maintenance.isNotEmpty()) parts.add("${bundle.maintenance.size} maint row(s)")
                if (bundle.workOrders.isNotEmpty()) parts.add("${bundle.workOrders.size} work order(s)")
                if (bundle.sports.isNotEmpty()) parts.add("${bundle.sports.size} sports row(s)")
                append(if (parts.isEmpty()) "0 matching rows" else parts.joinToString(", "))
                if (bundle.skippedTestRecords > 0) {
                    append(" • filtered ${bundle.skippedTestRecords} test record(s)")
                }
            }

            Result.success(
                SyncResult(
                    message = summary,
                    keysCount = bundle.keys.size,
                    visitorsCount = bundle.visitors.size,
                    maintenanceCount = bundle.maintenance.size,
                    sportsCount = bundle.sports.size,
                    spareKeysCount = bundle.spareKeys.size,
                    kahramaaCount = bundle.kahramaaAccounts.size,
                    skippedTestCount = bundle.skippedTestRecords,
                    preImportSnapshotPath = preImportSnapshot.jsonFile.absolutePath,
                    workOrdersCount = bundle.workOrders.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseJsonBundle(text: String): ImportedWorkbookBundle {
        val root = JSONObject(text)
        val keys = mutableListOf<KeyRegisterEntity>()
        val visitors = mutableListOf<VisitorDayEntity>()
        val maintenance = mutableListOf<MaintenanceRequestEntity>()
        val workOrders = mutableListOf<WorkOrderEntity>()
        val sports = mutableListOf<SportsBookingEntity>()
        val spareKeys = mutableListOf<SpareKeyInventoryEntity>()
        val kahramaaAccounts = mutableListOf<KahramaaAccountEntity>()
        var skipped = 0

        root.optJSONArray("keyRegister")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val outRes = OpsDateTime.normalizeLegacyDate(XlsxEngine.cleanCellText(o.optString("dateOut")))
                val inRes = OpsDateTime.normalizeLegacyDate(XlsxEngine.cleanCellText(o.optString("dateIn")))
                val rawStatus = XlsxEngine.cleanCellText(o.optString("status"))
                val effectiveStatus = if (XlsxEngine.isPlaceholderToken(rawStatus)) "" else rawStatus
                val purpose = XlsxEngine.cleanCellText(o.optString("purpose"))
                val issuedTo = XlsxEngine.cleanCellText(o.optString("issuedTo"))
                val remarks = XlsxEngine.cleanCellText(o.optString("remarks"))
                val canonicalStatus = if (effectiveStatus.isNotBlank()) {
                    val canonical = KeyStatus.canonicalOrNull(effectiveStatus)
                    if (canonical == KeyStatus.ISSUED && KeyStatus.isMoveInPurpose(purpose)) {
                        KeyStatus.ISSUED_TO_TENANT
                    } else {
                        canonical ?: effectiveStatus
                    }
                } else {
                    XlsxEngine.inferKeyStatusFromRemarksAndReturnDate(
                        purpose = purpose,
                        issuedTo = issuedTo,
                        dateIn = inRes.value,
                        remarks = remarks
                    )
                }
                val flat = XlsxEngine.cleanCellText(o.optString("flatUnitLocation"))
                val rowNeedsReview = o.optBoolean("needsReview", false) ||
                    canonicalStatus.isBlank() ||
                    !KeyStatus.isKnownStatus(canonicalStatus) ||
                    flat.isBlank() ||
                    issuedTo.isBlank()
                val k = KeyRegisterEntity(
                    si = o.optInt("si"),
                    dateOut = outRes.value,
                    timeOut = OpsDateTime.normalizeTime24h(XlsxEngine.cleanCellText(o.optString("timeOut"))),
                    flatUnitLocation = flat,
                    keyCardType = XlsxEngine.cleanCellText(o.optString("keyCardType")),
                    purpose = purpose,
                    issuedTo = issuedTo,
                    qidOrNote = XlsxEngine.cleanCellText(o.optString("qidOrNote")),
                    dateIn = inRes.value,
                    timeIn = OpsDateTime.normalizeTime24h(XlsxEngine.cleanCellText(o.optString("timeIn"))),
                    returnedBy = XlsxEngine.cleanCellText(o.optString("returnedBy")),
                    remarks = remarks,
                    status = canonicalStatus,
                    issuedBy = XlsxEngine.cleanCellText(o.optString("issuedBy")),
                    dateNeedsReview = outRes.needsReview || inRes.needsReview || o.optBoolean("dateNeedsReview", false),
                    needsReview = rowNeedsReview,
                    workOrderNumber = WorkOrderNumberNormalizer.normalize(XlsxEngine.cleanCellText(o.optString("workOrderNumber")))
                )
                if (TestRecordFilter.isDeletedTestKeyRecord(k)) skipped++ else keys.add(k)
            }
        }

        root.optJSONArray("pmVisitors")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawDate = o.optString("dateIso").ifBlank { o.optString("displayDate") }
                if (rawDate.isNotBlank()) {
                    val dateRes = OpsDateTime.normalizeLegacyDate(rawDate)
                    val iso = dateRes.value.ifBlank { rawDate }
                    val display = if (dateRes.isIso) OpsDateTime.formatForDisplay(iso) else o.optString("displayDate", iso)
                    val monthKey = OpsDateTime.monthKeyOf(iso) ?: o.optString("monthKey")
                    val entity = VisitorDayEntity(
                        dateIso = iso,
                        displayDate = display,
                        monthKey = monthKey,
                        visitorCount = o.optInt("visitorCount"),
                        viewingCount = o.optInt("viewingCount"),
                        flatDetails = o.optString("flatDetails"),
                        notes = o.optString("notes"),
                        dateNeedsReview = dateRes.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false) || dateRes.needsReview
                    )
                    if (!entity.isUnreachedEmptyFutureDay()) {
                        visitors.add(entity)
                    }
                }
            }
        }

        root.optJSONArray("maintenanceLog")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val dateRes = OpsDateTime.normalizeLegacyDate(o.optString("date"))
                val names = o.optString("names")
                val details = o.optString("requestDetails")
                maintenance.add(
                    MaintenanceRequestEntity(
                        sn = o.optInt("sn", i + 1),
                        date = dateRes.value,
                        names = names,
                        phoneNumber = o.optString("phoneNumber"),
                        workOrderNumber = o.optString("workOrderNumber"),
                        qidNumber = o.optString("qidNumber"),
                        flatDetails = o.optString("flatDetails"),
                        requestDetails = details,
                        dateNeedsReview = dateRes.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false) || names.isBlank() || details.isBlank() || dateRes.value.isBlank()
                    )
                )
            }
        }

        root.optJSONArray("padelFootball")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val dateRes = OpsDateTime.normalizeLegacyDate(o.optString("date"))
                val sport = o.optString("sport").trim().uppercase(Locale.ROOT)
                val duration = if (o.has("durationPlayed")) o.optDouble("durationPlayed", 0.0) else 0.0
                val nameVal = o.optString("name")
                val validSport = sport == "FOOTBALL" || sport == "PADEL"
                sports.add(
                    SportsBookingEntity(
                        sn = o.optInt("sn", i + 1),
                        sport = sport,
                        date = dateRes.value,
                        time = o.optString("time"),
                        name = nameVal,
                        unitDetails = o.optString("unitDetails"),
                        discount = o.optString("discount"),
                        referenceNo = o.optString("referenceNo"),
                        durationPlayed = duration,
                        remarks = o.optString("remarks"),
                        dateNeedsReview = dateRes.needsReview || o.optBoolean("dateNeedsReview", false),
                        needsReview = o.optBoolean("needsReview", false) || !validSport || duration <= 0.0 || nameVal.isBlank() || dateRes.value.isBlank()
                    )
                )
            }
        }

        root.optJSONArray("spareKeys")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val unit = normalizeSpareUnitCode(o.optString("unitCode"))
                if (unit.isNotBlank()) {
                    spareKeys.add(
                        SpareKeyInventoryEntity(
                            unitCode = unit,
                            officeKeyCount = o.optInt("officeKeyCount", 0).coerceAtLeast(0),
                            lastMovementType = o.optString("lastMovementType").ifBlank { SpareKeyMovementType.XLSX_IMPORT },
                            lastKeyDelta = o.optInt("lastKeyDelta", 0),
                            lastRelatedKeySi = if (o.isNull("lastRelatedKeySi")) null else o.optInt("lastRelatedKeySi"),
                            notes = o.optString("notes")
                        )
                    )
                }
            }
        }

        root.optJSONArray("kahramaaAccounts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val unit = normalizeSpareUnitCode(o.optString("unitCode"))
                if (unit.isNotBlank()) {
                    val kmNo = XlsxEngine.cleanCellText(o.optString("kahramaaNumber"))
                    val elecNo = XlsxEngine.cleanCellText(o.optString("electricityMeterNumber"))
                    val waterNo = XlsxEngine.cleanCellText(o.optString("waterMeterNumber"))
                    kahramaaAccounts.add(
                        KahramaaAccountEntity(
                            unitCode = unit,
                            kahramaaNumber = kmNo,
                            electricityMeterNumber = elecNo,
                            waterMeterNumber = waterNo,
                            accountHolderName = XlsxEngine.cleanCellText(o.optString("accountHolderName")),
                            status = XlsxEngine.cleanCellText(o.optString("status")),
                            notes = XlsxEngine.cleanCellText(o.optString("notes")),
                            needsReview = kmNo.isBlank() && elecNo.isBlank() && waterNo.isBlank()
                        )
                    )
                }
            }
        }

        root.optJSONArray("workOrders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val dateRes = OpsDateTime.normalizeLegacyDate(o.optString("requestDate"))
                val woNo = WorkOrderNumberNormalizer.normalize(o.optString("workOrderNumber"))
                val flat = o.optString("flatUnitLocation")
                val desc = o.optString("description")
                val rawWo = WorkOrderEntity(
                    sn = o.optInt("sn", i + 1),
                    workOrderNumber = woNo,
                    requestDate = dateRes.value,
                    category = o.optString("category").ifBlank { WorkOrderCategory.inferFromText(desc) },
                    flatUnitLocation = flat,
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
                    dateNeedsReview = dateRes.needsReview || o.optBoolean("dateNeedsReview", false),
                    needsReview = o.optBoolean("needsReview", false) || woNo.isBlank() || flat.isBlank() || desc.isBlank()
                )
                workOrders.add(
                    WorkOrderStatusHelper.applyClosedCompletion(
                        wo = rawWo,
                        statusText = o.optString("status", ""),
                        closedFlag = o.optBoolean("closed", false)
                    )
                )
            }
        }

        return ImportedWorkbookBundle(
            keys = keys,
            visitors = visitors,
            maintenance = maintenance,
            sports = sports,
            spareKeys = spareKeys,
            kahramaaAccounts = kahramaaAccounts,
            skippedTestRecords = skipped,
            workOrders = workOrders
        )
    }

    private fun parseCsvBundle(lines: List<String>, targetHint: IngestTarget): ImportedWorkbookBundle {
        if (lines.isEmpty()) return ImportedWorkbookBundle()
        val parsed = lines.filter { it.isNotBlank() }.map(::splitCsvLine)
        val headers = parsed.first().map { it.trim().lowercase(Locale.ROOT) }
        val data = parsed.drop(1)

        val keys = mutableListOf<KeyRegisterEntity>()
        val visitors = mutableListOf<VisitorDayEntity>()
        val maintenance = mutableListOf<MaintenanceRequestEntity>()
        val workOrders = mutableListOf<WorkOrderEntity>()
        val sports = mutableListOf<SportsBookingEntity>()
        val spareKeys = mutableListOf<SpareKeyInventoryEntity>()
        val kahramaaAccounts = mutableListOf<KahramaaAccountEntity>()
        var skipped = 0

        val detected = when {
            targetHint != IngestTarget.AUTO -> targetHint
            headers.any { it.contains("kahramaa") || it.contains("electricity") || it.contains("water meter") } -> IngestTarget.KAHRAMAA
            headers.any { it.contains("spare") || it.contains("office key") } -> IngestTarget.SPARE_KEYS
            headers.any { it.contains("date out") || it.contains("key / card") || it == "si" } -> IngestTarget.KEYS
            headers.any { it.contains("sport") || it.contains("duration") } -> IngestTarget.SPORTS
            headers.any { it.contains("pm sign") || it.contains("tenant sign") || it.contains("handed over") || it.contains("sandeep") } -> IngestTarget.WORK_ORDERS
            headers.any { it.contains("maintenance") || it.contains("request details") || it.contains("complaint") } -> IngestTarget.MAINTENANCE
            headers.any { it.contains("work order") || it.contains("wo no") || it.contains("wo#") } -> IngestTarget.WORK_ORDERS
            headers.any { it.contains("visitor") || it.contains("viewing") } -> IngestTarget.VISITORS
            else -> IngestTarget.AUTO
        }

        when (detected) {
            IngestTarget.KEYS -> {
                val hasIssuedBy = headers.any { it.contains("issued by") }
                data.forEach { r ->
                    val si = XlsxEngine.cleanCellText(r.getOrNull(0).orEmpty()).toIntOrNull() ?: return@forEach
                    val shift = if (hasIssuedBy) 1 else 0
                    val outRes = OpsDateTime.normalizeLegacyDate(XlsxEngine.cleanCellText(r.getOrElse(1) { "" }))
                    val inRes = OpsDateTime.normalizeLegacyDate(XlsxEngine.cleanCellText(r.getOrElse(8 + shift) { "" }))
                    val flat = XlsxEngine.cleanCellText(r.getOrElse(3) { "" })
                    val purpose = XlsxEngine.cleanCellText(r.getOrElse(5) { "" })
                    val issuedTo = XlsxEngine.cleanCellText(r.getOrElse(6 + shift) { "" })
                    val remarks = XlsxEngine.cleanCellText(r.getOrElse(11 + shift) { "" })
                    val rawStatus = XlsxEngine.cleanCellText(r.getOrElse(12 + shift) { "" })
                    val effectiveStatus = if (XlsxEngine.isPlaceholderToken(rawStatus)) "" else rawStatus
                    val canonicalStatus = if (effectiveStatus.isNotBlank()) {
                        val canonical = KeyStatus.canonicalOrNull(effectiveStatus)
                        if (canonical == KeyStatus.ISSUED && KeyStatus.isMoveInPurpose(purpose)) {
                            KeyStatus.ISSUED_TO_TENANT
                        } else {
                            canonical ?: effectiveStatus
                        }
                    } else {
                        XlsxEngine.inferKeyStatusFromRemarksAndReturnDate(
                            purpose = purpose,
                            issuedTo = issuedTo,
                            dateIn = inRes.value,
                            remarks = remarks
                        )
                    }
                    val needsRev = canonicalStatus.isBlank() ||
                        !KeyStatus.isKnownStatus(canonicalStatus) ||
                        flat.isBlank() ||
                        issuedTo.isBlank() ||
                        outRes.value.isBlank()
                    val k = KeyRegisterEntity(
                        si = si,
                        dateOut = outRes.value,
                        timeOut = OpsDateTime.normalizeTime24h(XlsxEngine.cleanCellText(r.getOrElse(2) { "" })),
                        flatUnitLocation = flat,
                        keyCardType = XlsxEngine.cleanCellText(r.getOrElse(4) { "" }),
                        purpose = purpose,
                        issuedBy = if (hasIssuedBy) XlsxEngine.cleanCellText(r.getOrElse(6) { "" }) else "",
                        issuedTo = issuedTo,
                        qidOrNote = XlsxEngine.cleanCellText(r.getOrElse(7 + shift) { "" }),
                        dateIn = inRes.value,
                        timeIn = OpsDateTime.normalizeTime24h(XlsxEngine.cleanCellText(r.getOrElse(9 + shift) { "" })),
                        returnedBy = XlsxEngine.cleanCellText(r.getOrElse(10 + shift) { "" }),
                        remarks = remarks,
                        status = canonicalStatus,
                        dateNeedsReview = outRes.needsReview || inRes.needsReview,
                        needsReview = needsRev
                    )
                    if (TestRecordFilter.isDeletedTestKeyRecord(k)) skipped++ else keys.add(k)
                }
            }
            IngestTarget.SPORTS -> {
                data.forEachIndexed { idx, r ->
                    val sport = r.getOrElse(1) { "" }.trim().uppercase(Locale.ROOT)
                    val nameVal = r.getOrElse(4) { "" }.trim()
                    if (sport.isBlank() && nameVal.isBlank()) return@forEachIndexed
                    val dateRes = OpsDateTime.normalizeLegacyDate(r.getOrElse(2) { "" })
                    val duration = XlsxEngine.parseDurationPlayed(r.getOrElse(8) { "" })
                    val validSport = sport == "FOOTBALL" || sport == "PADEL"
                    sports.add(
                        SportsBookingEntity(
                            sn = r.getOrNull(0)?.toIntOrNull() ?: (idx + 1),
                            sport = sport,
                            date = dateRes.value,
                            time = r.getOrElse(3) { "" }.trim(),
                            name = nameVal,
                            unitDetails = r.getOrElse(5) { "" }.trim(),
                            discount = r.getOrElse(6) { "" }.trim(),
                            referenceNo = r.getOrElse(7) { "" }.trim(),
                            durationPlayed = duration,
                            remarks = r.getOrElse(9) { "" }.trim(),
                            dateNeedsReview = dateRes.needsReview,
                            needsReview = !validSport || duration <= 0.0 || nameVal.isBlank() || dateRes.value.isBlank()
                        )
                    )
                }
            }
            IngestTarget.MAINTENANCE -> {
                data.forEachIndexed { idx, r ->
                    val dateRes = OpsDateTime.normalizeLegacyDate(r.getOrElse(1) { "" })
                    val names = r.getOrElse(2) { "" }.trim()
                    val details = r.getOrElse(7) { "" }.trim()
                    maintenance.add(
                        MaintenanceRequestEntity(
                            sn = r.getOrNull(0)?.toIntOrNull() ?: (idx + 1),
                            date = dateRes.value,
                            names = names,
                            phoneNumber = r.getOrElse(3) { "" }.trim(),
                            workOrderNumber = r.getOrElse(4) { "" }.trim(),
                            qidNumber = r.getOrElse(5) { "" }.trim(),
                            flatDetails = r.getOrElse(6) { "" }.trim(),
                            requestDetails = details,
                            dateNeedsReview = dateRes.needsReview,
                            needsReview = names.isBlank() || details.isBlank() || dateRes.value.isBlank()
                        )
                    )
                }
            }
            IngestTarget.VISITORS -> {
                data.forEach { r ->
                    val disp = r.getOrElse(0) { "" }
                    if (disp.isBlank() || disp.startsWith("SUM", true)) return@forEach
                    val dateRes = OpsDateTime.normalizeLegacyDate(disp)
                    val iso = dateRes.value.ifBlank { disp.trim() }
                    val display = if (dateRes.isIso) OpsDateTime.formatForDisplay(iso) else disp.trim()
                    val monthKey = OpsDateTime.monthKeyOf(iso).orEmpty()
                    val entity = VisitorDayEntity(
                        dateIso = iso,
                        displayDate = display,
                        monthKey = monthKey,
                        visitorCount = r.getOrNull(1)?.toIntOrNull() ?: 0,
                        viewingCount = r.getOrNull(2)?.toIntOrNull() ?: 0,
                        flatDetails = r.getOrElse(3) { "" }.trim(),
                        notes = r.getOrElse(4) { "" }.trim(),
                        dateNeedsReview = dateRes.needsReview,
                        needsReview = dateRes.needsReview
                    )
                    if (!entity.isUnreachedEmptyFutureDay()) {
                        visitors.add(entity)
                    }
                }
            }
            IngestTarget.SPARE_KEYS -> {
                data.forEach { r ->
                    val unitCode = normalizeSpareUnitCode(XlsxEngine.cleanCellText(r.getOrElse(0) { "" }))
                    if (unitCode.isNotBlank()) {
                        spareKeys.add(
                            SpareKeyInventoryEntity(
                                unitCode = unitCode,
                                officeKeyCount = (r.getOrNull(1)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                                lastMovementType = XlsxEngine.cleanCellText(r.getOrElse(2) { "" }).ifBlank { SpareKeyMovementType.XLSX_IMPORT },
                                lastKeyDelta = r.getOrNull(3)?.trim()?.toIntOrNull() ?: 0,
                                lastRelatedKeySi = r.getOrNull(4)?.trim()?.toIntOrNull(),
                                notes = XlsxEngine.cleanCellText(r.getOrElse(5) { "" })
                            )
                        )
                    }
                }
            }
            IngestTarget.KAHRAMAA -> {
                data.forEach { r ->
                    XlsxEngine.parseKahramaaRow(r, headers, null)?.let { kahramaaAccounts.add(it) }
                }
            }
            IngestTarget.WORK_ORDERS -> {
                fun parseBool(raw: String): Boolean {
                    val u = raw.trim().uppercase(Locale.US)
                    return u in setOf("YES", "Y", "TRUE", "1", "DONE", "SIGNED", "HANDED", "CLOSED", "COMPLETED")
                }
                val statusIdx = headers.indexOfFirst { h ->
                    val clean = h.trim().lowercase(Locale.US)
                    clean == "status" || clean == "wo status" || clean == "work order status" || clean == "closed"
                }
                val remarksIdx = headers.indexOfFirst { h ->
                    val clean = h.trim().lowercase(Locale.US)
                    clean == "remarks" || clean == "notes" || clean == "note" || clean == "comments"
                }.let { if (it >= 0) it else 18 }
                data.forEachIndexed { idx, r ->
                    val woNo = WorkOrderNumberNormalizer.normalize(r.getOrElse(1) { "" })
                    val dateRes = OpsDateTime.normalizeLegacyDate(r.getOrElse(2) { "" })
                    val flat = r.getOrElse(4) { "" }.trim()
                    val desc = r.getOrElse(8) { "" }.trim()
                    if (woNo.isBlank() && flat.isBlank() && desc.isBlank()) return@forEachIndexed
                    val statusRaw = if (statusIdx >= 0) r.getOrElse(statusIdx) { "" }.trim() else ""
                    val rawWo = WorkOrderEntity(
                        sn = r.getOrNull(0)?.toIntOrNull() ?: (idx + 1),
                        workOrderNumber = woNo,
                        requestDate = dateRes.value,
                        category = r.getOrElse(3) { "" }.trim().ifBlank { WorkOrderCategory.inferFromText(desc) },
                        flatUnitLocation = flat,
                        tenantName = r.getOrElse(5) { "" }.trim(),
                        phoneNumber = r.getOrElse(6) { "" }.trim(),
                        qidNumber = r.getOrElse(7) { "" }.trim(),
                        description = desc,
                        requestedVia = r.getOrElse(9) { "" }.trim().ifBlank { "Waseef Landline" },
                        pmRepName = WorkOrderReps.canonicalPmRep(r.getOrElse(10) { "" }).ifBlank { WorkOrderReps.MR_SHAJITH },
                        pmSigned = parseBool(r.getOrElse(11) { "" }),
                        pmSignedDate = OpsDateTime.normalizeLegacyDate(r.getOrElse(12) { "" }).value,
                        tenantSigned = parseBool(r.getOrElse(13) { "" }),
                        tenantSignedDate = OpsDateTime.normalizeLegacyDate(r.getOrElse(14) { "" }).value,
                        handedToName = r.getOrElse(15) { "" }.trim().ifBlank { WorkOrderReps.MR_SANDEEP },
                        handedOver = parseBool(r.getOrElse(16) { "" }),
                        handedOverDate = OpsDateTime.normalizeLegacyDate(r.getOrElse(17) { "" }).value,
                        remarks = r.getOrElse(remarksIdx) { "" }.trim(),
                        dateNeedsReview = dateRes.needsReview,
                        needsReview = woNo.isBlank() || flat.isBlank() || desc.isBlank() || dateRes.value.isBlank()
                    )
                    workOrders.add(
                        WorkOrderStatusHelper.applyClosedCompletion(
                            wo = rawWo,
                            statusText = statusRaw
                        )
                    )
                }
            }
            IngestTarget.AUTO -> Unit
        }

        return ImportedWorkbookBundle(
            keys = keys,
            visitors = visitors,
            maintenance = maintenance,
            sports = sports,
            spareKeys = spareKeys,
            kahramaaAccounts = kahramaaAccounts,
            skippedTestRecords = skipped,
            workOrders = workOrders
        )
    }

    companion object {
        fun buildReviewSummary(bundle: ImportedWorkbookBundle): Pair<Int, List<String>> {
            val highlights = mutableListOf<String>()
            bundle.keys.filter { it.hasReviewFlag }.forEach { k ->
                val missing = buildList {
                    if (k.dateOut.isBlank() || k.dateNeedsReview) add("date")
                    if (k.flatUnitLocation.isBlank()) add("unit")
                    if (k.issuedTo.isBlank()) add("issuedTo")
                    if (!KeyStatus.isKnownStatus(k.status)) add("status='${k.status.ifBlank { "blank" }}'")
                }
                highlights.add("Key SI ${k.si}: needs review (${missing.joinToString(", ").ifBlank { "check fields" }})")
            }
            bundle.sports.filter { it.hasReviewFlag }.forEach { s ->
                val missing = buildList {
                    if (s.sport !in listOf("FOOTBALL", "PADEL")) add("sport='${s.sport.ifBlank { "blank" }}'")
                    if (s.date.isBlank() || s.dateNeedsReview) add("date")
                    if (s.time.isBlank()) add("time")
                    if (s.name.isBlank()) add("name")
                    if (s.durationPlayed <= 0.0) add("duration")
                }
                highlights.add("Sports SN ${s.sn}: needs review (${missing.joinToString(", ").ifBlank { "check fields" }})")
            }
            bundle.maintenance.filter { it.hasReviewFlag }.forEach { m ->
                highlights.add("Maintenance SN ${m.sn}: needs review (check date/name/details)")
            }
            bundle.workOrders.filter { it.hasReviewFlag }.forEach { wo ->
                val label = wo.workOrderNumber.ifBlank { "SN ${wo.sn}" }
                highlights.add("Work Order $label: needs review (check WO#/flat/date/description)")
            }
            bundle.visitors.filter { it.hasReviewFlag }.forEach { v ->
                highlights.add("Visitors ${v.displayDate}: date needs review")
            }
            bundle.spareKeys.filter { it.hasReviewFlag }.forEach { sp ->
                highlights.add("Spare Keys ${sp.unitCode}: ${sp.notes.ifBlank { "verify office key count" }}")
            }
            bundle.kahramaaAccounts.filter { it.hasReviewFlag }.forEach { km ->
                highlights.add("Kahramaa ${km.unitCode}: missing Kahramaa / electricity / water meter numbers")
            }
            return highlights.size to highlights
        }

        internal fun sanitizeCsvCell(value: Any?): String {
            if (value == null) return ""
            if (value is Number) return value.toString()
            val raw = value.toString()
            if (raw.isEmpty()) return ""
            val firstChar = raw[0]
            val trimmedFirst = raw.trimStart().firstOrNull()
            val needsNeutralization =
                firstChar == '=' || firstChar == '+' || firstChar == '-' ||
                    firstChar == '@' || firstChar == '\t' || firstChar == '\r' ||
                    trimmedFirst == '=' || trimmedFirst == '+' ||
                    trimmedFirst == '-' || trimmedFirst == '@'
            return if (needsNeutralization) "'$raw" else raw
        }
    }

    private fun csvRow(vararg values: Any?): String =
        values.joinToString(",") { v ->
            val s = sanitizeCsvCell(v)
            if (s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')) {
                "\"${s.replace("\"", "\"\"")}\""
            } else {
                s
            }
        }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }
}
