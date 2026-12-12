package com.example.data

import com.example.data.db.normalizeSpareUnitCode
import java.util.Locale

data class BuildingUnitTypeSpec(
    val buildingCode: String,
    val zone: String,
    val bedroomCount: Int
) {
    val label: String get() = "$bedroomCount-Bedroom"
    val shortBadge: String get() = "${bedroomCount}BR"
}

data class AccessibilityResidentRecord(
    val srNo: Int,
    val unitCode: String,
    val tenantName: String,
    val personWithDisabilityCount: Int,
    val contactNumber: String,
    val email: String,
    val note: String = ""
)

/**
 * Verified Masaken Mesaimeer (MM) site building layout (31 buildings: 14 x 2-Bedroom, 17 x 3-Bedroom)
 * and MM-Site Accessibility / Person with a Disability resident directory (9 units).
 */
object SiteUnitCatalog {
    private val BUILDING_CODE_REGEX = Regex("""\b(?:MM-|M-)?([A-F])(\d{1,2})(?:-\d{1,3})?\b""", RegexOption.IGNORE_CASE)
    private val UNIT_CODE_REGEX = Regex("""\b(?:MM-|M-)?([A-F])(\d{1,2})-(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    val TWO_BEDROOM_BUILDINGS: Set<String> = linkedSetOf(
        "A01", "A03", "A05",
        "B07", "B09",
        "C11", "C13", "C15",
        "D18", "D20",
        "E24", "E26",
        "F29", "F31"
    )

    val THREE_BEDROOM_BUILDINGS: Set<String> = linkedSetOf(
        "A02", "A04", "A06",
        "B08", "B10",
        "C12", "C14", "C16",
        "D17", "D19", "D21",
        "E22", "E23", "E25",
        "F27", "F28", "F30"
    )

    val ALL_BUILDINGS: List<BuildingUnitTypeSpec> = buildList {
        (TWO_BEDROOM_BUILDINGS + THREE_BEDROOM_BUILDINGS)
            .sortedBy { it }
            .forEach { code ->
                val bedrooms = if (code in TWO_BEDROOM_BUILDINGS) 2 else 3
                add(
                    BuildingUnitTypeSpec(
                        buildingCode = code,
                        zone = code.take(1),
                        bedroomCount = bedrooms
                    )
                )
            }
    }

    val BUILDINGS_BY_CODE: Map<String, BuildingUnitTypeSpec> = ALL_BUILDINGS.associateBy { it.buildingCode }

    val ACCESSIBILITY_RESIDENTS: List<AccessibilityResidentRecord> = listOf(
        AccessibilityResidentRecord(
            srNo = 1,
            unitCode = "M-A01-17",
            tenantName = "Mohammad Hassan M D Al Shanawani",
            personWithDisabilityCount = 1,
            contactNumber = "55203807",
            email = "mohd.shanawani@qnb.com.qa"
        ),
        AccessibilityResidentRecord(
            srNo = 2,
            unitCode = "M-B09-14",
            tenantName = "Mohamed Hussien",
            personWithDisabilityCount = 1,
            contactNumber = "55611509",
            email = "mkarmi@qfa.qa"
        ),
        AccessibilityResidentRecord(
            srNo = 3,
            unitCode = "M-C11-14",
            tenantName = "Jeeboy Parakadavil Mani",
            personWithDisabilityCount = 1,
            contactNumber = "55226947",
            email = "jeeboy.mani@itc-qatar.com"
        ),
        AccessibilityResidentRecord(
            srNo = 4,
            unitCode = "M-C13-24",
            tenantName = "Mohaiya Deen",
            personWithDisabilityCount = 1,
            contactNumber = "55824026",
            email = "mohimuhazzam@gmail.com"
        ),
        AccessibilityResidentRecord(
            srNo = 5,
            unitCode = "M-C14-48",
            tenantName = "Faud Redwan Abdullahi",
            personWithDisabilityCount = 1,
            contactNumber = "55023286",
            email = "fuadredwan@gmail.com"
        ),
        AccessibilityResidentRecord(
            srNo = 6,
            unitCode = "M-B08-17",
            tenantName = "Md Mushfiqul Alam",
            personWithDisabilityCount = 1,
            contactNumber = "33523554",
            email = "mmalam@qatarairways.com.qa",
            note = "Updated from M-D18-35 on MM-Site sheet"
        ),
        AccessibilityResidentRecord(
            srNo = 7,
            unitCode = "M-E23-13",
            tenantName = "Abdelfttah Ibrahim",
            personWithDisabilityCount = 1,
            contactNumber = "70760611",
            email = "Abdelfttahebraheem@yahoo.com"
        ),
        AccessibilityResidentRecord(
            srNo = 8,
            unitCode = "M-F27-24",
            tenantName = "Ahmed A M Abu Ghazza",
            personWithDisabilityCount = 1,
            contactNumber = "70777618",
            email = "voltahmed1@icloud.com"
        ),
        AccessibilityResidentRecord(
            srNo = 9,
            unitCode = "M-F27-42",
            tenantName = "Mostafa Aly",
            personWithDisabilityCount = 1,
            contactNumber = "70703878",
            email = "mostafa_elshazly55@yahoo.com"
        )
    )

    val ACCESSIBILITY_BY_UNIT: Map<String, AccessibilityResidentRecord> =
        ACCESSIBILITY_RESIDENTS.associateBy { canonicalUnitKey(it.unitCode) }

    fun extractBuildingCode(raw: String): String? {
        val clean = normalizeSpareUnitCode(raw)
        if (clean.isBlank()) return null
        val match = BUILDING_CODE_REGEX.find(clean) ?: return null
        val zone = match.groupValues[1].uppercase(Locale.US)
        val numInt = match.groupValues[2].toIntOrNull() ?: return null
        val code = "$zone${numInt.toString().padStart(2, '0')}"
        return if (code in BUILDINGS_BY_CODE) code else null
    }

    fun canonicalUnitKey(raw: String): String {
        val clean = normalizeSpareUnitCode(raw)
        if (clean.isBlank()) return ""
        val match = UNIT_CODE_REGEX.find(clean) ?: return clean
        val zone = match.groupValues[1].uppercase(Locale.US)
        val bldgNum = match.groupValues[2].toIntOrNull()?.toString()?.padStart(2, '0') ?: match.groupValues[2]
        val unitNum = match.groupValues[3]
        return "M-$zone$bldgNum-$unitNum"
    }

    fun buildingSpecForUnit(rawUnitOrBuilding: String): BuildingUnitTypeSpec? =
        extractBuildingCode(rawUnitOrBuilding)?.let { BUILDINGS_BY_CODE[it] }

    fun bedroomCountForUnit(rawUnitOrBuilding: String): Int? =
        buildingSpecForUnit(rawUnitOrBuilding)?.bedroomCount

    fun shortBedroomBadge(rawUnitOrBuilding: String): String? =
        buildingSpecForUnit(rawUnitOrBuilding)?.shortBadge

    fun accessibilityForUnit(rawUnit: String): AccessibilityResidentRecord? {
        val key = canonicalUnitKey(rawUnit)
        return if (key.isBlank()) null else ACCESSIBILITY_BY_UNIT[key]
    }

    fun parseKahramaaUnitParts(rawUnit: String): KahramaaUnitParts {
        val clean = normalizeSpareUnitCode(rawUnit)
        if (clean.isBlank()) {
            return KahramaaUnitParts(
                clusterArea = "",
                buildingNo = "",
                apartmentNo = "",
                canonicalUnitKey = "",
                page2UnitLabel = ""
            )
        }
        val match = UNIT_CODE_REGEX.find(clean)
        if (match != null) {
            val zone = match.groupValues[1].uppercase(Locale.US)
            val bldgNum = match.groupValues[2].toIntOrNull()?.toString()?.padStart(2, '0') ?: match.groupValues[2]
            val unitNum = match.groupValues[3]
            val building = "M-$zone$bldgNum"
            return KahramaaUnitParts(
                clusterArea = zone,
                buildingNo = building,
                apartmentNo = unitNum,
                canonicalUnitKey = "$building-$unitNum",
                page2UnitLabel = "MM-$zone$bldgNum-$unitNum"
            )
        }
        val withoutPrefix = clean.removePrefix("MM-").removePrefix("M-")
        val segments = withoutPrefix.split('-').filter { it.isNotBlank() }
        val cluster = withoutPrefix.firstOrNull { it in 'A'..'Z' }?.toString().orEmpty()
        val building = segments.firstOrNull()?.let { "M-$it" } ?: clean
        val apt = if (segments.size >= 2) segments.last() else ""
        val canonical = canonicalUnitKey(clean)
        val page2Label = when {
            clean.startsWith("MM-") -> clean
            canonical.startsWith("M-") -> "MM-${canonical.removePrefix("M-")}"
            else -> clean
        }
        return KahramaaUnitParts(
            clusterArea = cluster,
            buildingNo = building,
            apartmentNo = apt,
            canonicalUnitKey = canonical,
            page2UnitLabel = page2Label
        )
    }
}

data class KahramaaUnitParts(
    val clusterArea: String,
    val buildingNo: String,
    val apartmentNo: String,
    val canonicalUnitKey: String,
    val page2UnitLabel: String
)

