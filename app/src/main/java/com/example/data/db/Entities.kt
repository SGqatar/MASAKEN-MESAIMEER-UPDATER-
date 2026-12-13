package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

object SyncStatus {
    const val PENDING = "PENDING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

object KeyStatus {
    const val RETURNED = "Key returned"
    const val ISSUED = "Key issued"
    const val ISSUED_TO_TENANT = "Key issued to tenant"
    const val MOVE_IN_PENDING_TCODE = "Move-In Keys Given to Client"
    const val NOT_YET_RETURNED = "Key not yet returned"
    const val MOVE_OUT = "Move-Out"

    val ALL_KNOWN = listOf(
        RETURNED,
        ISSUED,
        ISSUED_TO_TENANT,
        MOVE_IN_PENDING_TCODE,
        NOT_YET_RETURNED,
        MOVE_OUT
    )

    fun canonicalOrNull(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        ALL_KNOWN.firstOrNull { it.equals(trimmed, ignoreCase = true) }?.let { return it }
        val lower = trimmed.lowercase()
        return when {
            Regex("""^(?:\d+\s+)?keys?\s+returned$""").matches(lower) -> RETURNED
            Regex("""^(?:\d+\s+)?keys?\s+not\s+yet\s+returned$""").matches(lower) -> NOT_YET_RETURNED
            Regex("""^(?:\d+\s+)?keys?\s+issued\s+to\s+(?:tenant|client)$""").matches(lower) -> ISSUED_TO_TENANT
            Regex("""^(?:\d+\s+)?keys?\s+issued$""").matches(lower) -> ISSUED
            lower == "move-in keys given to client" -> MOVE_IN_PENDING_TCODE
            lower == "move-out" || lower == "move out" || lower == "tenant leaving" -> MOVE_OUT
            else -> null
        }
    }

    fun isKnownStatus(raw: String): Boolean = canonicalOrNull(raw) != null

    fun isMoveInPurpose(purpose: String): Boolean {
        val lower = purpose.trim().lowercase()
        return lower.contains("move in") || lower.contains("move-in")
    }

    fun isUnreturnedOrActive(status: String): Boolean {
        val normalized = status.trim().lowercase()
        return normalized == ISSUED.lowercase() || normalized == NOT_YET_RETURNED.lowercase()
    }
}

@Entity(tableName = "key_register")
data class KeyRegisterEntity(
    @PrimaryKey val si: Int,
    val dateOut: String,
    val timeOut: String,
    val flatUnitLocation: String,
    val keyCardType: String,
    val purpose: String,
    val issuedTo: String,
    val qidOrNote: String,
    val dateIn: String,
    val timeIn: String,
    val returnedBy: String,
    val remarks: String,
    val status: String,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val issuedBy: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = "",
    val workOrderNumber: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview || !KeyStatus.isKnownStatus(status)

    val isMoveInPendingTCode: Boolean
        get() = false

    val isUnreturnedAlert: Boolean
        get() = !isDeleted && (
            status.equals(KeyStatus.NOT_YET_RETURNED, ignoreCase = true) ||
                (!KeyStatus.isMoveInPurpose(purpose) &&
                    !status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true) &&
                    !status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) &&
                    KeyStatus.isUnreturnedOrActive(status))
            )

    fun isInMonth(monthKey: String = com.example.data.OpsDateTime.currentMonthKey()): Boolean =
        com.example.data.OpsDateTime.monthKeyOf(dateOut) == monthKey

    val isCurrentMonthUnreturnedAlert: Boolean
        get() = isUnreturnedAlert && isInMonth()
}

@Entity(tableName = "visitor_days")
data class VisitorDayEntity(
    @PrimaryKey val dateIso: String, // yyyy-MM-dd
    val displayDate: String,         // dd/MM/yyyy
    val monthKey: String,            // yyyy-MM
    val visitorCount: Int,
    val viewingCount: Int,
    val flatDetails: String,
    val notes: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview

    fun isUnreachedEmptyFutureDay(todayIso: String = com.example.data.OpsDateTime.todayIso()): Boolean {
        val cleanIso = dateIso.trim()
        val cleanToday = todayIso.trim()
        if (cleanIso.isEmpty() || cleanToday.isEmpty()) return false
        if (com.example.data.OpsDateTime.parseIsoToDate(cleanIso) == null) return false
        return cleanIso > cleanToday &&
            visitorCount == 0 &&
            viewingCount == 0 &&
            (flatDetails.isBlank() || flatDetails.trim() == "-") &&
            notes.isBlank()
    }
}

