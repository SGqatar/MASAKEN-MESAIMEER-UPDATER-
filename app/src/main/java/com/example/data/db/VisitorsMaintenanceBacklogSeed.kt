package com.example.data.db

import java.util.Locale

/**
 * Exact backlog extracted from:
 * "PM VISITORS LOG JANUARY TO DECEMBER 2026_UPDATED UPTO 26TH.pdf"
 * - PM OFFICE VISITORS 2026: 365 daily rows (Jan-Dec 2026)
 * - MASAKEN MESAIMEER MAINTENANCE REQUESTS LOG:
 *     - 2025: SN 1..54 (stored with sn = 1..54)
 *     - 2026: 107 data rows across PDF SN 1..112 (stored with sn = 1000 + pdfSn so ORDER BY sn DESC puts newest 2026 first)
 */
object VisitorsMaintenanceBacklogSeed {

    private data class DaySpec(
        val day: Int,
        val visitors: Int,
        val viewings: Int,
        val flats: String = "-"
    )

    private val monthAbbr = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    private fun buildMonthDays(month: Int, daysInMonth: Int, nonZero: List<DaySpec>): List<VisitorDayEntity> {
        val byDay = nonZero.associateBy { it.day }
        val abbr = monthAbbr[month - 1]
        val monthKey = String.format(Locale.US, "2026-%02d", month)
        return (1..daysInMonth).map { day ->
            val spec = byDay[day]
            VisitorDayEntity(
                dateIso = String.format(Locale.US, "2026-%02d-%02d", month, day),
                displayDate = String.format(Locale.US, "%02d-%s-2026", day, abbr),
                monthKey = monthKey,
                visitorCount = spec?.visitors ?: 0,
                viewingCount = spec?.viewings ?: 0,
                flatDetails = spec?.flats?.ifBlank { "-" } ?: "-",
                notes = ""
            )
        }
    }

    fun buildVisitorDays2026Backlog(): List<VisitorDayEntity> {
        val jan = buildMonthDays(
            month = 1,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(1, 9, 0),
                DaySpec(3, 5, 0),
                DaySpec(4, 3, 0),
                DaySpec(5, 6, 0),
                DaySpec(6, 6, 0),
                DaySpec(7, 6, 0),
                DaySpec(8, 5, 0),
                DaySpec(10, 4, 0),
                DaySpec(11, 4, 0),
                DaySpec(12, 7, 2, "M-E23-26, M-D19-38"),
                DaySpec(13, 8, 0),
                DaySpec(14, 4, 1, "M-E23-26"),
                DaySpec(15, 3, 0),
                DaySpec(17, 1, 1, "M-E24-33"),
                DaySpec(18, 4, 0),
                DaySpec(19, 6, 2, "M-E23-26, M-D21-17"),
                DaySpec(20, 3, 0),
                DaySpec(21, 10, 0),
                DaySpec(22, 4, 0),
                DaySpec(24, 6, 0),
                DaySpec(25, 8, 0),
                DaySpec(26, 7, 0),
                DaySpec(27, 6, 1, "M-E24-33"),
                DaySpec(28, 7, 0),
                DaySpec(29, 9, 0),
                DaySpec(31, 8, 0)
            )
        )

        val feb = buildMonthDays(
            month = 2,
            daysInMonth = 28,
            nonZero = listOf(
                DaySpec(1, 2, 0),
                DaySpec(2, 7, 0),
                DaySpec(3, 8, 3, "M-E23-26, M-A04-27, M-F29-44"),
                DaySpec(4, 7, 1, "M-A01-12"),
                DaySpec(5, 5, 0),
                DaySpec(7, 5, 0),
                DaySpec(8, 5, 1, "M-C14-42"),
                DaySpec(9, 12, 0),
                DaySpec(11, 5, 2, "M-E23-26, M-E23-26"),
                DaySpec(12, 3, 1, "M-C14-42"),
                DaySpec(14, 5, 0),
                DaySpec(15, 5, 0),
                DaySpec(16, 5, 0),
                DaySpec(17, 2, 0),
                DaySpec(18, 6, 0),
                DaySpec(19, 2, 0),
                DaySpec(21, 4, 1, "M-A04-27"),
                DaySpec(22, 2, 1, "M-A01-12"),
                DaySpec(23, 8, 0),
                DaySpec(24, 4, 0),
                DaySpec(25, 6, 0),
                DaySpec(26, 3, 0),
                DaySpec(28, 3, 0)
            )
        )

