package com.example.ui.screens

import com.example.data.db.KeyStatus
import java.util.Locale

enum class KeySheetMode {
    SUMMARY,
    EDIT
}

enum class KeyQuickPurpose(
    val label: String,
    val purposeValue: String,
    val shortHint: String
) {
    VIEWING("Viewing", "VIEWING", "Client / broker tour"),
    MOVE_IN("Move-In", "MOVE-IN", "Tenant handover"),
    MAINTENANCE("Maintenance", "MAINTENANCE", "Tech / contractor"),
    MOVE_OUT("Move-Out", "MOVE-OUT", "Unit exit & return"),
    INSPECTION("Inspection", "INSPECTION", "Snag / site check"),
    CLEANING("Cleaning", "CLEANING", "Housekeeping"),
    REFURBISHMENT("Refurbishment", "REFURBISHMENT", "Contractor / handover")
}

data class KeyStatusGridOption(
    val status: String,
    val shortTitle: String,
    val roleHint: String,
    val tagSuffix: String
)

data class KeyFieldPolicy(
    val modeBadge: String,
    val modeGuidance: String,
    val showReturnSection: Boolean,
    val requireReturnDetailsToSave: Boolean,
    val highlightQidForPurpose: Boolean,
    val qidNeededTag: String?,
    val issuedToLabel: String,
    val issuedToPlaceholder: String,
    val qidLabel: String,
    val qidPlaceholder: String,
    val keyTypeLabel: String,
    val remarksLabel: String,
    val remarksPlaceholder: String,
    val issuedByLabel: String = "Key Issued By (MR. NAME in CAPS, max 80)",
    val showTCodeField: Boolean = false,
    val requireTCode: Boolean = false
) {
    fun missingRequiredItems(
        flat: String,
        issuedTo: String,
        dateOutValid: Boolean,
        dateIn: String,
        dateInValid: Boolean,
        timeIn: String,
        timeInValid: Boolean,
        returnedBy: String,
        statusKnown: Boolean,
        tCode: String = ""
    ): List<String> {
        val missing = mutableListOf<String>()
        if (flat.trim().isEmpty()) missing.add("Flat / Unit")
        if (issuedTo.trim().isEmpty()) missing.add(issuedToLabel.removeSuffix(" *").substringBefore(" ("))
        if (requireTCode && tCode.trim().isEmpty()) missing.add("T-Code")
        if (!dateOutValid) missing.add("Valid Date Out")
        if (!statusKnown) missing.add("Key Status")
        if (requireReturnDetailsToSave) {
            if (dateIn.trim().isEmpty() || !dateInValid) missing.add("Return Date")
            if (timeIn.trim().isEmpty() || !timeInValid) missing.add("Return Time")
        } else {
            if (dateIn.isNotBlank() && !dateInValid) missing.add("Valid Date In")
            if (timeIn.isNotBlank() && !timeInValid) missing.add("Valid Time In")
        }
        return missing
    }

    fun recommendedItems(
        keyType: String,
        purpose: String,
        qid: String
    ): List<String> {
        val tips = mutableListOf<String>()
        if (purpose.trim().isEmpty()) tips.add("Purpose")
        if (keyType.trim().isEmpty()) tips.add("Key / Card Type")
        if (highlightQidForPurpose && qid.trim().isEmpty()) {
            tips.add(qidNeededTag ?: "QID / Contact")
        }
        return tips
    }
}

object KeyWorkflowRules {

    val STATUS_GRID_OPTIONS: List<KeyStatusGridOption> = listOf(
        KeyStatusGridOption(
            status = KeyStatus.NOT_YET_RETURNED,
            shortTitle = "Not Yet Returned",
            roleHint = "Active / unreturned",
            tagSuffix = "not_yet_returned"
        ),
        KeyStatusGridOption(
            status = KeyStatus.RETURNED,
            shortTitle = "Key Returned",
            roleHint = "Closed & logged",
            tagSuffix = "returned"
        ),
        KeyStatusGridOption(
            status = KeyStatus.ISSUED_TO_TENANT,
            shortTitle = "Move In",
            roleHint = "New tenant",
            tagSuffix = "move_in"
        ),
        KeyStatusGridOption(
            status = KeyStatus.MOVE_OUT,
            shortTitle = "Move Out",
            roleHint = "Tenant leaving",
            tagSuffix = "move_out"
        )
    )

