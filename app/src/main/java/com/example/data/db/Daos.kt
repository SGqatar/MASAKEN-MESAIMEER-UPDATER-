package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface KeyRegisterDao {
    @Query("SELECT * FROM key_register WHERE isDeleted = 0 ORDER BY si DESC")
    fun observeAll(): Flow<List<KeyRegisterEntity>>

    @Query("SELECT * FROM key_register WHERE isDeleted = 0 ORDER BY si DESC")
    suspend fun getAllOnce(): List<KeyRegisterEntity>

    @Query("SELECT * FROM key_register ORDER BY si DESC")
    suspend fun getAllIncludingDeletedOnce(): List<KeyRegisterEntity>

    @Query("SELECT * FROM key_register WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<KeyRegisterEntity>

    @Query("SELECT * FROM key_register WHERE si = :si LIMIT 1")
    suspend fun getBySiIncludingDeleted(si: Int): KeyRegisterEntity?

    @Query("SELECT COALESCE(MAX(si), 0) FROM key_register")
    suspend fun getMaxSi(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: KeyRegisterEntity)

    @Update
    suspend fun update(entry: KeyRegisterEntity)

    @Transaction
    suspend fun upsertSafe(entry: KeyRegisterEntity) {
        if (getBySiIncludingDeleted(entry.si) == null) {
            insert(entry)
        } else {
            update(entry)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(entries: List<KeyRegisterEntity>) {
        entries.forEach { upsertSafe(it) }
    }

    @Query("UPDATE key_register SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE si = :si")
    suspend fun softDelete(si: Int, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE key_register SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE si = :si")
    suspend fun restore(si: Int, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE key_register SET syncStatus = :syncStatus, syncError = :syncError WHERE si = :si")
    suspend fun updateSyncState(si: Int, syncStatus: String, syncError: String)

    @Query("DELETE FROM key_register")
    suspend fun clearAllForWipe()
}

@Dao
interface VisitorDayDao {
    @Query("SELECT * FROM visitor_days WHERE isDeleted = 0 ORDER BY dateIso DESC")
    fun observeAll(): Flow<List<VisitorDayEntity>>

    @Query("SELECT * FROM visitor_days WHERE isDeleted = 0 ORDER BY dateIso DESC")
    suspend fun getAllOnce(): List<VisitorDayEntity>

    @Query("SELECT * FROM visitor_days ORDER BY dateIso DESC")
    suspend fun getAllIncludingDeletedOnce(): List<VisitorDayEntity>

    @Query("SELECT * FROM visitor_days WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<VisitorDayEntity>

    @Query("SELECT * FROM visitor_days WHERE dateIso = :dateIso AND isDeleted = 0 LIMIT 1")
    suspend fun getByDateIso(dateIso: String): VisitorDayEntity?

    @Query("SELECT * FROM visitor_days WHERE dateIso = :dateIso LIMIT 1")
    suspend fun getByDateIsoIncludingDeleted(dateIso: String): VisitorDayEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(day: VisitorDayEntity)

    @Update
    suspend fun update(day: VisitorDayEntity)

    @Transaction
    suspend fun upsertSafe(day: VisitorDayEntity) {
        if (getByDateIsoIncludingDeleted(day.dateIso) == null) {
            insert(day)
        } else {
            update(day)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(days: List<VisitorDayEntity>) {
        days.forEach { upsertSafe(it) }
    }

    @Query("UPDATE visitor_days SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE dateIso = :dateIso")
    suspend fun softDelete(dateIso: String, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE visitor_days SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE dateIso = :dateIso")
    suspend fun restore(dateIso: String, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE visitor_days SET syncStatus = :syncStatus, syncError = :syncError WHERE dateIso = :dateIso")
    suspend fun updateSyncState(dateIso: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM visitor_days")
    suspend fun clearAllForWipe()
}

@Dao
interface MaintenanceRequestDao {
    @Query("SELECT * FROM maintenance_requests WHERE isDeleted = 0 ORDER BY date DESC, sn DESC")
    fun observeAll(): Flow<List<MaintenanceRequestEntity>>

    @Query("SELECT * FROM maintenance_requests WHERE isDeleted = 0 ORDER BY date DESC, sn DESC")
    suspend fun getAllOnce(): List<MaintenanceRequestEntity>

    @Query("SELECT * FROM maintenance_requests ORDER BY date DESC, sn DESC")
    suspend fun getAllIncludingDeletedOnce(): List<MaintenanceRequestEntity>

    @Query("SELECT * FROM maintenance_requests WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<MaintenanceRequestEntity>

    @Query("SELECT * FROM maintenance_requests WHERE sn = :sn LIMIT 1")
    suspend fun getBySnIncludingDeleted(sn: Int): MaintenanceRequestEntity?

    @Query("SELECT COALESCE(MAX(sn), 0) FROM maintenance_requests")
    suspend fun getMaxSn(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: MaintenanceRequestEntity)

    @Update
    suspend fun update(item: MaintenanceRequestEntity)

    @Transaction
    suspend fun upsertSafe(item: MaintenanceRequestEntity) {
        if (item.sn > 0 && getBySnIncludingDeleted(item.sn) != null) {
            update(item)
        } else {
            insert(item)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(items: List<MaintenanceRequestEntity>) {
        items.forEach { upsertSafe(it) }
    }

    @Query("UPDATE maintenance_requests SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun softDelete(sn: Int, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE maintenance_requests SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun restore(sn: Int, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE maintenance_requests SET syncStatus = :syncStatus, syncError = :syncError WHERE sn = :sn")
    suspend fun updateSyncState(sn: Int, syncStatus: String, syncError: String)

    @Query("DELETE FROM maintenance_requests")
    suspend fun clearAllForWipe()
}

@Dao
interface SportsBookingDao {
    @Query("SELECT * FROM sports_bookings WHERE isDeleted = 0 ORDER BY sn DESC")
    fun observeAll(): Flow<List<SportsBookingEntity>>

    @Query("SELECT * FROM sports_bookings WHERE isDeleted = 0 ORDER BY sn ASC")
    suspend fun getAllAscendingOnce(): List<SportsBookingEntity>

    @Query("SELECT * FROM sports_bookings ORDER BY sn ASC")
    suspend fun getAllIncludingDeletedOnce(): List<SportsBookingEntity>

    @Query("SELECT * FROM sports_bookings WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<SportsBookingEntity>

    @Query("SELECT * FROM sports_bookings WHERE sn = :sn LIMIT 1")
    suspend fun getBySnIncludingDeleted(sn: Int): SportsBookingEntity?

    @Query("SELECT COALESCE(MAX(sn), 0) FROM sports_bookings")
    suspend fun getMaxSn(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(booking: SportsBookingEntity)

    @Update
    suspend fun update(booking: SportsBookingEntity)

    @Transaction
    suspend fun upsertSafe(booking: SportsBookingEntity) {
        if (booking.sn > 0 && getBySnIncludingDeleted(booking.sn) != null) {
            update(booking)
        } else {
            insert(booking)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(bookings: List<SportsBookingEntity>) {
        bookings.forEach { upsertSafe(it) }
    }

    @Query("UPDATE sports_bookings SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun softDelete(sn: Int, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE sports_bookings SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun restore(sn: Int, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE sports_bookings SET syncStatus = :syncStatus, syncError = :syncError WHERE sn = :sn")
    suspend fun updateSyncState(sn: Int, syncStatus: String, syncError: String)

    @Query("DELETE FROM sports_bookings")
    suspend fun clearAllForWipe()
}

@Dao
interface OpsReminderDao {
    @Query("SELECT * FROM ops_reminders WHERE isDeleted = 0 ORDER BY isDone ASC, scheduledAtMillis ASC")
    fun observeAll(): Flow<List<OpsReminderEntity>>

    @Query("SELECT * FROM ops_reminders WHERE isDeleted = 0")
    suspend fun getAllOnce(): List<OpsReminderEntity>

    @Query("SELECT * FROM ops_reminders")
    suspend fun getAllIncludingDeletedOnce(): List<OpsReminderEntity>

    @Query("SELECT * FROM ops_reminders WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<OpsReminderEntity>

    @Query("SELECT * FROM ops_reminders WHERE id = :id AND isDeleted = 0 LIMIT 1")
    suspend fun getById(id: String): OpsReminderEntity?

    @Query("SELECT * FROM ops_reminders WHERE id = :id LIMIT 1")
    suspend fun getByIdIncludingDeleted(id: String): OpsReminderEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(reminder: OpsReminderEntity)

    @Update
    suspend fun update(reminder: OpsReminderEntity)

    @Transaction
    suspend fun upsertSafe(reminder: OpsReminderEntity) {
        if (getByIdIncludingDeleted(reminder.id) == null) {
            insert(reminder)
        } else {
            update(reminder)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(reminders: List<OpsReminderEntity>) {
        reminders.forEach { upsertSafe(it) }
    }

    @Query("UPDATE ops_reminders SET syncStatus = :syncStatus, syncError = :syncError WHERE id = :id")
    suspend fun updateSyncState(id: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM ops_reminders")
    suspend fun clearAllForWipe()
}

@Dao
interface InspectionReportDao {
    @Query("SELECT * FROM inspection_reports WHERE isDeleted = 0 ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<InspectionReportEntity>>

    @Query("SELECT * FROM inspection_reports WHERE isDeleted = 0 ORDER BY createdAtMillis DESC")
    suspend fun getAllOnce(): List<InspectionReportEntity>

    @Query("SELECT * FROM inspection_reports ORDER BY createdAtMillis DESC")
    suspend fun getAllIncludingDeletedOnce(): List<InspectionReportEntity>

    @Query("SELECT * FROM inspection_reports WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<InspectionReportEntity>

    @Query("SELECT * FROM inspection_reports WHERE id = :id LIMIT 1")
    suspend fun getByIdIncludingDeleted(id: String): InspectionReportEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(report: InspectionReportEntity)

    @Update
    suspend fun update(report: InspectionReportEntity)

    @Transaction
    suspend fun upsertSafe(report: InspectionReportEntity) {
        if (getByIdIncludingDeleted(report.id) == null) {
            insert(report)
        } else {
            update(report)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(reports: List<InspectionReportEntity>) {
        reports.forEach { upsertSafe(it) }
    }

    @Query("UPDATE inspection_reports SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE id = :id")
    suspend fun softDelete(id: String, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE inspection_reports SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE id = :id")
    suspend fun restore(id: String, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE inspection_reports SET syncStatus = :syncStatus, syncError = :syncError WHERE id = :id")
    suspend fun updateSyncState(id: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM inspection_reports")
    suspend fun clearAllForWipe()
}

@Dao
interface ReportDispatchDao {
    @Query("SELECT * FROM report_dispatches WHERE isDeleted = 0 ORDER BY sentAtMillis DESC")
    fun observeAll(): Flow<List<ReportDispatchEntity>>

    @Query("SELECT * FROM report_dispatches WHERE isDeleted = 0 ORDER BY sentAtMillis DESC")
    suspend fun getAllOnce(): List<ReportDispatchEntity>

    @Query("SELECT * FROM report_dispatches ORDER BY sentAtMillis DESC")
    suspend fun getAllIncludingDeletedOnce(): List<ReportDispatchEntity>

    @Query("SELECT * FROM report_dispatches WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<ReportDispatchEntity>

    @Query("SELECT * FROM report_dispatches WHERE id = :id LIMIT 1")
    suspend fun getByIdIncludingDeleted(id: String): ReportDispatchEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(dispatch: ReportDispatchEntity)

    @Update
    suspend fun update(dispatch: ReportDispatchEntity)

    @Transaction
    suspend fun upsertSafe(dispatch: ReportDispatchEntity) {
        if (getByIdIncludingDeleted(dispatch.id) == null) {
            insert(dispatch)
        } else {
            update(dispatch)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(dispatches: List<ReportDispatchEntity>) {
        dispatches.forEach { upsertSafe(it) }
    }

    @Query("UPDATE report_dispatches SET syncStatus = :syncStatus, syncError = :syncError WHERE id = :id")
    suspend fun updateSyncState(id: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM report_dispatches")
    suspend fun clearAllForWipe()
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_log ORDER BY timestampMillis DESC LIMIT 500")
    fun observeRecent(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_log ORDER BY timestampMillis DESC")
    suspend fun getAllOnce(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_log WHERE syncStatus != 'SYNCED' ORDER BY timestampMillis ASC")
    suspend fun getPendingSyncOnce(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_log WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AuditLogEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: AuditLogEntity)

    @Update
    suspend fun update(entry: AuditLogEntity)

    @Transaction
    suspend fun upsertSafe(entry: AuditLogEntity) {
        if (getById(entry.id) == null) {
            insert(entry)
        } else {
            update(entry)
        }
    }

    @Query("UPDATE audit_log SET syncStatus = :syncStatus, syncError = :syncError WHERE id = :id")
    suspend fun updateSyncState(id: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM audit_log")
    suspend fun clearAllForWipe()
}

@Dao
interface SpareKeyDao {
    @Query("SELECT * FROM spare_key_inventory WHERE isDeleted = 0 ORDER BY unitCode ASC")
    fun observeAll(): Flow<List<SpareKeyInventoryEntity>>

    @Query("SELECT * FROM spare_key_inventory WHERE isDeleted = 0 ORDER BY unitCode ASC")
    suspend fun getAllOnce(): List<SpareKeyInventoryEntity>

    @Query("SELECT * FROM spare_key_inventory ORDER BY unitCode ASC")
    suspend fun getAllIncludingDeletedOnce(): List<SpareKeyInventoryEntity>

    @Query("SELECT * FROM spare_key_inventory WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<SpareKeyInventoryEntity>

    @Query("SELECT * FROM spare_key_inventory WHERE unitCode = :unitCode AND isDeleted = 0 LIMIT 1")
    suspend fun getByUnitCode(unitCode: String): SpareKeyInventoryEntity?

    @Query("SELECT * FROM spare_key_inventory WHERE unitCode = :unitCode LIMIT 1")
    suspend fun getByUnitCodeIncludingDeleted(unitCode: String): SpareKeyInventoryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: SpareKeyInventoryEntity)

    @Update
    suspend fun update(item: SpareKeyInventoryEntity)

    @Transaction
    suspend fun upsertSafe(item: SpareKeyInventoryEntity) {
        if (getByUnitCodeIncludingDeleted(item.unitCode) == null) {
            insert(item)
        } else {
            update(item)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(items: List<SpareKeyInventoryEntity>) {
        items.forEach { upsertSafe(it) }
    }

    @Query("UPDATE spare_key_inventory SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE unitCode = :unitCode")
    suspend fun softDelete(unitCode: String, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE spare_key_inventory SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE unitCode = :unitCode")
    suspend fun restore(unitCode: String, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("SELECT * FROM spare_key_inventory WHERE isDeleted = 0 AND ((officeKeyCount <= 0 AND lastMovementType = :movementType) OR trim(unitCode) = '')")
    suspend fun getZeroStockByMovementOnce(movementType: String = SpareKeyMovementType.XLSX_IMPORT): List<SpareKeyInventoryEntity>

    @Query("UPDATE spare_key_inventory SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE isDeleted = 0 AND ((officeKeyCount <= 0 AND lastMovementType = :movementType) OR trim(unitCode) = '')")
    suspend fun softDeleteZeroStockByMovement(
        movementType: String = SpareKeyMovementType.XLSX_IMPORT,
        deletedAtMillis: Long,
        deletedBy: String,
        syncStatus: String = SyncStatus.PENDING
    )

    @Query("UPDATE spare_key_inventory SET syncStatus = :syncStatus, syncError = :syncError WHERE unitCode = :unitCode")
    suspend fun updateSyncState(unitCode: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM spare_key_inventory")
    suspend fun clearAllForWipe()
}

@Dao
interface KahramaaDao {
    @Query("SELECT * FROM kahramaa_accounts WHERE isDeleted = 0 ORDER BY unitCode ASC")
    fun observeAll(): Flow<List<KahramaaAccountEntity>>

    @Query("SELECT * FROM kahramaa_accounts WHERE isDeleted = 0 ORDER BY unitCode ASC")
    suspend fun getAllOnce(): List<KahramaaAccountEntity>

    @Query("SELECT * FROM kahramaa_accounts ORDER BY unitCode ASC")
    suspend fun getAllIncludingDeletedOnce(): List<KahramaaAccountEntity>

    @Query("SELECT * FROM kahramaa_accounts WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<KahramaaAccountEntity>

    @Query("SELECT * FROM kahramaa_accounts WHERE unitCode = :unitCode AND isDeleted = 0 LIMIT 1")
    suspend fun getByUnitCode(unitCode: String): KahramaaAccountEntity?

    @Query("SELECT * FROM kahramaa_accounts WHERE unitCode = :unitCode LIMIT 1")
    suspend fun getByUnitCodeIncludingDeleted(unitCode: String): KahramaaAccountEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: KahramaaAccountEntity)

    @Update
    suspend fun update(item: KahramaaAccountEntity)

    @Transaction
    suspend fun upsertSafe(item: KahramaaAccountEntity) {
        if (getByUnitCodeIncludingDeleted(item.unitCode) == null) {
            insert(item)
        } else {
            update(item)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(items: List<KahramaaAccountEntity>) {
        items.forEach { upsertSafe(it) }
    }

    @Query("UPDATE kahramaa_accounts SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE unitCode = :unitCode")
    suspend fun softDelete(unitCode: String, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE kahramaa_accounts SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE unitCode = :unitCode")
    suspend fun restore(unitCode: String, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE kahramaa_accounts SET syncStatus = :syncStatus, syncError = :syncError WHERE unitCode = :unitCode")
    suspend fun updateSyncState(unitCode: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM kahramaa_accounts")
    suspend fun clearAllForWipe()
}

@Dao
interface KahramaaReadingDao {
    @Query("SELECT * FROM kahramaa_readings WHERE isDeleted = 0 ORDER BY readingDateIso DESC, updatedAtMillis DESC")
    fun observeAll(): Flow<List<KahramaaReadingEntity>>

    @Query("SELECT * FROM kahramaa_readings WHERE isDeleted = 0 AND unitCode = :unitCode ORDER BY readingDateIso DESC, updatedAtMillis DESC")
    fun observeByUnit(unitCode: String): Flow<List<KahramaaReadingEntity>>

    @Query("SELECT * FROM kahramaa_readings WHERE isDeleted = 0 ORDER BY readingDateIso DESC, updatedAtMillis DESC")
    suspend fun getAllOnce(): List<KahramaaReadingEntity>

    @Query("SELECT * FROM kahramaa_readings ORDER BY readingDateIso DESC, updatedAtMillis DESC")
    suspend fun getAllIncludingDeletedOnce(): List<KahramaaReadingEntity>

    @Query("SELECT * FROM kahramaa_readings WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<KahramaaReadingEntity>

    @Query("SELECT * FROM kahramaa_readings WHERE id = :id AND isDeleted = 0 LIMIT 1")
    suspend fun getById(id: String): KahramaaReadingEntity?

    @Query("SELECT * FROM kahramaa_readings WHERE id = :id LIMIT 1")
    suspend fun getByIdIncludingDeleted(id: String): KahramaaReadingEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: KahramaaReadingEntity)

    @Update
    suspend fun update(item: KahramaaReadingEntity)

    @Transaction
    suspend fun upsertSafe(item: KahramaaReadingEntity) {
        if (getByIdIncludingDeleted(item.id) == null) {
            insert(item)
        } else {
            update(item)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(items: List<KahramaaReadingEntity>) {
        items.forEach { upsertSafe(it) }
    }

    @Query("UPDATE kahramaa_readings SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE id = :id")
    suspend fun softDelete(id: String, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE kahramaa_readings SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE id = :id")
    suspend fun restore(id: String, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE kahramaa_readings SET syncStatus = :syncStatus, syncError = :syncError WHERE id = :id")
    suspend fun updateSyncState(id: String, syncStatus: String, syncError: String)

    @Query("DELETE FROM kahramaa_readings")
    suspend fun clearAllForWipe()
}

@Dao
interface WorkOrderDao {
    @Query("SELECT * FROM work_orders WHERE isDeleted = 0 ORDER BY requestDate DESC, sn DESC")
    fun observeAll(): Flow<List<WorkOrderEntity>>

    @Query("SELECT * FROM work_orders WHERE isDeleted = 0 ORDER BY requestDate DESC, sn DESC")
    suspend fun getAllOnce(): List<WorkOrderEntity>

    @Query("SELECT * FROM work_orders ORDER BY requestDate DESC, sn DESC")
    suspend fun getAllIncludingDeletedOnce(): List<WorkOrderEntity>

    @Query("SELECT * FROM work_orders WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingSyncOnce(): List<WorkOrderEntity>

    @Query("SELECT * FROM work_orders WHERE sn = :sn LIMIT 1")
    suspend fun getBySnIncludingDeleted(sn: Int): WorkOrderEntity?

    @Query("SELECT * FROM work_orders WHERE UPPER(workOrderNumber) = UPPER(:workOrderNumber) LIMIT 1")
    suspend fun getByWorkOrderNumberIncludingDeleted(workOrderNumber: String): WorkOrderEntity?

    @Query("SELECT COALESCE(MAX(sn), 0) FROM work_orders")
    suspend fun getMaxSn(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: WorkOrderEntity)

    @Update
    suspend fun update(item: WorkOrderEntity)

    @Transaction
    suspend fun upsertSafe(item: WorkOrderEntity) {
        if (item.sn > 0 && getBySnIncludingDeleted(item.sn) != null) {
            update(item)
        } else {
            insert(item)
        }
    }

    @Transaction
    suspend fun upsertAllSafe(items: List<WorkOrderEntity>) {
        items.forEach { upsertSafe(it) }
    }

    @Query("UPDATE work_orders SET isDeleted = 1, deletedAtMillis = :deletedAtMillis, deletedBy = :deletedBy, updatedAtMillis = :deletedAtMillis, updatedBy = :deletedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun softDelete(sn: Int, deletedAtMillis: Long, deletedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE work_orders SET isDeleted = 0, deletedAtMillis = NULL, deletedBy = '', updatedAtMillis = :updatedAtMillis, updatedBy = :updatedBy, syncStatus = :syncStatus, syncError = '' WHERE sn = :sn")
    suspend fun restore(sn: Int, updatedAtMillis: Long, updatedBy: String, syncStatus: String = SyncStatus.PENDING)

    @Query("UPDATE work_orders SET syncStatus = :syncStatus, syncError = :syncError WHERE sn = :sn")
    suspend fun updateSyncState(sn: Int, syncStatus: String, syncError: String)

    @Query("DELETE FROM work_orders")
    suspend fun clearAllForWipe()
}