        val mar = buildMonthDays(
            month = 3,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(1, 3, 0),
                DaySpec(2, 4, 0),
                DaySpec(3, 4, 0),
                DaySpec(4, 3, 0),
                DaySpec(5, 2, 0),
                DaySpec(7, 2, 0),
                DaySpec(8, 5, 0),
                DaySpec(10, 3, 1, "M-E24-15"),
                DaySpec(11, 1, 0),
                DaySpec(12, 2, 1, "M-D19-38"),
                DaySpec(13, 4, 0),
                DaySpec(14, 1, 0),
                DaySpec(15, 3, 1, "M-D19-38"),
                DaySpec(16, 1, 0),
                DaySpec(17, 5, 1, "M-D19-38"),
                DaySpec(24, 3, 0),
                DaySpec(25, 8, 1, "M-D19-38"),
                DaySpec(26, 6, 0),
                DaySpec(28, 3, 0),
                DaySpec(29, 6, 0),
                DaySpec(30, 2, 0),
                DaySpec(31, 4, 0)
            )
        )

        val apr = buildMonthDays(
            month = 4,
            daysInMonth = 30,
            nonZero = listOf(
                DaySpec(1, 6, 0),
                DaySpec(2, 6, 0),
                DaySpec(4, 5, 0),
                DaySpec(5, 3, 2, "M-D18-15, M-F31-17"),
                DaySpec(6, 7, 0),
                DaySpec(7, 4, 0),
                DaySpec(8, 5, 0),
                DaySpec(9, 5, 0),
                DaySpec(11, 2, 0),
                DaySpec(12, 2, 0),
                DaySpec(13, 4, 0),
                DaySpec(14, 3, 0),
                DaySpec(15, 2, 0),
                DaySpec(16, 4, 0),
                DaySpec(18, 9, 0),
                DaySpec(19, 3, 0),
                DaySpec(20, 5, 0),
                DaySpec(21, 4, 0),
                DaySpec(22, 2, 0),
                DaySpec(23, 4, 1, "M-A03-44"),
                DaySpec(25, 1, 0),
                DaySpec(26, 1, 0),
                DaySpec(27, 6, 0),
                DaySpec(28, 1, 0),
                DaySpec(29, 6, 0),
                DaySpec(30, 3, 0)
            )
        )

        val may = buildMonthDays(
            month = 5,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(2, 7, 1, "M-F30-26"),
                DaySpec(3, 1, 0),
                DaySpec(4, 2, 0),
                DaySpec(5, 2, 0),
                DaySpec(6, 2, 0),
                DaySpec(7, 5, 0),
                DaySpec(9, 2, 1, "M-F30-26"),
                DaySpec(10, 4, 0),
                DaySpec(11, 2, 0),
                DaySpec(12, 1, 1, "M-E26-33"),
                DaySpec(14, 4, 0),
                DaySpec(16, 4, 0),
                DaySpec(17, 4, 0),
                DaySpec(18, 7, 1, "M-A02-15"),
                DaySpec(19, 3, 0),
                DaySpec(20, 4, 0),
                DaySpec(21, 4, 0),
                DaySpec(23, 6, 0),
                DaySpec(24, 2, 1, "M-A02-15"),
                DaySpec(25, 5, 1, "M-D20-18"),
                DaySpec(30, 2, 0),
                DaySpec(31, 7, 1, "M-E25-31")
            )
        )

        val jun = buildMonthDays(
            month = 6,
            daysInMonth = 30,
            nonZero = listOf(
                DaySpec(1, 2, 1, "M-E26-33"),
                DaySpec(2, 2, 0),
                DaySpec(3, 7, 0),
                DaySpec(4, 2, 1, "M-D20-18"),
                DaySpec(6, 3, 1, "M-D20-18"),
                DaySpec(7, 3, 0),
                DaySpec(8, 6, 0),
                DaySpec(9, 2, 0),
                DaySpec(10, 3, 2, "M-D20-21, M-D20-18"),
                DaySpec(11, 6, 1, "M-E26-33"),
                DaySpec(13, 4, 1, "M-E25-31"),
                DaySpec(14, 3, 2, "M-C13-35, M-E25-31"),
                DaySpec(15, 3, 0),
                DaySpec(16, 2, 1, "M-A02-38"),
                DaySpec(18, 5, 0),
                DaySpec(20, 2, 1, "M-A02-38"),
                DaySpec(21, 7, 0),
                DaySpec(22, 8, 6, "M-C13-35, M-E26-33, M-D20-18, M-D20-18, M-C13-35, M-C13-35"),
                DaySpec(23, 0, 1, "M-F28-46"),
                DaySpec(24, 3, 0),
                DaySpec(25, 3, 0),
                DaySpec(27, 1, 1, "M-F28-46"),
                DaySpec(28, 1, 0),
                DaySpec(29, 2, 0),
                DaySpec(30, 4, 0)
            )
        )

        val jul = buildMonthDays(
            month = 7,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(1, 3, 1, "M-D18-44"),
                DaySpec(2, 3, 2, "M-D21-25, M-D21-25"),
                DaySpec(4, 2, 1, "M-D21-25"),
                DaySpec(5, 2, 1, "M-D21-25"),
                DaySpec(6, 6, 0),
                DaySpec(7, 1, 0),
                DaySpec(8, 2, 0),
                DaySpec(9, 2, 1, "M-C12-38"),
                DaySpec(11, 3, 0),
                DaySpec(16, 2, 0),
                DaySpec(18, 3, 0),
                DaySpec(19, 2, 0),
                DaySpec(20, 3, 0),
                DaySpec(21, 2, 0),
                DaySpec(22, 1, 0),
                DaySpec(25, 1, 0),
                DaySpec(26, 2, 0),
                DaySpec(27, 5, 0),
                DaySpec(28, 1, 1, "M-D21-25"),
                DaySpec(29, 5, 1, "M-B09-34"),
                DaySpec(30, 5, 0)
            )
        )

        val aug = buildMonthDays(
            month = 8,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(1, 4, 0),
                DaySpec(2, 4, 1, "M-E25-48"),
                DaySpec(3, 3, 2, "M-A01-21, M-B10-25"),
                DaySpec(5, 2, 1, "M-B07-48"),
                DaySpec(6, 2, 1, "M-B09-34"),
                DaySpec(8, 5, 0),
                DaySpec(9, 2, 1, "M-A01-28"),
                DaySpec(10, 1, 0),
                DaySpec(11, 3, 0),
                DaySpec(12, 2, 0),
                DaySpec(13, 4, 0),
                DaySpec(14, 0, 1, "M-C13-23"),
                DaySpec(15, 1, 0),
                DaySpec(16, 3, 0),
                DaySpec(17, 3, 2, "M-B09-34, M-A01-28"),
                DaySpec(18, 3, 0),
                DaySpec(19, 4, 1, "M-A01-28"),
                DaySpec(20, 4, 1, "M-B09-34"),
                DaySpec(22, 7, 0),
                DaySpec(23, 2, 0),
                DaySpec(24, 6, 0),
                DaySpec(25, 4, 1, "M-E25-48"),
                DaySpec(26, 1, 1, "M-E25-48"),
                DaySpec(27, 4, 1, "M-D21-28"),
                DaySpec(29, 1, 1, "M-B10-41"),
                DaySpec(30, 5, 0),
                DaySpec(31, 5, 0)
            )
        )

        val sep = buildMonthDays(
            month = 9,
            daysInMonth = 30,
            nonZero = listOf(
                DaySpec(1, 4, 1, "M-A01-21"),
                DaySpec(2, 4, 1, "M-B10-21"),
                DaySpec(3, 4, 0),
                DaySpec(5, 7, 1, "M-D21-28"),
                DaySpec(6, 2, 0),
                DaySpec(7, 3, 0),
                DaySpec(8, 2, 2, "M-A01-21, M-A01-28"),
                DaySpec(9, 4, 1, "M-C13-47"),
                DaySpec(10, 3, 0),
                DaySpec(12, 2, 1, "M-B10-41"),
                DaySpec(13, 3, 5, "M-E22-23, M-E23-43, M-B10-37, M-A01-28, M-B10-37"),
                DaySpec(14, 1, 0),
                DaySpec(15, 6, 0),
                DaySpec(16, 4, 3, "M-F30-18, M-B07-33, M-D21-28"),
                DaySpec(17, 3, 0),
                DaySpec(19, 4, 4, "M-E23-43, M-E22-23, M-D21-28, M-B10-21"),
                DaySpec(20, 2, 2, "M-B07-44, M-F27-48"),
                DaySpec(21, 2, 3, "M-A01-21, M-E25-48, M-E25-48"),
                DaySpec(22, 4, 0),
                DaySpec(23, 3, 1, "M-A01-21"),
                DaySpec(24, 3, 0),
                DaySpec(26, 3, 1, "M-F27-28"),
                DaySpec(27, 5, 1, "M-F30-18"),
                DaySpec(28, 3, 1, "M-A01-28"),
                DaySpec(29, 3, 0),
                DaySpec(30, 5, 1, "M-E25-48")
            )
        )

        val oct = buildMonthDays(
            month = 10,
            daysInMonth = 31,
            nonZero = listOf(
                DaySpec(1, 3, 0),
                DaySpec(3, 4, 0),
                DaySpec(4, 4, 1, "M-B10-25"),
                DaySpec(5, 3, 1, "M-E22-23"),
                DaySpec(6, 6, 1, "M-E25-34"),
                DaySpec(7, 10, 1, "M-E25-34"),
                DaySpec(8, 2, 1, "M-E25-34"),
                DaySpec(10, 3, 0),
                DaySpec(11, 5, 1, "M-E22-23"),
                DaySpec(12, 8, 1, "M-B10-25"),
                DaySpec(13, 2, 0),
                DaySpec(15, 2, 0),
                DaySpec(17, 6, 1, "M-F30-18"),
                DaySpec(18, 4, 2, "M-E23-43, M-E25-34"),
                DaySpec(19, 2, 0),
                DaySpec(20, 3, 2, "M-E22-23, M-E25-34"),
                DaySpec(21, 7, 1, "M-E25-34"),
                DaySpec(22, 2, 1, "M-E25-48"),
                DaySpec(24, 3, 0),
                DaySpec(25, 6, 1, "M-E23-43"),
                DaySpec(26, 6, 1, "M-E25-34"),
                DaySpec(27, 5, 0),
                DaySpec(28, 8, 0),
                DaySpec(29, 3, 0),
                DaySpec(31, 6, 0)
            )
        )

        val nov = buildMonthDays(
            month = 11,
            daysInMonth = 30,
            nonZero = listOf(
                DaySpec(1, 3, 1, "M-A01-35"),
                DaySpec(2, 3, 3, "M-E26-44, M-D20-13, M-A02-46"),
                DaySpec(4, 3, 1, "M-C13-47"),
                DaySpec(5, 5, 0),
                DaySpec(7, 1, 1, "M-A02-46"),
                DaySpec(8, 4, 1, "M-A02-46"),
                DaySpec(9, 3, 0),
                DaySpec(11, 1, 0),
                DaySpec(12, 1, 0),
                DaySpec(14, 9, 2, "M-A04-16, M-C13-47"),
                DaySpec(15, 3, 1, "M-F30-18"),
                DaySpec(16, 2, 0),
                DaySpec(17, 6, 1, "M-F30-18"),
                DaySpec(18, 1, 0),
                DaySpec(19, 2, 0),
                DaySpec(21, 6, 3, "M-D20-44, M-D20-13, M-A01-35"),
                DaySpec(22, 3, 0),
                DaySpec(23, 6, 1, "M-F30-18"),
                DaySpec(24, 1, 0),
                DaySpec(25, 3, 1, "M-D18-41"),
                DaySpec(26, 8, 2, "M-C13-16, M-C15-21"),
                DaySpec(28, 6, 0)
            )
        )

        val dec = buildMonthDays(month = 12, daysInMonth = 31, nonZero = emptyList())

        return (jan + feb + mar + apr + may + jun + jul + aug + sep + oct + nov + dec)
            .sortedByDescending { it.dateIso }
    }

    /**
     * Bundled maintenance resident PII (names, phones, QIDs, unit issues) has been purged from APK seeds.
     * Production maintenance records are authored by authenticated operators and synced via Firestore/XLSX.
     */
    fun buildMaintenanceBacklog(): List<MaintenanceRequestEntity> = emptyList()
}
