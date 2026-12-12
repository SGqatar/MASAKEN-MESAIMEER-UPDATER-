package com.example

import com.example.data.OpsDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class OpsDateTimeTest {

    @After
    fun restoreClock() {
        OpsDateTime.clockMillisProvider = { System.currentTimeMillis() }
    }

    @Test
    fun legacyDateNormalizationHandlesMixedFormatsAndFlagsAmbiguous() {
        // Unambiguous dd/MM/yyyy
        val dmy = OpsDateTime.normalizeLegacyDate("26/11/2026")
        assertEquals("2026-11-26", dmy.value)
        assertTrue(dmy.isIso)
        assertFalse(dmy.needsReview)

        // Unambiguous MM/dd/yyyy
        val mdy = OpsDateTime.normalizeLegacyDate("11/26/2026")
        assertEquals("2026-11-26", mdy.value)
        assertTrue(mdy.isIso)
        assertFalse(mdy.needsReview)

        // Named month dd-MMM-yyyy
        val named = OpsDateTime.normalizeLegacyDate("26-Nov-2026")
        assertEquals("2026-11-26", named.value)
        assertTrue(named.isIso)
        assertFalse(named.needsReview)

        // Ambiguous both <= 12 and unequal -> preserved & flagged
        val ambiguous = OpsDateTime.normalizeLegacyDate("11/05/2026")
        assertEquals("11/05/2026", ambiguous.value)
        assertFalse(ambiguous.isIso)
        assertTrue(ambiguous.needsReview)

        // Unparseable -> preserved & flagged
        val garbage = OpsDateTime.normalizeLegacyDate("pending check")
        assertEquals("pending check", garbage.value)
        assertFalse(garbage.isIso)
        assertTrue(garbage.needsReview)

        // Display conversion back to dd/MM/yyyy
        assertEquals("26/11/2026", OpsDateTime.formatForDisplay("2026-11-26"))
        assertEquals("11/05/2026", OpsDateTime.formatForDisplay("11/05/2026"))
    }

    @Test
    fun monthAndYearRolloverWorksAcrossYearBoundaryInQatarTz() {
        val cal = Calendar.getInstance(OpsDateTime.QATAR_TZ, java.util.Locale.US).apply {
            set(2027, Calendar.JANUARY, 15, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        OpsDateTime.clockMillisProvider = { cal.timeInMillis }

        assertEquals("2027-01-15", OpsDateTime.todayIso())
        assertEquals("15/01/2027", OpsDateTime.todayDisplay())
        assertEquals("2027-01", OpsDateTime.currentMonthKey())
        assertEquals(2027, OpsDateTime.currentYear())

        val twelveMonths = OpsDateTime.lastTwelveMonths()
        assertEquals(12, twelveMonths.size)
        assertEquals("2027-01" to "January 2027", twelveMonths.first())
        assertEquals("2026-12" to "December 2026", twelveMonths[1])
        assertEquals("2026-02" to "February 2026", twelveMonths.last())
    }

    @Test
    fun saturdayAuditRepeatsWeeklyAfterTrigger() {
        val satMorning = Calendar.getInstance(OpsDateTime.QATAR_TZ, java.util.Locale.US).apply {
            set(2026, Calendar.DECEMBER, 5, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(Calendar.SATURDAY, satMorning.get(Calendar.DAY_OF_WEEK))
        val nextSatMillis = OpsDateTime.nextWeeklySaturday(9, 0, satMorning.timeInMillis + 60_000L)
        val nextCal = Calendar.getInstance(OpsDateTime.QATAR_TZ, java.util.Locale.US).apply {
            timeInMillis = nextSatMillis
        }
        assertEquals(Calendar.SATURDAY, nextCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(12, nextCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, nextCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextCal.get(Calendar.MINUTE))
    }

    @Test
    fun formatTimeAmPm_formatsSingleTimesAndSportsRanges() {
        assertEquals("", OpsDateTime.formatTimeAmPm(""))
        assertEquals("12:05 AM", OpsDateTime.formatTimeAmPm("00:05"))
        assertEquals("09:30 AM", OpsDateTime.formatTimeAmPm("09:30"))
        assertEquals("12:00 PM", OpsDateTime.formatTimeAmPm("12:00"))
        assertEquals("05:45 PM", OpsDateTime.formatTimeAmPm("17:45"))
        assertEquals("02:15 PM", OpsDateTime.formatTimeAmPm("2:15 pm"))
        assertEquals("06:00 PM - 07:00 PM", OpsDateTime.formatTimeAmPm("18:00-19:00"))
        assertEquals("09:00 AM - 10:30 AM", OpsDateTime.formatTimeAmPm("09:00 - 10:30"))
    }
}