@Entity(tableName = "maintenance_requests")
data class MaintenanceRequestEntity(
    @PrimaryKey(autoGenerate = true) val sn: Int = 0,
    val date: String,
    val names: String,
    val phoneNumber: String,
    val workOrderNumber: String,
    val qidNumber: String,
    val flatDetails: String,
    val requestDetails: String,
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview
}

fun MaintenanceRequestEntity.sortableIsoDate(): String {
    val clean = date.trim()
    if (clean.isEmpty()) return ""
    if (com.example.data.OpsDateTime.parseIsoToDate(clean) != null) return clean
    val parsed = com.example.data.OpsDateTime.parseFormDateToIso(clean)
    return if (parsed.isIso) parsed.value else ""
}

@JvmName("sortedMaintenanceLatestDateFirst")
fun Iterable<MaintenanceRequestEntity>.sortedWithLatestDateFirst(): List<MaintenanceRequestEntity> =
    sortedWith(
        compareByDescending<MaintenanceRequestEntity> { it.sortableIsoDate() }
            .thenByDescending { it.sn }
            .thenByDescending { it.updatedAtMillis }
    )

object WorkOrderCategory {
    const val KEY_DUPLICATION = "Key Duplication"
    const val CLUBHOUSE_BOOKING = "Clubhouse Booking"
    const val DOOR_OPENING_DELIVERY = "Door Opening / Delivery"
    const val UNIT_REPAIR = "Unit Repair / Maintenance"
    const val COMPOUND_WASEEF = "Compound / Waseef Works"
    const val OTHER = "Other"

    val ALL_CATEGORIES = listOf(
        KEY_DUPLICATION,
        CLUBHOUSE_BOOKING,
        DOOR_OPENING_DELIVERY,
        UNIT_REPAIR,
        COMPOUND_WASEEF,
        OTHER
    )

    fun inferFromText(vararg fields: String): String {
        val text = fields.joinToString(" ").lowercase(java.util.Locale.US)
        return when {
            text.contains("duplicat") || text.contains("copy key") || text.contains("extra key") ||
                text.contains("spare key") || text.contains("key cut") -> KEY_DUPLICATION
            text.contains("club") || text.contains("hall") || text.contains("party") ||
                text.contains("event") -> CLUBHOUSE_BOOKING
            text.contains("open door") || text.contains("door open") || text.contains("deliver") ||
                text.contains("unlock") || text.contains("access unit") -> DOOR_OPENING_DELIVERY
            text.contains("compound") || text.contains("waseef") || text.contains("common area") ||
                text.contains("corridor") || text.contains("parking") || text.contains("garden") ||
                text.contains("landscape") -> COMPOUND_WASEEF
            text.contains("fix") || text.contains("repair") || text.contains("leak") ||
                text.contains("ac ") || text.contains("a/c") || text.contains("plumb") ||
                text.contains("electr") || text.contains("maint") -> UNIT_REPAIR
            else -> OTHER
        }
    }
}

object WorkOrderReps {
    const val MR_SHAJITH = "MR. SHAJITH"
    const val MR_RODEL = "MR. RODEL"
    const val MR_SANDEEP = "MR. SANDEEP"
    val PM_REPS = listOf(MR_SHAJITH, MR_RODEL)

    fun canonicalPmRep(raw: String): String {
        val upper = raw.trim().uppercase(java.util.Locale.US)
        return when {
            upper.contains("SHAJITH") -> MR_SHAJITH
            upper.contains("RODEL") -> MR_RODEL
            else -> raw.trim().uppercase(java.util.Locale.US)
        }
    }
}

enum class WorkOrderStage(val label: String) {
    ALL("All"),
    AWAITING_PM("Awaiting PM Sign"),
    AWAITING_TENANT("Awaiting Tenant"),
    READY_FOR_SANDEEP("For Mr. Sandeep"),
    COMPLETED("Done")
}