    fun matchingQuickPurpose(purpose: String): KeyQuickPurpose? {
        val clean = purpose.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) return null
        return when {
            clean == "REFURBISHMENT" || clean.contains("REFURB") || clean.contains("RENOVAT") ->
                KeyQuickPurpose.REFURBISHMENT
            clean == "VIEWING" || clean.contains("VIEWING") -> KeyQuickPurpose.VIEWING
            clean == "MOVE-IN" || clean == "MOVE IN" || clean.contains("MOVE-IN") || clean.contains("MOVE IN") ->
                KeyQuickPurpose.MOVE_IN
            clean == "MOVE-OUT" || clean == "MOVE OUT" || clean.contains("MOVE-OUT") || clean.contains("MOVE OUT") ->
                KeyQuickPurpose.MOVE_OUT
            clean == "INSPECTION" || clean.contains("INSPECT") || clean.contains("SNAG") ->
                KeyQuickPurpose.INSPECTION
            clean == "CLEANING" || clean.contains("CLEAN") -> KeyQuickPurpose.CLEANING
            clean == "MAINTENANCE" || clean.contains("MAINT") || clean.contains("PLUMB") ||
                clean.contains("AC ") || clean.contains("ELECTR") -> KeyQuickPurpose.MAINTENANCE
            else -> null
        }
    }

    fun normalizeTCodeInput(raw: String): String {
        val compact = raw.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9-]"), "")
        if (compact.isBlank()) return ""
        return when {
            compact.startsWith("T-") -> compact
            compact.startsWith("T") -> "T-" + compact.removePrefix("T").trimStart('-')
            compact.firstOrNull()?.isDigit() == true -> "T-$compact"
            else -> compact
        }
    }

    fun buildFieldPolicy(
        status: String,
        purpose: String,
        initialStatus: String = status
    ): KeyFieldPolicy {
        val isReturned = status.equals(KeyStatus.RETURNED, ignoreCase = true)
        val isMoveOutStatus = status.equals(KeyStatus.MOVE_OUT, ignoreCase = true)
        val isTenantIssued = status.equals(KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
            status.equals(KeyStatus.MOVE_IN_PENDING_TCODE, ignoreCase = true)
        val isReturnTransition = isReturned && !initialStatus.equals(KeyStatus.RETURNED, ignoreCase = true)

        val quickPurpose = matchingQuickPurpose(purpose)
        val isMoveIn = quickPurpose == KeyQuickPurpose.MOVE_IN || KeyStatus.isMoveInPurpose(purpose)
        val isMoveOut = isMoveOutStatus || quickPurpose == KeyQuickPurpose.MOVE_OUT
        val isViewing = quickPurpose == KeyQuickPurpose.VIEWING
        val isRefurbishment = quickPurpose == KeyQuickPurpose.REFURBISHMENT
        val isMaintenance = quickPurpose == KeyQuickPurpose.MAINTENANCE ||
            quickPurpose == KeyQuickPurpose.INSPECTION ||
            quickPurpose == KeyQuickPurpose.CLEANING

        val showReturnSection = isReturned || isMoveOut

        return when {
            isReturned -> KeyFieldPolicy(
                modeBadge = if (isMoveOut) "MOVE-OUT & KEY RETURN" else "KEY RETURN & SETTLEMENT",
                modeGuidance = "Verify Return Date and Time In below to close this entry.",
                showReturnSection = true,
                requireReturnDetailsToSave = isReturnTransition,
                highlightQidForPurpose = false,
                qidNeededTag = null,
                issuedToLabel = when {
                    isViewing -> "Key Issued To (required, max 80)"
                    isTenantIssued || isMoveIn -> "Tenant Name (required, max 80)"
                    isMoveOut -> "Departing Tenant Name (required, max 80)"
                    isRefurbishment -> "Contractor / Team Name (required)"
                    isMaintenance -> "Technician / Contractor (required)"
                    else -> "Issued To (required, max 80)"
                },
                issuedToPlaceholder = if (isViewing) "STAFF / PERSON TAKING KEY" else "NAME OR T-CODE",
                qidLabel = "QID / ID or Note (max 80)",
                qidPlaceholder = "QID / PHONE / WORK ORDER",
                keyTypeLabel = "Key / Card Count & Type (max 40)",
                remarksLabel = "Return / Handover Remarks (max 240)",
                remarksPlaceholder = "KEYS RETURNED IN GOOD CONDITION",
                showTCodeField = isTenantIssued || isMoveIn || isMoveOut,
                requireTCode = isTenantIssued || isMoveIn || isMoveOut
            )

            isMoveOutStatus || (isMoveOut && !isTenantIssued) -> KeyFieldPolicy(
                modeBadge = "MOVE-OUT • TENANT LEAVING",
                modeGuidance = "Log departing Tenant Name, Tenant T-Code, returned keys collected, and Office Spare update.",
                showReturnSection = true,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = false,
                qidNeededTag = null,
                issuedToLabel = "Departing Tenant Name (required, max 80)",
                issuedToPlaceholder = "TENANT NAME",
                qidLabel = "QID / Phone / Clearance Ref (max 80)",
                qidPlaceholder = "QID / PHONE / CLEARANCE REF",
                keyTypeLabel = "Keys / Cards Collected (max 40)",
                remarksLabel = "Move-Out Remarks (max 240)",
                remarksPlaceholder = "TENANT LEFT • MOVE-OUT KEYS COLLECTED",
                showTCodeField = true,
                requireTCode = true
            )

            isTenantIssued || isMoveIn -> KeyFieldPolicy(
                modeBadge = "MOVE-IN • NEW TENANT HANDOVER",
                modeGuidance = "Capture New Tenant Name, Tenant T-Code, key count, and Office Spare deduction.",
                showReturnSection = showReturnSection,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = true,
                qidNeededTag = "QID / Contract Note",
                issuedToLabel = "New Tenant Name (required, max 80)",
                issuedToPlaceholder = "TENANT FULL NAME",
                qidLabel = "QID / Phone / Contract Note (recommended)",
                qidPlaceholder = "QID / PHONE / CONTRACT NOTE",
                keyTypeLabel = "Keys & Cards Handed Over (max 40)",
                remarksLabel = "Move-In Handover Remarks (max 240)",
                remarksPlaceholder = "MOVE-IN • ISSUED TO NEW TENANT",
                showTCodeField = true,
                requireTCode = true
            )

            isViewing -> KeyFieldPolicy(
                modeBadge = "APARTMENT VIEWING CHECKOUT",
                modeGuidance = "Record Key Issued By and Key Issued To when releasing a viewing key.",
                showReturnSection = showReturnSection,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = false,
                qidNeededTag = null,
                issuedToLabel = "Key Issued To (required, max 80)",
                issuedToPlaceholder = "STAFF / PERSON TAKING KEY",
                qidLabel = "ID / Phone / Note (optional, max 80)",
                qidPlaceholder = "OPTIONAL NOTE",
                keyTypeLabel = "Key / Access Card Type (max 40)",
                remarksLabel = "Viewing Remarks (max 240)",
                remarksPlaceholder = "ESCORTED / EXPECTED RETURN SAME DAY"
            )

            isRefurbishment -> KeyFieldPolicy(
                modeBadge = "REFURBISHMENT ACCESS CHECKOUT",
                modeGuidance = "Log Refurbishment contractor/team, Work Order or QID/company ID, and expected return.",
                showReturnSection = showReturnSection,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = true,
                qidNeededTag = "Work Order / Contractor ID",
                issuedToLabel = "Contractor / Team Name (required, max 80)",
                issuedToPlaceholder = "CONTRACTOR OR TECH NAME",
                qidLabel = "Work Order / QID / Company (recommended)",
                qidPlaceholder = "WO# / CONTRACTOR / QID",
                keyTypeLabel = "Key / Card Type (max 40)",
                remarksLabel = "Refurbishment Remarks (max 240)",
                remarksPlaceholder = "REFURBISHMENT WORK IN PROGRESS"
            )

            isMaintenance -> KeyFieldPolicy(
                modeBadge = "${quickPurpose?.label?.uppercase(Locale.ROOT) ?: "WORK"} ACCESS CHECKOUT",
                modeGuidance = "Log Technician/Contractor, Work Order or Company ID, and expected return.",
                showReturnSection = showReturnSection,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = true,
                qidNeededTag = "Work Order / ID",
                issuedToLabel = "Technician / Contractor (required, max 80)",
                issuedToPlaceholder = "TECHNICIAN OR TEAM NAME",
                qidLabel = "Work Order / Company / QID (recommended)",
                qidPlaceholder = "WO# / TEAM / QID",
                keyTypeLabel = "Key / Card Type (max 40)",
                remarksLabel = "Work / Access Remarks (max 240)",
                remarksPlaceholder = "WITH WASEEF CARE TEAM"
            )

            else -> KeyFieldPolicy(
                modeBadge = "NOT YET RETURNED • CHECKOUT",
                modeGuidance = "Fill Flat/Unit, Key Type, Purpose, Recipient, and Checkout Date/Time.",
                showReturnSection = showReturnSection,
                requireReturnDetailsToSave = false,
                highlightQidForPurpose = false,
                qidNeededTag = null,
                issuedToLabel = "Issued To (required, max 80)",
                issuedToPlaceholder = "RECIPIENT NAME OR T-CODE",
                qidLabel = "QID / ID or Note (max 80)",
                qidPlaceholder = "QID / PHONE / NOTE",
                keyTypeLabel = "Key / Card Type (max 40)",
                remarksLabel = "Remarks (max 240)",
                remarksPlaceholder = "OPTIONAL NOTE"
            )
        }
    }
}
