package com.example

import com.example.data.OpsDateTime
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SeedDataProvider
import com.example.data.db.VisitorDayEntity
import com.example.data.db.sortedWithLatestDateFirst
import com.example.data.sync.IngestTarget
import com.example.data.sync.InspectionExportItem
import com.example.data.sync.TestRecordFilter
import com.example.data.sync.XlsxEngine
import com.example.ui.OpsViewModel
import com.example.ui.components.OpsSuggestionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class OpsOperationalRulesTest {

    @Test
    fun sportsBaselineMatchesNov1To28EntriesAndCounts() {
        val sports = SeedDataProvider.buildSportsBookingsSeed()
        val football = sports.filter { it.sport == "FOOTBALL" }
        val padel = sports.filter { it.sport == "PADEL" }

        assertEquals(149, sports.size)
        assertEquals(88, football.size)
        assertEquals(61, padel.size)
        assertEquals(124.0, football.sumOf { it.durationPlayed }, 0.001)
        assertEquals(65.5, padel.sumOf { it.durationPlayed }, 0.001)
        assertEquals(189.5, sports.sumOf { it.durationPlayed }, 0.001)
        assertTrue(sports.all { it.discount == "FREE" })
        assertTrue(sports.any { it.date == "28/11/2026" })

        val bySn = sports.associateBy { it.sn }
        assertEquals("MR. AYAAN", bySn[1]?.name)
        assertEquals("MM-F28-44", bySn[1]?.unitDetails)
        assertEquals("", bySn[89]?.referenceNo)
        assertEquals("CALL CENTER APPROVAL", bySn[133]?.remarks)
        assertEquals("MR. MUNICH", bySn[139]?.name)
        assertEquals("MM-A06-46", bySn[139]?.unitDetails)

        // Nov 26, 2026 entries SN 140-144
        assertEquals("MR. SANTOSH", bySn[140]?.name)
        assertEquals("MM-A01-22", bySn[140]?.unitDetails)
        assertEquals("MR. HASEEB", bySn[141]?.name)
        assertEquals("PADEL", bySn[141]?.sport)
        assertEquals("MR. YOUSSEF MANI", bySn[142]?.name)
        assertEquals(3.0, bySn[142]?.durationPlayed ?: 0.0, 0.001)
        assertEquals("MR. SHADY", bySn[143]?.name)
        assertEquals("MM-D17-33", bySn[143]?.unitDetails)
        assertEquals("MR. WARID", bySn[144]?.name)
        assertEquals("MM-F27-37", bySn[144]?.unitDetails)

        // Nov 27, 2026 entries SN 145-148
        assertEquals("MR. MUSTAFA", bySn[145]?.name)
        assertEquals("MM-F30-26", bySn[145]?.unitDetails)
        assertEquals(2.0, bySn[145]?.durationPlayed ?: 0.0, 0.001)
        assertEquals("MR. ZAHIR", bySn[146]?.name)
        assertEquals("PADEL", bySn[146]?.sport)
        assertEquals("MR. ABIDUL", bySn[147]?.name)
        assertEquals(3.0, bySn[147]?.durationPlayed ?: 0.0, 0.001)
        assertEquals("MR. ABHANAJ", bySn[148]?.name)
        assertEquals("MM-C15-45", bySn[148]?.unitDetails)

        // Nov 28, 2026 entries SN 149-153 (5 bookings, 7.0 hrs total: 3 FB 4.5h + 2 PD 2.5h)
        assertEquals("MR. HAAZIM", bySn[149]?.name)
        assertEquals("MM-F29-36", bySn[149]?.unitDetails)
        assertEquals(1.0, bySn[149]?.durationPlayed ?: 0.0, 0.001)
        assertEquals("MR. CHAMEY", bySn[150]?.name)
        assertEquals("PADEL", bySn[150]?.sport)
        assertEquals("MR. JAISTOMAS", bySn[151]?.name)
        assertEquals("MM-A05-31", bySn[151]?.unitDetails)
        assertEquals("MR. SANTOSH", bySn[152]?.name)
        assertEquals("28/11/2026", bySn[152]?.date)
        assertEquals(2.5, bySn[152]?.durationPlayed ?: 0.0, 0.001)
        assertEquals("MR. MANUCH", bySn[153]?.name)
        assertEquals("PADEL", bySn[153]?.sport)
        assertEquals(1.5, bySn[153]?.durationPlayed ?: 0.0, 0.001)

        assertEquals(1.5, XlsxEngine.parseDurationPlayed("1 HOUR & 30 MINUTES"), 0.001)
        assertEquals(3.5, XlsxEngine.parseDurationPlayed("3 HOURS & 30 MINUTES"), 0.001)
    }

    @Test
    fun keyRegisterStrictRedAlertsMoveInExclusionAndIssuedByExportRuleWork() {
        val keys = SeedDataProvider.buildKeyRegisterSeed()
        val alertSis = keys.filter { it.isUnreturnedAlert }.map { it.si }.toSet()

        val prevClock = OpsDateTime.clockMillisProvider
        try {
            val cal = java.util.Calendar.getInstance(OpsDateTime.QATAR_TZ, java.util.Locale.US).apply {
                set(2026, java.util.Calendar.NOVEMBER, 28, 12, 0, 0)
            }
            OpsDateTime.clockMillisProvider = { cal.timeInMillis }

            // Strictly exclude Move-In keys from red key-out alerts: SI 1283 (Jul backlog) + 2 open Nov keys (1634, 1643)
            assertEquals(setOf(1283, 1634, 1643), alertSis)
            val currentMonthAlertSis = keys.filter { it.isCurrentMonthUnreturnedAlert }.map { it.si }.toSet()
            assertEquals(setOf(1634, 1643), currentMonthAlertSis)
            assertTrue(keys.any { it.si == 1634 && it.flatUnitLocation == "M-A04-16" && it.isCurrentMonthUnreturnedAlert })
            assertTrue(keys.any { it.si == 1643 && it.flatUnitLocation == "M-F30-18" && it.isCurrentMonthUnreturnedAlert })
            assertTrue(keys.any { it.si == 1283 && it.flatUnitLocation == "M-B09-12" && it.isUnreturnedAlert && !it.isCurrentMonthUnreturnedAlert })
        } finally {
            OpsDateTime.clockMillisProvider = prevClock
        }

        // Nov 26 & Nov 28 Move-In keys have confirmed T-codes -> issuedTo = T-code, issuedBy = Mr. Shajith, settled ISSUED_TO_TENANT
        mapOf(
            1638 to "T-0066006",
            1639 to "T-0066127",
            1644 to "T-0065824",
            1645 to "T-0066053",
            1646 to "T-0066198",
            1650 to "T-0066321"
        ).forEach { (si, tCode) ->
            val row = keys.first { it.si == si }
            assertEquals(KeyStatus.ISSUED_TO_TENANT, row.status)
            assertEquals(tCode, row.issuedTo)
            assertEquals("Mr. Shajith", row.issuedBy)
            assertEquals(tCode, row.qidOrNote)
            assertFalse("Settled T-code SI $si must not be pending", row.isMoveInPendingTCode)
            assertFalse("Settled T-code SI $si must not be red alert", row.isUnreturnedAlert)
        }

        // Zero pending Move-Ins remain as of Nov 28 close
        assertEquals(0, keys.count { it.isMoveInPendingTCode })

        // Nov 28 Paper SI 1575 (1647), 1576 (1648), 1577 (1649) are all returned -> red fill removed
        listOf(1647, 1648, 1649).forEach { si ->
            val returnedRow = keys.first { it.si == si }
            assertEquals(KeyStatus.RETURNED, returnedRow.status)
            assertFalse(returnedRow.isUnreturnedAlert)
        }

        // Physical issuers retained in-app (SI 1634 -> Mr. Israel Agbofa, SI 1643 -> Mr. Aqib Rehman)
        assertEquals("Mr. Israel Agbofa", keys.first { it.si == 1634 }.issuedBy)
        assertEquals("Mr. Aqib Rehman", keys.first { it.si == 1643 }.issuedBy)

        // Settled Move-in / Transfer rows with confirmed T-codes must not be highlighted red or amber
        val settledMoveIn = keys.first { it.si == 90 }
        assertEquals(KeyStatus.ISSUED_TO_TENANT, settledMoveIn.status)
        assertFalse(settledMoveIn.isUnreturnedAlert)
        assertFalse(settledMoveIn.isMoveInPendingTCode)

        val testCharle = KeyRegisterEntity(
            si = 9991, dateOut = "20/11/2026", timeOut = "10:00", flatUnitLocation = "M-A01-01",
            keyCardType = "Key", purpose = "Test", issuedTo = "charle to mansu",
            qidOrNote = "", dateIn = "", timeIn = "", returnedBy = "", remarks = "", status = KeyStatus.ISSUED
        )
        val testMushtaq = KeyRegisterEntity(
            si = 9992, dateOut = "20/11/2026", timeOut = "10:00", flatUnitLocation = "B10-10",
            keyCardType = "Key", purpose = "mushtaq for B10-10", issuedTo = "mushtaq",
            qidOrNote = "", dateIn = "", timeIn = "", returnedBy = "", remarks = "", status = KeyStatus.ISSUED
        )
        assertTrue(TestRecordFilter.isDeletedTestKeyRecord(testCharle))
        assertTrue(TestRecordFilter.isDeletedTestKeyRecord(testMushtaq))
    }

    @Test
    fun visitorsAndMaintenanceBacklogMatchesFull2026Totals() {
        val visitors = SeedDataProvider.buildVisitorDaysSeed()
        assertEquals(365, visitors.size)

        val byMonth = visitors.groupBy { it.monthKey }
        val expectedMonthly = mapOf(
            "2026-01" to (149 to 7),
            "2026-02" to (114 to 10),
            "2026-03" to (75 to 5),
            "2026-04" to (103 to 3),
            "2026-05" to (80 to 7),
            "2026-06" to (84 to 19),
            "2026-07" to (56 to 8),
            "2026-08" to (85 to 15),
            "2026-09" to (89 to 29),
            "2026-10" to (113 to 16),
            "2026-11" to (80 to 18),
            "2026-12" to (0 to 0)
        )
        expectedMonthly.forEach { (month, pair) ->
            val rows = byMonth[month].orEmpty()
            assertEquals("Month $month visitors", pair.first, rows.sumOf { it.visitorCount })
            assertEquals("Month $month viewings", pair.second, rows.sumOf { it.viewingCount })
        }

        val byDate = visitors.associateBy { it.dateIso }
        assertEquals(1, byDate["2026-11-24"]?.visitorCount)
        assertEquals(0, byDate["2026-11-24"]?.viewingCount)
        assertEquals(3, byDate["2026-11-25"]?.visitorCount)
        assertEquals(1, byDate["2026-11-25"]?.viewingCount)
        assertEquals(8, byDate["2026-11-26"]?.visitorCount)
        assertEquals(2, byDate["2026-11-26"]?.viewingCount)
        assertEquals(6, byDate["2026-11-28"]?.visitorCount)
        assertEquals(0, byDate["2026-11-28"]?.viewingCount)
        assertTrue(byDate["2026-11-26"]?.flatDetails?.contains("M-C13-16") == true)
        assertTrue(byDate["2026-11-26"]?.flatDetails?.contains("M-C15-21") == true)

        val sat21ToSat28 = (21..28).map { "2026-11-${String.format(java.util.Locale.US, "%02d", it)}" }
        assertEquals(33, sat21ToSat28.sumOf { byDate[it]?.visitorCount ?: 0 })
        assertEquals(7, sat21ToSat28.sumOf { byDate[it]?.viewingCount ?: 0 })

        val maintenance = SeedDataProvider.buildMaintenanceSeed()
        assertTrue(maintenance.isEmpty())
    }

    @Test
    fun xlsxExportCreatesValidOoxmlPackageAndInspectionEmbedsPhotos() {
        val keys = SeedDataProvider.buildKeyRegisterSeed()
        val visitors = SeedDataProvider.buildVisitorDaysSeed()
        val maintenance = SeedDataProvider.buildMaintenanceSeed()
        val sports = SeedDataProvider.buildSportsBookingsSeed()

        val baos = ByteArrayOutputStream()
        XlsxEngine.writeAllWorkbooksXlsx(baos, keys, visitors, maintenance, sports)
        val bytes = baos.toByteArray()
        assertTrue(bytes.size > 4000)
        assertEquals('P'.code.toByte(), bytes[0])
        assertEquals('K'.code.toByte(), bytes[1])

        // Verify Key Register standalone XLSX uses WSF-PMD-F-07 Waseef template & preserves Issued By cleanly
        val keysBaos = ByteArrayOutputStream()
        XlsxEngine.writeKeyRegisterXlsx(keysBaos, keys)
        val keysBytes = keysBaos.toByteArray()
        val keyPreview = XlsxEngine.inspectXlsxBytes(keysBytes).single()
        assertEquals("Property Management Department", keyPreview.sampleRows[0][2])
        assertEquals("Key / Access Card Register", keyPreview.sampleRows[1][2])
        assertEquals("MASAKEN MESAIMEER", keyPreview.sampleRows[2][2])
        assertEquals("MESAIMEER ABU HAMOR", keyPreview.sampleRows[3][2])
        val keyHeaderRow = keyPreview.sampleRows[4]
        assertEquals(
            listOf(
                "S/No",
                "Date Issued",
                "Time of issue",
                "Unit Details",
                "Key / Access Card Type",
                "Purpose",
                "Issued By",
                "Issued To",
                "Return Date",
                "Time of Return",
                "Reason for Duplication (if any)",
                "Duplication Authorised by",
                "Comments"
            ),
            keyHeaderRow
        )
        val parsed = XlsxEngine.readXlsx(ByteArrayInputStream(keysBytes))
        val row1634 = parsed.keys.first { it.si == 1634 }
        assertEquals("Mr. Israel Agbofa", row1634.issuedBy)

        // Verify Sports Court XLSX uses user's sky-blue monthly report banner & skips TOTAL row on read
        val sportsBaos = ByteArrayOutputStream()
        XlsxEngine.writeSportsXlsx(sportsBaos, sports, sheetTitle = "December 2026")
        val sportsBytes = sportsBaos.toByteArray()
        val sportsPreview = XlsxEngine.inspectXlsxBytes(sportsBytes).single()
        assertEquals(
            "MASAKEN MESAIMEER PADEL AND FOOT BALL COURT MONTHLY REPORT FOR DECEMBER-2026",
            sportsPreview.sampleRows[0][0]
        )
        assertEquals(
            listOf("SN", "SPORT", "DATE", "TIME", "NAME", "UNIT DETAILS", "DISCOUNT", "REFERENCE NO", "DURATION PLAYED", "REMARKS"),
            sportsPreview.sampleRows[1]
        )
        val parsedSports = XlsxEngine.readXlsx(ByteArrayInputStream(sportsBytes))
        assertEquals(sports.size, parsedSports.sports.size)

        // Verify all cellXfs styles in xl/styles.xml center content horizontally and vertically
        var stylesXml = ""
        java.util.zip.ZipInputStream(ByteArrayInputStream(keysBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "xl/styles.xml") {
                    stylesXml = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        val cellXfsSection = stylesXml.substringAfter("<cellXfs").substringBefore("</cellXfs>")
        val xfLines = cellXfsSection.lines().filter { it.trimStart().startsWith("<xf ") }
        assertEquals(19, xfLines.size)
        assertTrue(xfLines.all { it.contains("""horizontal="center"""") && it.contains("""vertical="center"""") })

        // Verify Building Inspection XLSX embeds JPEGs in OOXML drawing relationships
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val inspBaos = ByteArrayOutputStream()
        XlsxEngine.writeInspectionReportXlsx(
            output = inspBaos,
            buildingName = "Building A04",
            inspectionDate = "27/11/2026",
            inspectorName = "Site Inspector",
            items = listOf(
                InspectionExportItem(
                    id = "1",
                    area = "Corridor",
                    finding = "Emergency light tested OK",
                    severity = "Pass",
                    actionRequired = "None",
                    jpegBytes = fakeJpeg
                )
            )
        )
        val zipEntries = mutableSetOf<String>()
        var drawingXml = ""
        ZipInputStream(ByteArrayInputStream(inspBaos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries.add(entry.name)
                if (entry.name == "xl/drawings/drawing1.xml") {
                    drawingXml = zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(zipEntries.contains("xl/media/image1.jpg"))
        assertTrue(zipEntries.contains("xl/drawings/drawing1.xml"))
        assertTrue(zipEntries.contains("xl/drawings/_rels/drawing1.xml.rels"))
        assertTrue(zipEntries.contains("xl/worksheets/_rels/sheet1.xml.rels"))
        assertTrue(drawingXml.contains("twoCellAnchor"))

        // Verify combined Visitors + Maintenance 2-sheet XLSX
        val vmBaos = ByteArrayOutputStream()
        XlsxEngine.writeVisitorsAndMaintenanceXlsx(vmBaos, visitors, maintenance)
        val vmZipEntries = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(vmBaos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                vmZipEntries.add(entry.name)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(vmZipEntries.contains("xl/worksheets/sheet1.xml"))
        assertTrue(vmZipEntries.contains("xl/worksheets/sheet2.xml"))
    }

    @Test
    fun weeklyAndMonthlyRemindersTargetSaturdayAndFirstDayOfMonth() {
        val keys = SeedDataProvider.buildKeyRegisterSeed()
        val reminders = SeedDataProvider.buildInitialRemindersSeed(keys)
        val tz = java.util.TimeZone.getTimeZone("Asia/Qatar")

        val weekly = reminders.first { it.id == "weekly_report_fri" }
        val weeklyCal = java.util.Calendar.getInstance(tz).apply { timeInMillis = weekly.scheduledAtMillis }
        assertEquals(java.util.Calendar.SATURDAY, weeklyCal.get(java.util.Calendar.DAY_OF_WEEK))

        val monthly = reminders.first { it.id == "monthly_report_eom" }
        val monthlyCal = java.util.Calendar.getInstance(tz).apply { timeInMillis = monthly.scheduledAtMillis }
        assertEquals(1, monthlyCal.get(java.util.Calendar.DAY_OF_MONTH))

        assertTrue(reminders.any { it.id == "open_check_a4_16_israel" })
    }

    @Test
    fun rtdbUrlValidationRestrictsToOfficialFirebaseDomains() {
        assertEquals(
            "https://masaken-ops.firebaseio.com",
            com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://masaken-ops.firebaseio.com/")
        )
        assertEquals(
            "https://masaken-ops-default-rtdb.europe-west1.firebasedatabase.app",
            com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://masaken-ops-default-rtdb.europe-west1.firebasedatabase.app")
        )
        // Block insecure HTTP, untrusted hosts, embedded credentials, custom ports, and query injection
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("http://masaken-ops.firebaseio.com"))
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://attacker.example.com/steal"))
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://evil.com?.firebaseio.com"))
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://user:pass@masaken-ops.firebaseio.com"))
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://masaken-ops.firebaseio.com:8443"))
        assertEquals(null, com.example.data.cloud.RealtimeDbMirrorService.validateRtdbUrl("https://firebaseio.com"))
    }

    @Test
    fun phase2ZeroDefaultsPreserveUnknownAndFlagNeedsReview() {
        // Duration parser must not invent 1.0 hour for blank or unparseable durations
        assertEquals(0.0, XlsxEngine.parseDurationPlayed(""), 0.001)
        assertEquals(0.0, XlsxEngine.parseDurationPlayed("INVALID"), 0.001)

        // Unknown key statuses must be preserved verbatim and flagged, never coerced to "Key issued"
        assertEquals("Damaged / Hold", com.example.data.cloud.FirestoreSyncRepository.normalizeStatus("Damaged / Hold"))
        assertEquals(KeyStatus.RETURNED, com.example.data.cloud.FirestoreSyncRepository.normalizeStatus("1 Key Returned"))
        assertFalse(KeyStatus.isKnownStatus("Damaged / Hold"))

        // Offline booking parser must leave missing fields blank and flag needsReview
        val incomplete = com.example.data.ai.BookingParserService.parseTextOffline("Resident Ahmed", null)
        assertEquals("", incomplete.sport)
        assertEquals("", incomplete.discount)
        assertEquals(0.0, incomplete.durationPlayed, 0.001)
        assertTrue(incomplete.needsReview)

        // Inspection severity normalizer must leave blank/unknown empty rather than defaulting to "Pass"
        assertEquals("", com.example.data.ai.InspectionAiService.normalizeAiSeverity(""))
        assertEquals("", com.example.data.ai.InspectionAiService.normalizeAiSeverity("Unknown"))
        assertEquals("Urgent", com.example.data.ai.InspectionAiService.normalizeAiSeverity("urgent"))
    }

    @Test
    fun unreachedEmptyFutureVisitorDaysAreExcludedUpToToday() {
        val dec31Empty = VisitorDayEntity(
            dateIso = "2026-12-31",
            displayDate = "31/12/2026",
            monthKey = "2026-12",
            visitorCount = 0,
            viewingCount = 0,
            flatDetails = "-"
        )
        val dec07Empty = dec31Empty.copy(dateIso = "2026-12-07", displayDate = "07/12/2026")
        val dec06Empty = dec31Empty.copy(dateIso = "2026-12-06", displayDate = "06/12/2026")
        val dec09WithActivity = dec31Empty.copy(
            dateIso = "2026-12-09",
            displayDate = "09/12/2026",
            viewingCount = 1,
            flatDetails = "M-A01-12"
        )

        assertTrue(dec31Empty.isUnreachedEmptyFutureDay("2026-12-07"))
        assertFalse(dec07Empty.isUnreachedEmptyFutureDay("2026-12-07"))
        assertFalse(dec06Empty.isUnreachedEmptyFutureDay("2026-12-07"))
        assertFalse(dec09WithActivity.isUnreachedEmptyFutureDay("2026-12-07"))

        val previousClock = OpsDateTime.clockMillisProvider
        try {
            val dec07Cal = java.util.Calendar.getInstance(OpsDateTime.QATAR_TZ).apply {
                set(2026, java.util.Calendar.DECEMBER, 7, 12, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            OpsDateTime.clockMillisProvider = { dec07Cal.timeInMillis }

            val allSeed = SeedDataProvider.buildVisitorDaysSeed()
            val decVisible = OpsViewModel.filterVisitorsForMonth(allSeed, "2026-12")
            assertEquals(7, decVisible.size)
            assertEquals("2026-12-07", decVisible.maxOf { it.dateIso })
            assertFalse(decVisible.any { it.dateIso == "2026-12-31" })

            val weekVisible = OpsViewModel.filterVisitorsForPeriod(allSeed, "2026-12-05", "2026-12-11")
            assertEquals(listOf("2026-12-05", "2026-12-06", "2026-12-07"), weekVisible.map { it.dateIso }.sorted())

            val baos = ByteArrayOutputStream()
            XlsxEngine.writeVisitorsXlsx(baos, allSeed)
            val xlsxBytes = baos.toByteArray()
            val sheetDates = XlsxEngine.inspectXlsxBytes(xlsxBytes)
                .flatMap { it.sampleRows }
                .mapNotNull { it.firstOrNull() }
            assertFalse(sheetDates.contains("31/12/2026"))
            val parsed = XlsxEngine.readXlsx(ByteArrayInputStream(xlsxBytes), IngestTarget.VISITORS)
            assertFalse(parsed.visitors.any { it.dateIso == "2026-12-31" || it.displayDate == "31/12/2026" })
            assertFalse(parsed.visitors.any { it.dateIso == "2026-12-08" || it.displayDate == "08/12/2026" })
            assertTrue(parsed.visitors.any { it.dateIso == "2026-12-07" || it.displayDate == "07/12/2026" })
        } finally {
            OpsDateTime.clockMillisProvider = previousClock
        }
    }

    @Test
    fun suggestionEngineCapsMrPrefixOriginalDuplicateAndNumberGuesses() {
        // 1. MR. formatting & live CAPS typing
        assertEquals("MR. ", OpsSuggestionEngine.formatIssuedByWithMrCaps(""))
        assertEquals("MR. CHARLES", OpsSuggestionEngine.formatIssuedByWithMrCaps("Charles"))
        assertEquals("MR. SHAJITH", OpsSuggestionEngine.formatIssuedByWithMrCaps("Mr. Shajith"))

        assertEquals("MR. C", OpsSuggestionEngine.onIssuedByInputChange("", "c"))
        val afterM = OpsSuggestionEngine.onIssuedByInputChange("", "m")
        assertEquals("M", afterM)
        assertEquals("MR. MO", OpsSuggestionEngine.onIssuedByInputChange(afterM, "mo"))
        assertEquals("MR. ", OpsSuggestionEngine.onIssuedByInputChange(afterM, "mr"))
        assertEquals("MR.", OpsSuggestionEngine.onIssuedByInputChange("MR. ", "MR."))

        // 2. Key / Card Type suggests ORIGINAL & DUPLICATE in CAPS
        val sampleKeys = listOf(
            KeyRegisterEntity(
                si = 1,
                flatUnitLocation = "MM-D20-11",
                keyCardType = "1 Key",
                purpose = "Maintenance",
                issuedBy = "Mr. Shajith",
                issuedTo = "Rashid Ali",
                qidOrNote = "29012345678",
                dateOut = "2026-12-06",
                timeOut = "09:00",
                dateIn = "2026-12-06",
                timeIn = "11:00",
                returnedBy = "Rashid Ali",
                remarks = "",
                status = KeyStatus.RETURNED
            ),
            KeyRegisterEntity(
                si = 2,
                flatUnitLocation = "MM-F27-26",
                keyCardType = "2 Keys",
                purpose = "Move-In",
                issuedBy = "Israel Agbofa",
                issuedTo = "Tariq Noor",
                qidOrNote = "T1298",
                dateOut = "2026-12-06",
                timeOut = "10:30",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.ISSUED_TO_TENANT
            )
        )
        val initialTypes = OpsSuggestionEngine.suggestKeyTypes("", sampleKeys)
        assertTrue(initialTypes.contains("ORIGINAL"))
        assertTrue(initialTypes.contains("DUPLICATE"))
        assertEquals("ORIGINAL", OpsSuggestionEngine.suggestKeyTypes("ori", sampleKeys).first())
        assertEquals("DUPLICATE", OpsSuggestionEngine.suggestKeyTypes("dup", sampleKeys).first())

        // 3. Unit number guessing from partial digits/block and M- prefix
        val unitGuesses = OpsSuggestionEngine.suggestUnits("20", sampleKeys)
        assertTrue(unitGuesses.contains("MM-D20-11"))
        assertTrue(OpsSuggestionEngine.suggestUnits("M-", sampleKeys).contains("MM-D20-11"))
        assertTrue(unitGuesses.all { it == it.uppercase() })

        // 4. Issued By suggestions start with MR. in ALL CAPS
        val issuers = OpsSuggestionEngine.suggestIssuedBy("MR. SH", sampleKeys, operatorLabel = "Charles")
        assertEquals(listOf("MR. SHAJITH"), issuers)
        val defaultIssuers = OpsSuggestionEngine.suggestIssuedBy("MR. ", sampleKeys, operatorLabel = "Charles")
        assertTrue(defaultIssuers.first() == "MR. CHARLES")
        assertTrue(defaultIssuers.all { it.startsWith("MR. ") && it == it.uppercase() })

        // 5. QID / Phone number guessing boosted by matching name/unit and partial digits
        val maint = listOf(
            MaintenanceRequestEntity(
                sn = 1,
                date = "2026-12-06",
                names = "Rashid Ali",
                phoneNumber = "55112233",
                workOrderNumber = "WO-9941",
                qidNumber = "29012345678",
                flatDetails = "M-D20-11",
                requestDetails = "AC CHECK"
            )
        )
        val qidGuesses = OpsSuggestionEngine.suggestQidOrNote(
            query = "290",
            issuedTo = "RASHID ALI",
            flatUnit = "M-D20-11",
            allKeys = sampleKeys,
            maintenance = maint
        )
        assertEquals("29012345678", qidGuesses.first())
        assertEquals(
            listOf("55112233"),
            OpsSuggestionEngine.suggestMaintenancePhones("551", "M-D20-11", "RASHID ALI", maint)
        )
    }

    @Test
    fun maintenanceOrdersLatestDatesFirstEvenWhenOlderRowsHaveHigherSn() {
        val rows = listOf(
            MaintenanceRequestEntity(
                sn = 250,
                date = "2025-11-15",
                names = "Old 2025 High SN",
                phoneNumber = "",
                workOrderNumber = "WO-250",
                qidNumber = "",
                flatDetails = "M-A01-01",
                requestDetails = "OLD PIPE CHECK"
            ),
            MaintenanceRequestEntity(
                sn = 5,
                date = "10/12/2026",
                names = "Latest Display Format",
                phoneNumber = "",
                workOrderNumber = "WO-005",
                qidNumber = "",
                flatDetails = "M-B02-02",
                requestDetails = "AC FILTER"
            ),
            MaintenanceRequestEntity(
                sn = 112,
                date = "2026-11-28",
                names = "Nov 2026 Row",
                phoneNumber = "",
                workOrderNumber = "WO-112",
                qidNumber = "",
                flatDetails = "M-C03-03",
                requestDetails = "DOOR LOCK"
            ),
            MaintenanceRequestEntity(
                sn = 999,
                date = "",
                names = "Undated Row",
                phoneNumber = "",
                workOrderNumber = "WO-999",
                qidNumber = "",
                flatDetails = "M-D04-04",
                requestDetails = "LEGACY"
            )
        )
        val sorted = rows.sortedWithLatestDateFirst()
        assertEquals(listOf(5, 112, 250, 999), sorted.map { it.sn })
    }
}
