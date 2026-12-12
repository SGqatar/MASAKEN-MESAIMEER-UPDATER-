package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class NormalizedDateResult(
    val value: String,
    val isIso: Boolean,
    val needsReview: Boolean
)

data class WeekPeriod(
    val weekNumber: Int,
    val startIso: String,
    val endIso: String,
    val startLabel: String,
    val endLabel: String,
    val chipLabel: String
)

/**
 * Single source of truth for all dates and times in Masaken Mesaimeer (Asia/Qatar, UTC+3).
 * API-24 safe (uses Calendar + SimpleDateFormat pinned to Asia/Qatar & Locale.US).
 *
 * Storage rule: ISO `yyyy-MM-dd` and 24h `HH:mm`.
 * Display rule: `dd/MM/yyyy` (with unparseable/ambiguous values preserved and flagged).
 */
object OpsDateTime {
    val QATAR_TZ: TimeZone = TimeZone.getTimeZone("Asia/Qatar")
    private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val NUMERIC_DATE_REGEX = Regex("""^(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})$""")
    private val HHMM_REGEX = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""")
    private val VALID_TIME_REGEX = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
    private val LEGACY_NAMED_PATTERNS = listOf("dd-MMM-yyyy", "d-MMM-yyyy", "dd MMM yyyy", "d MMM yyyy")
    private val TIME_12H_PATTERNS = listOf("h:mm a", "hh:mm a", "h:mma", "hh:mma")

    private val threadLocalFormatters = object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
        override fun initialValue(): MutableMap<String, SimpleDateFormat> = HashMap(12)
    }

    @Volatile
    var clockMillisProvider: () -> Long = { System.currentTimeMillis() }

    fun nowMillis(): Long = clockMillisProvider()

    private fun qatarCal(millis: Long = nowMillis()): Calendar =
        Calendar.getInstance(QATAR_TZ, Locale.US).apply {
            timeInMillis = millis
        }

    private fun formatter(pattern: String): SimpleDateFormat {
        val cache = threadLocalFormatters.get()!!
        return cache.getOrPut(pattern) {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = QATAR_TZ
                isLenient = false
            }
        }
    }

    fun todayIso(millis: Long = nowMillis()): String =
        formatter("yyyy-MM-dd").format(Date(millis))

    fun todayDisplay(millis: Long = nowMillis()): String =
        formatter("dd/MM/yyyy").format(Date(millis))

    fun yesterdayIso(millis: Long = nowMillis()): String =
        qatarCal(millis).apply { add(Calendar.DAY_OF_YEAR, -1) }.let {
            formatter("yyyy-MM-dd").format(it.time)
        }

    fun yesterdayDisplay(millis: Long = nowMillis()): String =
        qatarCal(millis).apply { add(Calendar.DAY_OF_YEAR, -1) }.let {
            formatter("dd/MM/yyyy").format(it.time)
        }

    fun nowHHmm(millis: Long = nowMillis()): String =
        formatter("HH:mm").format(Date(millis))

    fun nowTimeAmPm(millis: Long = nowMillis()): String =
        formatter("hh:mm a").format(Date(millis))

    fun currentYear(millis: Long = nowMillis()): Int =
        qatarCal(millis).get(Calendar.YEAR)

    fun currentMonthKey(millis: Long = nowMillis()): String =
        formatter("yyyy-MM").format(Date(millis))

    fun currentMonthLabel(millis: Long = nowMillis()): String =
        formatter("MMMM yyyy").format(Date(millis))

    fun currentMonthShortLabel(millis: Long = nowMillis()): String =
        formatter("MMM yyyy").format(Date(millis))

    fun lastTwelveMonths(millis: Long = nowMillis()): List<Pair<String, String>> {
        val base = qatarCal(millis).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val keyFmt = formatter("yyyy-MM")
        val labelFmt = formatter("MMMM yyyy")
        return (0 until 12).map { offset ->
            val cal = (base.clone() as Calendar).apply {
                add(Calendar.MONTH, -offset)
            }
            val d = cal.time
            keyFmt.format(d) to labelFmt.format(d)
        }
    }

    fun formatMonthSummaryLabel(monthKey: String): String {
        val clean = monthKey.trim()
        return try {
            val d = formatter("yyyy-MM").parse(clean) ?: return "$clean SUM"
            "${formatter("MMM yyyy").format(d)} SUM"
        } catch (_: Exception) {
            "$clean SUM"
        }
    }

    fun currentReportingWeek(millis: Long = nowMillis()): WeekPeriod {
        // Weekly report runs every Saturday covering the 7-day window ending Friday (Sat..Fri)
        val cal = qatarCal(millis).apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            firstDayOfWeek = Calendar.SATURDAY
            minimalDaysInFirstWeek = 4
        }
        // If today is Saturday, default to the just-completed 7-day Sat..Fri reporting week;
        // otherwise default to the active Sat..Fri week ending next Friday (or today's week).
        val endCal = (cal.clone() as Calendar).apply {
            if (get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY) {
                add(Calendar.DAY_OF_YEAR, -1) // yesterday (Friday)
            } else {
                while (get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        }
        return weekPeriodEndingAt(endCal)
    }

    fun recentWeekRanges(count: Int = 6, millis: Long = nowMillis()): List<WeekPeriod> {
        val current = currentReportingWeek(millis)
        val endBase = qatarCal(millis).apply {
            val parsedEnd = parseIsoToDate(current.endIso)
            if (parsedEnd != null) {
                time = parsedEnd
            }
            set(Calendar.HOUR_OF_DAY, 12)
            firstDayOfWeek = Calendar.SATURDAY
            minimalDaysInFirstWeek = 4
        }
        return (0 until count).map { idx ->
            val cal = (endBase.clone() as Calendar).apply {
                add(Calendar.WEEK_OF_YEAR, -idx)
            }
            weekPeriodEndingAt(cal)
        }
    }

    private fun weekPeriodEndingAt(endCal: Calendar): WeekPeriod {
        val startCal = (endCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -6)
        }
        val isoFmt = formatter("yyyy-MM-dd")
        val shortFmt = formatter("dd MMM")
        val weekNum = endCal.get(Calendar.WEEK_OF_YEAR)
        val startLabel = shortFmt.format(startCal.time)
        val endLabel = shortFmt.format(endCal.time)
        return WeekPeriod(
            weekNumber = weekNum,
            startIso = isoFmt.format(startCal.time),
            endIso = isoFmt.format(endCal.time),
            startLabel = startLabel,
            endLabel = endLabel,
            chipLabel = "Week $weekNum ($startLabel – $endLabel)"
        )
    }

    fun parseIsoToDate(iso: String): Date? {
        val trimmed = iso.trim()
        if (!ISO_DATE_REGEX.matches(trimmed)) return null
        return try {
            formatter("yyyy-MM-dd").parse(trimmed)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Migrates/normalizes a stored date value cleanly:
     * - Blank remains blank (`needsReview = false`).
     * - Valid ISO `yyyy-MM-dd` stays ISO (`needsReview = false`).
     * - Unambiguous `dd-MMM-yyyy` (e.g. 26-Nov-2026) -> ISO (`needsReview = false`).
     * - Slash/hyphen numeric `a/b/yyyy`:
     *   - If a > 12 -> dd/MM/yyyy -> ISO (`needsReview = false`).
     *   - If b > 12 -> MM/dd/yyyy -> ISO (`needsReview = false`).
     *   - If a == b -> ISO (`needsReview = false`).
     *   - If 1..12 != 1..12 (e.g. 11/05/2026) -> AMBIGUOUS: preserve raw text, `needsReview = true`.
     * - Anything else unparseable -> preserve raw text, `needsReview = true`.
     */
    fun normalizeLegacyDate(raw: String): NormalizedDateResult {
        val clean = raw.trim()
        if (clean.isEmpty()) {
            return NormalizedDateResult(value = "", isIso = false, needsReview = false)
        }

        // 1. ISO yyyy-MM-dd
        parseIsoToDate(clean)?.let {
            return NormalizedDateResult(value = clean, isIso = true, needsReview = false)
        }

        // 2. Named month dd-MMM-yyyy or dd MMM yyyy
        for (pattern in LEGACY_NAMED_PATTERNS) {
            try {
                val d = formatter(pattern).parse(clean)
                if (d != null) {
                    return NormalizedDateResult(
                        value = formatter("yyyy-MM-dd").format(d),
                        isIso = true,
                        needsReview = false
                    )
                }
            } catch (_: Exception) {
            }
        }

        // 3. Numeric a/b/yyyy or a-b-yyyy
        val numericMatch = NUMERIC_DATE_REGEX.matchEntire(clean)
        if (numericMatch != null) {
            val a = numericMatch.groupValues[1].toIntOrNull()
            val b = numericMatch.groupValues[2].toIntOrNull()
            val rawY = numericMatch.groupValues[3]
            val y = if (rawY.length == 2) 2000 + (rawY.toIntOrNull() ?: -1) else rawY.toIntOrNull() ?: -1
            if (a != null && b != null && y in 1900..2100) {
                return when {
                    a > 12 && b in 1..12 -> buildValidatedIso(day = a, month = b, year = y, rawFallback = clean)
                    b > 12 && a in 1..12 -> buildValidatedIso(day = b, month = a, year = y, rawFallback = clean)
                    a in 1..12 && b in 1..12 && a == b -> buildValidatedIso(day = a, month = b, year = y, rawFallback = clean)
                    else -> NormalizedDateResult(value = clean, isIso = false, needsReview = true)
                }
            }
        }

        return NormalizedDateResult(value = clean, isIso = false, needsReview = true)
    }

    private fun buildValidatedIso(day: Int, month: Int, year: Int, rawFallback: String): NormalizedDateResult {
        val candidate = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        return if (parseIsoToDate(candidate) != null) {
            NormalizedDateResult(value = candidate, isIso = true, needsReview = false)
        } else {
            NormalizedDateResult(value = rawFallback, isIso = false, needsReview = true)
        }
    }

    /**
     * Parses user-entered form dates where `dd/MM/yyyy` (Qatar standard) or ISO `yyyy-MM-dd` is expected.
     */
    fun parseFormDateToIso(raw: String): NormalizedDateResult {
        val clean = raw.trim()
        if (clean.isEmpty()) return NormalizedDateResult("", isIso = false, needsReview = false)
        parseIsoToDate(clean)?.let {
            return NormalizedDateResult(clean, isIso = true, needsReview = false)
        }
        val match = NUMERIC_DATE_REGEX.matchEntire(clean)
        if (match != null) {
            val d = match.groupValues[1].toIntOrNull()
            val m = match.groupValues[2].toIntOrNull()
            val rawY = match.groupValues[3]
            val y = if (rawY.length == 2) 2000 + (rawY.toIntOrNull() ?: -1) else rawY.toIntOrNull() ?: -1
            if (d != null && m != null && m in 1..12 && d in 1..31 && y in 1900..2100) {
                return buildValidatedIso(day = d, month = m, year = y, rawFallback = clean)
            }
        }
        return normalizeLegacyDate(clean)
    }

    /**
     * Normalizes single timestamps to 24-hour `HH:mm`. Leaves slot ranges (e.g. `18:00 - 19:00`) intact.
     */
    fun normalizeTime24h(raw: String): String {
        val clean = raw.trim().replace(Regex("""\s+"""), " ")
        if (clean.isEmpty()) return ""
        val hhmm = HHMM_REGEX.matchEntire(clean)
        if (hhmm != null) {
            val h = hhmm.groupValues[1].toIntOrNull() ?: return clean
            val m = hhmm.groupValues[2].toIntOrNull() ?: return clean
            if (h in 0..23 && m in 0..59) {
                return String.format(Locale.US, "%02d:%02d", h, m)
            }
        }
        for (pattern in TIME_12H_PATTERNS) {
            try {
                val parsed = formatter(pattern).parse(clean.uppercase(Locale.US))
                if (parsed != null) return formatter("HH:mm").format(parsed)
            } catch (_: Exception) {
            }
        }
        return clean
    }

    fun isValidTime24h(raw: String): Boolean {
        val norm = normalizeTime24h(raw)
        return VALID_TIME_REGEX.matches(norm)
    }

    private val ANY_TIME_TOKEN_REGEX = Regex("""\b(\d{1,2}):(\d{2})(?::\d{2})?(?:\s*(AM|PM))?\b""", RegexOption.IGNORE_CASE)
    private val TIME_RANGE_DASH_REGEX = Regex("""(\d{2}:\d{2}\s*(?:AM|PM))\s*[-–]\s*(\d{2}:\d{2}\s*(?:AM|PM))""", RegexOption.IGNORE_CASE)

    /**
     * Formats single timestamps (e.g. `14:35` -> `02:35 PM`) and time ranges
     * (e.g. `18:00-19:00` -> `06:00 PM - 07:00 PM`) with AM/PM while preserving non-time text.
     */
    fun formatTimeAmPm(raw: String): String {
        val clean = raw.trim().replace(Regex("""\s+"""), " ")
        if (clean.isEmpty()) return ""
        val replaced = ANY_TIME_TOKEN_REGEX.replace(clean) { match ->
            val h = match.groupValues[1].toIntOrNull() ?: return@replace match.value
            val m = match.groupValues[2].toIntOrNull() ?: return@replace match.value
            val meridiem = match.groupValues[3].uppercase(Locale.US)
            if (m !in 0..59) return@replace match.value
            if (meridiem.isNotEmpty()) {
                if (h !in 1..12) return@replace match.value
                String.format(Locale.US, "%02d:%02d %s", h, m, meridiem)
            } else {
                if (h !in 0..23) return@replace match.value
                val isPm = h >= 12
                val h12 = when {
                    h == 0 -> 12
                    h > 12 -> h - 12
                    else -> h
                }
                val ap = if (isPm) "PM" else "AM"
                String.format(Locale.US, "%02d:%02d %s", h12, m, ap)
            }
        }
        return TIME_RANGE_DASH_REGEX.replace(replaced) { m ->
            "${m.groupValues[1].uppercase(Locale.US)} - ${m.groupValues[2].uppercase(Locale.US)}"
        }
    }

    /**
     * Converts stored ISO `yyyy-MM-dd` dates to `dd/MM/yyyy` for display.
     * Unparseable/flagged legacy strings are returned verbatim.
     */
    fun formatForDisplay(stored: String): String {
        val clean = stored.trim()
        if (clean.isEmpty()) return ""
        parseIsoToDate(clean)?.let { date ->
            return formatter("dd/MM/yyyy").format(date)
        }
        val normalized = normalizeLegacyDate(clean)
        if (normalized.isIso) {
            parseIsoToDate(normalized.value)?.let { date ->
                return formatter("dd/MM/yyyy").format(date)
            }
        }
        return clean
    }

    /**
     * Formats an ISO or form date into the official Kahramaa assignment form style,
     * e.g. `3rd-DECEMBER-2026`.
     */
    fun formatKahramaaOrdinalDate(storedOrFormDate: String): String {
        val clean = storedOrFormDate.trim()
        if (clean.isEmpty()) return todayKahramaaOrdinalDate()
        val parsed = parseFormDateToIso(clean)
        val iso = if (parsed.isIso) parsed.value else return clean.uppercase(Locale.US)
        val date = parseIsoToDate(iso) ?: return clean.uppercase(Locale.US)
        val cal = qatarCal(date.time)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val suffix = if (day in 11..13) {
            "th"
        } else {
            when (day % 10) {
                1 -> "st"
                2 -> "nd"
                3 -> "rd"
                else -> "th"
            }
        }
        val monthUpper = formatter("MMMM").format(date).uppercase(Locale.US)
        val year = cal.get(Calendar.YEAR)
        return "${day}${suffix}-${monthUpper}-${year}"
    }

    fun todayKahramaaOrdinalDate(millis: Long = nowMillis()): String =
        formatKahramaaOrdinalDate(todayIso(millis))

    fun formatMillisDisplay(millis: Long): String {
        if (millis <= 0L) return "-"
        return formatter("dd/MM/yyyy hh:mm a").format(Date(millis))
    }

    fun monthKeyOf(rawDate: String): String? {
        val clean = rawDate.trim()
        if (clean.isEmpty()) return null
        if (parseIsoToDate(clean) != null) return clean.take(7)
        val norm = normalizeLegacyDate(clean)
        return if (norm.isIso) norm.value.take(7) else null
    }

    fun yearOf(rawDate: String): Int? = monthKeyOf(rawDate)?.take(4)?.toIntOrNull()

    fun matchesDate(rawDate: String, targetIso: String): Boolean {
        val clean = rawDate.trim()
        if (clean == targetIso) return true
        val norm = normalizeLegacyDate(clean)
        return norm.isIso && norm.value == targetIso
    }

    fun isDateInIsoRange(rawDate: String, startIso: String, endIso: String): Boolean {
        val clean = rawDate.trim()
        if (clean.isEmpty()) return false
        val iso = parseIsoToDate(clean)?.let { clean } ?: run {
            val norm = parseFormDateToIso(clean)
            if (norm.isIso) norm.value else return false
        }
        return iso in startIso..endIso
    }

    fun matchesMonthKey(rawDate: String, targetMonthKey: String): Boolean {
        val cleanTarget = targetMonthKey.trim()
        if (cleanTarget.isEmpty()) return false
        return monthKeyOf(rawDate) == cleanTarget
    }

    fun nextDailyAt(hour: Int, minute: Int, fromMillis: Long = nowMillis()): Long =
        qatarCal(fromMillis).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= fromMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }.timeInMillis

    fun nextDayAt(hour: Int, minute: Int, fromMillis: Long = nowMillis()): Long =
        qatarCal(fromMillis).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    fun nextWeeklySaturday(hour: Int, minute: Int, fromMillis: Long = nowMillis()): Long =
        qatarCal(fromMillis).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            while (get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY || timeInMillis <= fromMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }.timeInMillis

    fun nextFirstOfMonth(hour: Int, minute: Int, fromMillis: Long = nowMillis()): Long =
        qatarCal(fromMillis).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= fromMillis) {
                add(Calendar.MONTH, 1)
                set(Calendar.DAY_OF_MONTH, 1)
            }
        }.timeInMillis
}