object WorkOrderStatusHelper {
    private val NEGATED_OR_OPEN_REGEX = Regex(
        """\b(?:NOT\s+CLOSED|UNCLOSED|NOT\s+COMPLETED|NOT\s+DONE|INCOMPLETE|REOPENED|RE-OPENED|OPEN|PENDING|AWAITING|IN\s+PROGRESS|ONGOING|CANCELLED|CANCELED)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CLOSED_STATUS_REGEX = Regex(
        """\b(?:CLOSED|COMPLETED|COMPLETE|DONE|FINISHED|RESOLVED|SETTLED|ALL\s+DONE)\b|^CLOSE$""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_CLOSED_REMARK_REGEX = Regex(
        """^(?:W\s*/\s*O\s*|WO\s*|WORK\s*ORDER\s*)?(?:STATUS\s*[:=-]?\s*)?(?:ALREADY\s+|IS\s+|MARKED\s+(?:AS\s+)?)?(?:WORK\s+|EVERYTHING\s+|ALL\s+)?(?:CLOSED|COMPLETED|DONE)(?:\s*(?:[-–—•:,/.!]|\bON\b|\bBY\b|\bAT\b).*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun isClosedStatusToken(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        if (NEGATED_OR_OPEN_REGEX.containsMatchIn(clean)) return false
        return CLOSED_STATUS_REGEX.containsMatchIn(clean)
    }

    fun isExplicitClosedRemark(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        if (NEGATED_OR_OPEN_REGEX.containsMatchIn(clean)) return false
        return EXPLICIT_CLOSED_REMARK_REGEX.matches(clean)
    }

    fun applyClosedCompletion(
        wo: WorkOrderEntity,
        statusText: String = "",
        closedFlag: Boolean = false
    ): WorkOrderEntity {
        val closed = closedFlag || isClosedStatusToken(statusText) || isExplicitClosedRemark(wo.remarks)
        if (!closed) return wo
        val fallbackDate = wo.requestDate.trim()
        return wo.copy(
            pmSigned = true,
            pmSignedDate = wo.pmSignedDate.ifBlank { fallbackDate },
            tenantSigned = true,
            tenantSignedDate = wo.tenantSignedDate.ifBlank { fallbackDate },
            handedOver = true,
            handedOverDate = wo.handedOverDate.ifBlank { fallbackDate }
        )
    }
}

object WorkOrderNumberNormalizer {
    private val WO_PREFIX_REGEX = Regex("""^(?:WORK\s*ORDER|W\s*/\s*O|WO)[-#:\s/]*([A-Z0-9-]+)$""", RegexOption.IGNORE_CASE)
    private val BARE_DIGITS_REGEX = Regex("""^\d{1,8}$""")
    private val TEXT_TOKEN_REGEX = Regex("""\b(?:WORK\s*ORDER|W\s*/\s*O|WO)[-#:\s/]*([0-9]{1,8}[A-Z0-9-]*)\b""", RegexOption.IGNORE_CASE)

    fun normalize(raw: String): String {
        val cleaned = raw.trim()
            .uppercase(java.util.Locale.US)
            .replace(Regex("""\s+"""), " ")
            .removePrefix("#")
            .trim()
        if (cleaned.isEmpty() || cleaned == "-" || cleaned == "N/A") return ""
        val match = WO_PREFIX_REGEX.matchEntire(cleaned)
        if (match != null) {
            val suffix = match.groupValues[1].trim('-', '/', ' ')
            if (suffix.isNotEmpty()) return "WO-$suffix"
        }
        if (BARE_DIGITS_REGEX.matches(cleaned)) {
            return "WO-$cleaned"
        }
        return cleaned
    }

    fun coreKey(raw: String): String {
        val norm = normalize(raw)
        if (norm.isEmpty()) return ""
        return norm.removePrefix("WO-").trim('-', ' ')
    }

    fun matches(a: String, b: String): Boolean {
        val normA = normalize(a)
        val normB = normalize(b)
        if (normA.isEmpty() || normB.isEmpty()) return false
        if (normA == normB) return true
        val coreA = coreKey(normA)
        val coreB = coreKey(normB)
        return coreA.isNotEmpty() && coreA == coreB
    }

    fun extractWorkOrderTokens(vararg fields: String): Set<String> {
        val tokens = linkedSetOf<String>()
        fields.forEach { field ->
            if (field.isBlank()) return@forEach
            TEXT_TOKEN_REGEX.findAll(field).forEach { match ->
                val num = match.groupValues.getOrNull(1)?.trim('-', '/', ' ').orEmpty()
                if (num.isNotEmpty()) {
                    tokens += "WO-$num"
                }
            }
        }
        return tokens
    }
}

@Entity(tableName = "work_orders")
data class WorkOrderEntity(
    @PrimaryKey(autoGenerate = true) val sn: Int = 0,
    val workOrderNumber: String = "",
    val requestDate: String = "",
    val category: String = WorkOrderCategory.OTHER,
    val flatUnitLocation: String = "",
    val tenantName: String = "",
    val phoneNumber: String = "",
    val qidNumber: String = "",
    val description: String = "",
    val requestedVia: String = "Waseef Landline",
    val pmRepName: String = WorkOrderReps.MR_SHAJITH,
    val pmSigned: Boolean = false,
    val pmSignedDate: String = "",
    val tenantSigned: Boolean = false,
    val tenantSignedDate: String = "",
    val handedToName: String = WorkOrderReps.MR_SANDEEP,
    val handedOver: Boolean = false,
    val handedOverDate: String = "",
    val remarks: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview || workOrderNumber.isBlank()

    val isClosed: Boolean
        get() = pmSigned && tenantSigned && handedOver

    val isReadyForExecution: Boolean
        get() = pmSigned && tenantSigned

    val lifecycleStage: WorkOrderStage
        get() = when {
            !pmSigned -> WorkOrderStage.AWAITING_PM
            !tenantSigned -> WorkOrderStage.AWAITING_TENANT
            !handedOver -> WorkOrderStage.READY_FOR_SANDEEP
            else -> WorkOrderStage.COMPLETED
        }
}

fun WorkOrderEntity.sortableIsoDate(): String {
    val clean = requestDate.trim()
    if (clean.isEmpty()) return ""
    if (com.example.data.OpsDateTime.parseIsoToDate(clean) != null) return clean
    val parsed = com.example.data.OpsDateTime.parseFormDateToIso(clean)
    return if (parsed.isIso) parsed.value else ""
}

@JvmName("sortedWorkOrdersLatestDateFirst")
fun Iterable<WorkOrderEntity>.sortedWithLatestDateFirst(): List<WorkOrderEntity> =
    sortedWith(
        compareByDescending<WorkOrderEntity> { it.sortableIsoDate() }
            .thenByDescending { it.sn }
            .thenByDescending { it.updatedAtMillis }
    )


@Entity(tableName = "sports_bookings")
data class SportsBookingEntity(
    @PrimaryKey(autoGenerate = true) val sn: Int = 0,
    val sport: String, // "FOOTBALL" | "PADEL"
    val date: String,  // yyyy-MM-dd
    val time: String,
    val name: String,
    val unitDetails: String,
    val discount: String,
    val referenceNo: String,
    val durationPlayed: Double,
    val remarks: String,
    val attachmentPath: String? = null,
    val attachmentCloudPath: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview
}

fun SportsBookingEntity.sortableIsoDate(): String {
    val clean = date.trim()
    if (clean.isEmpty()) return ""
    if (com.example.data.OpsDateTime.parseIsoToDate(clean) != null) return clean
    val parsed = com.example.data.OpsDateTime.parseFormDateToIso(clean)
    return if (parsed.isIso) parsed.value else ""
}

@JvmName("sortedSportsBookingsLatestDateFirst")
fun Iterable<SportsBookingEntity>.sortedWithLatestDateFirst(): List<SportsBookingEntity> =
    sortedWith(
        compareByDescending<SportsBookingEntity> { it.sortableIsoDate() }
            .thenByDescending { it.sn }
            .thenByDescending { it.updatedAtMillis }
    )

object ReminderType {
    const val DAILY_0740 = "DAILY_0740"
    const val DAILY_1530 = "DAILY_1530"
    const val SAT_AUDIT_0900 = "SAT_AUDIT_0900"
    const val WEEKLY_REPORT_FRI = "WEEKLY_REPORT_FRI"
    const val MONTHLY_REPORT_EOM = "MONTHLY_REPORT_EOM"
    const val KEY_NEXT_DAY = "KEY_NEXT_DAY"
}

@Entity(tableName = "ops_reminders")
data class OpsReminderEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val message: String,
    val relatedKeySi: Int? = null,
    val scheduledAtMillis: Long,
    val snoozedUntilMillis: Long? = null,
    val isDone: Boolean = false,
    val checklistMask: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
)

@Entity(tableName = "inspection_reports")
data class InspectionReportEntity(
    @PrimaryKey val id: String,
    val buildingName: String,
    val inspectionDate: String,
    val inspectorName: String,
    val itemCount: Int,
    val summaryNote: String,
    val localFilePath: String,
    val driveFileId: String = "",
    val attachmentCloudPath: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview
}

@Entity(tableName = "report_dispatches")
data class ReportDispatchEntity(
    @PrimaryKey val id: String,
    val reportType: String,
    val subject: String,
    val periodLabel: String,
    val recipientsTo: String,
    val recipientsCc: String,
    val attachmentNames: String,
    val localPaths: String,
    val driveStatus: String,
    val attachmentCloudPath: String = "",
    val dispatchChannel: String,
    val sentAtMillis: Long = System.currentTimeMillis(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
)

@Entity(tableName = "audit_log")
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityKey: String,
    val action: String,
    val actorUid: String,
    val actorLabel: String,
    val timestampMillis: Long,
    val oldValueJson: String,
    val newValueJson: String,
    val summary: String,
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
)

object SpareKeyMovementType {
    const val MOVE_IN = "MOVE_IN"
    const val MOVE_OUT = "MOVE_OUT"
    const val MANUAL_ADJUST = "MANUAL_ADJUST"
    const val XLSX_IMPORT = "XLSX_IMPORT"

    val ALL_KNOWN = setOf(MOVE_IN, MOVE_OUT, MANUAL_ADJUST, XLSX_IMPORT)

    fun displayLabel(type: String): String = when (type) {
        MOVE_IN -> "Move-In"
        MOVE_OUT -> "Move-Out"
        MANUAL_ADJUST -> "Manual Adjust"
        XLSX_IMPORT -> "XLSX Import"
        else -> type.ifBlank { "Update" }
    }
}

fun normalizeSpareUnitCode(raw: String): String =
    raw.trim()
        .uppercase(java.util.Locale.US)
        .replace('/', '-')
        .replace('\\', '-')
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(80)

fun extractKeyCountFromCardType(keyCardType: String): Int {
    val trimmed = keyCardType.trim()
    if (trimmed.isEmpty()) return 1
    val keyMatch = Regex("""(\d+)\s*(?:keys?|pcs?)\b""", RegexOption.IGNORE_CASE).find(trimmed)
        ?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (keyMatch != null && keyMatch > 0) return keyMatch
    val leadingMatch = Regex("""^(\d+)\b""").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (leadingMatch != null && leadingMatch > 0) return leadingMatch
    return 1
}

@Entity(tableName = "spare_key_inventory")
data class SpareKeyInventoryEntity(
    @PrimaryKey val unitCode: String,
    val officeKeyCount: Int,
    val lastMovementType: String = "",
    val lastKeyDelta: Int = 0,
    val lastRelatedKeySi: Int? = null,
    val notes: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview || officeKeyCount < 0
}

@Entity(tableName = "kahramaa_accounts")
data class KahramaaAccountEntity(
    @PrimaryKey val unitCode: String,
    val kahramaaNumber: String = "",
    val electricityMeterNumber: String = "",
    val waterMeterNumber: String = "",
    val accountHolderName: String = "",
    val status: String = "",
    val notes: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview ||
            (kahramaaNumber.isBlank() && electricityMeterNumber.isBlank() && waterMeterNumber.isBlank())
}

object KahramaaMovementType {
    const val MOVE_OUT = "MOVE_OUT"
    const val MOVE_IN = "MOVE_IN"

    val ALL_KNOWN = setOf(MOVE_OUT, MOVE_IN)

    fun normalize(raw: String): String = when (raw.trim().uppercase(java.util.Locale.US)) {
        "MOVE_IN", "MOVE IN", "MOVE-IN", "IN" -> MOVE_IN
        else -> MOVE_OUT
    }

    fun displayLabel(raw: String): String =
        if (normalize(raw) == MOVE_IN) "Move In" else "Move Out"
}

@Entity(tableName = "kahramaa_readings")
data class KahramaaReadingEntity(
    @PrimaryKey val id: String,
    val unitCode: String,
    val page2UnitLabel: String = "",
    val clusterArea: String = "",
    val buildingNo: String = "",
    val apartmentNo: String = "",
    val movementType: String = KahramaaMovementType.MOVE_OUT,
    val readingDateIso: String = "",
    val readingDateOrdinal: String = "",
    val parentMeterNumber: String = "",
    val electricMeterNumber: String = "",
    val electricReadingKwh: String = "",
    val waterMeterNumber: String = "",
    val waterReadingM3: String = "",
    val electricPhotoPath: String = "",
    val waterPhotoPath: String = "",
    val electricPhotoCloudPath: String = "",
    val waterPhotoCloudPath: String = "",
    val pdfLocalPath: String = "",
    val pdfCloudPath: String = "",
    val representativeName: String = "",
    val notes: String = "",
    val dateNeedsReview: Boolean = false,
    val needsReview: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val updatedBy: String = "",
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val deletedBy: String = "",
    val syncStatus: String = SyncStatus.PENDING,
    val syncError: String = ""
) {
    val hasReviewFlag: Boolean
        get() = dateNeedsReview || needsReview
}


