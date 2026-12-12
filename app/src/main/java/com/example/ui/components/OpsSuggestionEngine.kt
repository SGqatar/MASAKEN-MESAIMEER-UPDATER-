package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SiteUnitCatalog
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.normalizeSpareUnitCode
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsTabularFontFamily
import com.example.ui.theme.OpsWhite
import java.util.Locale

object OpsSuggestionEngine {

    private val MR_PREFIX_REGEX = Regex("""^MR\.?\s*""", RegexOption.IGNORE_CASE)
    private val PHYSICAL_ISSUER_REGEX = Regex("""Physical\s+Issuer:\s*([^•\n]+)""", RegexOption.IGNORE_CASE)

    fun toUpperCaps(raw: String): String = raw.uppercase(Locale.ROOT)

    fun formatIssuedByWithMrCaps(raw: String): String {
        val clean = raw.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) return "MR. "
        val stripped = clean.replace(MR_PREFIX_REGEX, "").trim()
        return if (stripped.isEmpty()) "MR. " else "MR. $stripped"
    }

    fun onIssuedByInputChange(previous: String, nextRaw: String): String {
        val upper = nextRaw.uppercase(Locale.ROOT)
        if (upper.isEmpty()) return ""

        // Do not fight the user while they are backspacing characters.
        if (upper.length < previous.length) {
            return upper
        }

        val trimmedStart = upper.trimStart()
        val prevTrimmed = previous.uppercase(Locale.ROOT).trimStart()
        return when {
            trimmedStart.startsWith("MR. .") -> "MR. " + trimmedStart.removePrefix("MR. .").trimStart()
            trimmedStart.startsWith("MR. ") -> trimmedStart
            trimmedStart.startsWith("MR.") -> {
                val rest = trimmedStart.removePrefix("MR.").trimStart()
                if (rest.isEmpty()) "MR. " else "MR. $rest"
            }
            trimmedStart.startsWith("MR ") -> {
                val rest = trimmedStart.removePrefix("MR ").trimStart()
                if (rest.isEmpty()) "MR. " else "MR. $rest"
            }
            trimmedStart == "MR" -> "MR. "
            trimmedStart == "M" && prevTrimmed.isEmpty() -> "M"
            else -> "MR. $trimmedStart"
        }
    }

    fun suggestUnits(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
        kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
        maintenance: List<MaintenanceRequestEntity> = emptyList(),
        visitorDays: List<VisitorDayEntity> = emptyList(),
        limit: Int = 8,
        workOrders: List<WorkOrderEntity> = emptyList()
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun addUnit(raw: String, weight: Int) {
            val clean = normalizeSpareUnitCode(raw).uppercase(Locale.ROOT)
            if (clean.length < 2 || clean == "-") return
            counts[clean] = (counts[clean] ?: 0) + weight
        }
        allKeys.forEach { addUnit(it.flatUnitLocation, 3) }
        spareKeys.forEach { addUnit(it.unitCode, 2) }
        kahramaaAccounts.forEach { addUnit(it.unitCode, 2) }
        maintenance.forEach { addUnit(it.flatDetails, 2) }
        workOrders.forEach { addUnit(it.flatUnitLocation, 2) }
        visitorDays.forEach { day ->
            day.flatDetails.split(',', ';', '&', '/').forEach { part ->
                addUnit(part, 1)
            }
        }

        return rankCandidates(
            query = query,
            candidatesWithScore = counts.entries.map { it.key to it.value },
            limit = limit
        )
    }

    fun suggestKeyTypes(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        limit: Int = 10
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        listOf(
            "ORIGINAL" to 12,
            "DUPLICATE" to 12,
            "ORIGINAL KEY" to 6,
            "DUPLICATE KEY" to 6,
            "1 ORIGINAL KEY" to 5,
            "1 DUPLICATE KEY" to 5,
            "2 ORIGINAL KEYS" to 4,
            "2 DUPLICATE KEYS" to 4,
            "2 KEYS" to 3,
            "1 KEY" to 3,
            "1 ACCESS CARD" to 3,
            "2 ACCESS CARDS" to 2,
            "1 KEY + 1 ACCESS CARD" to 2,
            "2 KEYS + 1 ACCESS CARD" to 2
        ).forEach { (label, weight) -> counts[label] = weight }
        allKeys.forEach { k ->
            val v = k.keyCardType.trim().uppercase(Locale.ROOT)
            if (v.isNotEmpty() && v != "-") {
                counts[v] = (counts[v] ?: 0) + 3
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestPurposes(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        listOf(
            "MAINTENANCE",
            "MOVE-IN",
            "MOVE-OUT",
            "VIEWING",
            "INSPECTION",
            "AC MAINTENANCE",
            "PLUMBING",
            "CLEANING"
        ).forEach { counts[it] = 2 }
        allKeys.forEach { k ->
            val v = k.purpose.trim().uppercase(Locale.ROOT)
            if (v.isNotEmpty() && v != "-") {
                counts[v] = (counts[v] ?: 0) + 3
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestIssuedBy(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        operatorLabel: String = "",
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun addIssuer(raw: String, weight: Int) {
            val clean = raw.trim()
            if (clean.isEmpty() || clean == "-") return
            val formatted = formatIssuedByWithMrCaps(clean)
            if (formatted == "MR. ") return
            counts[formatted] = (counts[formatted] ?: 0) + weight
        }
        if (operatorLabel.isNotBlank()) {
            addIssuer(operatorLabel, 25)
        }
        allKeys.forEach { k ->
            addIssuer(k.issuedBy, 4)
            PHYSICAL_ISSUER_REGEX.find(k.qidOrNote)?.groupValues?.getOrNull(1)?.let { issuer ->
                addIssuer(issuer, 2)
            }
        }

        val cleanQuery = query.trim().uppercase(Locale.ROOT)
        val strippedQuery = cleanQuery.replace(MR_PREFIX_REGEX, "").trim()
        val effectiveQuery = if (strippedQuery.isNotEmpty()) strippedQuery else cleanQuery

        return counts.entries
            .map { (candidate, freq) ->
                val nameOnly = candidate.removePrefix("MR. ").trim()
                val matchScore = when {
                    effectiveQuery.isEmpty() -> 50
                    candidate == cleanQuery -> -1
                    candidate.startsWith(cleanQuery) || nameOnly.startsWith(effectiveQuery) -> 200
                    nameOnly.split(' ').any { it.startsWith(effectiveQuery) } -> 140
                    candidate.contains(effectiveQuery) -> 80
                    else -> 0
                }
                Triple(candidate, matchScore, freq)
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third }.thenBy { it.first })
            .map { it.first }
            .take(limit)
    }

    fun suggestIssuedTo(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
        limit: Int = 8,
        workOrders: List<WorkOrderEntity> = emptyList()
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun addName(raw: String, weight: Int) {
            val v = raw.trim().uppercase(Locale.ROOT)
            if (v.length < 2 || v == "-" || v == "PENDING") return
            counts[v] = (counts[v] ?: 0) + weight
        }
        allKeys.forEach { k ->
            addName(k.issuedTo, 3)
            addName(k.returnedBy, 1)
        }
        kahramaaAccounts.forEach { addName(it.accountHolderName, 2) }
        workOrders.forEach { addName(it.tenantName, 2) }

        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestQidOrNote(
        query: String,
        issuedTo: String,
        flatUnit: String,
        allKeys: List<KeyRegisterEntity>,
        maintenance: List<MaintenanceRequestEntity> = emptyList(),
        kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
        limit: Int = 8,
        workOrders: List<WorkOrderEntity> = emptyList()
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetName = issuedTo.trim().uppercase(Locale.ROOT)
        val targetFlat = normalizeSpareUnitCode(flatUnit).uppercase(Locale.ROOT)

        fun addValue(raw: String, weight: Int) {
            val v = raw.trim().uppercase(Locale.ROOT)
            if (v.length < 2 || v == "-") return
            counts[v] = (counts[v] ?: 0) + weight
        }

        allKeys.forEach { k ->
            val kName = k.issuedTo.trim().uppercase(Locale.ROOT)
            val kFlat = normalizeSpareUnitCode(k.flatUnitLocation).uppercase(Locale.ROOT)
            val boost = when {
                targetName.isNotEmpty() && kName == targetName -> 120
                targetFlat.isNotEmpty() && kFlat == targetFlat -> 60
                else -> 2
            }
            addValue(k.qidOrNote, boost)
        }

        maintenance.forEach { m ->
            val mName = m.names.trim().uppercase(Locale.ROOT)
            val mFlat = normalizeSpareUnitCode(m.flatDetails).uppercase(Locale.ROOT)
            val boost = when {
                targetName.isNotEmpty() && mName == targetName -> 100
                targetFlat.isNotEmpty() && mFlat == targetFlat -> 50
                else -> 1
            }
            if (m.qidNumber.isNotBlank()) addValue(m.qidNumber, boost)
            if (m.phoneNumber.isNotBlank()) addValue(m.phoneNumber, boost)
            if (m.workOrderNumber.isNotBlank()) addValue(m.workOrderNumber, boost / 2 + 1)
        }

        workOrders.forEach { wo ->
            val wName = wo.tenantName.trim().uppercase(Locale.ROOT)
            val wFlat = normalizeSpareUnitCode(wo.flatUnitLocation).uppercase(Locale.ROOT)
            val boost = when {
                targetName.isNotEmpty() && wName == targetName -> 105
                targetFlat.isNotEmpty() && wFlat == targetFlat -> 55
                else -> 1
            }
            if (wo.qidNumber.isNotBlank()) addValue(wo.qidNumber, boost)
            if (wo.phoneNumber.isNotBlank()) addValue(wo.phoneNumber, boost)
            if (wo.workOrderNumber.isNotBlank()) addValue(wo.workOrderNumber, boost / 2 + 1)
        }

        kahramaaAccounts.forEach { km ->
            if (targetFlat.isNotEmpty() && km.unitCode.uppercase(Locale.ROOT) == targetFlat) {
                if (km.kahramaaNumber.isNotBlank()) addValue("KM ${km.kahramaaNumber}", 30)
            }
        }

        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestReturnedBy(
        query: String,
        issuedTo: String,
        allKeys: List<KeyRegisterEntity>,
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetIssuedTo = issuedTo.trim().uppercase(Locale.ROOT)
        if (targetIssuedTo.length >= 2 && targetIssuedTo != "-") {
            counts[targetIssuedTo] = 200
        }
        allKeys.forEach { k ->
            val rb = k.returnedBy.trim().uppercase(Locale.ROOT)
            if (rb.length >= 2 && rb != "-") {
                counts[rb] = (counts[rb] ?: 0) + 4
            }
            val itName = k.issuedTo.trim().uppercase(Locale.ROOT)
            if (itName.length >= 2 && itName != "-") {
                counts[itName] = (counts[itName] ?: 0) + 2
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestRemarks(
        query: String,
        allKeys: List<KeyRegisterEntity>,
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        listOf(
            "KEYS RETURNED",
            "NOT YET RETURNED",
            "ISSUED TO TENANT",
            "HANDED OVER TO PM",
            "WITH WASEEF CARE TEAM"
        ).forEach { counts[it] = 3 }
        allKeys.forEach { k ->
            val r = k.remarks.trim().uppercase(Locale.ROOT)
            if (r.length >= 3 && r != "-") {
                counts[r] = (counts[r] ?: 0) + 2
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestMaintenanceNames(
        query: String,
        allMaintenance: List<MaintenanceRequestEntity>,
        allKeys: List<KeyRegisterEntity> = emptyList(),
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun add(raw: String, weight: Int) {
            val v = raw.trim().uppercase(Locale.ROOT)
            if (v.length < 2 || v == "-") return
            counts[v] = (counts[v] ?: 0) + weight
        }
        allMaintenance.forEach { add(it.names, 4) }
        allKeys.forEach { add(it.issuedTo, 1) }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestMaintenancePhones(
        query: String,
        flatUnit: String,
        names: String,
        allMaintenance: List<MaintenanceRequestEntity>,
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetFlat = normalizeSpareUnitCode(flatUnit).uppercase(Locale.ROOT)
        val targetName = names.trim().uppercase(Locale.ROOT)
        allMaintenance.forEach { m ->
            val v = m.phoneNumber.trim().uppercase(Locale.ROOT)
            if (v.length < 4 || v == "-") return@forEach
            val mFlat = normalizeSpareUnitCode(m.flatDetails).uppercase(Locale.ROOT)
            val mName = m.names.trim().uppercase(Locale.ROOT)
            val boost = when {
                targetName.isNotEmpty() && mName == targetName -> 120
                targetFlat.isNotEmpty() && mFlat == targetFlat -> 70
                else -> 2
            }
            counts[v] = (counts[v] ?: 0) + boost
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestMaintenanceQids(
        query: String,
        flatUnit: String,
        names: String,
        allMaintenance: List<MaintenanceRequestEntity>,
        allKeys: List<KeyRegisterEntity> = emptyList(),
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetFlat = normalizeSpareUnitCode(flatUnit).uppercase(Locale.ROOT)
        val targetName = names.trim().uppercase(Locale.ROOT)
        allMaintenance.forEach { m ->
            val v = m.qidNumber.trim().uppercase(Locale.ROOT)
            if (v.length < 3 || v == "-") return@forEach
            val mFlat = normalizeSpareUnitCode(m.flatDetails).uppercase(Locale.ROOT)
            val mName = m.names.trim().uppercase(Locale.ROOT)
            val boost = when {
                targetName.isNotEmpty() && mName == targetName -> 120
                targetFlat.isNotEmpty() && mFlat == targetFlat -> 70
                else -> 2
            }
            counts[v] = (counts[v] ?: 0) + boost
        }
        allKeys.forEach { k ->
            val v = k.qidOrNote.trim().uppercase(Locale.ROOT)
            if (v.length < 3 || v == "-") return@forEach
            val kFlat = normalizeSpareUnitCode(k.flatUnitLocation).uppercase(Locale.ROOT)
            val kName = k.issuedTo.trim().uppercase(Locale.ROOT)
            if ((targetName.isNotEmpty() && kName == targetName) || (targetFlat.isNotEmpty() && kFlat == targetFlat)) {
                counts[v] = (counts[v] ?: 0) + 30
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestMaintenanceWorkOrders(
        query: String,
        flatUnit: String,
        allMaintenance: List<MaintenanceRequestEntity>,
        limit: Int = 6,
        workOrders: List<WorkOrderEntity> = emptyList()
    ): List<String> {
        return suggestWorkOrderNumbers(
            query = query,
            flatUnit = flatUnit,
            workOrders = workOrders,
            allMaintenance = allMaintenance,
            limit = limit
        )
    }

    fun suggestWorkOrderNumbers(
        query: String,
        flatUnit: String,
        workOrders: List<WorkOrderEntity>,
        allMaintenance: List<MaintenanceRequestEntity> = emptyList(),
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetFlat = normalizeSpareUnitCode(flatUnit).uppercase(Locale.ROOT)
        workOrders.forEach { wo ->
            val v = WorkOrderNumberNormalizer.normalize(wo.workOrderNumber)
            if (v.length < 2 || v == "-") return@forEach
            val wFlat = normalizeSpareUnitCode(wo.flatUnitLocation).uppercase(Locale.ROOT)
            val boost = if (targetFlat.isNotEmpty() && wFlat == targetFlat) 110 else 12
            counts[v] = (counts[v] ?: 0) + boost
        }
        allMaintenance.forEach { m ->
            val v = m.workOrderNumber.trim().uppercase(Locale.ROOT)
            if (v.length < 3 || v == "-") return@forEach
            val mFlat = normalizeSpareUnitCode(m.flatDetails).uppercase(Locale.ROOT)
            val boost = if (targetFlat.isNotEmpty() && mFlat == targetFlat) 60 else 2
            counts[v] = (counts[v] ?: 0) + boost
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestSportsNames(
        query: String,
        allBookings: List<SportsBookingEntity>,
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        allBookings.forEach { b ->
            val v = b.name.trim().uppercase(Locale.ROOT)
            if (v.length >= 2 && v != "-") {
                counts[v] = (counts[v] ?: 0) + 3
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestSportsUnits(
        query: String,
        playerName: String,
        allBookings: List<SportsBookingEntity>,
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetName = playerName.trim().uppercase(Locale.ROOT)
        allBookings.forEach { b ->
            val v = normalizeSpareUnitCode(b.unitDetails).uppercase(Locale.ROOT)
            if (v.length < 2 || v == "-") return@forEach
            val boost = if (targetName.isNotEmpty() && b.name.trim().uppercase(Locale.ROOT) == targetName) 120 else 3
            counts[v] = (counts[v] ?: 0) + boost
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestSportsDiscounts(
        query: String,
        allBookings: List<SportsBookingEntity>,
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        listOf("FREE", "PAID").forEach { counts[it] = 5 }
        allBookings.forEach { b ->
            val v = b.discount.trim().uppercase(Locale.ROOT)
            if (v.isNotEmpty() && v != "-") {
                counts[v] = (counts[v] ?: 0) + 3
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestKahramaaUnits(
        query: String,
        kahramaaAccounts: List<KahramaaAccountEntity>,
        kahramaaReadings: List<KahramaaReadingEntity>,
        allKeys: List<KeyRegisterEntity> = emptyList(),
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun addUnit(raw: String, weight: Int) {
            val canonical = SiteUnitCatalog.canonicalUnitKey(raw).uppercase(Locale.ROOT)
            if (canonical.length < 3 || canonical == "-") return
            counts[canonical] = (counts[canonical] ?: 0) + weight
        }
        kahramaaAccounts.forEach { addUnit(it.unitCode, 6) }
        kahramaaReadings.forEach { addUnit(it.unitCode, 8) }
        allKeys.forEach { addUnit(it.flatUnitLocation, 3) }
        SiteUnitCatalog.ACCESSIBILITY_RESIDENTS.forEach { addUnit(it.unitCode, 1) }

        val cleanQuery = query.trim().uppercase(Locale.ROOT)
        if (cleanQuery.startsWith("M-") && cleanQuery.count { it == '-' } == 1) {
            SiteUnitCatalog.ALL_BUILDINGS.forEach { spec ->
                addUnit("M-${spec.buildingCode}-11", 1)
            }
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestKahramaaMeters(
        query: String,
        unitCode: String,
        isElectric: Boolean,
        kahramaaAccounts: List<KahramaaAccountEntity>,
        kahramaaReadings: List<KahramaaReadingEntity>,
        limit: Int = 6
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val targetUnit = SiteUnitCatalog.canonicalUnitKey(unitCode).uppercase(Locale.ROOT)

        fun addSerial(raw: String, weight: Int) {
            val clean = raw.trim().uppercase(Locale.ROOT)
            if (clean.length < 3 || clean == "-") return
            counts[clean] = (counts[clean] ?: 0) + weight
        }

        kahramaaAccounts.forEach { acc ->
            val accUnit = SiteUnitCatalog.canonicalUnitKey(acc.unitCode).uppercase(Locale.ROOT)
            val serial = if (isElectric) acc.electricityMeterNumber else acc.waterMeterNumber
            val boost = if (targetUnit.isNotBlank() && accUnit == targetUnit) 200 else 3
            addSerial(serial, boost)
        }
        kahramaaReadings.forEach { rd ->
            val rdUnit = SiteUnitCatalog.canonicalUnitKey(rd.unitCode).uppercase(Locale.ROOT)
            val serial = if (isElectric) rd.electricMeterNumber else rd.waterMeterNumber
            val boost = if (targetUnit.isNotBlank() && rdUnit == targetUnit) 160 else 2
            addSerial(serial, boost)
        }
        return rankCandidates(query, counts.entries.map { it.key to it.value }, limit)
    }

    fun suggestKahramaaRepresentatives(
        query: String,
        kahramaaReadings: List<KahramaaReadingEntity>,
        allKeys: List<KeyRegisterEntity> = emptyList(),
        operatorLabel: String = "",
        limit: Int = 8
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun addRep(raw: String, weight: Int) {
            val clean = raw.trim()
            if (clean.isEmpty() || clean == "-") return
            val formatted = formatIssuedByWithMrCaps(clean)
            if (formatted == "MR. ") return
            counts[formatted] = (counts[formatted] ?: 0) + weight
        }
        if (operatorLabel.isNotBlank()) {
            addRep(operatorLabel, 25)
        }
        kahramaaReadings.forEach { addRep(it.representativeName, 6) }
        allKeys.forEach { k ->
            addRep(k.issuedBy, 3)
            PHYSICAL_ISSUER_REGEX.find(k.qidOrNote)?.groupValues?.getOrNull(1)?.let { issuer ->
                addRep(issuer, 1)
            }
        }

        val cleanQuery = query.trim().uppercase(Locale.ROOT)
        val strippedQuery = cleanQuery.replace(MR_PREFIX_REGEX, "").trim()
        val effectiveQuery = if (strippedQuery.isNotEmpty()) strippedQuery else cleanQuery

        return counts.entries
            .map { (candidate, freq) ->
                val nameOnly = candidate.removePrefix("MR. ").trim()
                val matchScore = when {
                    effectiveQuery.isEmpty() -> 50
                    candidate == cleanQuery -> -1
                    candidate.startsWith(cleanQuery) || nameOnly.startsWith(effectiveQuery) -> 200
                    nameOnly.split(' ').any { it.startsWith(effectiveQuery) } -> 140
                    candidate.contains(effectiveQuery) -> 80
                    else -> 0
                }
                Triple(candidate, matchScore, freq)
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third }.thenBy { it.first })
            .map { it.first }
            .take(limit)
    }

    private fun rankCandidates(
        query: String,
        candidatesWithScore: List<Pair<String, Int>>,
        limit: Int
    ): List<String> {
        val q = query.trim().uppercase(Locale.ROOT)
        val qDigits = q.filter { it.isLetterOrDigit() }
        val qAltUnit = if (q.startsWith("M-")) "MM-${q.removePrefix("M-")}" else q
        return candidatesWithScore
            .mapNotNull { (candidate, freq) ->
                if (candidate == q) return@mapNotNull null
                val cDigits = candidate.filter { it.isLetterOrDigit() }
                val matchScore = when {
                    q.isEmpty() -> 40
                    candidate.startsWith(q) || candidate.startsWith(qAltUnit) -> 220
                    candidate.split(' ', '-', '/').any { it.startsWith(q) || (qDigits.length >= 2 && it.startsWith(qDigits)) } -> 160
                    candidate.contains(q) || candidate.contains(qAltUnit) -> 110
                    qDigits.length >= 2 && cDigits.contains(qDigits) -> 90
                    else -> 0
                }
                if (matchScore == 0) null else Triple(candidate, matchScore, freq)
            }
            .sortedWith(
                compareByDescending<Triple<String, Int, Int>> { it.second }
                    .thenByDescending { it.third }
                    .thenBy { it.first }
            )
            .map { it.first }
            .take(limit)
    }
}

@Composable
fun OpsSuggestionBar(
    suggestions: List<String>,
    label: String = "Suggestions",
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "suggestion_chip"
) {
    if (suggestions.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = OpsCyan,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelSmall,
                color = OpsSteel
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            suggestions.forEachIndexed { idx, value ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OpsCyanDeep,
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(value) }
                        .testTag("${testTagPrefix}_$idx")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Spacer(Modifier.width(1.dp))
                        Text(
                            text = value,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = OpsTabularFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = OpsWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
