package com.example.ui.components

import com.example.data.AccessibilityResidentRecord
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.AuditLogEntity
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderEntity
import com.example.data.db.extractKeyCountFromCardType
import com.example.data.db.normalizeSpareUnitCode
import com.example.data.db.sortedWithLatestDateFirst
import java.util.Locale

data class DossierContactEntry(
    val sourceLabel: String,
    val entityType: String,
    val entityKey: String,
    val fieldLabel: String,
    val value: String
)

data class TenantFlatDossier(
    val id: String,
    val flatUnitCode: String,
    val aliases: Set<String>,
    val tenantNames: List<String>,
    val tCodes: List<String>,
    val contactEntries: List<DossierContactEntry>,
    val moveInEntry: KeyRegisterEntity?,
    val moveOutEntry: KeyRegisterEntity?,
    val totalKeysGivenCount: Int,
    val moveInKeysGivenCount: Int,
    val returnedKeysCount: Int,
    val currentlyOutKeysCount: Int,
    val unreturnedAlertCount: Int,
    val keyCardTypes: List<String>,
    val spareKey: SpareKeyInventoryEntity?,
    val kahramaa: KahramaaAccountEntity?,
    val keyEntries: List<KeyRegisterEntity>,
    val maintenanceRequests: List<MaintenanceRequestEntity>,
    val visitorDays: List<VisitorDayEntity>,
    val sportsBookings: List<SportsBookingEntity>,
    val auditLogs: List<AuditLogEntity>,
    val buildingCode: String = "",
    val bedroomCount: Int? = null,
    val accessibilityRecord: AccessibilityResidentRecord? = null,
    val workOrders: List<WorkOrderEntity> = emptyList()
) {
    val primaryTenantTitle: String
        get() = tenantNames.firstOrNull().orEmpty()

    val totalRecordCount: Int
        get() = keyEntries.size +
            (if (spareKey != null) 1 else 0) +
            (if (kahramaa != null) 1 else 0) +
            workOrders.size +
            maintenanceRequests.size +
            visitorDays.size +
            sportsBookings.size +
            auditLogs.size

    val moveInDateDisplay: String
        get() = moveInEntry?.dateOut?.takeIf { it.isNotBlank() }?.let(OpsDateTime::formatForDisplay).orEmpty()

    val moveOutDateDisplay: String
        get() = moveOutEntry?.let { entry ->
            entry.dateIn.ifBlank { entry.dateOut }.takeIf { it.isNotBlank() }?.let(OpsDateTime::formatForDisplay)
        }.orEmpty()

    fun matchesQuery(rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return true
        val compactQ = q.removePrefix("mm-").removePrefix("m-")
        if (flatUnitCode.lowercase(Locale.ROOT).contains(q)) return true
        if (aliases.any { it.lowercase(Locale.ROOT).contains(q) || it.lowercase(Locale.ROOT).removePrefix("mm-").removePrefix("m-").contains(compactQ) }) return true
        if (tenantNames.any { it.lowercase(Locale.ROOT).contains(q) }) return true
        if (tCodes.any { it.lowercase(Locale.ROOT).contains(q) }) return true
        if (contactEntries.any { it.value.lowercase(Locale.ROOT).contains(q) }) return true
        if (buildingCode.isNotBlank() && buildingCode.lowercase(Locale.ROOT).contains(q)) return true
        if (bedroomCount != null) {
            val brTokens = listOf("${bedroomCount}br", "$bedroomCount bedroom", "$bedroomCount-bedroom", "$bedroomCount bhk")
            if (brTokens.any { it.contains(q) || q == "${bedroomCount}br" }) return true
        }
        accessibilityRecord?.let { acc ->
            if (q in listOf("pwd", "disability", "disabled", "accessible", "accessibility", "special needs") ||
                "person with disability".contains(q) ||
                "accessibility".contains(q) ||
                acc.tenantName.lowercase(Locale.ROOT).contains(q) ||
                acc.contactNumber.lowercase(Locale.ROOT).contains(q) ||
                acc.email.lowercase(Locale.ROOT).contains(q) ||
                acc.note.lowercase(Locale.ROOT).contains(q)
            ) return true
        }
        if (spareKey != null) {
            if (spareKey.notes.lowercase(Locale.ROOT).contains(q)) return true
            if (spareKey.lastMovementType.lowercase(Locale.ROOT).contains(q)) return true
            if (spareKey.officeKeyCount.toString() == q) return true
        }
        if (kahramaa != null) {
            if (kahramaa.kahramaaNumber.lowercase(Locale.ROOT).contains(q) ||
                kahramaa.electricityMeterNumber.lowercase(Locale.ROOT).contains(q) ||
                kahramaa.waterMeterNumber.lowercase(Locale.ROOT).contains(q) ||
                kahramaa.accountHolderName.lowercase(Locale.ROOT).contains(q) ||
                kahramaa.status.lowercase(Locale.ROOT).contains(q) ||
                kahramaa.notes.lowercase(Locale.ROOT).contains(q)
            ) return true
        }
        if (keyEntries.any {
                it.si.toString().contains(q) ||
                    it.flatUnitLocation.lowercase(Locale.ROOT).contains(q) ||
                    it.issuedTo.lowercase(Locale.ROOT).contains(q) ||
                    it.issuedBy.lowercase(Locale.ROOT).contains(q) ||
                    it.returnedBy.lowercase(Locale.ROOT).contains(q) ||
                    it.qidOrNote.lowercase(Locale.ROOT).contains(q) ||
                    it.keyCardType.lowercase(Locale.ROOT).contains(q) ||
                    it.purpose.lowercase(Locale.ROOT).contains(q) ||
                    it.remarks.lowercase(Locale.ROOT).contains(q) ||
                    it.status.lowercase(Locale.ROOT).contains(q) ||
                    it.dateOut.lowercase(Locale.ROOT).contains(q) ||
                    OpsDateTime.formatForDisplay(it.dateOut).lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        if (workOrders.any {
                it.sn.toString().contains(q) ||
                    it.workOrderNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.category.lowercase(Locale.ROOT).contains(q) ||
                    it.description.lowercase(Locale.ROOT).contains(q) ||
                    it.tenantName.lowercase(Locale.ROOT).contains(q) ||
                    it.phoneNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.qidNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.flatUnitLocation.lowercase(Locale.ROOT).contains(q) ||
                    it.pmRepName.lowercase(Locale.ROOT).contains(q) ||
                    it.handedToName.lowercase(Locale.ROOT).contains(q) ||
                    it.remarks.lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        if (maintenanceRequests.any {
                it.sn.toString().contains(q) ||
                    it.workOrderNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.names.lowercase(Locale.ROOT).contains(q) ||
                    it.phoneNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.qidNumber.lowercase(Locale.ROOT).contains(q) ||
                    it.flatDetails.lowercase(Locale.ROOT).contains(q) ||
                    it.requestDetails.lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        if (visitorDays.any {
                it.flatDetails.lowercase(Locale.ROOT).contains(q) ||
                    it.notes.lowercase(Locale.ROOT).contains(q) ||
                    it.displayDate.lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        if (sportsBookings.any {
                it.sn.toString().contains(q) ||
                    it.sport.lowercase(Locale.ROOT).contains(q) ||
                    it.name.lowercase(Locale.ROOT).contains(q) ||
                    it.unitDetails.lowercase(Locale.ROOT).contains(q) ||
                    it.referenceNo.lowercase(Locale.ROOT).contains(q) ||
                    it.remarks.lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        if (auditLogs.any {
                it.summary.lowercase(Locale.ROOT).contains(q) ||
                    it.actorLabel.lowercase(Locale.ROOT).contains(q) ||
                    it.entityKey.lowercase(Locale.ROOT).contains(q)
            }
        ) return true
        return false
    }
}

object TenantDossierAggregator {
    private val FLAT_CODE_REGEX = Regex("""\b(?:MM-|M-)?([A-Z]\d{1,2}-\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val TCODE_REGEX = Regex("""\b(T-\d{3,})\b""", RegexOption.IGNORE_CASE)
    private val PAREN_TCODE_REGEX = Regex("""\(\s*T-\d{3,}\s*\)""", RegexOption.IGNORE_CASE)
    private val EMPTY_PAREN_REGEX = Regex("""\(\s*\)""")

    fun extractFlatGroupKeys(raw: String): List<String> {
        val upper = normalizeSpareUnitCode(raw)
        if (upper.isBlank()) return emptyList()
        val matched = FLAT_CODE_REGEX.findAll(upper)
            .map { "M-${it.groupValues[1].uppercase(Locale.US)}" }
            .distinct()
            .toList()
        if (matched.isNotEmpty()) return matched
        return listOf(upper)
    }

    fun canonicalFlatGroupKey(raw: String): String {
        val extracted = extractFlatGroupKeys(raw)
        return extracted.firstOrNull().orEmpty()
    }

    fun extractTCodes(vararg fields: String): List<String> = fields
        .flatMap { text ->
            TCODE_REGEX.findAll(text).map { it.groupValues[1].uppercase(Locale.US) }
        }
        .distinct()

    private class DossierBucket(val groupKey: String) {
        val aliases = linkedSetOf<String>()
        val keys = linkedMapOf<Int, KeyRegisterEntity>()
        var spare: SpareKeyInventoryEntity? = null
        var kahramaa: KahramaaAccountEntity? = null
        var accessibility: AccessibilityResidentRecord? = null
        val maint = linkedMapOf<Int, MaintenanceRequestEntity>()
        val workOrders = linkedMapOf<Int, WorkOrderEntity>()
        val visitors = linkedMapOf<String, VisitorDayEntity>()
        val sports = linkedMapOf<Int, SportsBookingEntity>()
        val audits = linkedMapOf<String, AuditLogEntity>()
    }

    fun buildDossiers(
        keys: List<KeyRegisterEntity>,
        spareKeys: List<SpareKeyInventoryEntity>,
        kahramaaAccounts: List<KahramaaAccountEntity>,
        visitors: List<VisitorDayEntity>,
        maintenanceRequests: List<MaintenanceRequestEntity>,
        sportsBookings: List<SportsBookingEntity>,
        auditLogs: List<AuditLogEntity> = emptyList(),
        accessibilityRecords: List<AccessibilityResidentRecord> = emptyList(),
        workOrders: List<WorkOrderEntity> = emptyList()
    ): List<TenantFlatDossier> {
        val buckets = linkedMapOf<String, DossierBucket>()
        val tCodeToFlatKey = linkedMapOf<String, String>()
        val tenantNameToFlatKeys = linkedMapOf<String, MutableSet<String>>()

        fun bucketFor(groupKey: String, rawAlias: String = ""): DossierBucket {
            val b = buckets.getOrPut(groupKey) { DossierBucket(groupKey) }
            val cleanAlias = normalizeSpareUnitCode(rawAlias)
            if (cleanAlias.isNotBlank()) b.aliases.add(cleanAlias)
            b.aliases.add(groupKey)
            b.aliases.add(groupKey.removePrefix("M-"))
            return b
        }

        // 1. Seed flat buckets from Spare Keys & Kahramaa first (canonical property inventory)
        spareKeys.forEach { sp ->
            val key = canonicalFlatGroupKey(sp.unitCode)
            if (key.isNotBlank()) {
                val b = bucketFor(key, sp.unitCode)
                if (b.spare == null || sp.updatedAtMillis >= (b.spare?.updatedAtMillis ?: 0L)) {
                    b.spare = sp
                }
            }
        }
        kahramaaAccounts.forEach { km ->
            val key = canonicalFlatGroupKey(km.unitCode)
            if (key.isNotBlank()) {
                val b = bucketFor(key, km.unitCode)
                if (b.kahramaa == null || km.updatedAtMillis >= (b.kahramaa?.updatedAtMillis ?: 0L)) {
                    b.kahramaa = km
                }
                val holder = extractCleanPersonName(km.accountHolderName)
                if (holder.length >= 3) {
                    tenantNameToFlatKeys.getOrPut(holder.lowercase(Locale.ROOT)) { linkedSetOf() }.add(key)
                }
            }
        }
        accessibilityRecords.forEach { acc ->
            val key = canonicalFlatGroupKey(acc.unitCode)
            if (key.isNotBlank()) {
                val b = bucketFor(key, acc.unitCode)
                b.accessibility = acc
                val cleanName = extractCleanPersonName(acc.tenantName)
                if (cleanName.length >= 3) {
                    tenantNameToFlatKeys.getOrPut(cleanName.lowercase(Locale.ROOT)) { linkedSetOf() }.add(key)
                }
            }
        }

        // 2. Attach Key Register entries & learn T-Code / tenant name -> Flat associations
        keys.forEach { k ->
            val flatKeys = extractFlatGroupKeys(k.flatUnitLocation)
            val fallbackGroup = if (flatKeys.isNotEmpty()) flatKeys else {
                val tCodes = extractTCodes(k.issuedTo, k.qidOrNote, k.remarks)
                when {
                    tCodes.isNotEmpty() -> listOf("TENANT:${tCodes.first()}")
                    k.issuedTo.isNotBlank() && !isPlaceholderText(k.issuedTo) ->
                        listOf("TENANT:${k.issuedTo.trim().uppercase(Locale.US)}")
                    else -> listOf("KEY-SI-${k.si}")
                }
            }
            fallbackGroup.forEach { gKey ->
                val b = bucketFor(gKey, k.flatUnitLocation)
                b.keys[k.si] = k
                extractTCodes(k.issuedTo, k.qidOrNote, k.remarks).forEach { code ->
                    tCodeToFlatKey.putIfAbsent(code, gKey)
                }
                val nameCandidate = extractCleanPersonName(k.issuedTo)
                if (nameCandidate.length >= 3 && (KeyStatus.isMoveInPurpose(k.purpose) || k.status.equals(KeyStatus.ISSUED_TO_TENANT, true))) {
                    tenantNameToFlatKeys.getOrPut(nameCandidate.lowercase(Locale.ROOT)) { linkedSetOf() }.add(gKey)
                }
            }
        }

        // 3. Attach Maintenance Requests by flat code first, then T-Code / unique tenant name
        maintenanceRequests.forEach { m ->
            val flatKeys = extractFlatGroupKeys(m.flatDetails)
            val targetKeys = if (flatKeys.isNotEmpty()) {
                flatKeys
            } else {
                val tMatches = extractTCodes(m.flatDetails, m.requestDetails, m.names).mapNotNull { tCodeToFlatKey[it] }
                if (tMatches.isNotEmpty()) tMatches else {
                    val nameMatches = tenantNameToFlatKeys[m.names.trim().lowercase(Locale.ROOT)].orEmpty()
                    if (nameMatches.size == 1) nameMatches.toList() else {
                        listOf("MAINT:${m.names.trim().ifBlank { "SN-${m.sn}" }.uppercase(Locale.US)}")
                    }
                }
            }
            targetKeys.forEach { gKey ->
                val b = bucketFor(gKey, m.flatDetails)
                b.maint[m.sn] = m
            }
        }

        // 3b. Attach Work Orders by flat code first, then T-Code / unique tenant name
        workOrders.forEach { wo ->
            val flatKeys = extractFlatGroupKeys(wo.flatUnitLocation)
                .filter { FLAT_CODE_REGEX.containsMatchIn(it) || buckets.containsKey(it) }
            val targetKeys = if (flatKeys.isNotEmpty()) {
                flatKeys
            } else {
                val tMatches = extractTCodes(wo.flatUnitLocation, wo.description, wo.tenantName, wo.remarks)
                    .mapNotNull { tCodeToFlatKey[it] }
                if (tMatches.isNotEmpty()) tMatches else {
                    val nameMatches = tenantNameToFlatKeys[wo.tenantName.trim().lowercase(Locale.ROOT)].orEmpty()
                    if (nameMatches.size == 1) nameMatches.toList() else {
                        val fallback = wo.workOrderNumber.trim()
                            .ifBlank { wo.tenantName.trim() }
                            .ifBlank { "SN-${wo.sn}" }
                        listOf("WO:${fallback.uppercase(Locale.US)}")
                    }
                }
            }
            targetKeys.forEach { gKey ->
                val b = bucketFor(gKey, wo.flatUnitLocation)
                b.workOrders[wo.sn] = wo
            }
        }

        // 4. Attach Visitor / Viewing days mentioning the flat
        val todayIso = com.example.data.OpsDateTime.todayIso()
        visitors.forEach { v ->
            if (v.isUnreachedEmptyFutureDay(todayIso)) return@forEach
            val flatTokens = extractFlatGroupKeys("${v.flatDetails} ${v.notes}")
                .filter { FLAT_CODE_REGEX.containsMatchIn(it) || buckets.containsKey(it) }
            flatTokens.forEach { gKey ->
                val b = bucketFor(gKey)
                b.visitors[v.dateIso] = v
            }
        }

        // 5. Attach Sports Bookings by flat unitDetails, T-Code, or unique tenant name
        sportsBookings.forEach { s ->
            val flatKeys = extractFlatGroupKeys(s.unitDetails)
                .filter { FLAT_CODE_REGEX.containsMatchIn(it) || buckets.containsKey(it) }
            val targetKeys = if (flatKeys.isNotEmpty()) {
                flatKeys
            } else {
                val tMatches = extractTCodes(s.unitDetails, s.name, s.referenceNo, s.remarks).mapNotNull { tCodeToFlatKey[it] }
                if (tMatches.isNotEmpty()) tMatches else {
                    val nameMatches = tenantNameToFlatKeys[s.name.trim().lowercase(Locale.ROOT)].orEmpty()
                    if (nameMatches.size == 1) nameMatches.toList() else {
                        val fallback = s.unitDetails.trim().ifBlank { s.name.trim() }.ifBlank { "SPORTS-SN-${s.sn}" }
                        listOf("SPORTS:${fallback.uppercase(Locale.US)}")
                    }
                }
            }
            targetKeys.forEach { gKey ->
                val b = bucketFor(gKey, s.unitDetails)
                b.sports[s.sn] = s
            }
        }

        // 6. Attach matching Audit Logs to each bucket in O(L) via single-pass hash indexing
        if (auditLogs.isNotEmpty()) {
            val logsDesc = auditLogs.sortedByDescending { it.timestampMillis }
            val logsByEntityTypeKey = HashMap<String, MutableList<AuditLogEntity>>(logsDesc.size)
            val logsByNormalizedEntityKey = HashMap<String, MutableList<AuditLogEntity>>(logsDesc.size)
            val logsByFlatAlias = HashMap<String, MutableList<AuditLogEntity>>(logsDesc.size)

            logsDesc.forEach { log ->
                val rawKey = log.entityKey.trim()
                if (rawKey.isNotEmpty()) {
                    logsByEntityTypeKey.getOrPut("${log.entityType}:$rawKey") { mutableListOf() }.add(log)
                    val normKey = normalizeSpareUnitCode(rawKey)
                    if (normKey.isNotEmpty()) {
                        logsByNormalizedEntityKey.getOrPut(normKey) { mutableListOf() }.add(log)
                    }
                }
                val text = buildString(log.summary.length + log.newValueJson.length + 1) {
                    append(log.summary)
                    append(' ')
                    append(log.newValueJson)
                }
                FLAT_CODE_REGEX.findAll(text).forEach { m ->
                    val suffix = m.groupValues[1].uppercase(Locale.US)
                    logsByFlatAlias.getOrPut("M-$suffix") { mutableListOf() }.add(log)
                }
            }

            buckets.values.forEach { b ->
                b.keys.keys.forEach { si ->
                    logsByEntityTypeKey["KEY:$si"]?.forEach { b.audits[it.id] = it }
                }
                b.maint.keys.forEach { sn ->
                    logsByEntityTypeKey["MAINTENANCE:$sn"]?.forEach { b.audits[it.id] = it }
                }
                b.workOrders.keys.forEach { sn ->
                    logsByEntityTypeKey["WORK_ORDER:$sn"]?.forEach { b.audits[it.id] = it }
                }
                b.sports.keys.forEach { sn ->
                    logsByEntityTypeKey["SPORTS:$sn"]?.forEach { b.audits[it.id] = it }
                }
                b.aliases.forEach { alias ->
                    logsByNormalizedEntityKey[alias]?.forEach { b.audits[it.id] = it }
                    logsByFlatAlias[alias]?.forEach { b.audits[it.id] = it }
                }
            }
        }

        // 7. Build final sorted TenantFlatDossier list
        return buckets.values.map { b ->
            val sortedKeys = b.keys.values.sortedByDescending { it.si }
            val moveInEntry = sortedKeys
                .filter {
                    KeyStatus.isMoveInPurpose(it.purpose) ||
                        it.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                        it.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
                }
                .minWithOrNull(compareBy<KeyRegisterEntity> { it.dateOut.ifBlank { "9999-99-99" } }.thenBy { it.si })
            val moveOutEntry = sortedKeys
                .filter {
                    val lower = "${it.purpose} ${it.remarks}".lowercase(Locale.ROOT)
                    lower.contains("move out") || lower.contains("move-out") || lower.contains("vacat")
                }
                .maxByOrNull { it.si }

            val moveInKeysCount = sortedKeys
                .filter {
                    KeyStatus.isMoveInPurpose(it.purpose) ||
                        it.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                        it.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
                }
                .sumOf { extractKeyCountFromCardType(it.keyCardType) }

            val totalGivenCount = sortedKeys
                .filter { !it.isDeleted }
                .sumOf { extractKeyCountFromCardType(it.keyCardType) }
            val returnedCount = sortedKeys
                .filter { it.status.equals(KeyStatus.RETURNED, ignoreCase = true) }
                .sumOf { extractKeyCountFromCardType(it.keyCardType) }
            val currentlyOutCount = sortedKeys
                .filter { !it.status.equals(KeyStatus.RETURNED, ignoreCase = true) }
                .sumOf { extractKeyCountFromCardType(it.keyCardType) }
            val unreturnedAlerts = sortedKeys.count { it.isUnreturnedAlert }

            val tCodes = extractTCodes(
                *(sortedKeys.flatMap { listOf(it.issuedTo, it.qidOrNote, it.remarks) } +
                    b.maint.values.flatMap { listOf(it.flatDetails, it.requestDetails, it.names) } +
                    b.workOrders.values.flatMap { listOf(it.flatUnitLocation, it.description, it.tenantName, it.remarks) } +
                    b.sports.values.flatMap { listOf(it.unitDetails, it.name, it.referenceNo, it.remarks) }
                    ).toTypedArray()
            )

            val tenantNames = buildList {
                b.accessibility?.tenantName
                    ?.let(::extractCleanPersonName)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(it) }
                b.kahramaa?.accountHolderName
                    ?.let(::extractCleanPersonName)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(it) }
                sortedKeys.filter {
                    KeyStatus.isMoveInPurpose(it.purpose) ||
                        it.status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                        it.status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
                }.forEach { k ->
                    val person = extractCleanPersonName(k.issuedTo)
                    if (person.isNotBlank()) add(person)
                }
                b.workOrders.values.sortedByDescending { it.sn }.forEach { wo ->
                    val person = extractCleanPersonName(wo.tenantName)
                    if (person.isNotBlank()) add(person)
                }
                b.maint.values.sortedByDescending { it.sn }.forEach { m ->
                    val person = extractCleanPersonName(m.names)
                    if (person.isNotBlank()) add(person)
                }
                b.sports.values.sortedByDescending { it.sn }.forEach { s ->
                    val person = extractCleanPersonName(s.name)
                    if (person.isNotBlank()) add(person)
                }
            }.distinct()

            val contacts = buildList {
                b.accessibility?.let { acc ->
                    if (acc.contactNumber.isNotBlank()) {
                        add(
                            DossierContactEntry(
                                sourceLabel = "MM-Site Tel",
                                entityType = "ACCESSIBILITY_DIRECTORY",
                                entityKey = acc.unitCode,
                                fieldLabel = "phoneNumber",
                                value = acc.contactNumber.trim()
                            )
                        )
                    }
                    if (acc.email.isNotBlank()) {
                        add(
                            DossierContactEntry(
                                sourceLabel = "MM-Site Email",
                                entityType = "ACCESSIBILITY_DIRECTORY",
                                entityKey = acc.unitCode,
                                fieldLabel = "email",
                                value = acc.email.trim()
                            )
                        )
                    }
                }
                sortedKeys.forEach { k ->
                    val qid = k.qidOrNote.trim()
                    if (qid.isNotBlank() && !isPlaceholderText(qid)) {
                        add(DossierContactEntry("Key SI ${k.si}", "KEY", k.si.toString(), "qidOrNote", qid))
                    }
                }
                b.workOrders.values.sortedByDescending { it.sn }.forEach { wo ->
                    val woTag = wo.workOrderNumber.ifBlank { "SN ${wo.sn}" }
                    if (wo.phoneNumber.isNotBlank() && !isPlaceholderText(wo.phoneNumber)) {
                        add(DossierContactEntry("WO $woTag Phone", "WORK_ORDER", wo.sn.toString(), "phoneNumber", wo.phoneNumber.trim()))
                    }
                    if (wo.qidNumber.isNotBlank() && !isPlaceholderText(wo.qidNumber)) {
                        add(DossierContactEntry("WO $woTag QID", "WORK_ORDER", wo.sn.toString(), "qidNumber", wo.qidNumber.trim()))
                    }
                }
                b.maint.values.sortedByDescending { it.sn }.forEach { m ->
                    if (m.phoneNumber.isNotBlank() && !isPlaceholderText(m.phoneNumber)) {
                        add(DossierContactEntry("Maint SN ${m.sn} Phone", "MAINTENANCE", m.sn.toString(), "phoneNumber", m.phoneNumber.trim()))
                    }
                    if (m.qidNumber.isNotBlank() && !isPlaceholderText(m.qidNumber)) {
                        add(DossierContactEntry("Maint SN ${m.sn} QID", "MAINTENANCE", m.sn.toString(), "qidNumber", m.qidNumber.trim()))
                    }
                }
            }.distinctBy { "${it.fieldLabel}:${it.value}" }

            val cardTypes = sortedKeys.mapNotNull { it.keyCardType.trim().takeIf { c -> c.isNotBlank() } }.distinct()

            val displayUnit = b.groupKey
                .removePrefix("TENANT:")
                .removePrefix("MAINT:")
                .removePrefix("WO:")
                .removePrefix("SPORTS:")
            val buildingSpec = SiteUnitCatalog.buildingSpecForUnit(displayUnit)

            TenantFlatDossier(
                id = b.groupKey,
                flatUnitCode = displayUnit,
                aliases = b.aliases,
                tenantNames = tenantNames,
                tCodes = tCodes,
                contactEntries = contacts,
                moveInEntry = moveInEntry,
                moveOutEntry = moveOutEntry,
                totalKeysGivenCount = totalGivenCount,
                moveInKeysGivenCount = moveInKeysCount,
                returnedKeysCount = returnedCount,
                currentlyOutKeysCount = currentlyOutCount,
                unreturnedAlertCount = unreturnedAlerts,
                keyCardTypes = cardTypes,
                spareKey = b.spare,
                kahramaa = b.kahramaa,
                keyEntries = sortedKeys,
                maintenanceRequests = b.maint.values.sortedWithLatestDateFirst(),
                visitorDays = b.visitors.values.sortedByDescending { it.dateIso },
                sportsBookings = b.sports.values.sortedWithLatestDateFirst(),
                auditLogs = b.audits.values.sortedByDescending { it.timestampMillis },
                buildingCode = buildingSpec?.buildingCode.orEmpty(),
                bedroomCount = buildingSpec?.bedroomCount,
                accessibilityRecord = b.accessibility,
                workOrders = b.workOrders.values.sortedWithLatestDateFirst()
            )
        }.sortedWith(
            compareByDescending<TenantFlatDossier> { it.unreturnedAlertCount > 0 }
                .thenByDescending { it.moveInEntry != null || it.keyEntries.isNotEmpty() || it.kahramaa != null || it.workOrders.isNotEmpty() }
                .thenBy { it.flatUnitCode }
        )
    }

    private fun extractCleanPersonName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        // Strip any T-Code (parenthesized or standalone) and leftover separator punctuation; never fall back to a raw T-Code
        val withoutTCodes = trimmed
            .replace(PAREN_TCODE_REGEX, " ")
            .replace(TCODE_REGEX, " ")
            .replace(EMPTY_PAREN_REGEX, " ")
            .trim()
            .trim('-', '/', '|', ',', ':', ';', '•', '.')
            .trim()
        if (withoutTCodes.isBlank() || isPlaceholderText(withoutTCodes)) return ""
        if (!withoutTCodes.any { it.isLetter() }) return ""
        return withoutTCodes
    }

    private fun isPlaceholderText(raw: String): Boolean {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.isEmpty() ||
            lower == "." ||
            lower == "-" ||
            lower == "--" ||
            lower == "---" ||
            lower == "n/a" ||
            lower == "na" ||
            lower == "nil" ||
            lower == "none" ||
            lower == "tbd" ||
            lower == "unknown" ||
            TCODE_REGEX.matches(trimmed)
    }
}
