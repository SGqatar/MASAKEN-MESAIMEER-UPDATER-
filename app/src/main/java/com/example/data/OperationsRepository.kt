package com.example.data

import androidx.room.withTransaction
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
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.TestRecordFilter
import com.example.notifications.OpsReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

data class SoftDeleteUndoToken(
    val entityType: String,
    val entityKey: String,
    val displayLabel: String
)

class OperationsRepository(
    private val db: MasakenDatabase,
    private val scheduler: OpsReminderScheduler,
    private val actorProvider: () -> Pair<String, String> = { "" to "Operator" },
    private val onQueueCloudSync: () -> Unit = {}
) {
    val keysFlow: Flow<List<KeyRegisterEntity>> = db.keyRegisterDao().observeAll()
    val visitorsFlow: Flow<List<VisitorDayEntity>> = db.visitorDayDao().observeAll()
        .map { list ->
            val todayIso = OpsDateTime.todayIso()
            list.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
        }
    val maintenanceFlow: Flow<List<MaintenanceRequestEntity>> = db.maintenanceRequestDao().observeAll()
        .map { it.sortedWithLatestDateFirst() }
    val workOrdersFlow: Flow<List<WorkOrderEntity>> = db.workOrderDao().observeAll()
        .map { it.sortedWithLatestDateFirst() }
    val sportsFlow: Flow<List<SportsBookingEntity>> = db.sportsBookingDao().observeAll()
    val remindersFlow: Flow<List<OpsReminderEntity>> = db.opsReminderDao().observeAll()
    val inspectionsFlow: Flow<List<InspectionReportEntity>> = db.inspectionReportDao().observeAll()
    val dispatchesFlow: Flow<List<ReportDispatchEntity>> = db.reportDispatchDao().observeAll()
    val spareKeysFlow: Flow<List<SpareKeyInventoryEntity>> = db.spareKeyDao().observeAll()
    val kahramaaFlow: Flow<List<KahramaaAccountEntity>> = db.kahramaaDao().observeAll()
    val kahramaaReadingsFlow: Flow<List<KahramaaReadingEntity>> = db.kahramaaReadingDao().observeAll()
    val auditLogsFlow: Flow<List<AuditLogEntity>> = db.auditLogDao().observeRecent()

    private fun currentActor(): Pair<String, String> = actorProvider()

    private fun auditEntry(
        entityType: String,
        entityKey: String,
        action: String,
        actorUid: String,
        actorLabel: String,
        timestampMillis: Long,
        oldValueJson: String = "",
        newValueJson: String = "",
        summary: String = ""
    ) = AuditLogEntity(
        id = UUID.randomUUID().toString(),
        entityType = entityType.trim().ifBlank { "OPS" }.take(60),
        entityKey = entityKey.trim().take(120),
        action = action.trim().ifBlank { "UPDATE" }.take(40),
        actorUid = actorUid.trim().take(128),
        actorLabel = actorLabel.trim().take(160),
        timestampMillis = timestampMillis.coerceAtLeast(0L),
        oldValueJson = oldValueJson.take(4000),
        newValueJson = newValueJson.take(4000),
        summary = summary.trim().take(500),
        syncStatus = SyncStatus.PENDING
    )

    @Volatile
    private var hasEnsuredSeeded = false

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        if (hasEnsuredSeeded) return@withContext
        MasakenDatabase.seedIfEmpty(db)
        scheduler.syncAll(db.opsReminderDao().getAllOnce())
        hasEnsuredSeeded = true
    }

    suspend fun getNextKeySi(): Int = db.withTransaction {
        db.keyRegisterDao().getMaxSi() + 1
    }

    suspend fun saveKeyEntry(entry: KeyRegisterEntity): Boolean =
        saveKeyEntryWithSpareUpdate(entry = entry, spareDelta = 0, spareMovementType = "", spareNote = "")

    suspend fun saveKeyEntryWithSpareUpdate(
        entry: KeyRegisterEntity,
        spareDelta: Int = 0,
        spareMovementType: String = "",
        spareNote: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        if (TestRecordFilter.isDeletedTestKeyRecord(entry)) {
            return@withContext false
        }
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val outRes = OpsDateTime.parseFormDateToIso(entry.dateOut)
        val inRes = OpsDateTime.parseFormDateToIso(entry.dateIn)
        val rawStatus = entry.status.trim()
        val canonicalStatus = KeyStatus.canonicalOrNull(rawStatus) ?: rawStatus
        val statusNeedsReview = !KeyStatus.isKnownStatus(canonicalStatus)

        var reminderToSchedule: OpsReminderEntity? = null
        var reminderToCancel: String? = null

        db.withTransaction {
            val existing = if (entry.si > 0) db.keyRegisterDao().getBySiIncludingDeleted(entry.si) else null
            val assignedSi = if (entry.si <= 0) db.keyRegisterDao().getMaxSi() + 1 else entry.si
            val clean = entry.copy(
                si = assignedSi,
                dateOut = outRes.value,
                timeOut = OpsDateTime.normalizeTime24h(entry.timeOut),
                dateIn = inRes.value,
                timeIn = OpsDateTime.normalizeTime24h(entry.timeIn),
                status = canonicalStatus,
                workOrderNumber = WorkOrderNumberNormalizer.normalize(entry.workOrderNumber),
                dateNeedsReview = outRes.needsReview || inRes.needsReview,
                needsReview = entry.needsReview || statusNeedsReview,
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: entry.createdAtMillis.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            if (existing == null) {
                db.keyRegisterDao().insert(clean)
            } else {
                db.keyRegisterDao().update(clean)
            }

            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KEY_REGISTER",
                    entityKey = "SI ${clean.si}",
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::keyToJson) ?: "",
                    newValueJson = keyToJson(clean),
                    summary = "${if (existing == null) "Created" else "Updated"} Key SI ${clean.si} (${clean.flatUnitLocation}) • ${clean.status}"
                )
            )

            if (spareDelta != 0) {
                val unitCode = normalizeSpareUnitCode(clean.flatUnitLocation)
                if (unitCode.isNotEmpty()) {
                    val existingSpare = db.spareKeyDao().getByUnitCodeIncludingDeleted(unitCode)
                    val baseCount = if (existingSpare != null && !existingSpare.isDeleted) existingSpare.officeKeyCount else 0
                    val nextCount = maxOf(0, baseCount + spareDelta)
                    val actualDelta = nextCount - baseCount
                    val movement = spareMovementType.trim().ifBlank {
                        if (spareDelta < 0) SpareKeyMovementType.MOVE_IN else SpareKeyMovementType.MOVE_OUT
                    }
                    val noteText = spareNote.trim().ifBlank {
                        val actionWord = if (spareDelta < 0) "Move-In issued" else "Move-Out returned"
                        "$actionWord via Key SI ${clean.si}"
                    }
                    val spareEntity = SpareKeyInventoryEntity(
                        unitCode = unitCode,
                        officeKeyCount = nextCount,
                        lastMovementType = movement,
                        lastKeyDelta = actualDelta,
                        lastRelatedKeySi = clean.si,
                        notes = noteText.take(500),
                        createdAtMillis = existingSpare?.createdAtMillis?.takeIf { it > 0L } ?: now,
                        updatedAtMillis = now,
                        updatedBy = label,
                        isDeleted = false,
                        deletedAtMillis = null,
                        deletedBy = "",
                        syncStatus = SyncStatus.PENDING,
                        syncError = ""
                    )
                    db.spareKeyDao().upsertSafe(spareEntity)
                    db.auditLogDao().insert(
                        auditEntry(
                            entityType = "SPARE_KEY",
                            entityKey = unitCode,
                            action = movement,
                            actorUid = uid,
                            actorLabel = label,
                            timestampMillis = now,
                            oldValueJson = existingSpare?.let(::spareKeyToJson) ?: """{"unitCode":"$unitCode","officeKeyCount":0}""",
                            newValueJson = spareKeyToJson(spareEntity),
                            summary = "Spare keys $unitCode: $baseCount -> $nextCount ($movement via Key SI ${clean.si})"
                        )
                    )
                }
            }

            val reminderId = "key_next_day_${clean.si}"
            val existingRem = db.opsReminderDao().getByIdIncludingDeleted(reminderId)
            if (clean.isUnreturnedAlert) {
                val nextDayMillis = OpsDateTime.nextDayAt(9, 0)
                val displayDateOut = OpsDateTime.formatForDisplay(clean.dateOut)
                val reminder = OpsReminderEntity(
                    id = reminderId,
                    type = ReminderType.KEY_NEXT_DAY,
                    title = "Verify Key Return — SI ${clean.si} (${clean.flatUnitLocation})",
                    message = "${clean.status} • Issued to ${clean.issuedTo} on $displayDateOut (${OpsDateTime.formatTimeAmPm(clean.timeOut)})",
                    relatedKeySi = clean.si,
                    scheduledAtMillis = nextDayMillis,
                    snoozedUntilMillis = null,
                    isDone = false,
                    createdAtMillis = existingRem?.createdAtMillis ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    syncStatus = SyncStatus.PENDING
                )
                db.opsReminderDao().upsertSafe(reminder)
                reminderToSchedule = reminder
            } else if (existingRem != null) {
                val completed = existingRem.copy(
                    isDone = true,
                    snoozedUntilMillis = null,
                    updatedAtMillis = now,
                    updatedBy = label,
                    syncStatus = SyncStatus.PENDING
                )
                db.opsReminderDao().update(completed)
                reminderToCancel = reminderId
            }
        }

        reminderToSchedule?.let { scheduler.scheduleReminder(it) }
        reminderToCancel?.let { scheduler.cancelReminder(it) }
        onQueueCloudSync()
        true
    }

    suspend fun markKeyReturned(
        entry: KeyRegisterEntity,
        returnedBy: String = "",
        dateIn: String,
        timeIn: String,
        spareReturnCount: Int = 0
    ): Result<Unit> {
        val cleanReturnedBy = returnedBy.trim()
        val inRes = OpsDateTime.parseFormDateToIso(dateIn)
        if (!inRes.isIso || inRes.needsReview) {
            return Result.failure(IllegalArgumentException("Valid return date (dd/MM/yyyy) is required."))
        }
        val cleanTimeIn = OpsDateTime.normalizeTime24h(timeIn)
        if (!OpsDateTime.isValidTime24h(cleanTimeIn)) {
            return Result.failure(IllegalArgumentException("Valid return time (e.g. 05:30 PM or 17:30) is required."))
        }
        if (spareReturnCount < 0) {
            return Result.failure(IllegalArgumentException("Returned spare key count cannot be negative."))
        }
        val outRes = OpsDateTime.parseFormDateToIso(entry.dateOut)
        val updated = entry.copy(
            status = KeyStatus.RETURNED,
            returnedBy = cleanReturnedBy,
            dateIn = inRes.value,
            timeIn = cleanTimeIn,
            dateNeedsReview = outRes.needsReview,
            needsReview = outRes.needsReview
        )
        val returnNote = if (spareReturnCount > 0) {
            if (cleanReturnedBy.isNotBlank()) "Returned by $cleanReturnedBy (SI ${entry.si})" else "Returned to office (SI ${entry.si})"
        } else {
            ""
        }
        saveKeyEntryWithSpareUpdate(
            entry = updated,
            spareDelta = spareReturnCount,
            spareMovementType = if (spareReturnCount > 0) SpareKeyMovementType.MOVE_OUT else "",
            spareNote = returnNote
        )
        return Result.success(Unit)
    }

    suspend fun setOrAdjustSpareKey(
        rawUnitCode: String,
        newCount: Int,
        movementType: String = SpareKeyMovementType.MANUAL_ADJUST,
        notes: String = "",
        relatedKeySi: Int? = null
    ): Result<SpareKeyInventoryEntity> = withContext(Dispatchers.IO) {
        val unitCode = normalizeSpareUnitCode(rawUnitCode)
        if (unitCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Unit / flat code is required (e.g. M-B12-01)."))
        }
        if (newCount < 0) {
            return@withContext Result.failure(IllegalArgumentException("Office spare key count cannot be negative."))
        }
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var saved: SpareKeyInventoryEntity? = null
        db.withTransaction {
            val existing = db.spareKeyDao().getByUnitCodeIncludingDeleted(unitCode)
            val prevCount = if (existing != null && !existing.isDeleted) existing.officeKeyCount else 0
            val entity = SpareKeyInventoryEntity(
                unitCode = unitCode,
                officeKeyCount = newCount,
                lastMovementType = movementType.trim().ifBlank { SpareKeyMovementType.MANUAL_ADJUST },
                lastKeyDelta = newCount - prevCount,
                lastRelatedKeySi = relatedKeySi ?: existing?.lastRelatedKeySi,
                notes = notes.trim().take(500),
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.spareKeyDao().upsertSafe(entity)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "SPARE_KEY",
                    entityKey = unitCode,
                    action = if (existing == null || existing.isDeleted) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::spareKeyToJson) ?: "",
                    newValueJson = spareKeyToJson(entity),
                    summary = "Office spare keys for $unitCode set to $newCount (was $prevCount)"
                )
            )
            saved = entity
        }
        onQueueCloudSync()
        Result.success(saved!!)
    }

    suspend fun softDeleteSpareKey(rawUnitCode: String): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val unitCode = normalizeSpareUnitCode(rawUnitCode)
        if (unitCode.isBlank()) return@withContext null
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.spareKeyDao().getByUnitCodeIncludingDeleted(unitCode) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.spareKeyDao().softDelete(unitCode, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "SPARE_KEY",
                    entityKey = unitCode,
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = spareKeyToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Spare Key Record ($unitCode)"
                )
            )
            token = SoftDeleteUndoToken("SPARE_KEY", unitCode, "Spare Keys ($unitCode)")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun saveKahramaaReading(
        reading: KahramaaReadingEntity,
        updateMasterBlankMeters: Boolean = true,
        overwriteMasterMeters: Boolean = false
    ): Result<KahramaaReadingEntity> = withContext(Dispatchers.IO) {
        val parts = SiteUnitCatalog.parseKahramaaUnitParts(reading.unitCode)
        val unitCode = parts.canonicalUnitKey.ifBlank { normalizeSpareUnitCode(reading.unitCode) }
        if (unitCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Unit code is required (e.g. M-D20-11)."))
        }
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val parsedDate = OpsDateTime.parseFormDateToIso(reading.readingDateIso)
        val finalDateIso = if (parsedDate.isIso) parsedDate.value else OpsDateTime.todayIso(now)
        val ordinalDate = OpsDateTime.formatKahramaaOrdinalDate(finalDateIso)
        val movement = KahramaaMovementType.normalize(reading.movementType)
        val cleanId = reading.id.trim().ifBlank { "kmr_${now}_${UUID.randomUUID().toString().take(8)}" }

        var saved: KahramaaReadingEntity? = null
        db.withTransaction {
            val existing = db.kahramaaReadingDao().getByIdIncludingDeleted(cleanId)
            val clean = reading.copy(
                id = cleanId,
                unitCode = unitCode,
                page2UnitLabel = reading.page2UnitLabel.trim().ifBlank { parts.page2UnitLabel }.uppercase(java.util.Locale.US),
                clusterArea = reading.clusterArea.trim().ifBlank { parts.clusterArea }.uppercase(java.util.Locale.US),
                buildingNo = reading.buildingNo.trim().ifBlank { parts.buildingNo }.uppercase(java.util.Locale.US),
                apartmentNo = reading.apartmentNo.trim().ifBlank { parts.apartmentNo }.uppercase(java.util.Locale.US),
                movementType = movement,
                readingDateIso = finalDateIso,
                readingDateOrdinal = ordinalDate,
                parentMeterNumber = reading.parentMeterNumber.trim().uppercase(java.util.Locale.US).take(80),
                electricMeterNumber = reading.electricMeterNumber.trim().uppercase(java.util.Locale.US).take(80),
                electricReadingKwh = reading.electricReadingKwh.trim().uppercase(java.util.Locale.US).take(80),
                waterMeterNumber = reading.waterMeterNumber.trim().uppercase(java.util.Locale.US).take(80),
                waterReadingM3 = reading.waterReadingM3.trim().uppercase(java.util.Locale.US).take(80),
                electricPhotoPath = reading.electricPhotoPath.trim().take(500),
                waterPhotoPath = reading.waterPhotoPath.trim().take(500),
                electricPhotoCloudPath = reading.electricPhotoCloudPath.trim().take(500),
                waterPhotoCloudPath = reading.waterPhotoCloudPath.trim().take(500),
                pdfLocalPath = reading.pdfLocalPath.trim().take(500),
                pdfCloudPath = reading.pdfCloudPath.trim().take(500),
                representativeName = reading.representativeName.trim().uppercase(java.util.Locale.US).take(160),
                notes = reading.notes.trim().uppercase(java.util.Locale.US).take(500),
                dateNeedsReview = parsedDate.needsReview && !parsedDate.isIso,
                needsReview = reading.needsReview,
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.kahramaaReadingDao().upsertSafe(clean)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KAHRAMAA_READING",
                    entityKey = "${clean.unitCode} (${clean.movementType})",
                    action = if (existing == null || existing.isDeleted) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::kahramaaReadingToJson) ?: "",
                    newValueJson = kahramaaReadingToJson(clean),
                    summary = "${KahramaaMovementType.displayLabel(clean.movementType)} reading for ${clean.page2UnitLabel} (${clean.readingDateOrdinal}) • E:${clean.electricReadingKwh.ifBlank { "-" }} W:${clean.waterReadingM3.ifBlank { "-" }}"
                )
            )

            if (updateMasterBlankMeters || overwriteMasterMeters) {
                val masterExisting = db.kahramaaDao().getByUnitCodeIncludingDeleted(clean.unitCode)
                val hasMeterData = clean.parentMeterNumber.isNotBlank() ||
                    clean.electricMeterNumber.isNotBlank() ||
                    clean.waterMeterNumber.isNotBlank()
                if (masterExisting == null || masterExisting.isDeleted) {
                    if (hasMeterData) {
                        val createdMaster = KahramaaAccountEntity(
                            unitCode = clean.unitCode,
                            kahramaaNumber = clean.parentMeterNumber,
                            electricityMeterNumber = clean.electricMeterNumber,
                            waterMeterNumber = clean.waterMeterNumber,
                            accountHolderName = masterExisting?.accountHolderName.orEmpty(),
                            status = masterExisting?.status?.ifBlank { "ACTIVE" } ?: "ACTIVE",
                            notes = "Linked from Kahramaa ${KahramaaMovementType.displayLabel(clean.movementType)} (${clean.readingDateOrdinal})",
                            dateNeedsReview = false,
                            needsReview = false,
                            createdAtMillis = masterExisting?.createdAtMillis?.takeIf { it > 0L } ?: now,
                            updatedAtMillis = now,
                            updatedBy = label,
                            isDeleted = false,
                            deletedAtMillis = null,
                            deletedBy = "",
                            syncStatus = SyncStatus.PENDING,
                            syncError = ""
                        )
                        db.kahramaaDao().upsertSafe(createdMaster)
                    }
                } else {
                    val nextKm = when {
                        overwriteMasterMeters && clean.parentMeterNumber.isNotBlank() -> clean.parentMeterNumber
                        masterExisting.kahramaaNumber.isBlank() && clean.parentMeterNumber.isNotBlank() -> clean.parentMeterNumber
                        else -> masterExisting.kahramaaNumber
                    }
                    val nextElec = when {
                        overwriteMasterMeters && clean.electricMeterNumber.isNotBlank() -> clean.electricMeterNumber
                        masterExisting.electricityMeterNumber.isBlank() && clean.electricMeterNumber.isNotBlank() -> clean.electricMeterNumber
                        else -> masterExisting.electricityMeterNumber
                    }
                    val nextWater = when {
                        overwriteMasterMeters && clean.waterMeterNumber.isNotBlank() -> clean.waterMeterNumber
                        masterExisting.waterMeterNumber.isBlank() && clean.waterMeterNumber.isNotBlank() -> clean.waterMeterNumber
                        else -> masterExisting.waterMeterNumber
                    }
                    if (nextKm != masterExisting.kahramaaNumber ||
                        nextElec != masterExisting.electricityMeterNumber ||
                        nextWater != masterExisting.waterMeterNumber
                    ) {
                        val updatedMaster = masterExisting.copy(
                            kahramaaNumber = nextKm,
                            electricityMeterNumber = nextElec,
                            waterMeterNumber = nextWater,
                            needsReview = nextKm.isBlank() && nextElec.isBlank() && nextWater.isBlank(),
                            updatedAtMillis = now,
                            updatedBy = label,
                            syncStatus = SyncStatus.PENDING,
                            syncError = ""
                        )
                        db.kahramaaDao().upsertSafe(updatedMaster)
                    }
                }
            }
            saved = clean
        }
        onQueueCloudSync()
        Result.success(saved!!)
    }

    suspend fun softDeleteKahramaaReading(id: String): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val cleanId = id.trim()
        if (cleanId.isBlank()) return@withContext null
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.kahramaaReadingDao().getByIdIncludingDeleted(cleanId) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.kahramaaReadingDao().softDelete(cleanId, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KAHRAMAA_READING",
                    entityKey = "${existing.unitCode} (${existing.movementType})",
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = kahramaaReadingToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Kahramaa ${KahramaaMovementType.displayLabel(existing.movementType)} reading (${existing.page2UnitLabel})"
                )
            )
            token = SoftDeleteUndoToken(
                entityType = "KAHRAMAA_READING",
                entityKey = cleanId,
                displayLabel = "Kahramaa ${existing.page2UnitLabel} (${existing.readingDateOrdinal})"
            )
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun resetZeroStockXlsxSpareKeys(): Int = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var removedCount = 0
        db.withTransaction {
            val staleRows = db.spareKeyDao().getZeroStockByMovementOnce(SpareKeyMovementType.XLSX_IMPORT)
            if (staleRows.isNotEmpty()) {
                removedCount = staleRows.size
                db.spareKeyDao().softDeleteZeroStockByMovement(
                    movementType = SpareKeyMovementType.XLSX_IMPORT,
                    deletedAtMillis = now,
                    deletedBy = label,
                    syncStatus = SyncStatus.PENDING
                )
                db.auditLogDao().insert(
                    auditEntry(
                        entityType = "SPARE_KEY",
                        entityKey = "BULK_RESET",
                        action = "CLEANUP_ZERO_XLSX",
                        actorUid = uid,
                        actorLabel = label,
                        timestampMillis = now,
                        oldValueJson = """{"removedCount":$removedCount,"movementType":"${SpareKeyMovementType.XLSX_IMPORT}"}""",
                        newValueJson = """{"clearedZeroStockXlsx":true}""",
                        summary = "Cleared $removedCount auto-imported 0-key XLSX spare key placeholder(s) for clean re-import"
                    )
                )
            }
        }
        if (removedCount > 0) onQueueCloudSync()
        removedCount
    }

    suspend fun saveKahramaaAccount(account: KahramaaAccountEntity): Result<KahramaaAccountEntity> = withContext(Dispatchers.IO) {
        val unitCode = normalizeSpareUnitCode(account.unitCode)
        if (unitCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Unit / flat code is required (e.g. M-A01-14)."))
        }
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var saved: KahramaaAccountEntity? = null
        db.withTransaction {
            val existing = db.kahramaaDao().getByUnitCodeIncludingDeleted(unitCode)
            val cleanKm = account.kahramaaNumber.trim().take(80)
            val cleanElec = account.electricityMeterNumber.trim().take(80)
            val cleanWater = account.waterMeterNumber.trim().take(80)
            val cleanHolder = account.accountHolderName.trim().take(160)
            val cleanStatus = account.status.trim().take(60)
            val cleanNotes = account.notes.trim().take(500)
            val entity = KahramaaAccountEntity(
                unitCode = unitCode,
                kahramaaNumber = cleanKm,
                electricityMeterNumber = cleanElec,
                waterMeterNumber = cleanWater,
                accountHolderName = cleanHolder,
                status = cleanStatus,
                notes = cleanNotes,
                dateNeedsReview = false,
                needsReview = cleanKm.isBlank() && cleanElec.isBlank() && cleanWater.isBlank(),
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.kahramaaDao().upsertSafe(entity)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KAHRAMAA",
                    entityKey = unitCode,
                    action = if (existing == null || existing.isDeleted) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::kahramaaToJson) ?: "",
                    newValueJson = kahramaaToJson(entity),
                    summary = "Saved Kahramaa for $unitCode (No: ${cleanKm.ifBlank { "-" }}, E: ${cleanElec.ifBlank { "-" }}, W: ${cleanWater.ifBlank { "-" }})"
                )
            )
            saved = entity
        }
        onQueueCloudSync()
        Result.success(saved!!)
    }

    suspend fun softDeleteKahramaaAccount(rawUnitCode: String): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val unitCode = normalizeSpareUnitCode(rawUnitCode)
        if (unitCode.isBlank()) return@withContext null
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.kahramaaDao().getByUnitCodeIncludingDeleted(unitCode) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.kahramaaDao().softDelete(unitCode, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KAHRAMAA",
                    entityKey = unitCode,
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = kahramaaToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Kahramaa Record ($unitCode)"
                )
            )
            token = SoftDeleteUndoToken("KAHRAMAA", unitCode, "Kahramaa ($unitCode)")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun softDeleteKey(si: Int): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.keyRegisterDao().getBySiIncludingDeleted(si) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.keyRegisterDao().softDelete(si, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "KEY_REGISTER",
                    entityKey = "SI $si",
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = keyToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Key SI $si (${existing.flatUnitLocation})"
                )
            )
            token = SoftDeleteUndoToken("KEY_REGISTER", si.toString(), "Key SI $si (${existing.flatUnitLocation})")
        }
        scheduler.cancelReminder("key_next_day_$si")
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun restoreSoftDeleted(token: SoftDeleteUndoToken) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var reschedule: OpsReminderEntity? = null
        db.withTransaction {
            when (token.entityType) {
                "KEY_REGISTER" -> {
                    val si = token.entityKey.toIntOrNull() ?: return@withTransaction
                    db.keyRegisterDao().restore(si, now, label, SyncStatus.PENDING)
                    val restored = db.keyRegisterDao().getBySiIncludingDeleted(si)
                    if (restored?.isUnreturnedAlert == true) {
                        val rem = db.opsReminderDao().getByIdIncludingDeleted("key_next_day_$si")
                        if (rem != null) reschedule = rem
                    }
                }
                "SPARE_KEY" -> db.spareKeyDao().restore(token.entityKey, now, label, SyncStatus.PENDING)
                "KAHRAMAA" -> db.kahramaaDao().restore(token.entityKey, now, label, SyncStatus.PENDING)
                "VISITOR_DAY" -> db.visitorDayDao().restore(token.entityKey, now, label, SyncStatus.PENDING)
                "MAINTENANCE" -> {
                    val sn = token.entityKey.toIntOrNull() ?: return@withTransaction
                    db.maintenanceRequestDao().restore(sn, now, label, SyncStatus.PENDING)
                }
                "WORK_ORDER" -> {
                    val sn = token.entityKey.toIntOrNull() ?: return@withTransaction
                    db.workOrderDao().restore(sn, now, label, SyncStatus.PENDING)
                }
                "SPORTS" -> {
                    val sn = token.entityKey.toIntOrNull() ?: return@withTransaction
                    db.sportsBookingDao().restore(sn, now, label, SyncStatus.PENDING)
                }
                "INSPECTION" -> db.inspectionReportDao().restore(token.entityKey, now, label, SyncStatus.PENDING)
                "KAHRAMAA_READING" -> db.kahramaaReadingDao().restore(token.entityKey, now, label, SyncStatus.PENDING)
            }
            db.auditLogDao().insert(
                auditEntry(
                    entityType = token.entityType,
                    entityKey = token.entityKey,
                    action = "RESTORE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = """{"isDeleted":true}""",
                    newValueJson = """{"isDeleted":false}""",
                    summary = "Restored ${token.displayLabel}"
                )
            )
        }
        reschedule?.let { scheduler.scheduleReminder(it) }
        onQueueCloudSync()
    }

    suspend fun incrementTodayVisitor(
        dateIso: String = OpsDateTime.todayIso(),
        displayDate: String = OpsDateTime.todayDisplay()
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        db.withTransaction {
            val existing = db.visitorDayDao().getByDateIsoIncludingDeleted(dateIso)
            val normalizedDisplay = OpsDateTime.formatForDisplay(dateIso).ifBlank { displayDate }
            val updated = if (existing != null && !existing.isDeleted) {
                existing.copy(
                    displayDate = normalizedDisplay,
                    visitorCount = existing.visitorCount + 1,
                    updatedAtMillis = now,
                    updatedBy = label,
                    syncStatus = SyncStatus.PENDING,
                    syncError = ""
                )
            } else {
                VisitorDayEntity(
                    dateIso = dateIso,
                    displayDate = normalizedDisplay,
                    monthKey = OpsDateTime.monthKeyOf(dateIso).orEmpty(),
                    visitorCount = 1,
                    viewingCount = 0,
                    flatDetails = "",
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.visitorDayDao().upsertSafe(updated)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "VISITOR_DAY",
                    entityKey = dateIso,
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::visitorToJson) ?: "",
                    newValueJson = visitorToJson(updated),
                    summary = "Logged +1 PM Visitor on $normalizedDisplay (total ${updated.visitorCount})"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun incrementTodayViewing(
        flatDetail: String,
        dateIso: String = OpsDateTime.todayIso(),
        displayDate: String = OpsDateTime.todayDisplay()
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val cleanFlat = flatDetail.trim()
        db.withTransaction {
            val existing = db.visitorDayDao().getByDateIsoIncludingDeleted(dateIso)
            val normalizedDisplay = OpsDateTime.formatForDisplay(dateIso).ifBlank { displayDate }
            val updated = if (existing != null && !existing.isDeleted) {
                val combinedFlats = when {
                    cleanFlat.isBlank() -> existing.flatDetails
                    existing.flatDetails.isBlank() || existing.flatDetails == "-" -> cleanFlat
                    else -> "${existing.flatDetails}, $cleanFlat"
                }
                existing.copy(
                    displayDate = normalizedDisplay,
                    viewingCount = existing.viewingCount + 1,
                    visitorCount = maxOf(existing.visitorCount, existing.viewingCount + 1),
                    flatDetails = combinedFlats,
                    updatedAtMillis = now,
                    updatedBy = label,
                    syncStatus = SyncStatus.PENDING,
                    syncError = ""
                )
            } else {
                VisitorDayEntity(
                    dateIso = dateIso,
                    displayDate = normalizedDisplay,
                    monthKey = OpsDateTime.monthKeyOf(dateIso).orEmpty(),
                    visitorCount = 1,
                    viewingCount = 1,
                    flatDetails = cleanFlat,
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.visitorDayDao().upsertSafe(updated)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "VISITOR_DAY",
                    entityKey = dateIso,
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::visitorToJson) ?: "",
                    newValueJson = visitorToJson(updated),
                    summary = "Logged +1 Apartment Viewing ($cleanFlat) on $normalizedDisplay"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun saveVisitorDay(day: VisitorDayEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val isoRes = OpsDateTime.parseFormDateToIso(day.dateIso.ifBlank { day.displayDate })
        val finalIso = isoRes.value.ifBlank { day.dateIso }
        val finalDisplay = if (isoRes.isIso) {
            OpsDateTime.formatForDisplay(finalIso)
        } else {
            day.displayDate.ifBlank { finalIso }
        }
        db.withTransaction {
            val existing = db.visitorDayDao().getByDateIsoIncludingDeleted(finalIso)
            val clean = day.copy(
                dateIso = finalIso,
                displayDate = finalDisplay,
                monthKey = OpsDateTime.monthKeyOf(finalIso) ?: day.monthKey,
                dateNeedsReview = isoRes.needsReview || !isoRes.isIso,
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.visitorDayDao().upsertSafe(clean)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "VISITOR_DAY",
                    entityKey = clean.dateIso,
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::visitorToJson) ?: "",
                    newValueJson = visitorToJson(clean),
                    summary = "Saved PM Visitor Day ${clean.displayDate}: ${clean.visitorCount} visitors, ${clean.viewingCount} viewings"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun saveMaintenanceRequest(item: MaintenanceRequestEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val dateRes = OpsDateTime.parseFormDateToIso(item.date)
        db.withTransaction {
            val existing = if (item.sn > 0) db.maintenanceRequestDao().getBySnIncludingDeleted(item.sn) else null
            val finalSn = if (item.sn <= 0) db.maintenanceRequestDao().getMaxSn() + 1 else item.sn
            val clean = item.copy(
                sn = finalSn,
                date = dateRes.value,
                dateNeedsReview = dateRes.needsReview,
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            if (existing == null) {
                db.maintenanceRequestDao().insert(clean)
            } else {
                db.maintenanceRequestDao().update(clean)
            }
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "MAINTENANCE",
                    entityKey = "SN $finalSn",
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::maintenanceToJson) ?: "",
                    newValueJson = maintenanceToJson(clean),
                    summary = "${if (existing == null) "Created" else "Updated"} Maintenance SN $finalSn (${clean.flatDetails})"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun softDeleteMaintenanceRequest(sn: Int): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.maintenanceRequestDao().getBySnIncludingDeleted(sn) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.maintenanceRequestDao().softDelete(sn, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "MAINTENANCE",
                    entityKey = "SN $sn",
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = maintenanceToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Maintenance SN $sn (${existing.flatDetails})"
                )
            )
            token = SoftDeleteUndoToken("MAINTENANCE", sn.toString(), "Maintenance SN $sn (${existing.flatDetails})")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun getNextWorkOrderSn(): Int = db.withTransaction {
        db.workOrderDao().getMaxSn() + 1
    }

    suspend fun saveWorkOrder(item: WorkOrderEntity): WorkOrderEntity = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val completedItem = WorkOrderStatusHelper.applyClosedCompletion(item)
        val dateRes = OpsDateTime.parseFormDateToIso(completedItem.requestDate)
        val pmDateRes = if (completedItem.pmSignedDate.isNotBlank()) OpsDateTime.parseFormDateToIso(completedItem.pmSignedDate) else null
        val tenantDateRes = if (completedItem.tenantSignedDate.isNotBlank()) OpsDateTime.parseFormDateToIso(completedItem.tenantSignedDate) else null
        val handedDateRes = if (completedItem.handedOverDate.isNotBlank()) OpsDateTime.parseFormDateToIso(completedItem.handedOverDate) else null
        val normalizedWo = WorkOrderNumberNormalizer.normalize(completedItem.workOrderNumber)
        val normalizedPmRep = WorkOrderReps.canonicalPmRep(completedItem.pmRepName).ifBlank { WorkOrderReps.MR_SHAJITH }
        val normalizedHandedTo = completedItem.handedToName.trim().uppercase(java.util.Locale.US).ifBlank { WorkOrderReps.MR_SANDEEP }
        val cleanCategory = completedItem.category.trim().ifBlank {
            WorkOrderCategory.inferFromText(completedItem.description, completedItem.remarks)
        }
        lateinit var saved: WorkOrderEntity
        db.withTransaction {
            val existingBySn = if (completedItem.sn > 0) db.workOrderDao().getBySnIncludingDeleted(completedItem.sn) else null
            val existingByWo = if (existingBySn == null && normalizedWo.isNotBlank()) {
                db.workOrderDao().getByWorkOrderNumberIncludingDeleted(normalizedWo)
            } else {
                null
            }
            val existing = existingBySn ?: existingByWo
            val finalSn = existing?.sn ?: if (completedItem.sn <= 0) db.workOrderDao().getMaxSn() + 1 else completedItem.sn
            val todayIso = OpsDateTime.todayIso(now)
            val clean = completedItem.copy(
                sn = finalSn,
                workOrderNumber = normalizedWo,
                requestDate = dateRes.value.ifBlank { todayIso },
                category = cleanCategory,
                flatUnitLocation = completedItem.flatUnitLocation.trim().take(80),
                tenantName = completedItem.tenantName.trim().take(160),
                phoneNumber = completedItem.phoneNumber.trim().take(40),
                qidNumber = completedItem.qidNumber.trim().take(40),
                description = completedItem.description.trim().take(1000),
                requestedVia = completedItem.requestedVia.trim().ifBlank { "Waseef Landline" }.take(80),
                pmRepName = normalizedPmRep.take(80),
                pmSignedDate = when {
                    !completedItem.pmSigned -> ""
                    pmDateRes != null && pmDateRes.isIso -> pmDateRes.value
                    completedItem.pmSignedDate.isNotBlank() -> completedItem.pmSignedDate.trim().take(40)
                    else -> todayIso
                },
                tenantSignedDate = when {
                    !completedItem.tenantSigned -> ""
                    tenantDateRes != null && tenantDateRes.isIso -> tenantDateRes.value
                    completedItem.tenantSignedDate.isNotBlank() -> completedItem.tenantSignedDate.trim().take(40)
                    else -> todayIso
                },
                handedToName = normalizedHandedTo.take(80),
                handedOverDate = when {
                    !completedItem.handedOver -> ""
                    handedDateRes != null && handedDateRes.isIso -> handedDateRes.value
                    completedItem.handedOverDate.isNotBlank() -> completedItem.handedOverDate.trim().take(40)
                    else -> todayIso
                },
                remarks = completedItem.remarks.trim().take(500),
                dateNeedsReview = dateRes.needsReview ||
                    (pmDateRes?.needsReview == true) ||
                    (tenantDateRes?.needsReview == true) ||
                    (handedDateRes?.needsReview == true),
                needsReview = completedItem.needsReview || normalizedWo.isBlank(),
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            if (existing == null) {
                db.workOrderDao().insert(clean)
            } else {
                db.workOrderDao().update(clean)
            }
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "WORK_ORDER",
                    entityKey = clean.workOrderNumber.ifBlank { "SN $finalSn" },
                    action = if (existing == null || existing.isDeleted) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::workOrderToJson) ?: "",
                    newValueJson = workOrderToJson(clean),
                    summary = "${if (existing == null) "Created" else "Updated"} Work Order ${clean.workOrderNumber.ifBlank { "SN $finalSn" }} (${clean.flatUnitLocation}) • ${clean.lifecycleStage.label}"
                )
            )
            saved = clean
        }
        onQueueCloudSync()
        saved
    }

    suspend fun softDeleteWorkOrder(sn: Int): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.workOrderDao().getBySnIncludingDeleted(sn) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.workOrderDao().softDelete(sn, now, label, SyncStatus.PENDING)
            val labelWo = existing.workOrderNumber.ifBlank { "SN $sn" }
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "WORK_ORDER",
                    entityKey = labelWo,
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = workOrderToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Work Order $labelWo (${existing.flatUnitLocation})"
                )
            )
            token = SoftDeleteUndoToken("WORK_ORDER", sn.toString(), "Work Order $labelWo (${existing.flatUnitLocation})")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun saveSportsBooking(booking: SportsBookingEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val dateRes = OpsDateTime.parseFormDateToIso(booking.date)
        val sportValid = booking.sport.equals("FOOTBALL", true) || booking.sport.equals("PADEL", true)
        db.withTransaction {
            val existing = if (booking.sn > 0) db.sportsBookingDao().getBySnIncludingDeleted(booking.sn) else null
            val finalSn = if (booking.sn <= 0) db.sportsBookingDao().getMaxSn() + 1 else booking.sn
            val clean = booking.copy(
                sn = finalSn,
                date = dateRes.value,
                dateNeedsReview = dateRes.needsReview || !dateRes.isIso,
                needsReview = booking.needsReview || dateRes.needsReview || !dateRes.isIso || !sportValid || booking.durationPlayed <= 0.0,
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            if (existing == null) {
                db.sportsBookingDao().insert(clean)
            } else {
                db.sportsBookingDao().update(clean)
            }
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "SPORTS",
                    entityKey = "SN $finalSn",
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.let(::sportsToJson) ?: "",
                    newValueJson = sportsToJson(clean),
                    summary = "${if (existing == null) "Created" else "Updated"} ${clean.sport} SN $finalSn (${clean.unitDetails})"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun updateSportsAttachmentCloudPath(
        snHint: Int,
        date: String,
        time: String,
        name: String,
        cloudPath: String
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var updatedSn = 0
        db.withTransaction {
            val existing = if (snHint > 0) {
                db.sportsBookingDao().getBySnIncludingDeleted(snHint)
            } else {
                db.sportsBookingDao().getAllIncludingDeletedOnce()
                    .filter { !it.isDeleted && it.time == time && it.name == name }
                    .maxByOrNull { it.sn }
            } ?: return@withTransaction
            updatedSn = existing.sn
            val updated = existing.copy(
                attachmentCloudPath = cloudPath,
                updatedAtMillis = now,
                updatedBy = label,
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.sportsBookingDao().update(updated)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "SPORTS",
                    entityKey = "SN $updatedSn",
                    action = "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = sportsToJson(existing),
                    newValueJson = sportsToJson(updated),
                    summary = "Linked cloud attachment for ${updated.sport} SN $updatedSn"
                )
            )
        }
        if (updatedSn > 0) onQueueCloudSync()
    }

    suspend fun softDeleteSportsBooking(sn: Int): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.sportsBookingDao().getBySnIncludingDeleted(sn) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.sportsBookingDao().softDelete(sn, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "SPORTS",
                    entityKey = "SN $sn",
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = sportsToJson(existing),
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted ${existing.sport} SN $sn (${existing.unitDetails})"
                )
            )
            token = SoftDeleteUndoToken("SPORTS", sn.toString(), "${existing.sport} SN $sn (${existing.unitDetails})")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun toggleReminderChecklist(reminder: OpsReminderEntity, bitIndex: Int) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val newMask = reminder.checklistMask xor (1 shl bitIndex)
        val allChecked = (newMask and 0b1111) == 0b1111
        val updated = reminder.copy(
            checklistMask = newMask,
            isDone = allChecked,
            updatedAtMillis = now,
            updatedBy = label,
            syncStatus = SyncStatus.PENDING,
            syncError = ""
        )
        db.withTransaction {
            db.opsReminderDao().upsertSafe(updated)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "REMINDER",
                    entityKey = reminder.id,
                    action = "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = """{"checklistMask":${reminder.checklistMask},"isDone":${reminder.isDone}}""",
                    newValueJson = """{"checklistMask":${updated.checklistMask},"isDone":${updated.isDone}}""",
                    summary = "Toggled reminder checklist ${reminder.title}"
                )
            )
        }
        if (allChecked) scheduler.cancelReminder(updated.id) else scheduler.scheduleReminder(updated)
        onQueueCloudSync()
    }

    suspend fun snoozeReminder30Min(reminder: OpsReminderEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val snoozed = reminder.copy(
            snoozedUntilMillis = now + 30 * 60 * 1000L,
            isDone = false,
            updatedAtMillis = now,
            updatedBy = label,
            syncStatus = SyncStatus.PENDING,
            syncError = ""
        )
        db.withTransaction {
            db.opsReminderDao().upsertSafe(snoozed)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "REMINDER",
                    entityKey = reminder.id,
                    action = "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = """{"snoozedUntilMillis":${reminder.snoozedUntilMillis}}""",
                    newValueJson = """{"snoozedUntilMillis":${snoozed.snoozedUntilMillis}}""",
                    summary = "Snoozed reminder 30 min: ${reminder.title}"
                )
            )
        }
        scheduler.scheduleReminder(snoozed)
        onQueueCloudSync()
    }

    suspend fun setReminderDone(reminder: OpsReminderEntity, done: Boolean) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        // Compute next recurring occurrence when marking recurring operational reminders done
        val nextScheduled = if (done) {
            when (reminder.type) {
                ReminderType.DAILY_0740 -> OpsDateTime.nextDailyAt(7, 40, fromMillis = now + 60_000L)
                ReminderType.DAILY_1530 -> OpsDateTime.nextDailyAt(15, 30, fromMillis = now + 60_000L)
                ReminderType.SAT_AUDIT_0900 -> OpsDateTime.nextWeeklySaturday(9, 0, fromMillis = now + 24 * 60 * 60 * 1000L)
                ReminderType.WEEKLY_REPORT_FRI -> OpsDateTime.nextWeeklySaturday(16, 0, fromMillis = now + 24 * 60 * 60 * 1000L)
                ReminderType.MONTHLY_REPORT_EOM -> OpsDateTime.nextFirstOfMonth(9, 0, fromMillis = now + 24 * 60 * 60 * 1000L)
                else -> reminder.scheduledAtMillis
            }
        } else {
            reminder.scheduledAtMillis
        }
        val updated = reminder.copy(
            isDone = done,
            snoozedUntilMillis = null,
            scheduledAtMillis = nextScheduled,
            updatedAtMillis = now,
            updatedBy = label,
            syncStatus = SyncStatus.PENDING,
            syncError = ""
        )
        db.withTransaction {
            db.opsReminderDao().upsertSafe(updated)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "REMINDER",
                    entityKey = reminder.id,
                    action = "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = """{"isDone":${reminder.isDone},"scheduledAtMillis":${reminder.scheduledAtMillis}}""",
                    newValueJson = """{"isDone":${updated.isDone},"scheduledAtMillis":${updated.scheduledAtMillis}}""",
                    summary = "${if (done) "Completed" else "Reopened"} reminder: ${reminder.title}"
                )
            )
        }
        if (done && reminder.type == ReminderType.KEY_NEXT_DAY) {
            scheduler.cancelReminder(updated.id)
        } else if (done) {
            scheduler.scheduleReminder(updated.copy(isDone = false))
        } else {
            scheduler.scheduleReminder(updated)
        }
        onQueueCloudSync()
    }

    suspend fun saveInspectionReport(report: InspectionReportEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        val dateRes = OpsDateTime.parseFormDateToIso(report.inspectionDate)
        db.withTransaction {
            val existing = db.inspectionReportDao().getByIdIncludingDeleted(report.id)
            val clean = report.copy(
                inspectionDate = dateRes.value,
                dateNeedsReview = dateRes.needsReview,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                deletedAtMillis = null,
                deletedBy = "",
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.inspectionReportDao().upsertSafe(clean)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "INSPECTION",
                    entityKey = clean.id,
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing?.buildingName ?: "",
                    newValueJson = "${clean.buildingName} (${clean.itemCount} items)",
                    summary = "Saved Building Inspection: ${clean.buildingName}"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun softDeleteInspectionReport(id: String): SoftDeleteUndoToken? = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        var token: SoftDeleteUndoToken? = null
        db.withTransaction {
            val existing = db.inspectionReportDao().getByIdIncludingDeleted(id) ?: return@withTransaction
            if (existing.isDeleted) return@withTransaction
            db.inspectionReportDao().softDelete(id, now, label, SyncStatus.PENDING)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "INSPECTION",
                    entityKey = id,
                    action = "SOFT_DELETE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = existing.buildingName,
                    newValueJson = """{"isDeleted":true,"deletedAtMillis":$now}""",
                    summary = "Soft-deleted Inspection ${existing.buildingName}"
                )
            )
            token = SoftDeleteUndoToken("INSPECTION", id, "Inspection ${existing.buildingName}")
        }
        if (token != null) onQueueCloudSync()
        token
    }

    suspend fun saveReportDispatch(dispatch: ReportDispatchEntity) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        db.withTransaction {
            val existing = db.reportDispatchDao().getByIdIncludingDeleted(dispatch.id)
            val clean = dispatch.copy(
                createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                updatedAtMillis = now,
                updatedBy = label,
                isDeleted = false,
                syncStatus = SyncStatus.PENDING,
                syncError = ""
            )
            db.reportDispatchDao().upsertSafe(clean)
            db.auditLogDao().insert(
                auditEntry(
                    entityType = "DISPATCH",
                    entityKey = clean.id,
                    action = if (existing == null) "CREATE" else "UPDATE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = "",
                    newValueJson = "${clean.reportType}: ${clean.subject}",
                    summary = "Logged Report Dispatch (${clean.reportType}) via ${clean.dispatchChannel}"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun commitImportedBundleTransaction(
        bundle: ImportedWorkbookBundle,
        sourceLabel: String,
        preImportSnapshotName: String
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        db.withTransaction {
            var nextKeySi = db.keyRegisterDao().getMaxSi() + 1
            bundle.keys.forEach { rawKey ->
                if (!TestRecordFilter.isDeletedTestKeyRecord(rawKey)) {
                    val assignedSi = if (rawKey.si > 0) rawKey.si else nextKeySi++
                    val existing = db.keyRegisterDao().getBySiIncludingDeleted(assignedSi)
                    val outRes = OpsDateTime.parseFormDateToIso(rawKey.dateOut)
                    val inRes = OpsDateTime.parseFormDateToIso(rawKey.dateIn)
                    val rawStatus = rawKey.status.trim()
                    val canonical = KeyStatus.canonicalOrNull(rawStatus) ?: rawStatus
                    val clean = rawKey.copy(
                        si = assignedSi,
                        dateOut = outRes.value,
                        timeOut = OpsDateTime.normalizeTime24h(rawKey.timeOut),
                        dateIn = inRes.value,
                        timeIn = OpsDateTime.normalizeTime24h(rawKey.timeIn),
                        status = canonical,
                        workOrderNumber = WorkOrderNumberNormalizer.normalize(rawKey.workOrderNumber),
                        dateNeedsReview = outRes.needsReview || inRes.needsReview,
                        needsReview = rawKey.needsReview || !KeyStatus.isKnownStatus(canonical),
                        createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                        updatedAtMillis = now,
                        updatedBy = label,
                        isDeleted = false,
                        deletedAtMillis = null,
                        deletedBy = "",
                        syncStatus = SyncStatus.PENDING,
                        syncError = ""
                    )
                    db.keyRegisterDao().upsertSafe(clean)
                }
            }

            bundle.visitors.forEach { rawDay ->
                val isoRes = OpsDateTime.parseFormDateToIso(rawDay.dateIso.ifBlank { rawDay.displayDate })
                val finalIso = isoRes.value.ifBlank { rawDay.dateIso }
                if (finalIso.isNotBlank()) {
                    val existing = db.visitorDayDao().getByDateIsoIncludingDeleted(finalIso)
                    val clean = rawDay.copy(
                        dateIso = finalIso,
                        displayDate = if (isoRes.isIso) OpsDateTime.formatForDisplay(finalIso) else rawDay.displayDate,
                        monthKey = OpsDateTime.monthKeyOf(finalIso) ?: rawDay.monthKey,
                        dateNeedsReview = isoRes.needsReview || !isoRes.isIso,
                        createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                        updatedAtMillis = now,
                        updatedBy = label,
                        isDeleted = false,
                        syncStatus = SyncStatus.PENDING,
                        syncError = ""
                    )
                    if (!clean.isUnreachedEmptyFutureDay()) {
                        db.visitorDayDao().upsertSafe(clean)
                    }
                }
            }

            var nextMaintSn = db.maintenanceRequestDao().getMaxSn() + 1
            bundle.maintenance.forEach { rawReq ->
                val assignedSn = if (rawReq.sn > 0) rawReq.sn else nextMaintSn++
                val existing = db.maintenanceRequestDao().getBySnIncludingDeleted(assignedSn)
                val dateRes = OpsDateTime.parseFormDateToIso(rawReq.date)
                val clean = rawReq.copy(
                    sn = assignedSn,
                    date = dateRes.value,
                    dateNeedsReview = dateRes.needsReview,
                    createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    syncStatus = SyncStatus.PENDING,
                    syncError = ""
                )
                db.maintenanceRequestDao().upsertSafe(clean)
            }

            var nextSportSn = db.sportsBookingDao().getMaxSn() + 1
            val existingSportsList = if (bundle.sports.isNotEmpty()) db.sportsBookingDao().getAllIncludingDeletedOnce() else emptyList()
            bundle.sports.forEach { rawSport ->
                val dateRes = OpsDateTime.parseFormDateToIso(rawSport.date)
                val incomingIso = dateRes.value
                val incomingMonth = OpsDateTime.monthKeyOf(incomingIso)
                val existingBySn = if (rawSport.sn > 0) db.sportsBookingDao().getBySnIncludingDeleted(rawSport.sn) else null
                val existingMonth = existingBySn?.let { OpsDateTime.monthKeyOf(it.date) }
                val collidesDifferentMonth = existingBySn != null &&
                    incomingMonth != null &&
                    existingMonth != null &&
                    existingMonth != incomingMonth

                val (assignedSn, existing) = when {
                    rawSport.sn <= 0 -> nextSportSn++ to null
                    collidesDifferentMonth -> {
                        val sameBooking = existingSportsList.firstOrNull { ex ->
                            OpsDateTime.matchesDate(ex.date, incomingIso) &&
                                ex.sport.equals(rawSport.sport, ignoreCase = true) &&
                                ex.name.trim().equals(rawSport.name.trim(), ignoreCase = true) &&
                                ex.unitDetails.trim().equals(rawSport.unitDetails.trim(), ignoreCase = true) &&
                                ex.time.trim().equals(rawSport.time.trim(), ignoreCase = true)
                        }
                        if (sameBooking != null) sameBooking.sn to sameBooking else (nextSportSn++ to null)
                    }
                    else -> rawSport.sn to existingBySn
                }
                val clean = rawSport.copy(
                    sn = assignedSn,
                    date = incomingIso,
                    dateNeedsReview = dateRes.needsReview || !dateRes.isIso,
                    createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    syncStatus = SyncStatus.PENDING,
                    syncError = ""
                )
                db.sportsBookingDao().upsertSafe(clean)
            }

            bundle.spareKeys.forEach { rawSpare ->
                val cleanUnit = normalizeSpareUnitCode(rawSpare.unitCode)
                if (cleanUnit.isNotBlank()) {
                    val existing = db.spareKeyDao().getByUnitCodeIncludingDeleted(cleanUnit)
                    val clean = rawSpare.copy(
                        unitCode = cleanUnit,
                        officeKeyCount = rawSpare.officeKeyCount.coerceAtLeast(0),
                        lastMovementType = rawSpare.lastMovementType.trim().ifBlank { SpareKeyMovementType.XLSX_IMPORT },
                        notes = rawSpare.notes.trim().take(500),
                        createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                        updatedAtMillis = now,
                        updatedBy = label,
                        isDeleted = false,
                        deletedAtMillis = null,
                        deletedBy = "",
                        syncStatus = SyncStatus.PENDING,
                        syncError = ""
                    )
                    db.spareKeyDao().upsertSafe(clean)
                }
            }

            bundle.kahramaaAccounts.forEach { rawKm ->
                val cleanUnit = normalizeSpareUnitCode(rawKm.unitCode)
                if (cleanUnit.isNotBlank()) {
                    val existing = db.kahramaaDao().getByUnitCodeIncludingDeleted(cleanUnit)
                    val cleanNo = rawKm.kahramaaNumber.trim().take(80)
                    val cleanElec = rawKm.electricityMeterNumber.trim().take(80)
                    val cleanWater = rawKm.waterMeterNumber.trim().take(80)
                    val clean = rawKm.copy(
                        unitCode = cleanUnit,
                        kahramaaNumber = cleanNo,
                        electricityMeterNumber = cleanElec,
                        waterMeterNumber = cleanWater,
                        accountHolderName = rawKm.accountHolderName.trim().take(160),
                        status = rawKm.status.trim().take(60),
                        notes = rawKm.notes.trim().take(500),
                        dateNeedsReview = false,
                        needsReview = rawKm.needsReview || (cleanNo.isBlank() && cleanElec.isBlank() && cleanWater.isBlank()),
                        createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                        updatedAtMillis = now,
                        updatedBy = label,
                        isDeleted = false,
                        deletedAtMillis = null,
                        deletedBy = "",
                        syncStatus = SyncStatus.PENDING,
                        syncError = ""
                    )
                    db.kahramaaDao().upsertSafe(clean)
                }
            }

            var nextWorkOrderSn = db.workOrderDao().getMaxSn() + 1
            bundle.workOrders.forEach { unnormalizedWo ->
                val rawWo = WorkOrderStatusHelper.applyClosedCompletion(unnormalizedWo)
                val normalizedWo = WorkOrderNumberNormalizer.normalize(rawWo.workOrderNumber)
                val existing = when {
                    rawWo.sn > 0 -> db.workOrderDao().getBySnIncludingDeleted(rawWo.sn)
                    normalizedWo.isNotBlank() -> db.workOrderDao().getByWorkOrderNumberIncludingDeleted(normalizedWo)
                    else -> null
                }
                val assignedSn = existing?.sn ?: if (rawWo.sn > 0) rawWo.sn else nextWorkOrderSn++
                val dateRes = OpsDateTime.parseFormDateToIso(rawWo.requestDate)
                val pmDateRes = if (rawWo.pmSignedDate.isNotBlank()) OpsDateTime.parseFormDateToIso(rawWo.pmSignedDate) else null
                val tenantDateRes = if (rawWo.tenantSignedDate.isNotBlank()) OpsDateTime.parseFormDateToIso(rawWo.tenantSignedDate) else null
                val handedDateRes = if (rawWo.handedOverDate.isNotBlank()) OpsDateTime.parseFormDateToIso(rawWo.handedOverDate) else null
                val fallbackDate = if (dateRes.isIso) dateRes.value else ""
                val clean = rawWo.copy(
                    sn = assignedSn,
                    workOrderNumber = normalizedWo,
                    requestDate = dateRes.value,
                    category = rawWo.category.trim().ifBlank {
                        WorkOrderCategory.inferFromText(rawWo.description, rawWo.remarks)
                    },
                    flatUnitLocation = rawWo.flatUnitLocation.trim().take(80),
                    tenantName = rawWo.tenantName.trim().take(160),
                    phoneNumber = rawWo.phoneNumber.trim().take(40),
                    qidNumber = rawWo.qidNumber.trim().take(40),
                    description = rawWo.description.trim().take(1000),
                    requestedVia = rawWo.requestedVia.trim().ifBlank { "Waseef Landline" }.take(80),
                    pmRepName = WorkOrderReps.canonicalPmRep(rawWo.pmRepName).ifBlank { WorkOrderReps.MR_SHAJITH }.take(80),
                    pmSignedDate = when {
                        !rawWo.pmSigned -> ""
                        pmDateRes?.isIso == true -> pmDateRes.value
                        rawWo.pmSignedDate.isNotBlank() -> rawWo.pmSignedDate.trim().take(40)
                        else -> fallbackDate
                    },
                    tenantSignedDate = when {
                        !rawWo.tenantSigned -> ""
                        tenantDateRes?.isIso == true -> tenantDateRes.value
                        rawWo.tenantSignedDate.isNotBlank() -> rawWo.tenantSignedDate.trim().take(40)
                        else -> fallbackDate
                    },
                    handedToName = rawWo.handedToName.trim().uppercase(java.util.Locale.US).ifBlank { WorkOrderReps.MR_SANDEEP }.take(80),
                    handedOverDate = when {
                        !rawWo.handedOver -> ""
                        handedDateRes?.isIso == true -> handedDateRes.value
                        rawWo.handedOverDate.isNotBlank() -> rawWo.handedOverDate.trim().take(40)
                        else -> fallbackDate
                    },
                    remarks = rawWo.remarks.trim().take(500),
                    dateNeedsReview = dateRes.needsReview,
                    needsReview = rawWo.needsReview || normalizedWo.isBlank(),
                    createdAtMillis = existing?.createdAtMillis?.takeIf { it > 0L } ?: now,
                    updatedAtMillis = now,
                    updatedBy = label,
                    isDeleted = false,
                    deletedAtMillis = null,
                    deletedBy = "",
                    syncStatus = SyncStatus.PENDING,
                    syncError = ""
                )
                db.workOrderDao().upsertSafe(clean)
            }

            db.auditLogDao().insert(
                auditEntry(
                    entityType = "IMPORT",
                    entityKey = sourceLabel,
                    action = "IMPORT",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = JSONObject().put("preImportSnapshot", preImportSnapshotName).toString(),
                    newValueJson = """{"keys":${bundle.keys.size},"visitors":${bundle.visitors.size},"maintenance":${bundle.maintenance.size},"workOrders":${bundle.workOrders.size},"sports":${bundle.sports.size},"spareKeys":${bundle.spareKeys.size},"kahramaa":${bundle.kahramaaAccounts.size}}""",
                    summary = "Imported $sourceLabel (${bundle.keys.size} keys, ${bundle.visitors.size} days, ${bundle.maintenance.size} maint, ${bundle.workOrders.size} work orders, ${bundle.sports.size} sports, ${bundle.spareKeys.size} spare flats, ${bundle.kahramaaAccounts.size} kahramaa)"
                )
            )
        }
        onQueueCloudSync()
    }

    suspend fun restoreSnapshotTransaction(
        keys: List<KeyRegisterEntity>,
        visitors: List<VisitorDayEntity>,
        maintenance: List<MaintenanceRequestEntity>,
        sports: List<SportsBookingEntity>,
        reminders: List<OpsReminderEntity>,
        spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
        kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
        kahramaaReadings: List<KahramaaReadingEntity> = emptyList(),
        workOrders: List<WorkOrderEntity> = emptyList(),
        sourceLabel: String,
        isRollback: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        db.withTransaction {
            db.keyRegisterDao().clearAllForWipe()
            db.visitorDayDao().clearAllForWipe()
            db.maintenanceRequestDao().clearAllForWipe()
            db.workOrderDao().clearAllForWipe()
            db.sportsBookingDao().clearAllForWipe()
            db.spareKeyDao().clearAllForWipe()
            db.kahramaaDao().clearAllForWipe()
            db.kahramaaReadingDao().clearAllForWipe()
            if (reminders.isNotEmpty()) {
                db.opsReminderDao().clearAllForWipe()
                db.opsReminderDao().upsertAllSafe(reminders.map { it.copy(syncStatus = SyncStatus.PENDING, updatedAtMillis = now, updatedBy = label) })
            }
            db.keyRegisterDao().upsertAllSafe(keys.map { it.copy(syncStatus = SyncStatus.PENDING) })
            db.visitorDayDao().upsertAllSafe(visitors.map { it.copy(syncStatus = SyncStatus.PENDING) })
            db.maintenanceRequestDao().upsertAllSafe(maintenance.map { it.copy(syncStatus = SyncStatus.PENDING) })
            db.workOrderDao().upsertAllSafe(workOrders.map { it.copy(syncStatus = SyncStatus.PENDING) })
            db.sportsBookingDao().upsertAllSafe(sports.map { it.copy(syncStatus = SyncStatus.PENDING) })
            db.spareKeyDao().upsertAllSafe(spareKeys.map { it.copy(unitCode = normalizeSpareUnitCode(it.unitCode), officeKeyCount = it.officeKeyCount.coerceAtLeast(0), syncStatus = SyncStatus.PENDING) })
            db.kahramaaDao().upsertAllSafe(kahramaaAccounts.map { it.copy(unitCode = normalizeSpareUnitCode(it.unitCode), syncStatus = SyncStatus.PENDING) })
            db.kahramaaReadingDao().upsertAllSafe(kahramaaReadings.map { it.copy(unitCode = normalizeSpareUnitCode(it.unitCode), syncStatus = SyncStatus.PENDING) })

            db.auditLogDao().insert(
                auditEntry(
                    entityType = "BACKUP_RESTORE",
                    entityKey = sourceLabel,
                    action = if (isRollback) "ROLLBACK" else "BACKUP_RESTORE",
                    actorUid = uid,
                    actorLabel = label,
                    timestampMillis = now,
                    oldValueJson = "",
                    newValueJson = """{"keys":${keys.size},"visitors":${visitors.size},"maintenance":${maintenance.size},"workOrders":${workOrders.size},"sports":${sports.size},"spareKeys":${spareKeys.size},"kahramaa":${kahramaaAccounts.size}}""",
                    summary = "${if (isRollback) "Rolled back" else "Restored backup"} from $sourceLabel"
                )
            )
        }
        scheduler.syncAll(db.opsReminderDao().getAllOnce())
        onQueueCloudSync()
    }

    suspend fun recordPiiReveal(
        entityType: String,
        entityKey: String,
        fieldName: String
    ) = withContext(Dispatchers.IO) {
        val (uid, label) = currentActor()
        val now = OpsDateTime.nowMillis()
        db.auditLogDao().insert(
            auditEntry(
                entityType = entityType,
                entityKey = entityKey,
                action = "REVEAL_PII",
                actorUid = uid,
                actorLabel = label,
                timestampMillis = now,
                oldValueJson = JSONObject().put("field", fieldName).put("masked", true).toString(),
                newValueJson = JSONObject().put("field", fieldName).put("revealed", true).toString(),
                summary = "$label revealed $fieldName on $entityType ($entityKey)"
            )
        )
        onQueueCloudSync()
    }

    private fun keyToJson(k: KeyRegisterEntity): String = JSONObject().apply {
        put("si", k.si)
        put("dateOut", k.dateOut)
        put("timeOut", k.timeOut)
        put("flat", k.flatUnitLocation)
        put("issuedBy", k.issuedBy)
        put("issuedTo", k.issuedTo)
        put("dateIn", k.dateIn)
        put("timeIn", k.timeIn)
        put("returnedBy", k.returnedBy)
        put("status", k.status)
    }.toString()

    private fun visitorToJson(v: VisitorDayEntity): String = JSONObject().apply {
        put("dateIso", v.dateIso)
        put("visitors", v.visitorCount)
        put("viewings", v.viewingCount)
        put("flats", v.flatDetails)
    }.toString()

    private fun maintenanceToJson(m: MaintenanceRequestEntity): String = JSONObject().apply {
        put("sn", m.sn)
        put("date", m.date)
        put("flat", m.flatDetails)
        put("wo", m.workOrderNumber)
        put("details", m.requestDetails)
    }.toString()

    private fun sportsToJson(s: SportsBookingEntity): String = JSONObject().apply {
        put("sn", s.sn)
        put("sport", s.sport)
        put("date", s.date)
        put("time", s.time)
        put("unit", s.unitDetails)
        put("hours", s.durationPlayed)
    }.toString()

    private fun spareKeyToJson(s: SpareKeyInventoryEntity): String = JSONObject().apply {
        put("unitCode", s.unitCode)
        put("officeKeyCount", s.officeKeyCount)
        put("lastMovementType", s.lastMovementType)
        put("lastKeyDelta", s.lastKeyDelta)
        put("lastRelatedKeySi", s.lastRelatedKeySi ?: JSONObject.NULL)
        put("notes", s.notes)
    }.toString()

    private fun kahramaaToJson(k: KahramaaAccountEntity): String = JSONObject().apply {
        put("unitCode", k.unitCode)
        put("kahramaaNumber", k.kahramaaNumber)
        put("electricityMeterNumber", k.electricityMeterNumber)
        put("waterMeterNumber", k.waterMeterNumber)
        put("accountHolderName", k.accountHolderName)
        put("status", k.status)
        put("notes", k.notes)
    }.toString()

    private fun kahramaaReadingToJson(r: KahramaaReadingEntity): String = JSONObject().apply {
        put("id", r.id)
        put("unitCode", r.unitCode)
        put("movementType", r.movementType)
        put("readingDateIso", r.readingDateIso)
        put("parentMeterNumber", r.parentMeterNumber)
        put("electricMeterNumber", r.electricMeterNumber)
        put("electricReadingKwh", r.electricReadingKwh)
        put("waterMeterNumber", r.waterMeterNumber)
        put("waterReadingM3", r.waterReadingM3)
        put("representativeName", r.representativeName)
    }.toString()

    private fun workOrderToJson(w: WorkOrderEntity): String = JSONObject().apply {
        put("sn", w.sn)
        put("wo", w.workOrderNumber)
        put("date", w.requestDate)
        put("category", w.category)
        put("flat", w.flatUnitLocation)
        put("tenant", w.tenantName)
        put("pmRep", w.pmRepName)
        put("pmSigned", w.pmSigned)
        put("tenantSigned", w.tenantSigned)
        put("handedTo", w.handedToName)
        put("handedOver", w.handedOver)
    }.toString()
}
