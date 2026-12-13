package com.example.data.sync

import com.example.data.OpsDateTime
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStatusHelper
import com.example.data.db.normalizeSpareUnitCode
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class SpareKeyInterpretationMode {
    SINGLE_COUNT_COLUMN,
    SUM_KEY_COLUMNS,
    STATUS_TEXT_TO_COUNT,
    AUTO_HEURISTIC
}

data class WorkbookSheetPreview(
    val sheetPath: String,
    val sheetName: String,
    val totalRowCount: Int,
    val sampleRows: List<List<String>>,
    val tailSampleRows: List<List<String>> = emptyList(),
    val mergedHints: List<String> = emptyList()
)

data class SheetParseSummary(
    val sheetPath: String,
    val sheetName: String,
    val detectedTarget: IngestTarget,
    val rowCount: Int,
    val parsedRowsCount: Int,
    val aiUsed: Boolean = false,
    val confidence: String = "",
    val correspondenceNote: String = "",
    val headersPreview: String = ""
)

data class AiSheetMapping(
    val sheetPath: String,
    val sheetName: String,
    val detectedTarget: IngestTarget,
    val headerRowIndex: Int = 0,
    val dataStartRowIndex: Int = -1,
    val confidence: String = "HIGH",
    val reasoning: String = "",
    val correspondenceNote: String = "",
    val unitColumnIndex: Int = -1,
    val countColumnIndices: List<Int> = emptyList(),
    val statusColumnIndex: Int = -1,
    val notesColumnIndex: Int = -1,
    val spareMode: SpareKeyInterpretationMode = SpareKeyInterpretationMode.AUTO_HEURISTIC,
    val dateColumnIndex: Int = -1,
    val secondaryDateColumnIndex: Int = -1,
    val serialColumnIndex: Int = -1,
    val personColumnIndex: Int = -1,
    val detailsColumnIndex: Int = -1,
    val workOrderColumnIndex: Int = -1,
    val countPrimaryColumnIndex: Int = -1,
    val countSecondaryColumnIndex: Int = -1,
    val accountNumberColumnIndex: Int = -1,
    val electricityMeterColumnIndex: Int = -1,
    val waterMeterColumnIndex: Int = -1,
    val keyCardColumnIndex: Int = -1,
    val issuedByColumnIndex: Int = -1,
    val returnedByColumnIndex: Int = -1,
    val qidColumnIndex: Int = -1,
    val phoneColumnIndex: Int = -1,
    val timeOutColumnIndex: Int = -1,
    val timeInColumnIndex: Int = -1,
    val sportColumnIndex: Int = -1,
    val referenceColumnIndex: Int = -1,
    val discountColumnIndex: Int = -1,
    val categoryColumnIndex: Int = -1,
    val requestedViaColumnIndex: Int = -1,
    val pmRepColumnIndex: Int = -1,
    val pmSignedColumnIndex: Int = -1,
    val tenantSignedColumnIndex: Int = -1,
    val handedOverColumnIndex: Int = -1
)

data class ImportedWorkbookBundle(
    val keys: List<KeyRegisterEntity> = emptyList(),
    val visitors: List<VisitorDayEntity> = emptyList(),
    val maintenance: List<MaintenanceRequestEntity> = emptyList(),
    val sports: List<SportsBookingEntity> = emptyList(),
    val spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
    val kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
    val skippedTestRecords: Int = 0,
    val sheetDiagnostics: List<String> = emptyList(),
    val sheetSummaries: List<SheetParseSummary> = emptyList(),
    val aiInsights: List<String> = emptyList(),
    val aiAnalysisUsed: Boolean = false,
    val aiStatusNotice: String = "",
    val workOrders: List<WorkOrderEntity> = emptyList()
)

data class InspectionExportItem(
    val id: String,
    val area: String,
    val finding: String,
    val severity: String,
    val actionRequired: String,
    val jpegBytes: ByteArray? = null
)

/**
 * Pure-Kotlin OOXML (.xlsx) reader & writer for Masaken Mesaimeer Ops workbooks.
 * - Preserves red cell fill styling strictly for genuinely unreturned non-move-in keys.
 * - Uses amber highlight for Move-In keys awaiting T-code follow-up.
 * - Preserves each record's recorded "Issued By" operator faithfully without overwriting.
 * - Embeds JPEG inspection photos directly inside Excel rows via DrawingML twoCellAnchor.
 */
object XlsxEngine {

    private const val STYLE_DEFAULT = 0
    private const val STYLE_HEADER = 1
    private const val STYLE_RED_ALERT = 2
    private const val STYLE_RETURNED = 3
    private const val STYLE_MOVE_IN_AMBER = 4
    private const val STYLE_TPL_HEADER_TITLE = 5
    private const val STYLE_TPL_META_LABEL = 6
    private const val STYLE_TPL_META_VALUE = 7
    private const val STYLE_TPL_COL_HEADER = 8
    private const val STYLE_TPL_SUB_HINT = 9
    private const val STYLE_TPL_DATA = 10
    private const val STYLE_TPL_RED_ALERT = 11
    private const val STYLE_TPL_RETURNED = 12
    private const val STYLE_TPL_AMBER = 13
    private const val STYLE_TPL_SUMMARY = 14
    private const val STYLE_TPL_LOGO_BOX = 15
    private const val STYLE_SPORTS_BANNER = 16
    private const val STYLE_SPORTS_HEADER = 17
    private const val STYLE_SPORTS_DATA = 18

    private const val MAX_ZIP_ENTRIES = 500
    private const val MAX_ZIP_ENTRY_BYTES = 25L * 1024L * 1024L
    private const val MAX_ZIP_TOTAL_BYTES = 50L * 1024L * 1024L
    private const val MAX_SHEET_ROWS = 25_000

    private fun createSecureSaxFactory(): SAXParserFactory = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        runCatching { isXIncludeAware = false }
    }

    private fun rejectDoctypeDeclarations(bytes: ByteArray) {
        val sampleLen = minOf(bytes.size, 16_384)
        val header = String(bytes, 0, sampleLen, Charsets.UTF_8)
        val rootIdx = listOf("<sst", "<worksheet", "<workbook", "<styleSheet")
            .mapNotNull { tag -> header.indexOf(tag, ignoreCase = true).takeIf { it >= 0 } }
            .minOrNull() ?: header.length
        val prolog = header.substring(0, rootIdx)
        if (prolog.contains("<!DOCTYPE", ignoreCase = true) || prolog.contains("<!ENTITY", ignoreCase = true)) {
            throw IllegalArgumentException("DOCTYPE and external XML entities are disallowed in workbook files.")
        }
    }

    private fun readZipEntryBounded(zip: ZipInputStream, totalBytesSoFar: Long): Pair<ByteArray, Long> {
        val baos = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var entryBytes = 0L
        var total = totalBytesSoFar
        while (true) {
            val read = zip.read(buffer)
            if (read <= 0) break
            entryBytes += read
            total += read
            if (entryBytes > MAX_ZIP_ENTRY_BYTES || total > MAX_ZIP_TOTAL_BYTES) {
                throw IllegalArgumentException("Workbook archive exceeds safe size limit.")
            }
            baos.write(buffer, 0, read)
        }
        return baos.toByteArray() to total
    }

    private data class StyledCell(
        val value: String,
        val isNumber: Boolean = false,
        val styleId: Int = STYLE_DEFAULT
    )

    private data class RowData(
        val cells: List<StyledCell>,
        val heightPt: Double? = null
    )

    private data class ColumnWidthSpec(
        val minCol: Int,
        val maxCol: Int,
        val width: Double
    )

    private data class DrawingImagePlacement(
        val rowZeroBased: Int,
        val colZeroBased: Int,
        val relId: String,
        val zipMediaPath: String,
        val relTargetPath: String,
        val name: String,
        val jpegBytes: ByteArray,
        val rowEndZeroBased: Int = rowZeroBased + 1,
        val colEndZeroBased: Int = colZeroBased + 1
    )

    private data class SheetSpec(
        val name: String,
        val rows: List<RowData>,
        val colWidths: List<ColumnWidthSpec> = emptyList(),
        val images: List<DrawingImagePlacement> = emptyList(),
        val mergedCells: List<String> = emptyList()
    )

    fun writeAllWorkbooksXlsx(
        output: OutputStream,
        keys: List<KeyRegisterEntity>,
        visitors: List<VisitorDayEntity>,
        maintenance: List<MaintenanceRequestEntity>,
        sports: List<SportsBookingEntity>,
        spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
        kahramaaAccounts: List<KahramaaAccountEntity> = emptyList(),
        headerLogoJpegBytes: ByteArray? = null,
        workOrders: List<WorkOrderEntity> = emptyList()
    ) {
        val year = OpsDateTime.currentYear()
        val monthLabel = OpsDateTime.currentMonthLabel()
        val sheets = listOf(
            buildKeySheetSpec("Key Register", keys, headerLogoJpegBytes, sheetIndex = 1),
            SheetSpec(
                name = "Office Spare Keys",
                rows = buildSpareKeyRows(spareKeys).map { RowData(it) },
                colWidths = spareKeyColumnWidths()
            ),
            SheetSpec(
                name = "Kahramaa Accounts",
                rows = buildKahramaaRows(kahramaaAccounts).map { RowData(it) },
                colWidths = kahramaaColumnWidths()
            ),
            SheetSpec(
                name = sanitizeSheetName("PM Visitors $year"),
                rows = buildVisitorRows(visitors).map { RowData(it) },
                colWidths = visitorColumnWidths()
            ),
            SheetSpec(
                name = "Maintenance Log",
                rows = buildMaintenanceRows(maintenance).map { RowData(it) }
            ),
            SheetSpec(
                name = "Work Orders",
                rows = buildWorkOrderRows(workOrders).map { RowData(it) },
                colWidths = workOrderColumnWidths()
            ),
            buildSportsSheetSpec(sanitizeSheetName(monthLabel), sports, headerLogoJpegBytes, sheetIndex = 7)
        )
        writeXlsxPackage(output, sheets)
    }

    fun writeKeyRegisterXlsx(
        output: OutputStream,
        keys: List<KeyRegisterEntity>,
        sheetTitle: String = "Key Register",
        headerLogoJpegBytes: ByteArray? = null
    ) {
        writeXlsxPackage(
            output,
            listOf(
                buildKeySheetSpec(sanitizeSheetName(sheetTitle), keys, headerLogoJpegBytes, sheetIndex = 1)
            )
        )
    }

    fun writeVisitorsXlsx(
        output: OutputStream,
        visitors: List<VisitorDayEntity>,
        sheetTitle: String = "PM Visitors ${OpsDateTime.currentYear()}",
        summaryLabel: String = "SUM (All Months)"
    ) {
        writeXlsxPackage(
            output,
            listOf(
                SheetSpec(
                    name = sanitizeSheetName(sheetTitle),
                    rows = buildVisitorRows(visitors, summaryLabel).map { RowData(it) },
                    colWidths = visitorColumnWidths()
                )
            )
        )
    }

    fun writeSportsXlsx(
        output: OutputStream,
        sports: List<SportsBookingEntity>,
        sheetTitle: String = OpsDateTime.currentMonthLabel(),
        headerLogoJpegBytes: ByteArray? = null
    ) {
        writeXlsxPackage(
            output,
            listOf(
                buildSportsSheetSpec(sanitizeSheetName(sheetTitle), sports, headerLogoJpegBytes, sheetIndex = 1)
            )
        )
    }

    fun writeVisitorsAndMaintenanceXlsx(
        output: OutputStream,
        visitors: List<VisitorDayEntity>,
        maintenance: List<MaintenanceRequestEntity>
    ) {
        val year = OpsDateTime.currentYear()
        writeXlsxPackage(
            output,
            listOf(
                SheetSpec(
                    name = sanitizeSheetName("PM Visitors $year"),
                    rows = buildVisitorRows(visitors).map { RowData(it) },
                    colWidths = visitorColumnWidths()
                ),
                SheetSpec(
                    name = "Maintenance Log",
                    rows = buildMaintenanceRows(maintenance).map { RowData(it) },
                    colWidths = listOf(
                        ColumnWidthSpec(1, 1, 8.0),
                        ColumnWidthSpec(2, 2, 14.0),
                        ColumnWidthSpec(3, 4, 20.0),
                        ColumnWidthSpec(5, 7, 18.0),
                        ColumnWidthSpec(8, 8, 38.0)
                    )
                )
            )
        )
    }

    /**
     * Generates a structured Building Inspection .xlsx workbook grouped by inspection Area,
     * embedding each photo directly inside Column F of its corresponding Excel row via DrawingML.
     */
    fun writeInspectionReportXlsx(
        output: OutputStream,
        buildingName: String,
        inspectionDate: String,
        inspectorName: String,
        items: List<InspectionExportItem>
    ) {
        val grouped = items.groupBy { it.area.trim() }
        val rows = mutableListOf<RowData>()
        val placements = mutableListOf<DrawingImagePlacement>()

        rows.add(
            RowData(
                cells = listOf(
                    StyledCell("Masaken Mesaimeer Inspection", styleId = STYLE_HEADER),
                    StyledCell(buildingName.trim(), styleId = STYLE_HEADER),
                    StyledCell("Date: ${OpsDateTime.formatForDisplay(inspectionDate)}", styleId = STYLE_HEADER),
                    StyledCell("Inspector: ${inspectorName.trim()}", styleId = STYLE_HEADER),
                    StyledCell("Items: ${items.size}", styleId = STYLE_HEADER),
                    StyledCell("Photos Embedded in Column F", styleId = STYLE_HEADER)
                ),
                heightPt = 24.0
            )
        )
        rows.add(
            RowData(
                cells = listOf(
                    "Item #",
                    "Area / Zone",
                    "Inspection Finding",
                    "Severity",
                    "Action Required",
                    "Photo"
                ).map { StyledCell(it, styleId = STYLE_HEADER) },
                heightPt = 22.0
            )
        )

        var itemNumber = 1
        var mediaIndex = 1

        grouped.forEach { (areaName, areaItems) ->
            areaItems.forEach { item ->
                val rowIdxOneBased = rows.size + 1
                val severityLower = item.severity.trim().lowercase(Locale.ROOT)
                val sevStyle = when {
                    severityLower.contains("urgent") || severityLower.contains("critical") || severityLower.contains("fail") -> STYLE_RED_ALERT
                    severityLower.contains("minor") || severityLower.contains("warn") || severityLower.contains("follow") -> STYLE_MOVE_IN_AMBER
                    else -> STYLE_RETURNED
                }
                val bytes = item.jpegBytes?.takeIf { it.isNotEmpty() }
                val hasPhoto = bytes != null
                if (bytes != null) {
                    val safeArea = areaName.ifBlank { "Area" }.replace(" ", "_")
                    placements.add(
                        DrawingImagePlacement(
                            rowZeroBased = rowIdxOneBased - 1,
                            colZeroBased = 5, // Column F (0-indexed 5)
                            relId = "rId$mediaIndex",
                            zipMediaPath = "xl/media/image$mediaIndex.jpg",
                            relTargetPath = "../media/image$mediaIndex.jpg",
                            name = "Inspection_${itemNumber}_$safeArea",
                            jpegBytes = bytes
                        )
                    )
                    mediaIndex++
                }
                rows.add(
                    RowData(
                        cells = listOf(
                            StyledCell(itemNumber.toString(), isNumber = true),
                            StyledCell(areaName),
                            StyledCell(item.finding.trim()),
                            StyledCell(item.severity.trim(), styleId = sevStyle),
                            StyledCell(item.actionRequired.trim()),
                            StyledCell(if (hasPhoto) "" else "No photo attached")
                        ),
                        heightPt = if (hasPhoto) 108.0 else 22.0
                    )
                )
                itemNumber++
            }
        }

        val colWidths = listOf(
            ColumnWidthSpec(1, 1, 9.0),
            ColumnWidthSpec(2, 2, 22.0),
            ColumnWidthSpec(3, 3, 38.0),
            ColumnWidthSpec(4, 4, 14.0),
            ColumnWidthSpec(5, 5, 34.0),
            ColumnWidthSpec(6, 6, 30.0)
        )

        writeXlsxPackage(
            output,
            listOf(
                SheetSpec(
                    name = "Inspection Report",
                    rows = rows,
                    colWidths = colWidths,
                    images = placements
                )
            )
        )
    }

    private fun buildKeySheetSpec(
        sheetName: String,
        keys: List<KeyRegisterEntity>,
        headerLogoJpegBytes: ByteArray?,
        sheetIndex: Int
    ): SheetSpec {
        val logoBytes = headerLogoJpegBytes?.takeIf { it.isNotEmpty() }
        val logoLabel = if (logoBytes == null) "وصيف\nWaseef" else ""

        val row1 = RowData(
            cells = listOf(
                StyledCell(logoLabel, styleId = STYLE_TPL_LOGO_BOX),
                StyledCell("", styleId = STYLE_TPL_LOGO_BOX),
                StyledCell("Property Management Department", styleId = STYLE_TPL_HEADER_TITLE)
            ) + List(10) { StyledCell("", styleId = STYLE_TPL_HEADER_TITLE) },
            heightPt = 22.0
        )
        val row2 = RowData(
            cells = listOf(
                StyledCell("", styleId = STYLE_TPL_LOGO_BOX),
                StyledCell("", styleId = STYLE_TPL_LOGO_BOX),
                StyledCell("Key / Access Card Register", styleId = STYLE_TPL_HEADER_TITLE)
            ) + List(10) { StyledCell("", styleId = STYLE_TPL_HEADER_TITLE) },
            heightPt = 22.0
        )
        val row3 = RowData(
            cells = listOf(
                StyledCell("Property", styleId = STYLE_TPL_META_LABEL),
                StyledCell("", styleId = STYLE_TPL_META_LABEL),
                StyledCell("MASAKEN MESAIMEER", styleId = STYLE_TPL_META_VALUE)
            ) + List(6) { StyledCell("", styleId = STYLE_TPL_META_VALUE) } + listOf(
                StyledCell("Portfolio", styleId = STYLE_TPL_META_LABEL),
                StyledCell("A", styleId = STYLE_TPL_META_VALUE),
                StyledCell("", styleId = STYLE_TPL_META_VALUE),
                StyledCell("", styleId = STYLE_TPL_META_VALUE)
            ),
            heightPt = 20.0
        )
        val row4 = RowData(
            cells = listOf(
                StyledCell("Location", styleId = STYLE_TPL_META_LABEL),
                StyledCell("", styleId = STYLE_TPL_META_LABEL),
                StyledCell("MESAIMEER ABU HAMOR", styleId = STYLE_TPL_META_VALUE)
            ) + List(6) { StyledCell("", styleId = STYLE_TPL_META_VALUE) } + listOf(
                StyledCell("PM", styleId = STYLE_TPL_META_LABEL),
                StyledCell("MASAKEN MESAIMEER", styleId = STYLE_TPL_META_VALUE),
                StyledCell("", styleId = STYLE_TPL_META_VALUE),
                StyledCell("", styleId = STYLE_TPL_META_VALUE)
            ),
            heightPt = 20.0
        )
        val headerRow = RowData(
            cells = listOf(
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
            ).map { StyledCell(it, styleId = STYLE_TPL_COL_HEADER) },
            heightPt = 30.0
        )
        val hintRow = RowData(
            cells = listOf(
                "",
                "[dd/mm/yyyy]",
                "[time]",
                "[unit number]",
                "",
                "Move-in, Maintenance, Security, View, Refurbishment, Move-out",
                "Employee number",
                "T-code/Employee Number",
                "[dd/mm/yyyy]",
                "[time]",
                "",
                "",
                ""
            ).map { StyledCell(it, styleId = STYLE_TPL_SUB_HINT) },
            heightPt = 26.0
        )

        val dataRows = keys.sortedBy { it.si }.map { k ->
            val rowStyle = when {
                k.isUnreturnedAlert -> STYLE_TPL_RED_ALERT
                k.status.equals(com.example.data.db.KeyStatus.ISSUED_TO_TENANT, ignoreCase = true) ||
                    k.isMoveInPendingTCode -> STYLE_TPL_AMBER
                k.status.equals(com.example.data.db.KeyStatus.RETURNED, ignoreCase = true) -> STYLE_TPL_RETURNED
                else -> STYLE_TPL_DATA
            }
            val commentsText = buildTemplateComments(k)
            RowData(
                cells = listOf(
                    StyledCell(k.si.toString(), isNumber = true, styleId = rowStyle),
                    StyledCell(OpsDateTime.formatForDisplay(k.dateOut), styleId = rowStyle),
                    StyledCell(OpsDateTime.formatTimeAmPm(k.timeOut), styleId = rowStyle),
                    StyledCell(k.flatUnitLocation, styleId = rowStyle),
                    StyledCell(k.keyCardType, styleId = rowStyle),
                    StyledCell(k.purpose, styleId = rowStyle),
                    StyledCell(k.issuedBy, styleId = rowStyle),
                    StyledCell(k.issuedTo, styleId = rowStyle),
                    StyledCell(OpsDateTime.formatForDisplay(k.dateIn), styleId = rowStyle),
                    StyledCell(OpsDateTime.formatTimeAmPm(k.timeIn), styleId = rowStyle),
                    StyledCell("", styleId = rowStyle),
                    StyledCell("", styleId = rowStyle),
                    StyledCell(commentsText, styleId = rowStyle)
                ),
                heightPt = 20.0
            )
        }

        val images = if (logoBytes != null) {
            listOf(
                DrawingImagePlacement(
                    rowZeroBased = 0,
                    colZeroBased = 0,
                    rowEndZeroBased = 2,
                    colEndZeroBased = 2,
                    relId = "rId1",
                    zipMediaPath = "xl/media/sheet${sheetIndex}_waseef_logo.jpg",
                    relTargetPath = "../media/sheet${sheetIndex}_waseef_logo.jpg",
                    name = "Waseef_Logo",
                    jpegBytes = logoBytes
                )
            )
        } else {
            emptyList()
        }

        return SheetSpec(
            name = sheetName,
            rows = listOf(row1, row2, row3, row4, headerRow, hintRow) + dataRows,
            colWidths = keyColumnWidths(),
            images = images,
            mergedCells = listOf(
                "A1:B2",
                "C1:M1",
                "C2:M2",
                "A3:B3",
                "C3:I3",
                "K3:M3",
                "A4:B4",
                "C4:I4",
                "K4:M4"
            )
        )
    }

    private fun buildTemplateComments(k: KeyRegisterEntity): String {
        val remarks = k.remarks.trim()
        val qid = k.qidOrNote.trim()
        val status = k.status.trim()
        val parts = mutableListOf<String>()
        if (remarks.isNotBlank()) parts.add(remarks)
        if (qid.isNotBlank() && !remarks.contains(qid, ignoreCase = true)) {
            parts.add("Ref: $qid")
        }
        val joinedSoFar = parts.joinToString(" • ")
        if (status.isNotBlank() && !joinedSoFar.contains(status, ignoreCase = true)) {
            val statusCoveredByReturnedRemark =
                status.equals(com.example.data.db.KeyStatus.RETURNED, ignoreCase = true) &&
                    Regex("""\bkeys?\s+returned\b""", RegexOption.IGNORE_CASE).containsMatchIn(joinedSoFar)
            val statusCoveredByIssuedRemark =
                status.equals(com.example.data.db.KeyStatus.NOT_YET_RETURNED, ignoreCase = true) &&
                    joinedSoFar.contains("not yet returned", ignoreCase = true)
            if (!statusCoveredByReturnedRemark && !statusCoveredByIssuedRemark) {
                parts.add(status)
            }
        }
        return parts.joinToString(" • ")
    }

    private fun buildVisitorRows(
        visitors: List<VisitorDayEntity>,
        summaryLabel: String = "SUM (All Months)"
    ): List<List<StyledCell>> {
        val todayIso = OpsDateTime.todayIso()
        val visibleVisitors = visitors.filterNot { it.isUnreachedEmptyFutureDay(todayIso) }
        val headers = listOf("Date", "Number of Visitors", "Apartment Viewing", "Flat Details", "Notes")
            .map { StyledCell(it, styleId = STYLE_HEADER) }
        val rows = visibleVisitors.sortedBy { it.dateIso }.map { v ->
            listOf(
                StyledCell(OpsDateTime.formatForDisplay(v.dateIso).ifBlank { v.displayDate }),
                StyledCell(v.visitorCount.toString(), isNumber = true),
                StyledCell(v.viewingCount.toString(), isNumber = true),
                StyledCell(v.flatDetails),
                StyledCell(v.notes)
            )
        }
        val totalVisitors = visibleVisitors.sumOf { it.visitorCount }
        val totalViewings = visibleVisitors.sumOf { it.viewingCount }
        val summaryRow = listOf(
            StyledCell(summaryLabel, styleId = STYLE_HEADER),
            StyledCell(totalVisitors.toString(), isNumber = true, styleId = STYLE_HEADER),
            StyledCell(totalViewings.toString(), isNumber = true, styleId = STYLE_HEADER),
            StyledCell("", styleId = STYLE_HEADER),
            StyledCell("", styleId = STYLE_HEADER)
        )
        return listOf(headers) + rows + listOf(summaryRow)
    }

    private fun buildSpareKeyRows(spareKeys: List<SpareKeyInventoryEntity>): List<List<StyledCell>> {
        val headers = listOf(
            "Unit / Flat", "Office Spare Keys", "Last Movement", "Last Delta", "Related Key SI", "Notes"
        ).map { StyledCell(it, styleId = STYLE_HEADER) }
        val rows = spareKeys.sortedBy { it.unitCode }.map { s ->
            val rowStyle = when {
                s.officeKeyCount <= 0 -> STYLE_DEFAULT
                s.officeKeyCount == 1 -> STYLE_MOVE_IN_AMBER
                else -> STYLE_DEFAULT
            }
            listOf(
                StyledCell(s.unitCode, styleId = rowStyle),
                StyledCell(s.officeKeyCount.toString(), isNumber = true, styleId = rowStyle),
                StyledCell(s.lastMovementType, styleId = rowStyle),
                StyledCell(s.lastKeyDelta.toString(), isNumber = true, styleId = rowStyle),
                StyledCell(s.lastRelatedKeySi?.toString().orEmpty(), isNumber = s.lastRelatedKeySi != null, styleId = rowStyle),
                StyledCell(s.notes, styleId = rowStyle)
            )
        }
        return listOf(headers) + rows
    }

    private fun buildKahramaaRows(accounts: List<KahramaaAccountEntity>): List<List<StyledCell>> {
        val headers = listOf(
            "Unit / Flat", "Kahramaa No.", "Electricity Meter", "Water Meter", "Account Holder", "Status", "Notes"
        ).map { StyledCell(it, styleId = STYLE_HEADER) }
        val rows = accounts.sortedBy { it.unitCode }.map { km ->
            val rowStyle = if (km.hasReviewFlag) STYLE_MOVE_IN_AMBER else STYLE_DEFAULT
            listOf(
                StyledCell(km.unitCode, styleId = rowStyle),
                StyledCell(km.kahramaaNumber, styleId = rowStyle),
                StyledCell(km.electricityMeterNumber, styleId = rowStyle),
                StyledCell(km.waterMeterNumber, styleId = rowStyle),
                StyledCell(km.accountHolderName, styleId = rowStyle),
                StyledCell(km.status, styleId = rowStyle),
                StyledCell(km.notes, styleId = rowStyle)
            )
        }
        return listOf(headers) + rows
    }

    private fun buildMaintenanceRows(items: List<MaintenanceRequestEntity>): List<List<StyledCell>> {
        val headers = listOf(
            "SN", "Date", "Names", "Phone Number", "Work Order Number",
            "Q.I.D Number", "Flat Details", "Maintenance Request Details"
        ).map { StyledCell(it, styleId = STYLE_HEADER) }

        val rows = items.sortedBy { it.sn }.map { m ->
            listOf(
                StyledCell(m.sn.toString(), isNumber = true),
                StyledCell(OpsDateTime.formatForDisplay(m.date)),
                StyledCell(m.names),
                StyledCell(m.phoneNumber),
                StyledCell(m.workOrderNumber),
                StyledCell(m.qidNumber),
                StyledCell(m.flatDetails),
                StyledCell(m.requestDetails)
            )
        }
        return listOf(headers) + rows
    }

    private fun buildWorkOrderRows(items: List<WorkOrderEntity>): List<List<StyledCell>> {
        val headers = listOf(
            "SN", "WO No.", "Date", "Category", "Flat / Unit", "Tenant Name",
            "Phone", "QID", "Description", "Requested Via",
            "PM Rep", "PM Signed", "PM Sign Date",
            "Tenant Signed", "Tenant Sign Date",
            "Handed To", "Handed Over", "Handover Date", "Status", "Remarks"
        ).map { StyledCell(it, styleId = STYLE_HEADER) }

        val rows = items.sortedBy { it.sn }.map { wo ->
            val rowStyle = when {
                wo.isClosed -> STYLE_RETURNED
                !wo.pmSigned || !wo.tenantSigned -> STYLE_MOVE_IN_AMBER
                else -> STYLE_DEFAULT
            }
            listOf(
                StyledCell(wo.sn.toString(), isNumber = true, styleId = rowStyle),
                StyledCell(wo.workOrderNumber, styleId = rowStyle),
                StyledCell(OpsDateTime.formatForDisplay(wo.requestDate), styleId = rowStyle),
                StyledCell(wo.category, styleId = rowStyle),
                StyledCell(wo.flatUnitLocation, styleId = rowStyle),
                StyledCell(wo.tenantName, styleId = rowStyle),
                StyledCell(wo.phoneNumber, styleId = rowStyle),
                StyledCell(wo.qidNumber, styleId = rowStyle),
                StyledCell(wo.description, styleId = rowStyle),
                StyledCell(wo.requestedVia, styleId = rowStyle),
                StyledCell(wo.pmRepName, styleId = rowStyle),
                StyledCell(if (wo.pmSigned) "YES" else "NO", styleId = rowStyle),
                StyledCell(OpsDateTime.formatForDisplay(wo.pmSignedDate), styleId = rowStyle),
                StyledCell(if (wo.tenantSigned) "YES" else "NO", styleId = rowStyle),
                StyledCell(OpsDateTime.formatForDisplay(wo.tenantSignedDate), styleId = rowStyle),
                StyledCell(wo.handedToName, styleId = rowStyle),
                StyledCell(if (wo.handedOver) "YES" else "NO", styleId = rowStyle),
                StyledCell(OpsDateTime.formatForDisplay(wo.handedOverDate), styleId = rowStyle),
                StyledCell(if (wo.isClosed) "DONE (CLOSED)" else wo.lifecycleStage.label.uppercase(Locale.US), styleId = rowStyle),
                StyledCell(wo.remarks, styleId = rowStyle)
            )
        }
        return listOf(headers) + rows
    }

    private fun buildSportsSheetSpec(
        sheetName: String,
        bookings: List<SportsBookingEntity>,
        headerLogoJpegBytes: ByteArray? = null,
        sheetIndex: Int = 1
    ): SheetSpec {
        val reportMonthLabel = sheetName
            .trim()
            .ifBlank { OpsDateTime.currentMonthLabel() }
            .uppercase(Locale.ROOT)
            .replace(Regex("\\s+"), "-")
        val bannerTitle = "MASAKEN MESAIMEER PADEL AND FOOT BALL COURT MONTHLY REPORT FOR $reportMonthLabel"

        val spacerRow = RowData(cells = emptyList(), heightPt = 10.0)
        val bannerRow = RowData(
            cells = listOf(StyledCell(bannerTitle, styleId = STYLE_SPORTS_BANNER)) +
                List(9) { StyledCell("", styleId = STYLE_SPORTS_BANNER) },
            heightPt = 28.0
        )
        val headerRow = RowData(
            cells = listOf(
                "SN", "SPORT", "DATE", "TIME", "NAME", "UNIT DETAILS",
                "DISCOUNT", "REFERENCE NO", "DURATION PLAYED", "REMARKS"
            ).map { StyledCell(it, styleId = STYLE_SPORTS_HEADER) },
            heightPt = 24.0
        )

        val sorted = bookings.sortedBy { it.sn }
        val dataRows = sorted.map { b ->
            RowData(
                cells = listOf(
                    StyledCell(b.sn.toString(), isNumber = true, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.sport, styleId = STYLE_SPORTS_DATA),
                    StyledCell(OpsDateTime.formatForDisplay(b.date), styleId = STYLE_SPORTS_DATA),
                    StyledCell(OpsDateTime.formatTimeAmPm(b.time), styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.name, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.unitDetails, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.discount, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.referenceNo, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.durationPlayed.toString(), isNumber = true, styleId = STYLE_SPORTS_DATA),
                    StyledCell(b.remarks, styleId = STYLE_SPORTS_DATA)
                ),
                heightPt = 20.0
            )
        }

        val fbCount = sorted.count { it.sport.equals("FOOTBALL", ignoreCase = true) }
        val pdCount = sorted.count { it.sport.equals("PADEL", ignoreCase = true) }
        val totalHours = sorted.sumOf { it.durationPlayed }
        val summaryRow = RowData(
            cells = listOf(
                StyledCell("TOTAL", styleId = STYLE_TPL_SUMMARY),
                StyledCell("$fbCount Football / $pdCount Padel", styleId = STYLE_TPL_SUMMARY),
                StyledCell("${sorted.size} bookings", styleId = STYLE_TPL_SUMMARY),
                StyledCell("", styleId = STYLE_TPL_SUMMARY),
                StyledCell("", styleId = STYLE_TPL_SUMMARY),
                StyledCell("", styleId = STYLE_TPL_SUMMARY),
                StyledCell("", styleId = STYLE_TPL_SUMMARY),
                StyledCell("", styleId = STYLE_TPL_SUMMARY),
                StyledCell(String.format(Locale.US, "%.1f", totalHours), isNumber = true, styleId = STYLE_TPL_SUMMARY),
                StyledCell("hrs total", styleId = STYLE_TPL_SUMMARY)
            ),
            heightPt = 22.0
        )

        return SheetSpec(
            name = sheetName,
            rows = listOf(spacerRow, bannerRow, headerRow) + dataRows + listOf(summaryRow),
            colWidths = sportsColumnWidths(),
            mergedCells = listOf("A2:J2")
        )
    }

    private fun keyColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 7.0),
        ColumnWidthSpec(2, 2, 14.0),
        ColumnWidthSpec(3, 3, 14.0),
        ColumnWidthSpec(4, 4, 15.0),
        ColumnWidthSpec(5, 5, 22.0),
        ColumnWidthSpec(6, 6, 26.0),
        ColumnWidthSpec(7, 7, 18.0),
        ColumnWidthSpec(8, 8, 22.0),
        ColumnWidthSpec(9, 9, 14.0),
        ColumnWidthSpec(10, 10, 14.0),
        ColumnWidthSpec(11, 11, 20.0),
        ColumnWidthSpec(12, 12, 20.0),
        ColumnWidthSpec(13, 13, 30.0)
    )

    private fun visitorColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 15.0),
        ColumnWidthSpec(2, 3, 18.0),
        ColumnWidthSpec(4, 4, 28.0),
        ColumnWidthSpec(5, 5, 24.0)
    )

    private fun sportsColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 8.0),
        ColumnWidthSpec(2, 2, 15.0),
        ColumnWidthSpec(3, 3, 14.0),
        ColumnWidthSpec(4, 4, 20.0),
        ColumnWidthSpec(5, 5, 24.0),
        ColumnWidthSpec(6, 6, 18.0),
        ColumnWidthSpec(7, 8, 16.0),
        ColumnWidthSpec(9, 9, 16.0),
        ColumnWidthSpec(10, 10, 26.0)
    )

    private fun spareKeyColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 16.0),
        ColumnWidthSpec(2, 2, 18.0),
        ColumnWidthSpec(3, 4, 16.0),
        ColumnWidthSpec(5, 5, 16.0),
        ColumnWidthSpec(6, 6, 32.0)
    )

    private fun kahramaaColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 16.0),
        ColumnWidthSpec(2, 4, 20.0),
        ColumnWidthSpec(5, 5, 24.0),
        ColumnWidthSpec(6, 6, 16.0),
        ColumnWidthSpec(7, 7, 30.0)
    )

    private fun workOrderColumnWidths(): List<ColumnWidthSpec> = listOf(
        ColumnWidthSpec(1, 1, 8.0),
        ColumnWidthSpec(2, 3, 14.0),
        ColumnWidthSpec(4, 4, 24.0),
        ColumnWidthSpec(5, 8, 18.0),
        ColumnWidthSpec(9, 9, 36.0),
        ColumnWidthSpec(10, 18, 16.0),
        ColumnWidthSpec(19, 19, 28.0)
    )

    private fun sanitizeSheetName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/*?:\\[\\]]"), "-").trim()
        return cleaned.take(31).ifBlank { "Sheet1" }
    }

    private fun writeXlsxPackage(output: OutputStream, sheets: List<SheetSpec>) {
        val drawingSheetIndices = mutableListOf<Int>()
        sheets.forEachIndexed { idx, spec ->
            if (spec.images.isNotEmpty()) {
                drawingSheetIndices.add(idx + 1)
            }
        }

        ZipOutputStream(output).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", buildContentTypesXml(sheets.size, drawingSheetIndices))
            writeZipEntry(zip, "_rels/.rels", rootRelsXml())
            writeZipEntry(zip, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
            writeZipEntry(zip, "xl/workbook.xml", buildWorkbookXml(sheets.map { it.name }))
            writeZipEntry(zip, "xl/styles.xml", buildStylesXml())

            val writtenMediaPaths = mutableSetOf<String>()
            sheets.forEachIndexed { idx, spec ->
                val sheetNum = idx + 1
                val hasDrawings = spec.images.isNotEmpty()
                writeZipEntry(
                    zip,
                    "xl/worksheets/sheet$sheetNum.xml",
                    buildWorksheetXml(spec.rows, spec.colWidths, hasDrawings, spec.mergedCells)
                )
                if (hasDrawings) {
                    writeZipEntry(
                        zip,
                        "xl/worksheets/_rels/sheet$sheetNum.xml.rels",
                        buildSheetDrawingRelsXml(sheetNum)
                    )
                    writeZipEntry(
                        zip,
                        "xl/drawings/drawing$sheetNum.xml",
                        buildDrawingXml(spec.images)
                    )
                    writeZipEntry(
                        zip,
                        "xl/drawings/_rels/drawing$sheetNum.xml.rels",
                        buildDrawingRelsXml(spec.images)
                    )
                    spec.images.forEach { placement ->
                        if (writtenMediaPaths.add(placement.zipMediaPath)) {
                            writeZipBinaryEntry(zip, placement.zipMediaPath, placement.jpegBytes)
                        }
                    }
                }
            }
        }
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun writeZipBinaryEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun buildContentTypesXml(sheetCount: Int, drawingSheetIndices: List<Int>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        if (drawingSheetIndices.isNotEmpty()) {
            append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
        }
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        for (i in 1..sheetCount) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        for (d in drawingSheetIndices) {
            append("""<Override PartName="/xl/drawings/drawing$d.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun rootRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

    private fun buildWorkbookRelsXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("""</Relationships>""")
    }

    private fun buildWorkbookXml(sheetNames: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("""<sheets>""")
        sheetNames.forEachIndexed { idx, name ->
            append("""<sheet name="${escapeXml(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
        }
        append("""</sheets></workbook>""")
    }

    private fun buildStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="12">
    <font><sz val="11"/><color rgb="FF111827"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF991B1B"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF92400E"/><name val="Calibri"/></font>
    <font><b/><sz val="12"/><color rgb="FF111827"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF111827"/><name val="Calibri"/></font>
    <font><sz val="9"/><color rgb="FFDC2626"/><name val="Calibri"/></font>
    <font><sz val="10"/><color rgb="FF111827"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF991B1B"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF92400E"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF1D3E6E"/><name val="Calibri"/></font>
  </fonts>
  <fills count="10">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0F172A"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFCDD2"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFECFDF5"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEF3C7"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFFFFF"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF9BC2E6"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFB4C6E7"/></patternFill></fill>
  </fills>
  <borders count="3">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border><left style="thin"><color rgb="FF000000"/></left><right style="thin"><color rgb="FF000000"/></right><top style="thin"><color rgb="FF000000"/></top><bottom style="thin"><color rgb="FF000000"/></bottom><diagonal/></border>
    <border><left style="thin"><color rgb="FF64748B"/></left><right style="thin"><color rgb="FF64748B"/></right><top style="thin"><color rgb="FF64748B"/></top><bottom style="thin"><color rgb="FF64748B"/></bottom><diagonal/></border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="19">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="2" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="4" borderId="0" xfId="0" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="3" fillId="5" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="4" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="5" fillId="7" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="5" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="5" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="6" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="7" fillId="6" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="8" fillId="3" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="7" fillId="4" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="9" fillId="5" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="10" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="11" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="4" fillId="8" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="5" fillId="9" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="7" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
  </cellXfs>
</styleSheet>"""

    private fun buildWorksheetXml(
        rows: List<RowData>,
        colWidths: List<ColumnWidthSpec>,
        hasDrawings: Boolean,
        mergedCells: List<String> = emptyList()
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        if (hasDrawings) {
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        } else {
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        }
        if (colWidths.isNotEmpty()) {
            append("""<cols>""")
            colWidths.forEach { w ->
                append("""<col min="${w.minCol}" max="${w.maxCol}" width="${w.width}" customWidth="1"/>""")
            }
            append("""</cols>""")
        }
        append("""<sheetData>""")
        rows.forEachIndexed { rowIdx, rowData ->
            val r = rowIdx + 1
            if (rowData.heightPt != null) {
                append("""<row r="$r" ht="${rowData.heightPt}" customHeight="1">""")
            } else {
                append("""<row r="$r">""")
            }
            rowData.cells.forEachIndexed { colIdx, cell ->
                val ref = "${colLetter(colIdx)}$r"
                val numVal = cell.value.toDoubleOrNull()
                if (cell.isNumber && numVal != null) {
                    append("""<c r="$ref" s="${cell.styleId}"><v>${cell.value}</v></c>""")
                } else {
                    append("""<c r="$ref" s="${cell.styleId}" t="inlineStr"><is><t>${escapeXml(cell.value)}</t></is></c>""")
                }
            }
            append("""</row>""")
        }
        append("""</sheetData>""")
        if (mergedCells.isNotEmpty()) {
            append("""<mergeCells count="${mergedCells.size}">""")
            mergedCells.forEach { ref ->
                append("""<mergeCell ref="$ref"/>""")
            }
            append("""</mergeCells>""")
        }
        if (hasDrawings) {
            append("""<drawing r:id="rId1"/>""")
        }
        append("""</worksheet>""")
    }

    private fun buildSheetDrawingRelsXml(sheetNum: Int): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing$sheetNum.xml"/>""" +
            """</Relationships>"""

    private fun buildDrawingRelsXml(images: List<DrawingImagePlacement>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        images.forEach { p ->
            append("""<Relationship Id="${p.relId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="${p.relTargetPath}"/>""")
        }
        append("""</Relationships>""")
    }

    private fun buildDrawingXml(images: List<DrawingImagePlacement>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        images.forEachIndexed { idx, p ->
            val picId = idx + 1
            // Two-cell anchor keeping logo/photo cleanly padded inside target Excel cells
            append("""<xdr:twoCellAnchor editAs="oneCell">""")
            append("""<xdr:from><xdr:col>${p.colZeroBased}</xdr:col><xdr:colOff>38100</xdr:colOff><xdr:row>${p.rowZeroBased}</xdr:row><xdr:rowOff>38100</xdr:rowOff></xdr:from>""")
            append("""<xdr:to><xdr:col>${p.colEndZeroBased}</xdr:col><xdr:colOff>-38100</xdr:colOff><xdr:row>${p.rowEndZeroBased}</xdr:row><xdr:rowOff>-38100</xdr:rowOff></xdr:to>""")
            append("""<xdr:pic>""")
            append("""<xdr:nvPicPr><xdr:cNvPr id="$picId" name="${escapeXml(p.name)}"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr>""")
            append("""<xdr:blipFill><a:blip r:embed="${p.relId}"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>""")
            append("""<xdr:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr>""")
            append("""</xdr:pic>""")
            append("""<xdr:clientData/>""")
            append("""</xdr:twoCellAnchor>""")
        }
        append("""</xdr:wsDr>""")
    }

    private fun colLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private data class StyleDateInfo(
        val dateStyleIds: Set<Int> = emptySet(),
        val timeStyleIds: Set<Int> = emptySet()
    )

    private data class ParsedXlsxEntries(
        val sharedStrings: List<String>,
        val sheetNameByPath: Map<String, String>,
        val sheetPaths: List<String>,
        val entries: Map<String, ByteArray>,
        val styleDateInfo: StyleDateInfo = StyleDateInfo()
    )

    private data class ParsedWorksheetData(
        val rows: List<List<String>>,
        val mergedHints: List<String>
    )

    private fun readZipEntries(input: InputStream): ParsedXlsxEntries {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            var entryCount = 0
            var totalBytes = 0L
            while (entry != null) {
                val entryName = entry.name
                if (entryName.startsWith("/") || entryName.startsWith("\\") || entryName.contains("..")) {
                    throw IllegalArgumentException("Unsafe archive path detected in workbook.")
                }
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("Workbook archive contains too many entries.")
                }
                if (!entry.isDirectory) {
                    val (bytes, nextTotal) = readZipEntryBounded(zip, totalBytes)
                    totalBytes = nextTotal
                    entries[entryName] = bytes
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val sharedStrings = entries.entries
            .firstOrNull { it.key.equals("xl/sharedStrings.xml", ignoreCase = true) }
            ?.value
            ?.let(::parseSharedStrings)
            ?: emptyList()
        val styleDateInfo = entries.entries
            .firstOrNull { it.key.equals("xl/styles.xml", ignoreCase = true) }
            ?.value
            ?.let(::parseStylesXml)
            ?: StyleDateInfo()
        val sheetNameByPath = parseWorkbookSheetNames(entries)
        val sheetPaths = entries.keys
            .filter {
                val lower = it.lowercase(Locale.ROOT)
                lower.startsWith("xl/worksheets/") && lower.endsWith(".xml") && !lower.contains("/_rels/")
            }
            .sortedWith(
                compareBy<String> { path ->
                    Regex("""(\d+)\.xml$""", RegexOption.IGNORE_CASE)
                        .find(path)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
                }.thenBy { it.lowercase(Locale.ROOT) }
            )
        return ParsedXlsxEntries(sharedStrings, sheetNameByPath, sheetPaths, entries, styleDateInfo)
    }

    fun inspectXlsxBytes(bytes: ByteArray): List<WorkbookSheetPreview> {
        val parsed = ByteArrayInputStream(bytes).use(::readZipEntries)
        return parsed.sheetPaths.map { path ->
            val sheetBytes = parsed.entries[path] ?: return@map WorkbookSheetPreview(path, "", 0, emptyList())
            val wsData = parseWorksheetWithMerges(sheetBytes, parsed.sharedStrings, parsed.styleDateInfo)
            val rows = wsData.rows
            val sheetName = parsed.sheetNameByPath[path.lowercase(Locale.ROOT)].orEmpty()
            val sampleRows = rows.take(35).map { row ->
                row.take(24).map { cleanCellText(it).take(80) }
            }
            val tailSampleRows = if (rows.size > 35) {
                rows.drop(35)
                    .filter { r -> r.any { it.isNotBlank() } }
                    .takeLast(3)
                    .map { row -> row.take(24).map { cleanCellText(it).take(80) } }
            } else {
                emptyList()
            }
            WorkbookSheetPreview(
                sheetPath = path,
                sheetName = sheetName,
                totalRowCount = rows.size,
                sampleRows = sampleRows,
                tailSampleRows = tailSampleRows,
                mergedHints = wsData.mergedHints
            )
        }
    }

    fun readXlsx(
        input: InputStream,
        targetHint: IngestTarget = IngestTarget.AUTO,
        aiMappings: Map<String, AiSheetMapping> = emptyMap(),
        aiInsights: List<String> = emptyList(),
        aiAnalysisUsed: Boolean = false,
        aiStatusNotice: String = "",
        sheetTargetOverrides: Map<String, IngestTarget> = emptyMap(),
        ignoredSheetPaths: Set<String> = emptySet()
    ): ImportedWorkbookBundle {
        val parsed = readZipEntries(input)
        val entries = parsed.entries
        val sharedStrings = parsed.sharedStrings
        val styleDateInfo = parsed.styleDateInfo
        val sheetNameByPath = parsed.sheetNameByPath
        val sheetPaths = parsed.sheetPaths

        val importedKeys = mutableListOf<KeyRegisterEntity>()
        val seenKeySi = mutableSetOf<Int>()
        val importedVisitors = mutableListOf<VisitorDayEntity>()
        val importedMaintenance = mutableListOf<MaintenanceRequestEntity>()
        val importedSports = mutableListOf<SportsBookingEntity>()
        val importedSpareKeys = mutableListOf<SpareKeyInventoryEntity>()
        val importedKahramaa = mutableListOf<KahramaaAccountEntity>()
        val importedWorkOrders = mutableListOf<WorkOrderEntity>()
        val seenMaintenanceSn = mutableSetOf<Int>()
        var nextMaintSnFallback = 1
        val seenSportsSn = mutableSetOf<Int>()
        var nextSportsSnFallback = 1
        val seenWorkOrderSn = mutableSetOf<Int>()
        var nextWorkOrderSnFallback = 1
        var skippedTest = 0
        val diagnostics = mutableListOf<String>()
        val sheetSummaries = mutableListOf<SheetParseSummary>()

        sheetPaths.forEach { path ->
            val bytes = entries[path] ?: return@forEach
            val wsData = parseWorksheetWithMerges(bytes, sharedStrings, styleDateInfo)
            val rows = wsData.rows
            val sheetName = sheetNameByPath[path.lowercase(Locale.ROOT)].orEmpty()
            val sheetDisplay = if (sheetName.isNotBlank()) "$sheetName (${path.substringAfterLast('/')})" else path.substringAfterLast('/')
            if (rows.isEmpty()) {
                diagnostics.add("$sheetDisplay: empty")
                sheetSummaries.add(
                    SheetParseSummary(
                        sheetPath = path,
                        sheetName = sheetName.ifBlank { path.substringAfterLast('/') },
                        detectedTarget = IngestTarget.AUTO,
                        rowCount = 0,
                        parsedRowsCount = 0,
                        aiUsed = false
                    )
                )
                return@forEach
            }

            val normalizedRows = rows.map { row -> row.map(::normalizeHeaderText) }
            val aiMap = aiMappings[path]
                ?: aiMappings.values.firstOrNull { sheetName.isNotBlank() && it.sheetName.equals(sheetName, ignoreCase = true) }

            val heuristicHeaderIdx = findBestHeaderRowIndex(normalizedRows, sheetName, targetHint)
            val headerIdx = aiMap?.headerRowIndex?.takeIf { it in normalizedRows.indices } ?: heuristicHeaderIdx

            fun buildHeadersAndDataRows(
                baseHeaderIdx: Int,
                explicitDataStartIdx: Int = -1
            ): Pair<List<String>, List<List<String>>> {
                val primary = normalizedRows[baseHeaderIdx]
                val nextIdx = baseHeaderIdx + 1
                val hasSubHeader = nextIdx in normalizedRows.indices && (
                    explicitDataStartIdx > nextIdx || looksLikeSubHeaderRow(primary, normalizedRows[nextIdx])
                    )
                return if (hasSubHeader) {
                    val sub = normalizedRows[nextIdx]
                    val maxCols = maxOf(primary.size, sub.size)
                    val combined = (0 until maxCols).map { col ->
                        val p = primary.getOrElse(col) { "" }
                        val s = sub.getOrElse(col) { "" }
                        when {
                            p.isNotBlank() && s.isNotBlank() && !p.equals(s, ignoreCase = true) -> "$p $s"
                            s.isNotBlank() -> s
                            else -> p
                        }
                    }
                    val startRow = explicitDataStartIdx.takeIf { it > baseHeaderIdx && it <= rows.size } ?: (baseHeaderIdx + 2)
                    combined to rows.drop(startRow)
                } else {
                    val startRow = explicitDataStartIdx.takeIf { it > baseHeaderIdx && it <= rows.size } ?: (baseHeaderIdx + 1)
                    primary to rows.drop(startRow)
                }
            }

            val (headers, dataRows) = buildHeadersAndDataRows(
                baseHeaderIdx = headerIdx,
                explicitDataStartIdx = aiMap?.dataStartRowIndex ?: -1
            )
            val nonBlankHeaders = headers.filter { it.isNotBlank() }.take(8).joinToString(" | ")
            val heuristicHeaders = normalizedRows[heuristicHeaderIdx]
            val heuristicTarget = classifySheetTarget(heuristicHeaders, sheetName, targetHint)
            val userOverride = sheetTargetOverrides[path]
            val isExplicitlyIgnored = path in ignoredSheetPaths

            val classifiedTarget = when {
                isExplicitlyIgnored -> IngestTarget.AUTO
                userOverride != null && userOverride != IngestTarget.AUTO -> userOverride
                targetHint != IngestTarget.AUTO -> {
                    if (aiMap != null && aiMap.detectedTarget == targetHint) aiMap.detectedTarget
                    else if (heuristicTarget == IngestTarget.AUTO) aiMap?.detectedTarget ?: IngestTarget.AUTO
                    else heuristicTarget
                }
                aiMap != null -> aiMap.detectedTarget
                else -> heuristicTarget
            }

            data class SheetExtractBatch(
                val keys: List<KeyRegisterEntity> = emptyList(),
                val visitors: List<VisitorDayEntity> = emptyList(),
                val maintenance: List<MaintenanceRequestEntity> = emptyList(),
                val sports: List<SportsBookingEntity> = emptyList(),
                val spareKeys: List<SpareKeyInventoryEntity> = emptyList(),
                val kahramaa: List<KahramaaAccountEntity> = emptyList(),
                val workOrders: List<WorkOrderEntity> = emptyList(),
                val skippedTest: Int = 0
            ) {
                val totalCount: Int
                    get() = keys.size + visitors.size + maintenance.size + sports.size + spareKeys.size + kahramaa.size + workOrders.size
            }

            fun extractForTarget(
                target: IngestTarget,
                activeAiMap: AiSheetMapping?,
                activeHeaders: List<String>,
                activeDataRows: List<List<String>>
            ): SheetExtractBatch {
                val localKeys = mutableListOf<KeyRegisterEntity>()
                val localSeenSi = seenKeySi.toMutableSet()
                val localVisitors = mutableListOf<VisitorDayEntity>()
                val localMaint = mutableListOf<MaintenanceRequestEntity>()
                val localSeenMaintSn = seenMaintenanceSn.toMutableSet()
                var localMaintFallback = nextMaintSnFallback
                val localSports = mutableListOf<SportsBookingEntity>()
                val localSeenSportsSn = seenSportsSn.toMutableSet()
                var localSportsFallback = nextSportsSnFallback
                val localSpare = mutableListOf<SpareKeyInventoryEntity>()
                val localKahramaa = mutableListOf<KahramaaAccountEntity>()
                val localWorkOrders = mutableListOf<WorkOrderEntity>()
                val localSeenWoSn = seenWorkOrderSn.toMutableSet()
                var localWoFallback = nextWorkOrderSnFallback
                var localSkipped = 0

                when (target) {
                    IngestTarget.KEYS -> {
                        val maxExplicitSi = activeDataRows.mapNotNull { row ->
                            val raw = if (activeAiMap != null && activeAiMap.serialColumnIndex >= 0) cellAt(row, activeAiMap.serialColumnIndex) else findSerialValue(row, activeHeaders)
                            raw.toDoubleOrNull()?.toInt() ?: Regex("""^\d+$""").find(raw)?.value?.toIntOrNull()
                        }.maxOrNull() ?: 0
                        var autoSiCounter = maxOf(maxExplicitSi, localSeenSi.maxOrNull() ?: 0, importedKeys.maxOfOrNull { it.si } ?: 0) + 1
                        activeDataRows.forEach { r ->
                            val siRaw = if (activeAiMap != null && activeAiMap.serialColumnIndex >= 0) cellAt(r, activeAiMap.serialColumnIndex) else findSerialValue(r, activeHeaders)
                            val flat = if (activeAiMap != null && activeAiMap.unitColumnIndex >= 0) cellAt(r, activeAiMap.unitColumnIndex)
                            else colValue(r, activeHeaders, "flat", "unit", "villa", "location", "apartment", "apt")
                            val issuedTo = if (activeAiMap != null && activeAiMap.personColumnIndex >= 0) cellAt(r, activeAiMap.personColumnIndex)
                            else colValue(r, activeHeaders, "issued to", "q-out", "taken by", "recipient")
                            val keyCard = if (activeAiMap != null && activeAiMap.keyCardColumnIndex >= 0) cellAt(r, activeAiMap.keyCardColumnIndex)
                            else colValue(
                                r,
                                activeHeaders,
                                "key / card",
                                "key/card",
                                "key / access card",
                                "key/access card",
                                "access card",
                                "key card",
                                "card type",
                                "key type",
                                "key details"
                            )
                            val dateOutRaw = if (activeAiMap != null && activeAiMap.dateColumnIndex >= 0) cellAt(r, activeAiMap.dateColumnIndex) else findDateOutValue(r, activeHeaders)
                            val outRes = normalizeExcelDateResult(dateOutRaw)
                            val dateInRaw = if (activeAiMap != null && activeAiMap.secondaryDateColumnIndex >= 0) cellAt(r, activeAiMap.secondaryDateColumnIndex) else findDateInValue(r, activeHeaders)
                            val inRes = normalizeExcelDateResult(dateInRaw)
                            val timeOutRaw = if (activeAiMap != null && activeAiMap.timeOutColumnIndex >= 0) cellAt(r, activeAiMap.timeOutColumnIndex) else findTimeOutValue(r, activeHeaders)
                            val timeInRaw = if (activeAiMap != null && activeAiMap.timeInColumnIndex >= 0) cellAt(r, activeAiMap.timeInColumnIndex) else findTimeInValue(r, activeHeaders)
                            val rawStatus = cleanCellText(
                                if (activeAiMap != null && activeAiMap.statusColumnIndex >= 0) cellAt(r, activeAiMap.statusColumnIndex) else colValue(r, activeHeaders, "status")
                            )
                            val effectiveRawStatus = if (isPlaceholderToken(rawStatus)) "" else rawStatus
                            val purpose = if (activeAiMap != null && activeAiMap.detailsColumnIndex >= 0) cellAt(r, activeAiMap.detailsColumnIndex) else colValue(r, activeHeaders, "purpose", "reason")
                            val issuedBy = if (activeAiMap != null && activeAiMap.issuedByColumnIndex >= 0) cellAt(r, activeAiMap.issuedByColumnIndex) else colValue(r, activeHeaders, "issued by", "key issued by")
                            val qidOrNote = if (activeAiMap != null && activeAiMap.qidColumnIndex >= 0) cellAt(r, activeAiMap.qidColumnIndex) else colValue(r, activeHeaders, "qid", "q.i.d", "id or note", "id no")
                            val returnedBy = if (activeAiMap != null && activeAiMap.returnedByColumnIndex >= 0) cellAt(r, activeAiMap.returnedByColumnIndex) else colValue(r, activeHeaders, "returned by", "q-in")
                            val remarks = if (activeAiMap != null && activeAiMap.notesColumnIndex >= 0) cellAt(r, activeAiMap.notesColumnIndex)
                            else colValue(r, activeHeaders, "remarks", "comments", "comment", "notes", "note")

                            val parsedSi = siRaw.toDoubleOrNull()?.toInt()
                                ?: Regex("""^\d+$""").find(siRaw)?.value?.toIntOrNull()
                            val joinedRowLower = r.joinToString(" ") { cleanCellText(it) }.lowercase(Locale.ROOT)
                            if (isTemplatePlaceholderKeyRow(joinedRowLower, dateOutRaw, dateInRaw, issuedTo, flat)) {
                                return@forEach
                            }
                            val nonBlankCoreCount = listOf(flat, issuedTo, outRes.value, keyCard).count { it.isNotBlank() }
                            if (parsedSi == null && nonBlankCoreCount < 2) return@forEach
                            if (nonBlankCoreCount == 0 && purpose.isBlank() && remarks.isBlank()) return@forEach
                            if (joinedRowLower.startsWith("total") || joinedRowLower.startsWith("sum")) return@forEach
                            if (flat.equals("flat / unit / location", ignoreCase = true) ||
                                issuedTo.equals("issued to", ignoreCase = true)
                            ) {
                                return@forEach
                            }

                            val si = if (parsedSi != null && parsedSi > 0 && parsedSi !in localSeenSi) {
                                parsedSi
                            } else {
                                while (autoSiCounter in localSeenSi) autoSiCounter++
                                autoSiCounter
                            }
                            localSeenSi.add(si)
                            if (si >= autoSiCounter) {
                                autoSiCounter = si + 1
                            }
                            val normalizedStatus = if (effectiveRawStatus.isNotBlank()) {
                                val canonical = com.example.data.db.KeyStatus.canonicalOrNull(effectiveRawStatus)
                                if (canonical == com.example.data.db.KeyStatus.ISSUED &&
                                    com.example.data.db.KeyStatus.isMoveInPurpose(purpose)
                                ) {
                                    com.example.data.db.KeyStatus.ISSUED_TO_TENANT
                                } else {
                                    canonical ?: effectiveRawStatus
                                }
                            } else {
                                inferKeyStatusFromRemarksAndReturnDate(
                                    purpose = purpose,
                                    issuedTo = issuedTo,
                                    dateIn = inRes.value,
                                    remarks = remarks
                                )
                            }
                            val statusNeedsReview = normalizedStatus.isBlank() ||
                                !com.example.data.db.KeyStatus.isKnownStatus(normalizedStatus)
                            val rowNeedsReview = statusNeedsReview || flat.isBlank() || issuedTo.isBlank() || outRes.value.isBlank()
                            val explicitWo = if (activeAiMap != null && activeAiMap.workOrderColumnIndex >= 0) {
                                cellAt(r, activeAiMap.workOrderColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "work order", "wo no", "wo#", "w/o")
                            }
                            val linkedWoNo = WorkOrderNumberNormalizer.normalize(explicitWo).ifBlank {
                                WorkOrderNumberNormalizer.extractWorkOrderTokens(purpose, qidOrNote, remarks).firstOrNull().orEmpty()
                            }
                            val entry = KeyRegisterEntity(
                                si = si,
                                dateOut = outRes.value,
                                timeOut = normalizeExcelTime(timeOutRaw),
                                flatUnitLocation = flat,
                                keyCardType = keyCard,
                                purpose = purpose,
                                issuedTo = issuedTo,
                                qidOrNote = qidOrNote,
                                dateIn = inRes.value,
                                timeIn = normalizeExcelTime(timeInRaw),
                                returnedBy = returnedBy,
                                remarks = remarks,
                                status = normalizedStatus,
                                issuedBy = issuedBy,
                                dateNeedsReview = outRes.needsReview || inRes.needsReview,
                                needsReview = rowNeedsReview,
                                workOrderNumber = linkedWoNo
                            )
                            if (TestRecordFilter.isDeletedTestKeyRecord(entry)) {
                                localSkipped++
                            } else {
                                localKeys.add(entry)
                            }
                        }
                    }
                    IngestTarget.MAINTENANCE -> {
                        activeDataRows.forEach { r ->
                            val joinedRowLower = r.joinToString(" ") { cleanCellText(it) }.lowercase(Locale.ROOT)
                            if (joinedRowLower.startsWith("total") ||
                                joinedRowLower.startsWith("sum") ||
                                joinedRowLower.startsWith("grand total")
                            ) {
                                return@forEach
                            }
                            val details = if (activeAiMap != null && activeAiMap.detailsColumnIndex >= 0) cellAt(r, activeAiMap.detailsColumnIndex)
                            else colValueExcluding(
                                r,
                                activeHeaders,
                                excludedSubstrings = listOf("flat", "unit", "villa", "apartment", "apt", "phone", "mobile", "contact", "tel", "qid", "q.i.d"),
                                "maintenance request",
                                "request details",
                                "maint request",
                                "maint. request",
                                "maint details",
                                "work details",
                                "work description",
                                "job details",
                                "job description",
                                "nature of work",
                                "nature of complaint",
                                "complaint",
                                "issue",
                                "problem",
                                "defect",
                                "snag",
                                "repair",
                                "description",
                                "request",
                                "details",
                                "remarks",
                                "action",
                                "notes",
                                "note"
                            )
                            val names = if (activeAiMap != null && activeAiMap.personColumnIndex >= 0) cellAt(r, activeAiMap.personColumnIndex)
                            else colValueExcluding(
                                r,
                                activeHeaders,
                                excludedSubstrings = listOf("flat", "unit", "villa", "apartment", "file", "sheet"),
                                "names",
                                "tenant",
                                "resident",
                                "reported by",
                                "requested by",
                                "complainant",
                                "caller",
                                "client",
                                "name"
                            )
                            val dateRaw = if (activeAiMap != null && activeAiMap.dateColumnIndex >= 0) cellAt(r, activeAiMap.dateColumnIndex)
                            else colValue(r, activeHeaders, "reported date", "request date", "date reported", "log date", "date", "day")
                            val flat = if (activeAiMap != null && activeAiMap.unitColumnIndex >= 0) cellAt(r, activeAiMap.unitColumnIndex)
                            else colValue(r, activeHeaders, "flat", "unit", "villa", "apartment", "apt", "building", "bldg", "block", "location")
                            val wo = if (activeAiMap != null && activeAiMap.workOrderColumnIndex >= 0) cellAt(r, activeAiMap.workOrderColumnIndex)
                            else findWorkOrderValue(r, activeHeaders)
                            val phone = if (activeAiMap != null && activeAiMap.phoneColumnIndex >= 0) cellAt(r, activeAiMap.phoneColumnIndex)
                            else colValue(r, activeHeaders, "phone", "mobile", "contact", "tel")
                            val qid = if (activeAiMap != null && activeAiMap.qidColumnIndex >= 0) cellAt(r, activeAiMap.qidColumnIndex)
                            else colValue(r, activeHeaders, "q.i.d", "qid", "id no", "id number")
                            if (names.isBlank() && details.isBlank() && wo.isBlank() && flat.isBlank() && phone.isBlank() && qid.isBlank()) {
                                return@forEach
                            }
                            if (names.equals("names", true) ||
                                names.equals("name", true) ||
                                details.equals("maintenance request details", true) ||
                                details.equals("maintenance request", true) ||
                                flat.equals("flat details", true) ||
                                wo.equals("work order number", true) ||
                                wo.equals("work order", true)
                            ) {
                                return@forEach
                            }
                            val snRaw = if (activeAiMap != null && activeAiMap.serialColumnIndex >= 0) cellAt(r, activeAiMap.serialColumnIndex) else findSerialValue(r, activeHeaders)
                            val parsedSn = snRaw.toDoubleOrNull()?.toInt()
                                ?: Regex("""^\d+$""").find(snRaw.trim())?.value?.toIntOrNull()
                            val sn = if (parsedSn != null && parsedSn > 0 && parsedSn !in localSeenMaintSn) {
                                parsedSn
                            } else {
                                while (localMaintFallback in localSeenMaintSn) localMaintFallback++
                                localMaintFallback
                            }
                            localSeenMaintSn.add(sn)
                            if (sn >= localMaintFallback) localMaintFallback = sn + 1
                            val dateRes = normalizeExcelDateResult(dateRaw)
                            localMaint.add(
                                MaintenanceRequestEntity(
                                    sn = sn,
                                    date = dateRes.value,
                                    names = names,
                                    phoneNumber = phone,
                                    workOrderNumber = wo,
                                    qidNumber = qid,
                                    flatDetails = flat,
                                    requestDetails = details,
                                    dateNeedsReview = dateRes.needsReview,
                                    needsReview = names.isBlank() || details.isBlank() || dateRes.value.isBlank()
                                )
                            )
                        }
                    }
                    IngestTarget.VISITORS -> {
                        activeDataRows.forEach { r ->
                            val dateStr = if (activeAiMap != null && activeAiMap.dateColumnIndex >= 0) cellAt(r, activeAiMap.dateColumnIndex)
                            else colValue(r, activeHeaders, "date", "day")
                            if (dateStr.isBlank() ||
                                dateStr.startsWith("SUM", ignoreCase = true) ||
                                dateStr.startsWith("TOTAL", ignoreCase = true) ||
                                dateStr.startsWith("GRAND TOTAL", ignoreCase = true) ||
                                dateStr.startsWith("AVG", ignoreCase = true) ||
                                dateStr.startsWith("AVERAGE", ignoreCase = true)
                            ) {
                                return@forEach
                            }
                            val normalized = normalizeVisitorDate(dateStr) ?: return@forEach
                            val visitorRaw = if (activeAiMap != null && activeAiMap.countPrimaryColumnIndex >= 0) cellAt(r, activeAiMap.countPrimaryColumnIndex)
                            else colValue(r, activeHeaders, "visitor", "no. of vis", "no of vis", "total vis")
                            val viewingRaw = if (activeAiMap != null && activeAiMap.countSecondaryColumnIndex >= 0) cellAt(r, activeAiMap.countSecondaryColumnIndex)
                            else colValue(r, activeHeaders, "viewing", "apartment view", "no. of view", "view")
                            val flatStr = if (activeAiMap != null && activeAiMap.unitColumnIndex >= 0) cellAt(r, activeAiMap.unitColumnIndex)
                            else colValue(r, activeHeaders, "flat", "unit", "apartment", "villa")
                            val notesStr = if (activeAiMap != null && activeAiMap.notesColumnIndex >= 0) cellAt(r, activeAiMap.notesColumnIndex)
                            else colValue(r, activeHeaders, "note", "remarks", "comment")
                            val entity = VisitorDayEntity(
                                dateIso = normalized.dateIso,
                                displayDate = normalized.displayDate,
                                monthKey = normalized.monthKey,
                                visitorCount = visitorRaw.trim().toDoubleOrNull()?.toInt() ?: 0,
                                viewingCount = viewingRaw.trim().toDoubleOrNull()?.toInt() ?: 0,
                                flatDetails = flatStr,
                                notes = notesStr,
                                dateNeedsReview = normalized.needsReview,
                                needsReview = normalized.needsReview
                            )
                            if (!entity.isUnreachedEmptyFutureDay()) {
                                localVisitors.add(entity)
                            }
                        }
                    }
                    IngestTarget.SPORTS -> {
                        val sheetInferredSport = inferSportFromText(sheetName)
                        activeDataRows.forEach { r ->
                            val joinedRowLower = r.joinToString(" ").lowercase(Locale.ROOT).trim()
                            if (joinedRowLower.startsWith("total") || joinedRowLower.startsWith("sum")) return@forEach
                            val rawSportCell = if (activeAiMap != null && activeAiMap.sportColumnIndex >= 0) cellAt(r, activeAiMap.sportColumnIndex)
                            else colValue(r, activeHeaders, "sport", "court", "game", "activity")
                            val nameVal = if (activeAiMap != null && activeAiMap.personColumnIndex >= 0) cellAt(r, activeAiMap.personColumnIndex)
                            else colValue(r, activeHeaders, "name", "player", "resident", "tenant", "booked by")
                            val unitVal = if (activeAiMap != null && activeAiMap.unitColumnIndex >= 0) cellAt(r, activeAiMap.unitColumnIndex)
                            else colValue(r, activeHeaders, "unit", "flat", "villa", "apartment")
                            val timeVal = if (activeAiMap != null && activeAiMap.timeOutColumnIndex >= 0) cellAt(r, activeAiMap.timeOutColumnIndex)
                            else colValue(r, activeHeaders, "time", "slot")
                            val dateRaw = if (activeAiMap != null && activeAiMap.dateColumnIndex >= 0) cellAt(r, activeAiMap.dateColumnIndex)
                            else colValue(r, activeHeaders, "date")
                            val remarksVal = if (activeAiMap != null && activeAiMap.notesColumnIndex >= 0) cellAt(r, activeAiMap.notesColumnIndex)
                            else colValue(r, activeHeaders, "remarks", "notes", "note")
                            val sport = normalizeSportLabel(rawSportCell).ifBlank {
                                sheetInferredSport.ifBlank { inferSportFromText("$unitVal $remarksVal") }
                            }
                            if (nameVal.isBlank() && unitVal.isBlank() && timeVal.isBlank() && dateRaw.isBlank()) return@forEach
                            if (nameVal.equals("name", true) || rawSportCell.equals("sport", true)) return@forEach
                            val snRaw = if (activeAiMap != null && activeAiMap.serialColumnIndex >= 0) cellAt(r, activeAiMap.serialColumnIndex) else findSerialValue(r, activeHeaders)
                            val parsedSn = snRaw.toDoubleOrNull()?.toInt()
                                ?: Regex("""^\d+$""").find(snRaw.trim())?.value?.toIntOrNull()
                            val sn = if (parsedSn != null && parsedSn > 0 && parsedSn !in localSeenSportsSn) {
                                parsedSn
                            } else {
                                while (localSportsFallback in localSeenSportsSn) localSportsFallback++
                                localSportsFallback
                            }
                            localSeenSportsSn.add(sn)
                            if (sn >= localSportsFallback) localSportsFallback = sn + 1
                            val dateRes = normalizeExcelDateResult(dateRaw)
                            val discountVal = if (activeAiMap != null && activeAiMap.discountColumnIndex >= 0) cellAt(r, activeAiMap.discountColumnIndex)
                            else colValue(r, activeHeaders, "discount", "fee", "payment", "rate")
                            val refVal = if (activeAiMap != null && activeAiMap.referenceColumnIndex >= 0) cellAt(r, activeAiMap.referenceColumnIndex)
                            else colValue(r, activeHeaders, "reference", "ref")
                            val durationRaw = if (activeAiMap != null && activeAiMap.countPrimaryColumnIndex >= 0) cellAt(r, activeAiMap.countPrimaryColumnIndex)
                            else colValue(r, activeHeaders, "duration", "hours", "hrs", "played")
                            val durationVal = parseDurationPlayed(durationRaw)
                            val isValidSport = sport == "FOOTBALL" || sport == "PADEL"
                            val needsRev = !isValidSport || durationVal <= 0.0 || dateRes.value.isBlank() || nameVal.isBlank()
                            localSports.add(
                                SportsBookingEntity(
                                    sn = sn,
                                    sport = sport,
                                    date = dateRes.value,
                                    time = timeVal,
                                    name = nameVal,
                                    unitDetails = unitVal,
                                    discount = discountVal,
                                    referenceNo = refVal,
                                    durationPlayed = durationVal,
                                    remarks = remarksVal,
                                    dateNeedsReview = dateRes.needsReview,
                                    needsReview = needsRev
                                )
                            )
                        }
                    }
                    IngestTarget.SPARE_KEYS -> {
                        val byUnit = linkedMapOf<String, SpareKeyInventoryEntity>()
                        activeDataRows.forEach { r ->
                            val parsedSpare = parseSpareKeyRow(r, activeHeaders, activeAiMap) ?: return@forEach
                            byUnit[parsedSpare.unitCode] = parsedSpare
                        }
                        localSpare.addAll(byUnit.values)
                    }
                    IngestTarget.KAHRAMAA -> {
                        val byUnit = linkedMapOf<String, KahramaaAccountEntity>()
                        activeDataRows.forEach { r ->
                            val parsedKm = parseKahramaaRow(r, activeHeaders, activeAiMap) ?: return@forEach
                            byUnit[parsedKm.unitCode] = parsedKm
                        }
                        localKahramaa.addAll(byUnit.values)
                    }
                    IngestTarget.WORK_ORDERS -> {
                        activeDataRows.forEach { r ->
                            val joinedRowLower = r.joinToString(" ") { cleanCellText(it) }.lowercase(Locale.ROOT)
                            if (joinedRowLower.startsWith("total") ||
                                joinedRowLower.startsWith("sum") ||
                                joinedRowLower.startsWith("grand total")
                            ) {
                                return@forEach
                            }
                            val woRaw = if (activeAiMap != null && activeAiMap.workOrderColumnIndex >= 0) {
                                cellAt(r, activeAiMap.workOrderColumnIndex)
                            } else {
                                findWorkOrderValue(r, activeHeaders)
                            }
                            val normalizedWo = WorkOrderNumberNormalizer.normalize(woRaw)
                            val dateRaw = if (activeAiMap != null && activeAiMap.dateColumnIndex >= 0) {
                                cellAt(r, activeAiMap.dateColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "request date", "req date", "date", "logged date", "day")
                            }
                            val flat = if (activeAiMap != null && activeAiMap.unitColumnIndex >= 0) {
                                cellAt(r, activeAiMap.unitColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "flat", "unit", "villa", "apartment", "apt", "building", "bldg", "location")
                            }
                            val tenantName = if (activeAiMap != null && activeAiMap.personColumnIndex >= 0) {
                                cellAt(r, activeAiMap.personColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("flat", "unit", "villa", "apartment", "rep", "pm", "sandeep", "handed", "file", "sheet", "sign"),
                                    "tenant",
                                    "resident",
                                    "names",
                                    "name",
                                    "requested by",
                                    "requester",
                                    "client",
                                    "caller"
                                )
                            }
                            val phone = if (activeAiMap != null && activeAiMap.phoneColumnIndex >= 0) {
                                cellAt(r, activeAiMap.phoneColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "phone", "mobile", "contact", "tel")
                            }
                            val qid = if (activeAiMap != null && activeAiMap.qidColumnIndex >= 0) {
                                cellAt(r, activeAiMap.qidColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "q.i.d", "qid", "id no", "id number")
                            }
                            val description = if (activeAiMap != null && activeAiMap.detailsColumnIndex >= 0) {
                                cellAt(r, activeAiMap.detailsColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("flat", "unit", "villa", "phone", "mobile", "qid"),
                                    "description",
                                    "work description",
                                    "work details",
                                    "details",
                                    "request",
                                    "scope",
                                    "reason",
                                    "purpose",
                                    "subject",
                                    "task",
                                    "issue"
                                )
                            }
                            if (normalizedWo.isBlank() && flat.isBlank() && tenantName.isBlank() && description.isBlank()) {
                                return@forEach
                            }
                            if (normalizedWo.equals("WORK ORDER NUMBER", true) ||
                                normalizedWo.equals("WORK ORDER", true) ||
                                tenantName.equals("tenant name", true) ||
                                description.equals("description", true)
                            ) {
                                return@forEach
                            }
                            val categoryRaw = if (activeAiMap != null && activeAiMap.categoryColumnIndex >= 0) {
                                cellAt(r, activeAiMap.categoryColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("key / card", "key/card", "access card"),
                                    "category",
                                    "work type",
                                    "order type",
                                    "request type",
                                    "type"
                                )
                            }
                            val requestedVia = if (activeAiMap != null && activeAiMap.requestedViaColumnIndex >= 0) {
                                cellAt(r, activeAiMap.requestedViaColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "requested via", "source", "channel", "via", "landline")
                            }.ifBlank { "Waseef Landline" }

                            val remarks = if (activeAiMap != null && activeAiMap.notesColumnIndex >= 0) {
                                cellAt(r, activeAiMap.notesColumnIndex)
                            } else {
                                colValue(r, activeHeaders, "remarks", "notes", "note", "comment", "comments")
                            }

                            val statusRaw = if (activeAiMap != null && activeAiMap.statusColumnIndex >= 0) {
                                cellAt(r, activeAiMap.statusColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("pm sign", "tenant sign", "handover", "handed"),
                                    "wo status",
                                    "work order status",
                                    "order status",
                                    "status",
                                    "state",
                                    "stage",
                                    "completion",
                                    "progress"
                                )
                            }

                            val pmRepRaw = if (activeAiMap != null && activeAiMap.pmRepColumnIndex >= 0) {
                                cellAt(r, activeAiMap.pmRepColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("date"),
                                    "pm rep",
                                    "representative",
                                    "approved by",
                                    "pm office",
                                    "authorized by",
                                    "authorised by"
                                )
                            }
                            val pmSignedRaw = if (activeAiMap != null && activeAiMap.pmSignedColumnIndex >= 0) {
                                cellAt(r, activeAiMap.pmSignedColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("date", "rep"),
                                    "pm sign",
                                    "pm signed",
                                    "pm approval",
                                    "pm approved",
                                    "rep sign",
                                    "office sign",
                                    "shajith",
                                    "rodel"
                                )
                            }
                            val pmSignDateRaw = colValue(r, activeHeaders, "pm sign date", "pm signed date", "pm date", "approval date")
                            val parsedPmSigned = parseWorkOrderSignFlag(pmSignedRaw, pmSignDateRaw) ||
                                (pmRepRaw.contains("shajith", true) || pmRepRaw.contains("rodel", true)) && pmSignedRaw.isBlank() && pmSignDateRaw.isNotBlank()
                            val pmRep = WorkOrderReps.canonicalPmRep(
                                when {
                                    pmRepRaw.isNotBlank() -> pmRepRaw
                                    pmSignedRaw.contains("rodel", true) -> WorkOrderReps.MR_RODEL
                                    pmSignedRaw.contains("shajith", true) -> WorkOrderReps.MR_SHAJITH
                                    else -> WorkOrderReps.MR_SHAJITH
                                }
                            ).ifBlank { WorkOrderReps.MR_SHAJITH }
                            val pmSignDateRes = normalizeWorkOrderOptionalDate(pmSignDateRaw.ifBlank { pmSignedRaw })

                            val tenantSignedRaw = if (activeAiMap != null && activeAiMap.tenantSignedColumnIndex >= 0) {
                                cellAt(r, activeAiMap.tenantSignedColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("date", "name", "phone"),
                                    "tenant sign",
                                    "tenant signed",
                                    "client sign",
                                    "resident sign",
                                    "customer sign",
                                    "tenant signature",
                                    "client signature"
                                )
                            }
                            val tenantDateRaw = colValue(r, activeHeaders, "tenant sign date", "tenant signed date", "client sign date")
                            val parsedTenantSigned = parseWorkOrderSignFlag(tenantSignedRaw, tenantDateRaw)
                            val tenantSignDateRes = normalizeWorkOrderOptionalDate(tenantDateRaw.ifBlank { tenantSignedRaw })

                            val handedToRaw = colValueExcluding(
                                r,
                                activeHeaders,
                                excludedSubstrings = listOf("date"),
                                "handed to",
                                "received by",
                                "forwarded to",
                                "submitted to"
                            )
                            val handedOverRaw = if (activeAiMap != null && activeAiMap.handedOverColumnIndex >= 0) {
                                cellAt(r, activeAiMap.handedOverColumnIndex)
                            } else {
                                colValueExcluding(
                                    r,
                                    activeHeaders,
                                    excludedSubstrings = listOf("date", "to"),
                                    "handed over",
                                    "handover",
                                    "given to sandeep",
                                    "sandeep",
                                    "forwarded",
                                    "submitted",
                                    "delivered to"
                                )
                            }
                            val handedDateRaw = colValue(r, activeHeaders, "handover date", "handed over date", "handed date", "submitted date")
                            val parsedHandedOver = parseWorkOrderSignFlag(handedOverRaw, handedDateRaw) ||
                                (handedToRaw.contains("sandeep", true) && parseWorkOrderSignFlag(handedToRaw, handedDateRaw))
                            val handedTo = if (handedToRaw.isNotBlank() &&
                                handedToRaw.uppercase(Locale.US) !in setOf("YES", "NO", "TRUE", "FALSE", "DONE", "PENDING", "CLOSED")
                            ) {
                                handedToRaw.uppercase(Locale.US)
                            } else {
                                WorkOrderReps.MR_SANDEEP
                            }
                            val handedDateRes = normalizeWorkOrderOptionalDate(handedDateRaw.ifBlank { handedOverRaw })

                            val snRaw = if (activeAiMap != null && activeAiMap.serialColumnIndex >= 0) {
                                cellAt(r, activeAiMap.serialColumnIndex)
                            } else {
                                findSerialValue(r, activeHeaders)
                            }
                            val parsedSn = snRaw.toDoubleOrNull()?.toInt()
                                ?: Regex("""^\d+$""").find(snRaw.trim())?.value?.toIntOrNull()
                            val sn = if (parsedSn != null && parsedSn > 0 && parsedSn !in localSeenWoSn) {
                                parsedSn
                            } else {
                                while (localWoFallback in localSeenWoSn) localWoFallback++
                                localWoFallback
                            }
                            localSeenWoSn.add(sn)
                            if (sn >= localWoFallback) localWoFallback = sn + 1

                            val dateRes = normalizeExcelDateResult(dateRaw)
                            val inferredCat = canonicalizeWorkOrderCategory(categoryRaw).ifBlank {
                                WorkOrderCategory.inferFromText(description, remarks)
                            }
                            val baseEntity = WorkOrderEntity(
                                sn = sn,
                                workOrderNumber = normalizedWo,
                                requestDate = dateRes.value,
                                category = inferredCat,
                                flatUnitLocation = flat,
                                tenantName = tenantName,
                                phoneNumber = phone,
                                qidNumber = qid,
                                description = description,
                                requestedVia = requestedVia,
                                pmRepName = pmRep,
                                pmSigned = parsedPmSigned,
                                pmSignedDate = if (parsedPmSigned) pmSignDateRes else "",
                                tenantSigned = parsedTenantSigned,
                                tenantSignedDate = if (parsedTenantSigned) tenantSignDateRes else "",
                                handedToName = handedTo,
                                handedOver = parsedHandedOver,
                                handedOverDate = if (parsedHandedOver) handedDateRes else "",
                                remarks = remarks,
                                dateNeedsReview = dateRes.needsReview,
                                needsReview = normalizedWo.isBlank() || flat.isBlank() || description.isBlank() || dateRes.value.isBlank()
                            )
                            val completedEntity = WorkOrderStatusHelper.applyClosedCompletion(
                                wo = baseEntity,
                                statusText = statusRaw
                            ).let { applied ->
                                if (applied.isClosed) {
                                    val fallbackIso = OpsDateTime.parseFormDateToIso(dateRes.value).let {
                                        if (it.isIso && !it.needsReview) it.value else ""
                                    }
                                    applied.copy(
                                        pmSignedDate = applied.pmSignedDate.takeIf { d -> OpsDateTime.parseIsoToDate(d) != null }
                                            ?: fallbackIso,
                                        tenantSignedDate = applied.tenantSignedDate.takeIf { d -> OpsDateTime.parseIsoToDate(d) != null }
                                            ?: fallbackIso,
                                        handedOverDate = applied.handedOverDate.takeIf { d -> OpsDateTime.parseIsoToDate(d) != null }
                                            ?: fallbackIso
                                    )
                                } else applied
                            }
                            localWorkOrders.add(completedEntity)
                        }
                    }
                    IngestTarget.AUTO -> Unit
                }

                return SheetExtractBatch(
                    keys = localKeys,
                    visitors = localVisitors,
                    maintenance = localMaint,
                    sports = localSports,
                    spareKeys = localSpare,
                    kahramaa = localKahramaa,
                    workOrders = localWorkOrders,
                    skippedTest = localSkipped
                )
            }

            var finalTarget = classifiedTarget
            var finalBatch = extractForTarget(classifiedTarget, aiMap, headers, dataRows)
            var recoveredLocally = false

            if (finalBatch.totalCount == 0 && !isExplicitlyIgnored && dataRows.isNotEmpty()) {
                if (userOverride != null && userOverride != IngestTarget.AUTO && aiMap != null) {
                    val (hHeaders, hRows) = buildHeadersAndDataRows(heuristicHeaderIdx, -1)
                    val retry = extractForTarget(userOverride, null, hHeaders, hRows)
                    if (retry.totalCount > 0) {
                        finalBatch = retry
                        recoveredLocally = true
                    }
                } else if (aiMap != null && heuristicTarget != IngestTarget.AUTO) {
                    val (hHeaders, hRows) = buildHeadersAndDataRows(heuristicHeaderIdx, -1)
                    val retry = extractForTarget(heuristicTarget, null, hHeaders, hRows)
                    if (retry.totalCount > 0) {
                        finalTarget = heuristicTarget
                        finalBatch = retry
                        recoveredLocally = true
                    }
                }
            }

            // Merge batch into workbook totals & running SN/SI trackers
            finalBatch.keys.forEach {
                seenKeySi.add(it.si)
                importedKeys.add(it)
            }
            importedVisitors.addAll(finalBatch.visitors)
            finalBatch.maintenance.forEach {
                seenMaintenanceSn.add(it.sn)
                if (it.sn >= nextMaintSnFallback) nextMaintSnFallback = it.sn + 1
                importedMaintenance.add(it)
            }
            finalBatch.sports.forEach {
                seenSportsSn.add(it.sn)
                if (it.sn >= nextSportsSnFallback) nextSportsSnFallback = it.sn + 1
                importedSports.add(it)
            }
            importedSpareKeys.addAll(finalBatch.spareKeys)
            importedKahramaa.addAll(finalBatch.kahramaa)
            finalBatch.workOrders.forEach {
                seenWorkOrderSn.add(it.sn)
                if (it.sn >= nextWorkOrderSnFallback) nextWorkOrderSnFallback = it.sn + 1
                importedWorkOrders.add(it)
            }
            skippedTest += finalBatch.skippedTest

            val usedAiForSheet = !recoveredLocally && userOverride == null && !isExplicitlyIgnored &&
                aiMap != null && aiMap.detectedTarget == finalTarget
            if (finalTarget == IngestTarget.AUTO) {
                val reason = if (isExplicitlyIgnored) "SKIPPED (excluded by operator)" else "SKIPPED (${dataRows.size} rows, headers: [$nonBlankHeaders])"
                diagnostics.add("$sheetDisplay -> $reason")
            } else {
                val tag = when {
                    userOverride != null -> " [Operator Override]"
                    recoveredLocally -> " [Recovered via Local Rules]"
                    usedAiForSheet -> " [AI]"
                    else -> ""
                }
                diagnostics.add("$sheetDisplay -> ${finalTarget.label}$tag (${finalBatch.totalCount}/${dataRows.size} rows)")
            }

            sheetSummaries.add(
                SheetParseSummary(
                    sheetPath = path,
                    sheetName = sheetName.ifBlank { path.substringAfterLast('/') },
                    detectedTarget = finalTarget,
                    rowCount = rows.size,
                    parsedRowsCount = finalBatch.totalCount,
                    aiUsed = usedAiForSheet,
                    confidence = aiMap?.confidence.orEmpty(),
                    correspondenceNote = aiMap?.correspondenceNote.orEmpty(),
                    headersPreview = nonBlankHeaders
                )
            )
        }

        return ImportedWorkbookBundle(
            keys = importedKeys,
            visitors = importedVisitors,
            maintenance = importedMaintenance,
            sports = importedSports,
            spareKeys = importedSpareKeys,
            kahramaaAccounts = importedKahramaa,
            skippedTestRecords = skippedTest,
            sheetDiagnostics = diagnostics,
            sheetSummaries = sheetSummaries,
            aiInsights = aiInsights,
            aiAnalysisUsed = aiAnalysisUsed,
            aiStatusNotice = aiStatusNotice,
            workOrders = importedWorkOrders
        )
    }

    private fun looksLikeSubHeaderRow(primary: List<String>, candidate: List<String>): Boolean {
        val nonBlank = candidate.filter { it.isNotBlank() }
        if (nonBlank.size < 2) return false
        val subTokens = setOf(
            "move in", "move out", "in", "out", "kwh", "m3", "m³",
            "date", "time", "qty", "count", "no", "no.", "no#",
            "elec", "electricity", "water", "status", "remarks"
        )
        val hasUnitLike = nonBlank.any { Regex("""^m[m]?-?[a-d]\d+""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        val hasIsoDate = nonBlank.any { Regex("""^\d{4}-\d{2}-\d{2}$""").matches(it) }
        if (hasUnitLike || hasIsoDate) return false
        val subMatches = nonBlank.count { cell ->
            subTokens.any { tok -> cell.equals(tok, ignoreCase = true) || cell.contains(tok, ignoreCase = true) }
        }
        val repeatedParentHeaders = primary.filter { it.isNotBlank() }.groupingBy { it }.eachCount().any { it.value >= 2 }
        return subMatches >= 2 || (repeatedParentHeaders && nonBlank.all { it.length <= 28 })
    }

    private fun cellAt(row: List<String>, colIdx: Int): String =
        if (colIdx in row.indices) cleanCellText(row[colIdx]) else ""

    internal fun isLikelyValidUnitCode(raw: String): Boolean {
        val code = normalizeSpareUnitCode(raw)
        if (code.length < 2) return false
        if (code in setOf(
                "UNIT", "UNIT NO", "UNIT / FLAT", "UNIT-FLAT", "FLAT", "FLAT NO", "FLAT DETAILS",
                "APARTMENT", "APT", "VILLA", "LOCATION", "TOTAL", "GRAND TOTAL", "SUM",
                "SUMMARY", "NIL", "NONE", "N-A", "NA", "S-N", "SN", "SI", "SR NO", "SERIAL"
            )
        ) {
            return false
        }
        if (Regex("""^\d{1,4}$""").matches(code) && !code.contains('-')) {
            // Pure sequential row index like 1, 2, 3 is S/N, not a flat code
            return false
        }
        return code.any { it.isLetterOrDigit() }
    }

    internal data class SpareKeyCountResolution(
        val officeKeyCount: Int,
        val isExplicitNil: Boolean,
        val needsReview: Boolean,
        val autoNote: String
    )

    internal fun resolveSpareKeyTextToken(rawCell: String, allowBooleanCheckmark: Boolean = false): SpareKeyCountResolution? {
        val clean = cleanCellText(rawCell)
        if (clean.isEmpty()) return null
        val lower = clean.lowercase(Locale.ROOT)

        // Explicit tenant / move-in issued status -> 0 in office without error alert
        val tenantMarkers = listOf(
            "issued to tenant", "with tenant", "tenant", "move-in", "move in",
            "moved in", "handed over to tenant", "handed to client", "occupied"
        )
        if (tenantMarkers.any { lower.contains(it) }) {
            return SpareKeyCountResolution(
                officeKeyCount = 0,
                isExplicitNil = false,
                needsReview = false,
                autoNote = "Issued to tenant ($clean)"
            )
        }

        // Explicit NIL / no keys / 0 handover markers
        val exactNilTokens = setOf(
            "nil", "nill", "none", "no", "n", "false", "0", "0.0", "zero",
            "-", "--", "---", "—", "n/a", "na", "absent", "empty", "out",
            "no key", "no keys", "no spare", "no spare key", "no spare keys",
            "handover nil", "nil at handover", "not available", "not handed over"
        )
        if (lower in exactNilTokens ||
            lower.contains("nil") ||
            lower.contains("no spare") ||
            lower.contains("no key") ||
            lower.contains("not handed over")
        ) {
            // Ensure something like "1 key + nil mailbox" extracts 1 first before declaring total nil
            val positiveCheck = Regex("""(\d+)\s*(?:keys?|pcs?|main|room|bedroom|card|set)""", RegexOption.IGNORE_CASE).findAll(lower)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .sum()
            if (positiveCheck > 0) {
                return SpareKeyCountResolution(positiveCheck, false, false, "")
            }
            return SpareKeyCountResolution(
                officeKeyCount = 0,
                isExplicitNil = true,
                needsReview = false,
                autoNote = "NIL ($clean)"
            )
        }

        // Checkmark / positive boolean in individual key columns (e.g. "Yes", "✓", "TRUE", "In Office")
        if (allowBooleanCheckmark) {
            val positiveBool = setOf("yes", "y", "true", "✓", "✔", "☑", "ok", "present", "available", "in office")
            if (lower in positiveBool) {
                return SpareKeyCountResolution(1, false, false, "")
            }
        }

        // Compound expressions like "1 main + 1 bedroom" or "2 main, 1 access card"
        val plusParts = clean.split('+', '&', ',').map { it.trim() }.filter { it.isNotEmpty() }
        if (plusParts.size > 1) {
            val partCounts = plusParts.mapNotNull { part ->
                val pLower = part.lowercase(Locale.ROOT)
                if (pLower.contains("nil") || pLower.contains("none") || pLower.startsWith("no ")) 0
                else extractNumberOrWordCount(part)
            }
            if (partCounts.isNotEmpty()) {
                val sum = partCounts.sum().coerceAtLeast(0)
                return SpareKeyCountResolution(
                    officeKeyCount = sum,
                    isExplicitNil = sum == 0,
                    needsReview = false,
                    autoNote = if (sum == 0) "NIL ($clean)" else clean
                )
            }
        }

        // Explicit key count like "2 keys", "1 set (3 keys)" -> prefer explicit "N keys" over "1 set"
        val explicitKeysMatch = Regex("""(\d+)\s*(?:keys?|pcs?)\b""", RegexOption.IGNORE_CASE).findAll(clean)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .sum()
        if (explicitKeysMatch > 0) {
            return SpareKeyCountResolution(explicitKeysMatch, false, false, "")
        }

        extractNumberOrWordCount(clean)?.let { numeric ->
            val safe = numeric.coerceAtLeast(0)
            return SpareKeyCountResolution(
                officeKeyCount = safe,
                isExplicitNil = safe == 0,
                needsReview = false,
                autoNote = if (safe == 0) "NIL (0 keys)" else ""
            )
        }

        // Non-numeric positive stock status like "Available" / "In Office" / "Yes" without a digit
        val positiveStatusMarkers = listOf("in office", "available", "in stock", "office", "returned", "vacant", "yes", "✓", "✔", "true")
        if (positiveStatusMarkers.any { lower == it || lower.contains(it) }) {
            return SpareKeyCountResolution(
                officeKeyCount = 1,
                isExplicitNil = false,
                needsReview = true,
                autoNote = "Status '$clean' — verify exact key count"
            )
        }

        return null
    }

    private fun extractNumberOrWordCount(raw: String): Int? {
        val clean = cleanCellText(raw)
        if (clean.isEmpty()) return null
        clean.toDoubleOrNull()?.let { d ->
            if (d in 0.0..500.0) return kotlin.math.round(d).toInt()
        }
        Regex("""^\s*(\d{1,3})\b""").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        Regex("""\b(\d{1,2})\b""").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        val words = mapOf(
            "zero" to 0, "one" to 1, "single" to 1, "two" to 2, "pair" to 2,
            "three" to 3, "four" to 4, "five" to 5, "six" to 6,
            "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10
        )
        val lower = clean.lowercase(Locale.ROOT)
        words.forEach { (w, v) ->
            if (Regex("""\b$w\b""").containsMatchIn(lower)) return v
        }
        return null
    }

    private fun parseSpareKeyRow(
        r: List<String>,
        headers: List<String>,
        aiMap: AiSheetMapping?
    ): SpareKeyInventoryEntity? {
        val joinedRowLower = r.joinToString(" ") { cleanCellText(it) }.lowercase(Locale.ROOT)
        if (joinedRowLower.startsWith("total") ||
            joinedRowLower.startsWith("sum") ||
            joinedRowLower.startsWith("grand total")
        ) {
            return null
        }

        val rawUnit = if (aiMap != null && aiMap.unitColumnIndex >= 0) {
            cellAt(r, aiMap.unitColumnIndex)
        } else {
            colValue(r, headers, "unit / flat", "unit/flat", "unit no", "flat no", "unit", "flat", "villa", "apartment", "apt", "location")
        }
        if (!isLikelyValidUnitCode(rawUnit)) return null
        val unitCode = normalizeSpareUnitCode(rawUnit)

        val movement = colValue(r, headers, "last movement", "movement").ifBlank { SpareKeyMovementType.XLSX_IMPORT }
        val deltaRaw = colValue(r, headers, "last delta", "delta")
        val parsedDelta = deltaRaw.trim().toDoubleOrNull()?.toInt() ?: 0
        val relatedSiRaw = colValue(r, headers, "related key", "key si")
        val parsedSi = relatedSiRaw.trim().toDoubleOrNull()?.toInt()
            ?: Regex("""^\d+$""").find(relatedSiRaw.trim())?.value?.toIntOrNull()
        val notesColVal = if (aiMap != null && aiMap.notesColumnIndex >= 0) {
            cellAt(r, aiMap.notesColumnIndex)
        } else {
            colValueExcluding(
                r,
                headers,
                excludedSubstrings = listOf("count", "qty", "stock", "spare", "total"),
                "note", "remarks", "comment"
            )
        }

        val unitColIdx = aiMap?.unitColumnIndex?.takeIf { it >= 0 }
            ?: headers.indexOfFirst {
                it.contains("unit") || it.contains("flat") || it.contains("villa") || it.contains("apartment") || it == "apt"
            }

        // Determine candidate columns from AI mapping or local heuristics
        val aiCountCols = aiMap?.countColumnIndices?.filter { it >= 0 && it != unitColIdx }.orEmpty()
        val resolution: SpareKeyCountResolution = when {
            aiMap != null && aiMap.spareMode == SpareKeyInterpretationMode.SUM_KEY_COLUMNS && aiCountCols.isNotEmpty() -> {
                resolveMultiColumnSpareSum(r, aiCountCols)
            }
            aiMap != null && aiCountCols.isNotEmpty() -> {
                resolveSingleOrPreferredColumns(r, aiCountCols, statusIdx = aiMap.statusColumnIndex)
            }
            else -> {
                resolveHeuristicSpareColumns(r, headers, unitColIdx)
            }
        }

        val finalNotes = listOfNotNull(
            notesColVal.takeIf { it.isNotBlank() },
            resolution.autoNote.takeIf { it.isNotBlank() && !notesColVal.contains(it, ignoreCase = true) }
        ).joinToString(" • ").take(500)

        return SpareKeyInventoryEntity(
            unitCode = unitCode,
            officeKeyCount = resolution.officeKeyCount.coerceAtLeast(0),
            lastMovementType = movement,
            lastKeyDelta = parsedDelta,
            lastRelatedKeySi = parsedSi,
            notes = finalNotes,
            needsReview = resolution.needsReview
        )
    }

    internal fun parseKahramaaRow(
        r: List<String>,
        headers: List<String>,
        aiMap: AiSheetMapping?
    ): KahramaaAccountEntity? {
        val joinedRowLower = r.joinToString(" ") { cleanCellText(it) }.lowercase(Locale.ROOT)
        if (joinedRowLower.startsWith("total") ||
            joinedRowLower.startsWith("sum") ||
            joinedRowLower.startsWith("grand total")
        ) {
            return null
        }

        val rawUnit = if (aiMap != null && aiMap.unitColumnIndex >= 0) {
            cellAt(r, aiMap.unitColumnIndex)
        } else {
            colValue(r, headers, "unit / flat", "unit/flat", "unit no", "flat no", "unit", "flat", "villa", "apartment", "apt", "premise", "location")
        }
        if (!isLikelyValidUnitCode(rawUnit)) return null
        val unitCode = normalizeSpareUnitCode(rawUnit)

        val rawKm = if (aiMap != null && aiMap.accountNumberColumnIndex >= 0) {
            cellAt(r, aiMap.accountNumberColumnIndex)
        } else {
            colValueExcluding(
                r,
                headers,
                excludedSubstrings = listOf("elec", "power", "kwh", "water", "status", "holder", "tenant", "name"),
                "kahramaa no", "kahramaa", "km no", "km#", "account no", "account number", "acct", "contract no", "contract", "subscriber", "customer no", "premise id"
            )
        }
        val rawElec = if (aiMap != null && aiMap.electricityMeterColumnIndex >= 0) {
            cellAt(r, aiMap.electricityMeterColumnIndex)
        } else {
            colValue(r, headers, "electricity meter", "elec meter", "electric meter", "e-meter", "e meter", "electricity no", "elec no", "power meter", "kwh meter", "electricity")
        }
        val rawWater = if (aiMap != null && aiMap.waterMeterColumnIndex >= 0) {
            cellAt(r, aiMap.waterMeterColumnIndex)
        } else {
            colValue(r, headers, "water meter", "w-meter", "w meter", "water no", "water")
        }
        val rawHolder = if (aiMap != null && aiMap.personColumnIndex >= 0) {
            cellAt(r, aiMap.personColumnIndex)
        } else {
            colValueExcluding(
                r,
                headers,
                excludedSubstrings = listOf("meter", "account no", "account number", "kahramaa"),
                "account holder", "holder", "tenant", "resident", "occupant", "customer name", "owner", "name"
            )
        }
        val rawStatus = if (aiMap != null && aiMap.statusColumnIndex >= 0) {
            cellAt(r, aiMap.statusColumnIndex)
        } else {
            colValue(r, headers, "status", "connection", "state")
        }
        val rawNotes = if (aiMap != null && aiMap.notesColumnIndex >= 0) {
            cellAt(r, aiMap.notesColumnIndex)
        } else {
            colValueExcluding(
                r,
                headers,
                excludedSubstrings = listOf("meter", "kahramaa", "elec", "water", "account"),
                "note", "remarks", "comment"
            )
        }

        val cleanKm = if (isPlaceholderToken(rawKm)) "" else rawKm.take(80)
        val cleanElec = if (isPlaceholderToken(rawElec)) "" else rawElec.take(80)
        val cleanWater = if (isPlaceholderToken(rawWater)) "" else rawWater.take(80)
        val cleanHolder = if (isPlaceholderToken(rawHolder)) "" else rawHolder.take(160)
        val cleanStatus = if (isPlaceholderToken(rawStatus)) "" else rawStatus.take(60)
        val cleanNotes = if (isPlaceholderToken(rawNotes)) "" else rawNotes.take(500)

        return KahramaaAccountEntity(
            unitCode = unitCode,
            kahramaaNumber = cleanKm,
            electricityMeterNumber = cleanElec,
            waterMeterNumber = cleanWater,
            accountHolderName = cleanHolder,
            status = cleanStatus,
            notes = cleanNotes,
            needsReview = cleanKm.isBlank() && cleanElec.isBlank() && cleanWater.isBlank()
        )
    }

    private fun resolveMultiColumnSpareSum(row: List<String>, colIndices: List<Int>): SpareKeyCountResolution {
        var total = 0
        var anyResolved = false
        var anyNeedsReview = false
        var allExplicitNil = true
        val autoNotes = mutableListOf<String>()
        colIndices.forEach { idx ->
            val raw = cellAt(row, idx)
            if (raw.isNotBlank()) {
                val res = resolveSpareKeyTextToken(raw, allowBooleanCheckmark = true)
                if (res != null) {
                    anyResolved = true
                    total += res.officeKeyCount
                    if (!res.isExplicitNil) allExplicitNil = false
                    if (res.needsReview) anyNeedsReview = true
                } else {
                    anyNeedsReview = true
                    allExplicitNil = false
                }
            }
        }
        return when {
            !anyResolved -> SpareKeyCountResolution(0, false, true, "Blank/unparsed multi-column key cells")
            total == 0 && allExplicitNil -> SpareKeyCountResolution(0, true, false, "NIL (all key columns empty/nil)")
            else -> SpareKeyCountResolution(total.coerceAtLeast(0), total == 0, anyNeedsReview, autoNotes.joinToString("; "))
        }
    }

    private fun resolveSingleOrPreferredColumns(
        row: List<String>,
        countIndices: List<Int>,
        statusIdx: Int
    ): SpareKeyCountResolution {
        // First try resolving from explicit AI count column(s)
        countIndices.forEach { idx ->
            val raw = cellAt(row, idx)
            if (raw.isNotBlank()) {
                resolveSpareKeyTextToken(raw, allowBooleanCheckmark = false)?.let { return it }
            }
        }
        // Fallback to status column if count column blank/missing
        if (statusIdx >= 0) {
            val statusRaw = cellAt(row, statusIdx)
            if (statusRaw.isNotBlank()) {
                resolveSpareKeyTextToken(statusRaw, allowBooleanCheckmark = true)?.let { return it }
            }
        }
        return SpareKeyCountResolution(0, false, true, "Unparsed spare key count in XLSX — verify flat")
    }

    private fun resolveHeuristicSpareColumns(
        row: List<String>,
        headers: List<String>,
        unitColIdx: Int
    ): SpareKeyCountResolution {
        // 1. Prioritize explicitly numeric spare/stock/balance columns whose cell value yields an answer
        val numericPriorityHints = listOf(
            "office spare", "keys in office", "remaining key", "key count",
            "office key", "spare key", "total key", "no. of key", "no of key",
            "number of key", "balance", "available key", "stock", "qty", "count", "keys"
        )
        val numericCandidateIndices = headers.indices.filter { idx ->
            idx != unitColIdx && numericPriorityHints.any { hint -> headers[idx].contains(hint) }
        }.sortedBy { idx ->
            val h = headers[idx]
            numericPriorityHints.indexOfFirst { h.contains(it) }.let { if (it < 0) 99 else it }
        }
        // Pass A: Look for numeric or explicit NIL resolution first so a text status col never shadows a Qty col!
        numericCandidateIndices.forEach { idx ->
            val raw = cellAt(row, idx)
            if (raw.isNotBlank()) {
                val res = resolveSpareKeyTextToken(raw, allowBooleanCheckmark = false)
                if (res != null && !res.needsReview) return res
            }
        }
        // 2. Check if the sheet uses multiple per-key-type columns (Main Key, Bedroom, Mailbox, Access Card...)
        val keyTypeKeywords = listOf(
            "main key", "main door", "entrance", "bedroom", "room key",
            "balcony", "mailbox", "mail box", "access card", "key card", "fob",
            "spare 1", "spare 2", "spare 3", "key 1", "key 2", "key 3", "master"
        )
        val multiKeyCols = headers.indices.filter { idx ->
            idx != unitColIdx && keyTypeKeywords.any { kw -> headers[idx].contains(kw) }
        }
        if (multiKeyCols.size >= 2) {
            return resolveMultiColumnSpareSum(row, multiKeyCols)
        }
        // 3. Status/availability columns or descriptive text match
        numericCandidateIndices.forEach { idx ->
            val raw = cellAt(row, idx)
            if (raw.isNotBlank()) {
                resolveSpareKeyTextToken(raw, allowBooleanCheckmark = true)?.let { return it }
            }
        }
        val statusColIdx = headers.indices.firstOrNull { idx ->
            idx != unitColIdx && (headers[idx].contains("status") || headers[idx].contains("available") || headers[idx].contains("remark"))
        } ?: -1
        if (statusColIdx >= 0) {
            val raw = cellAt(row, statusColIdx)
            resolveSpareKeyTextToken(raw, allowBooleanCheckmark = true)?.let { return it }
        }
        return SpareKeyCountResolution(0, false, true, "No key count column resolved from XLSX — verify flat")
    }

    internal fun cleanCellText(raw: String): String =
        Regex("[\\s\\u00A0]+").replace(raw, " ").trim()

    internal fun isPlaceholderToken(raw: String): Boolean {
        val clean = cleanCellText(raw).lowercase(Locale.ROOT)
        return clean.isEmpty() || clean in setOf("-", "--", "---", "n/a", "na", "none", "nil", "null")
    }

    private fun normalizeHeaderText(raw: String): String =
        cleanCellText(raw).lowercase(Locale.ROOT)

    private fun isTemplatePlaceholderKeyRow(
        joinedRowLower: String,
        dateOutRaw: String,
        dateInRaw: String,
        issuedTo: String,
        flat: String
    ): Boolean {
        val markers = listOf("[mm/dd", "[dd/mm", "[time]", "t-code/employee", "[flat", "[unit")
        if (markers.any { joinedRowLower.contains(it) }) return true
        if (dateOutRaw.trim().startsWith("[") || dateInRaw.trim().startsWith("[")) return true
        if (issuedTo.equals("t-code/employee number", ignoreCase = true) ||
            flat.equals("flat/unit/location", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    private fun shortHeaderCount(headers: List<String>): Int =
        headers.count { it.isNotBlank() && it.length <= 120 }

    private fun isKeyRegisterHeaderRow(headers: List<String>): Boolean {
        if (shortHeaderCount(headers) < 4) return false
        val hasDateOut = headers.any {
            it.contains("date out") || it.contains("date_out") || it == "out date" || it.contains("date issued")
        }
        val hasKeyCard = headers.any {
            it.contains("key / card") || it.contains("key/card") ||
                it.contains("key / access") || it.contains("key/access") ||
                it.contains("access card") || it.contains("key card") ||
                it.contains("key type") || it.contains("card type")
        }
        val hasIssuedTo = headers.any { it.contains("issued to") || it.contains("q-out") || it.contains("taken by") }
        val hasReturnedBy = headers.any { it.contains("returned by") || it.contains("q-in") }
        val hasFlat = headers.any { it.contains("flat") || it.contains("unit") || it.contains("villa") || it.contains("location") || it.contains("apartment") }
        val hasDate = headers.any { it.contains("date") }
        return hasDateOut || (hasKeyCard && (hasIssuedTo || hasReturnedBy || hasDate)) || (hasIssuedTo && (hasFlat || hasReturnedBy || hasDate))
    }

    private fun isWorkOrdersSheetName(lowerSheet: String): Boolean =
        lowerSheet.contains("work order") ||
            lowerSheet.contains("workorder") ||
            lowerSheet.contains("work_order") ||
            lowerSheet.contains("wo log") ||
            lowerSheet.contains("wo register") ||
            lowerSheet.contains("w.o") ||
            lowerSheet.contains("w/o") ||
            Regex("""\bwo\b""").containsMatchIn(lowerSheet)

    private fun isMaintSheetName(lowerSheet: String): Boolean =
        lowerSheet.contains("maint") ||
            lowerSheet.contains("complaint") ||
            lowerSheet.contains("repair") ||
            lowerSheet.contains("defect") ||
            lowerSheet.contains("snag") ||
            lowerSheet.contains("ticket") ||
            lowerSheet.contains("service req") ||
            (!lowerSheet.contains("work order") && !lowerSheet.contains("workorder") &&
                (lowerSheet.contains("w.o") || lowerSheet.contains("w/o") || Regex("""\bwo\b""").containsMatchIn(lowerSheet)))

    private fun findBestHeaderRowIndex(
        normalizedRows: List<List<String>>,
        sheetName: String,
        targetHint: IngestTarget
    ): Int {
        var bestIdx = 0
        var bestScore = Int.MIN_VALUE
        val scanLimit = minOf(60, normalizedRows.size)
        val lowerSheet = sheetName.lowercase(Locale.ROOT)
        for (i in 0 until scanLimit) {
            val headers = normalizedRows[i]
            val nonBlank = shortHeaderCount(headers)
            if (nonBlank < 2) continue
            val target = classifySheetTarget(headers, sheetName, targetHint)
            if (target == IngestTarget.AUTO) continue
            var score = nonBlank * 2
            val sheetMatchesTarget = when (target) {
                IngestTarget.KEYS -> lowerSheet.contains("key") || lowerSheet.contains("access card")
                IngestTarget.SPARE_KEYS -> lowerSheet.contains("spare") || lowerSheet.contains("office key")
                IngestTarget.KAHRAMAA -> isKahramaaSheetName(lowerSheet)
                IngestTarget.WORK_ORDERS -> isWorkOrdersSheetName(lowerSheet)
                IngestTarget.MAINTENANCE -> isMaintSheetName(lowerSheet)
                IngestTarget.VISITORS -> lowerSheet.contains("visitor") || lowerSheet.contains("viewing")
                IngestTarget.SPORTS -> lowerSheet.contains("padel") || lowerSheet.contains("paddle") || lowerSheet.contains("football") || lowerSheet.contains("sport")
                IngestTarget.AUTO -> false
            }
            if (sheetMatchesTarget) score += 24
            if (target == targetHint) score += 8
            if (headers.any { it == "si" || it == "sn" || it == "s/n" || it == "s.no" || it == "date" || it == "date out" }) score += 8
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun isKahramaaSheetName(lowerSheet: String): Boolean =
        lowerSheet.contains("kahramaa") ||
            lowerSheet.contains("kahr") ||
            lowerSheet.contains("utility") ||
            lowerSheet.contains("utilities") ||
            lowerSheet.contains("meter") ||
            lowerSheet.contains("electricity") ||
            lowerSheet.contains("water")

    private fun classifySheetTarget(
        headers: List<String>,
        sheetName: String,
        targetHint: IngestTarget
    ): IngestTarget {
        val isKeys = isKeyRegisterHeaderRow(headers)
        val isSpare = isSpareKeysHeaderRow(headers, sheetName)
        val isKahramaa = isKahramaaHeaderRow(headers, sheetName)
        val isWorkOrders = isWorkOrdersHeaderRow(headers, sheetName, targetHint)
        val isMaint = isMaintenanceHeaderRow(headers, sheetName)
        val isVis = isVisitorHeaderRow(headers, sheetName)
        val isSports = isSportsHeaderRow(headers, sheetName, targetHint)
        val matches = listOfNotNull(
            IngestTarget.KAHRAMAA.takeIf { isKahramaa },
            IngestTarget.SPARE_KEYS.takeIf { isSpare },
            IngestTarget.KEYS.takeIf { isKeys },
            IngestTarget.WORK_ORDERS.takeIf { isWorkOrders },
            IngestTarget.MAINTENANCE.takeIf { isMaint },
            IngestTarget.VISITORS.takeIf { isVis },
            IngestTarget.SPORTS.takeIf { isSports }
        )
        if (matches.isEmpty()) return IngestTarget.AUTO
        val lowerSheet = sheetName.lowercase(Locale.ROOT)
        when {
            isKahramaaSheetName(lowerSheet) && IngestTarget.KAHRAMAA in matches -> return IngestTarget.KAHRAMAA
            (lowerSheet.contains("spare") || lowerSheet.contains("office key")) &&
                IngestTarget.SPARE_KEYS in matches -> return IngestTarget.SPARE_KEYS
            (lowerSheet.contains("key") || lowerSheet.contains("access card") || lowerSheet.contains("wsf-pmd-f-07")) &&
                IngestTarget.KEYS in matches -> return IngestTarget.KEYS
            IngestTarget.WORK_ORDERS in matches && (
                hasWorkOrderWorkflowColumns(headers) ||
                    (isWorkOrdersSheetName(lowerSheet) && !lowerSheet.contains("maint")) ||
                    targetHint == IngestTarget.WORK_ORDERS
                ) -> return IngestTarget.WORK_ORDERS
            isMaintSheetName(lowerSheet) && IngestTarget.MAINTENANCE in matches -> return IngestTarget.MAINTENANCE
            (lowerSheet.contains("visitor") || lowerSheet.contains("viewing")) &&
                IngestTarget.VISITORS in matches -> return IngestTarget.VISITORS
            (lowerSheet.contains("padel") || lowerSheet.contains("paddle") || lowerSheet.contains("football") || lowerSheet.contains("soccer") || lowerSheet.contains("sport")) &&
                IngestTarget.SPORTS in matches -> return IngestTarget.SPORTS
        }
        if (matches.size == 1) return matches.single()
        if (targetHint in matches) return targetHint
        return matches.first()
    }

    private fun isKahramaaHeaderRow(headers: List<String>, sheetName: String = ""): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 2) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        val hasUnitCol = headers.any {
            it.contains("unit") || it.contains("flat") || it.contains("villa") || it.contains("apartment") || it == "apt" || it.contains("premise")
        }
        val hasKahramaaCol = headers.any {
            it.contains("kahramaa") ||
                it.contains("electricity") ||
                it.contains("elec meter") ||
                it.contains("water meter") ||
                it.contains("meter no") ||
                it.contains("meter number") ||
                it.contains("e-meter") ||
                it.contains("w-meter") ||
                (it.contains("account") && hasUnitCol)
        }
        val sheetIsKm = isKahramaaSheetName(sheetName.lowercase(Locale.ROOT))
        return (hasUnitCol && hasKahramaaCol) ||
            (sheetIsKm && hasUnitCol && headers.any { it.contains("meter") || it.contains("account") || it.contains("contract") || it.contains("water") || it.contains("elec") })
    }

    private fun isSpareKeysHeaderRow(headers: List<String>, sheetName: String = ""): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 2) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        if (isKahramaaHeaderRow(headers, sheetName)) return false
        val hasUnitCol = headers.any {
            it.contains("unit") || it.contains("flat") || it.contains("villa") || it.contains("apartment") || it == "apt"
        }
        val hasSpareCountCol = headers.any {
            it.contains("spare") ||
                it.contains("office key") ||
                it.contains("keys in office") ||
                it.contains("remaining key") ||
                it.contains("key count") ||
                it.contains("available key") ||
                it.contains("total key") ||
                it.contains("no. of key") ||
                it.contains("no of key") ||
                it.contains("number of key") ||
                it.contains("balance") ||
                it.contains("stock") ||
                it == "count" ||
                it == "qty"
        }
        val keyTypeKeywordCount = headers.count { h ->
            h.contains("main key") || h.contains("bedroom") || h.contains("mailbox") ||
                h.contains("access card") || h.contains("balcony") || h.contains("room key")
        }
        val sheetIsSpare = sheetName.contains("spare", ignoreCase = true) ||
            sheetName.contains("office key", ignoreCase = true) ||
            sheetName.contains("key inventory", ignoreCase = true) ||
            sheetName.contains("handover", ignoreCase = true)
        return (hasUnitCol && hasSpareCountCol) ||
            (hasUnitCol && keyTypeKeywordCount >= 2) ||
            (sheetIsSpare && hasUnitCol && headers.any { it.contains("key") || it.contains("count") || it.contains("qty") || it.contains("status") || it.contains("available") })
    }

    private fun hasWorkOrderWorkflowColumns(headers: List<String>): Boolean {
        val hasSignOffOrHandler = headers.any { h ->
            h.contains("pm sign") || h.contains("pm rep") || h.contains("pm approval") ||
                h.contains("pm approved") || h.contains("pm office") ||
                h.contains("shajith") || h.contains("rodel") ||
                h.contains("tenant sign") || h.contains("client sign") ||
                h.contains("resident sign") || h.contains("tenant signature") ||
                h.contains("sandeep") || h.contains("handed over") ||
                h.contains("handed to") || h.contains("handover") ||
                h.contains("requested via") || h.contains("duplication") ||
                h.contains("clubhouse") || h.contains("door open")
        }
        val hasCategoryWithWo = headers.any { h ->
            h.contains("category") || h == "type" || h.contains("work type") || h.contains("order type") || h.contains("request type")
        } && headers.any { h ->
            h.contains("work order") || h.contains("workorder") ||
                h.contains("wo no") || h.contains("wo number") || h.contains("wo#") || h.contains("wo #") ||
                Regex("""\bwo\b""").containsMatchIn(h)
        }
        return hasSignOffOrHandler || hasCategoryWithWo
    }

    private fun isWorkOrdersHeaderRow(
        headers: List<String>,
        sheetName: String = "",
        targetHint: IngestTarget = IngestTarget.AUTO
    ): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 3) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        val hasWoCol = headers.any {
            it.contains("work order") || it.contains("workorder") ||
                it.contains("wo no") || it.contains("wo number") || it.contains("wo #") || it.contains("wo#") ||
                it.contains("w.o") || it.contains("w/o") ||
                Regex("""\bwo\b""").containsMatchIn(it)
        }
        val hasWorkflow = hasWorkOrderWorkflowColumns(headers)
        val hasContextCol = headers.any {
            it.contains("flat") || it.contains("unit") || it.contains("villa") || it.contains("apartment") ||
                it.contains("tenant") || it.contains("resident") || it.contains("name") ||
                it.contains("description") || it.contains("details") || it.contains("request")
        }
        val lowerSheet = sheetName.lowercase(Locale.ROOT)
        val sheetIsWo = isWorkOrdersSheetName(lowerSheet) && !lowerSheet.contains("maint")
        return (hasWoCol && hasWorkflow) ||
            (hasWorkflow && hasContextCol) ||
            (sheetIsWo && (hasWoCol || hasContextCol)) ||
            (targetHint == IngestTarget.WORK_ORDERS && (hasWoCol || hasContextCol || hasWorkflow))
    }

    private fun parseWorkOrderSignFlag(raw: String, dateRaw: String = ""): Boolean {
        val clean = cleanCellText(raw).trim()
        val upper = clean.uppercase(Locale.US)
        if (upper in setOf("NO", "N", "FALSE", "0", "PENDING", "UNSIGNED", "NOT SIGNED", "NOT HANDED", "AWAITING", "OPEN", "-", "N/A", "NIL")) {
            return false
        }
        if (upper in setOf("YES", "Y", "TRUE", "1", "DONE", "SIGNED", "APPROVED", "OK", "✓", "✔", "☑", "HANDED", "GIVEN", "RECEIVED", "CLOSED", "COMPLETED")) {
            return true
        }
        if (upper.contains("SHAJITH") || upper.contains("RODEL") || upper.contains("SANDEEP") || upper.contains("SIGNED") || upper.contains("HANDED")) {
            return true
        }
        if (clean.isNotBlank() && OpsDateTime.parseFormDateToIso(clean).isIso) return true
        val cleanDate = cleanCellText(dateRaw).trim()
        return cleanDate.isNotBlank() && !isPlaceholderToken(cleanDate)
    }

    private fun normalizeWorkOrderOptionalDate(raw: String): String {
        val clean = cleanCellText(raw).trim()
        if (clean.isBlank()) return ""
        val upper = clean.uppercase(Locale.US)
        if (upper in setOf("YES", "NO", "Y", "N", "TRUE", "FALSE", "DONE", "SIGNED", "PENDING", "OK", "✓", "✔", "☑", "-", "N/A")) {
            return ""
        }
        val res = normalizeExcelDateResult(clean)
        return if (OpsDateTime.parseIsoToDate(res.value) != null) res.value else ""
    }

    private fun canonicalizeWorkOrderCategory(raw: String): String {
        val clean = cleanCellText(raw).trim()
        if (clean.isBlank()) return ""
        val exact = WorkOrderCategory.ALL_CATEGORIES.firstOrNull { it.equals(clean, ignoreCase = true) }
        if (exact != null) return exact
        return WorkOrderCategory.inferFromText(clean)
    }

    private fun isMaintenanceHeaderRow(headers: List<String>, sheetName: String = ""): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 3) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        val hasWorkOrder = headers.any {
            it.contains("work order") || it.contains("workorder") ||
                it.contains("wo no") || it.contains("wo number") || it.contains("wo #") || it.contains("wo#") ||
                it.contains("w.o") || it.contains("w/o") ||
                it.contains("job no") || it.contains("job #") ||
                it.contains("order no") || it.contains("order #") ||
                it.contains("ticket") ||
                Regex("""\bwo\b""").containsMatchIn(it)
        }
        val hasDetails = headers.any { h ->
            val isFlatLikeCol = h.contains("flat") || h.contains("unit") || h.contains("villa") || h.contains("apartment") || h.contains("apt")
            h.contains("maintenance") ||
                Regex("""\bmaint\b""").containsMatchIn(h) ||
                h.contains("request") ||
                h.contains("complaint") ||
                h.contains("issue") ||
                h.contains("problem") ||
                h.contains("defect") ||
                h.contains("snag") ||
                h.contains("repair") ||
                h.contains("description") ||
                h.contains("work details") ||
                h.contains("work description") ||
                h.contains("job details") ||
                h.contains("nature of work") ||
                h.contains("nature of complaint") ||
                (h.contains("details") && !isFlatLikeCol)
        }
        val hasContextCol = headers.any {
            it.contains("flat") || it.contains("unit") || it.contains("villa") || it.contains("apartment") ||
                it.contains("apt") || it.contains("location") || it.contains("building") || it.contains("bldg") || it.contains("block") ||
                it.contains("phone") || it.contains("mobile") || it.contains("contact") || it.contains("tel") ||
                it.contains("names") || it.contains("name") || it.contains("tenant") ||
                it.contains("resident") || it.contains("caller") || it.contains("complainant") ||
                it.contains("reported by") || it.contains("requested by") || it.contains("client") ||
                it.contains("q.i.d") || it.contains("qid") || it.contains("id no") || it.contains("id number")
        }
        val sheetIsMaint = isMaintSheetName(sheetName.lowercase(Locale.ROOT))
        return (hasDetails && (hasContextCol || headers.any { it.contains("date") })) ||
            (sheetIsMaint && (hasContextCol || hasDetails || hasWorkOrder) && headers.any { it.contains("date") || it.contains("sn") || it.contains("s/n") || it.contains("s.no") })
    }

    private fun isVisitorHeaderRow(headers: List<String>, sheetName: String = ""): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 2) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        val lowerSheet = sheetName.lowercase(Locale.ROOT)
        val sheetIsVis = lowerSheet.contains("visitor") || lowerSheet.contains("viewing")
        if (isMaintSheetName(lowerSheet) && !sheetIsVis) return false
        val hasVisitor = headers.any { it.contains("visitor") || it.contains("no. of vis") || it.contains("no of vis") || it.contains("total vis") }
        val hasViewing = headers.any { it.contains("viewing") }
        val hasDate = headers.any { it.contains("date") || it == "day" }
        return (hasVisitor && (hasViewing || hasDate)) || (hasViewing && hasDate) || (sheetIsVis && hasDate && (hasVisitor || hasViewing))
    }

    private fun isSportsHeaderRow(
        headers: List<String>,
        sheetName: String = "",
        targetHint: IngestTarget = IngestTarget.AUTO
    ): Boolean {
        val nonBlankCount = shortHeaderCount(headers)
        if (nonBlankCount < 3) return false
        if (isKeyRegisterHeaderRow(headers)) return false
        val hasSportCol = headers.any {
            it.contains("sport") || it.contains("court") || it.contains("game") || it.contains("activity")
        }
        val hasTimeOrDuration = headers.any {
            it.contains("duration") || it.contains("hours") || it.contains("hrs") || it == "time" || it.contains("time slot")
        }
        val hasDateOrName = headers.any {
            it.contains("date") || it.contains("name") || it.contains("player") || it.contains("resident") || it.contains("tenant")
        }
        val sheetIsSport = sheetName.contains("padel", ignoreCase = true) ||
            sheetName.contains("paddle", ignoreCase = true) ||
            sheetName.contains("football", ignoreCase = true) ||
            sheetName.contains("soccer", ignoreCase = true) ||
            sheetName.contains("sport", ignoreCase = true)
        return (hasSportCol && (hasTimeOrDuration || hasDateOrName)) ||
            ((sheetIsSport || targetHint == IngestTarget.SPORTS) && hasTimeOrDuration && hasDateOrName)
    }

    private fun inferSportFromText(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("padel") || lower.contains("paddle") -> "PADEL"
            lower.contains("football") || lower.contains("soccer") || lower.contains("pitch") -> "FOOTBALL"
            else -> ""
        }
    }

    private fun normalizeSportLabel(raw: String): String {
        val trimmed = cleanCellText(raw)
        if (trimmed.isBlank()) return ""
        val inferred = inferSportFromText(trimmed)
        return inferred.ifBlank { trimmed.uppercase(Locale.ROOT) }
    }

    private fun findWorkOrderValue(row: List<String>, headers: List<String>): String {
        val explicit = colValue(
            row,
            headers,
            "work order",
            "workorder",
            "wo no",
            "wo number",
            "wo #",
            "wo#",
            "w.o",
            "w/o",
            "job no",
            "job #",
            "order no",
            "order #",
            "ticket"
        )
        if (explicit.isNotBlank()) return explicit
        val exactWoIdx = headers.indexOfFirst { h -> Regex("""\bwo\b""").containsMatchIn(h) }
        return if (exactWoIdx in row.indices) cleanCellText(row[exactWoIdx]) else ""
    }

    private fun parseWorkbookSheetNames(entries: Map<String, ByteArray>): Map<String, String> {
        val relsBytes = entries.entries
            .firstOrNull { it.key.equals("xl/_rels/workbook.xml.rels", ignoreCase = true) }
            ?.value ?: return emptyMap()
        val workbookBytes = entries.entries
            .firstOrNull { it.key.equals("xl/workbook.xml", ignoreCase = true) }
            ?.value ?: return emptyMap()

        val targetByRelId = mutableMapOf<String, String>()
        runCatching {
            rejectDoctypeDeclarations(relsBytes)
            val parser = createSecureSaxFactory().newSAXParser()
            parser.parse(ByteArrayInputStream(relsBytes), object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                    val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                    if (tag == "Relationship") {
                        val id = attributes?.getValue("Id").orEmpty()
                        val normalized = attributes?.getValue("Target").orEmpty()
                            .replace('\\', '/')
                            .trim()
                            .trimStart('/')
                            .removePrefix("./")
                            .removePrefix("../")
                        if (id.isNotBlank() && normalized.isNotBlank()) {
                            val resolved = if (normalized.startsWith("xl/", ignoreCase = true)) normalized else "xl/$normalized"
                            targetByRelId[id] = resolved.lowercase(Locale.ROOT)
                        }
                    }
                }
            })
        }

        val nameByPath = mutableMapOf<String, String>()
        runCatching {
            rejectDoctypeDeclarations(workbookBytes)
            val parser = createSecureSaxFactory().newSAXParser()
            parser.parse(ByteArrayInputStream(workbookBytes), object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                    val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                    if (tag == "sheet") {
                        val name = attributes?.getValue("name").orEmpty().trim()
                        val rId = attributes?.getValue("r:id")
                            ?: attributes?.getValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                            ?: ""
                        val path = targetByRelId[rId]
                        if (!path.isNullOrBlank() && name.isNotBlank()) {
                            nameByPath[path] = name
                        }
                    }
                }
            })
        }
        return nameByPath
    }

    private fun normalizeExcelTime(raw: String): String {
        val trimmed = cleanCellText(raw)
        if (trimmed.isEmpty()) return ""
        val serial = trimmed.toDoubleOrNull()
        if (serial != null && serial >= 0.0) {
            val frac = serial - kotlin.math.floor(serial)
            if (frac > 0.0 || serial < 1.0) {
                val totalMinutes = kotlin.math.round(frac * 1440.0).toInt().coerceIn(0, 1439)
                val h = totalMinutes / 60
                val m = totalMinutes % 60
                return String.format(Locale.US, "%02d:%02d", h, m)
            }
        }
        return OpsDateTime.normalizeTime24h(trimmed)
    }

    private fun findSerialValue(row: List<String>, headers: List<String>): String {
        val exactTokens = setOf(
            "si", "s.i", "s.i.", "s/i", "si no", "si.no", "si #",
            "sn", "s.n", "s.n.", "s/n", "s/no", "s.no", "s.no.", "s no", "s no.", "sl", "sl no", "sl.no", "sl. no", "sl.",
            "sr", "sr no", "sr.no", "no", "no.", "#"
        )
        val exactIdx = headers.indexOfFirst { h ->
            val cleaned = h.replace(":", "").trim()
            cleaned in exactTokens
        }
        if (exactIdx in row.indices) return cleanCellText(row[exactIdx])
        val wordIdx = headers.indexOfFirst { h ->
            Regex("""\b(si|sn|s/no|s\.no|sl\.no|sr\.no)\b""").containsMatchIn(h)
        }
        return if (wordIdx in row.indices) cleanCellText(row[wordIdx]) else ""
    }

    private fun findDateOutValue(row: List<String>, headers: List<String>): String {
        val explicit = colValue(row, headers, "date out", "date_out", "out date", "date issued")
        if (explicit.isNotBlank()) return explicit
        val dateCols = headers.mapIndexedNotNull { i, h -> if (h == "date" || h.startsWith("date ")) i else null }
        val idx = dateCols.firstOrNull() ?: return ""
        return if (idx in row.indices) cleanCellText(row[idx]) else ""
    }

    private fun findDateInValue(row: List<String>, headers: List<String>): String {
        val explicit = colValue(row, headers, "date in", "date_in", "return date", "in date")
        if (explicit.isNotBlank()) return explicit
        val dateCols = headers.mapIndexedNotNull { i, h -> if (h == "date" || h.startsWith("date ")) i else null }
        val idx = dateCols.getOrNull(1) ?: return ""
        return if (idx in row.indices) cleanCellText(row[idx]) else ""
    }

    private fun findTimeOutValue(row: List<String>, headers: List<String>): String {
        val explicit = colValue(row, headers, "time out", "time_out", "out time", "time of issue", "issue time")
        if (explicit.isNotBlank()) return explicit
        val timeCols = headers.mapIndexedNotNull { i, h -> if (h == "time" || h.startsWith("time ")) i else null }
        val idx = timeCols.firstOrNull() ?: return ""
        return if (idx in row.indices) cleanCellText(row[idx]) else ""
    }

    private fun findTimeInValue(row: List<String>, headers: List<String>): String {
        val explicit = colValue(row, headers, "time in", "time_in", "return time", "time of return", "in time")
        if (explicit.isNotBlank()) return explicit
        val timeCols = headers.mapIndexedNotNull { i, h -> if (h == "time" || h.startsWith("time ")) i else null }
        val idx = timeCols.getOrNull(1) ?: return ""
        return if (idx in row.indices) cleanCellText(row[idx]) else ""
    }

    private fun colValue(row: List<String>, headers: List<String>, vararg hints: String): String {
        for (hint in hints) {
            val idx = headers.indexOfFirst { h -> h.contains(hint) }
            if (idx >= 0) {
                return if (idx in row.indices) cleanCellText(row[idx]) else ""
            }
        }
        return ""
    }

    private fun colValueExcluding(
        row: List<String>,
        headers: List<String>,
        excludedSubstrings: List<String>,
        vararg hints: String
    ): String {
        for (hint in hints) {
            val idx = headers.indexOfFirst { h ->
                h.contains(hint) && excludedSubstrings.none { ex -> h.contains(ex) }
            }
            if (idx >= 0) {
                return if (idx in row.indices) cleanCellText(row[idx]) else ""
            }
        }
        return ""
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        rejectDoctypeDeclarations(bytes)
        val list = mutableListOf<String>()
        val parser = createSecureSaxFactory().newSAXParser()
        parser.parse(ByteArrayInputStream(bytes), object : DefaultHandler() {
            private var insideSi = false
            private var insideRPh = false
            private var insideT = false
            private val current = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "si" -> {
                        insideSi = true
                        insideRPh = false
                        current.clear()
                    }
                    "rPh" -> if (insideSi) insideRPh = true
                    "t" -> if (insideSi && !insideRPh) insideT = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (insideSi && !insideRPh && insideT) {
                    current.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "t" -> insideT = false
                    "rPh" -> insideRPh = false
                    "si" -> {
                        list.add(current.toString())
                        insideSi = false
                        insideRPh = false
                    }
                }
            }
        })
        return list
    }

    private fun parseStylesXml(bytes: ByteArray): StyleDateInfo {
        rejectDoctypeDeclarations(bytes)
        val builtInDateIds = setOf(14, 15, 16, 17, 22)
        val builtInTimeIds = setOf(18, 19, 20, 21, 45, 46, 47)
        val customDateFmtIds = mutableSetOf<Int>()
        val customTimeFmtIds = mutableSetOf<Int>()
        val dateStyleIds = mutableSetOf<Int>()
        val timeStyleIds = mutableSetOf<Int>()

        fun classifyFormatCode(rawCode: String): Pair<Boolean, Boolean> {
            val cleaned = rawCode
                .replace(Regex(""""[^"]*""""), "")
                .replace(Regex("""\[[^\]]*]"""), "")
                .lowercase(Locale.ROOT)
            val hasDateTokens = Regex("""(?:y+|d+|m{3,}|(?:^|[/\-\s])m{1,2}(?:$|[/\-\s]))""").containsMatchIn(cleaned) &&
                !Regex("""h:m""").containsMatchIn(cleaned)
            val hasYearOrDay = cleaned.contains('y') || cleaned.contains('d') || cleaned.contains("mmm")
            val hasTimeTokens = (cleaned.contains('h') || Regex("""(?:^|:)s+""").containsMatchIn(cleaned)) && !hasYearOrDay
            val isDate = hasYearOrDay || (hasDateTokens && !hasTimeTokens)
            return isDate to hasTimeTokens
        }

        runCatching {
            val parser = createSecureSaxFactory().newSAXParser()
            parser.parse(ByteArrayInputStream(bytes), object : DefaultHandler() {
                private var inCellXfs = false
                private var xfIndex = 0

                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                    val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                    when (tag) {
                        "numFmt" -> {
                            val id = attributes?.getValue("numFmtId")?.toIntOrNull() ?: return
                            val code = attributes.getValue("formatCode").orEmpty()
                            val (isDate, isTime) = classifyFormatCode(code)
                            if (isDate) customDateFmtIds.add(id)
                            if (isTime) customTimeFmtIds.add(id)
                        }
                        "cellXfs" -> {
                            inCellXfs = true
                            xfIndex = 0
                        }
                        "xf" -> if (inCellXfs) {
                            val numFmtId = attributes?.getValue("numFmtId")?.toIntOrNull() ?: 0
                            val applyNumFmt = attributes?.getValue("applyNumberFormat")
                            if (applyNumFmt != "0") {
                                if (numFmtId in builtInDateIds || numFmtId in customDateFmtIds) {
                                    dateStyleIds.add(xfIndex)
                                } else if (numFmtId in builtInTimeIds || numFmtId in customTimeFmtIds) {
                                    timeStyleIds.add(xfIndex)
                                }
                            }
                            xfIndex++
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                    if (tag == "cellXfs") inCellXfs = false
                }
            })
        }
        return StyleDateInfo(dateStyleIds = dateStyleIds, timeStyleIds = timeStyleIds)
    }

    private fun parseWorksheet(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> =
        parseWorksheetWithMerges(bytes, sharedStrings, StyleDateInfo()).rows

    private fun parseWorksheetWithMerges(
        bytes: ByteArray,
        sharedStrings: List<String>,
        styleDateInfo: StyleDateInfo
    ): ParsedWorksheetData {
        rejectDoctypeDeclarations(bytes)
        val rowGrid = linkedMapOf<Int, MutableList<String>>()
        val mergeRefs = mutableListOf<String>()
        val parser = createSecureSaxFactory().newSAXParser()
        parser.parse(ByteArrayInputStream(bytes), object : DefaultHandler() {
            private var currentRowNum = 0
            private var currentRow = mutableListOf<String>()
            private var currentColIdx = 0
            private var cellType = ""
            private var cellStyleId = -1
            private var inCell = false
            private var inIs = false
            private var inF = false
            private var inRPh = false
            private var captureV = false
            private var captureT = false
            private val vBuf = StringBuilder()
            private val inlineBuf = StringBuilder()
            private var cellValue = ""

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "row" -> {
                        val rAttr = attributes?.getValue("r")?.toIntOrNull()
                        currentRowNum = rAttr ?: (currentRowNum + 1)
                        currentRow = rowGrid[currentRowNum] ?: mutableListOf()
                    }
                    "c" -> {
                        inCell = true
                        inIs = false
                        inF = false
                        inRPh = false
                        captureV = false
                        captureT = false
                        vBuf.clear()
                        inlineBuf.clear()
                        cellValue = ""
                        cellType = attributes?.getValue("t").orEmpty()
                        cellStyleId = attributes?.getValue("s")?.toIntOrNull() ?: -1
                        val ref = attributes?.getValue("r").orEmpty()
                        currentColIdx = if (ref.isNotBlank()) refToColIndex(ref, currentRow.size) else currentRow.size
                        while (currentRow.size < currentColIdx) {
                            currentRow.add("")
                        }
                    }
                    "f" -> if (inCell) inF = true
                    "is" -> if (inCell) {
                        inIs = true
                        inlineBuf.clear()
                    }
                    "rPh" -> if (inIs) inRPh = true
                    "v" -> if (inCell && !inF) {
                        captureV = true
                        vBuf.clear()
                    }
                    "t" -> if (inCell && (cellType == "inlineStr" || inIs) && !inRPh) {
                        captureT = true
                    }
                    "mergeCell" -> {
                        val ref = attributes?.getValue("ref").orEmpty().trim()
                        if (ref.isNotBlank()) mergeRefs.add(ref)
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (captureV) vBuf.append(ch, start, length)
                if (captureT) inlineBuf.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.ifBlank { null } ?: qName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "f" -> inF = false
                    "rPh" -> inRPh = false
                    "v" -> if (inCell && captureV) {
                        captureV = false
                        val raw = vBuf.toString()
                        cellValue = when (cellType) {
                            "s" -> raw.trim().toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                            "b" -> if (raw.trim() == "1" || raw.equals("true", ignoreCase = true)) "TRUE" else "FALSE"
                            "e" -> ""
                            "str" -> raw
                            else -> formatNumericCellWithStyle(raw, cellStyleId, styleDateInfo)
                        }
                    }
                    "t" -> captureT = false
                    "is" -> {
                        if (inCell && inIs) {
                            cellValue = inlineBuf.toString()
                        }
                        inIs = false
                    }
                    "c" -> {
                        if (cellValue.isEmpty() && cellType == "inlineStr" && inlineBuf.isNotEmpty()) {
                            cellValue = inlineBuf.toString()
                        }
                        if (currentColIdx < currentRow.size) {
                            currentRow[currentColIdx] = cellValue
                        } else {
                            currentRow.add(cellValue)
                        }
                        inCell = false
                        inIs = false
                        inF = false
                        inRPh = false
                        captureV = false
                        captureT = false
                    }
                    "row" -> {
                        if (currentRow.any { it.isNotBlank() }) {
                            if (rowGrid.size >= MAX_SHEET_ROWS) {
                                throw IllegalArgumentException("Worksheet exceeds safe maximum row limit ($MAX_SHEET_ROWS).")
                            }
                            rowGrid[currentRowNum] = currentRow
                        }
                    }
                }
            }
        })

        val mergedHints = mutableListOf<String>()
        mergeRefs.forEach { ref ->
            val parts = ref.split(':')
            if (parts.size != 2) return@forEach
            val (c1, r1) = parseCellCoordinates(parts[0]) ?: return@forEach
            val (c2, r2) = parseCellCoordinates(parts[1]) ?: return@forEach
            val minCol = minOf(c1, c2)
            val maxCol = maxOf(c1, c2)
            val minRow = minOf(r1, r2)
            val maxRow = maxOf(r1, r2)
            val topVal = rowGrid[minRow]?.getOrNull(minCol)?.let(::cleanCellText).orEmpty()
            if (topVal.isBlank()) return@forEach
            if (mergedHints.size < 25) {
                mergedHints.add("$ref='${topVal.take(40)}'")
            }
            if (minRow == maxRow && (maxCol - minCol) in 1..12) {
                val targetRow = rowGrid.getOrPut(minRow) { mutableListOf() }
                while (targetRow.size <= maxCol) targetRow.add("")
                for (c in (minCol + 1)..maxCol) {
                    if (targetRow[c].isBlank()) targetRow[c] = topVal
                }
            } else if (minCol == maxCol && (maxRow - minRow) in 1..15) {
                for (r in (minRow + 1)..maxRow) {
                    val targetRow = rowGrid[r] ?: continue
                    while (targetRow.size <= minCol) targetRow.add("")
                    if (targetRow[minCol].isBlank()) targetRow[minCol] = topVal
                }
            }
        }

        val orderedRows = rowGrid.entries
            .sortedBy { it.key }
            .map { it.value }
            .filter { row -> row.any { it.isNotBlank() } }
        return ParsedWorksheetData(rows = orderedRows, mergedHints = mergedHints)
    }

    private fun parseCellCoordinates(ref: String): Pair<Int, Int>? {
        val clean = ref.trim().replace("$", "")
        val colLetters = clean.takeWhile { it.isLetter() }
        val rowNum = clean.drop(colLetters.length).toIntOrNull() ?: return null
        if (colLetters.isEmpty()) return null
        return refToColIndex(colLetters, 0) to rowNum
    }

    private fun formatNumericCellWithStyle(
        raw: String,
        styleId: Int,
        styleDateInfo: StyleDateInfo
    ): String {
        if (styleId < 0) return raw
        val num = raw.trim().toDoubleOrNull() ?: return raw
        if (styleId in styleDateInfo.dateStyleIds) {
            if (num >= 1.0 && num < 2_958_466.0) {
                val wholeDays = kotlin.math.floor(num).toInt()
                val adjustedDays = if (wholeDays > 59) wholeDays else wholeDays + 1
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                    add(Calendar.DAY_OF_YEAR, adjustedDays)
                }
                return String.format(
                    Locale.US,
                    "%04d-%02d-%02d",
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.DAY_OF_MONTH)
                )
            }
            if (num >= 0.0 && num < 1.0) {
                val mins = kotlin.math.round(num * 1440.0).toInt().coerceIn(0, 1439)
                return String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)
            }
        }
        if (styleId in styleDateInfo.timeStyleIds && num >= 0.0) {
            val frac = num - kotlin.math.floor(num)
            val mins = kotlin.math.round(frac * 1440.0).toInt().coerceIn(0, 1439)
            return String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)
        }
        return raw
    }

    private fun refToColIndex(ref: String, fallback: Int): Int {
        val letters = ref.takeWhile { it.isLetter() }
        if (letters.isEmpty()) return fallback
        var col = 0
        for (ch in letters.uppercase(Locale.ROOT)) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (col - 1).coerceAtLeast(0)
    }

    private data class NormalizedVisitorDate(
        val dateIso: String,
        val displayDate: String,
        val monthKey: String,
        val needsReview: Boolean
    )

    private fun normalizeExcelDateResult(raw: String): com.example.data.NormalizedDateResult {
        val trimmed = cleanCellText(raw)
        val serial = trimmed.toDoubleOrNull()
        if (serial != null && serial in 30000.0..60000.0) {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, serial.toInt())
            }
            val iso = String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
            return com.example.data.NormalizedDateResult(value = iso, isIso = true, needsReview = false)
        }
        val dottedCandidate = if (Regex("""^\d{1,2}\.\d{1,2}\.\d{2,4}$""").matches(trimmed)) {
            trimmed.replace('.', '/')
        } else {
            trimmed
        }
        return OpsDateTime.normalizeLegacyDate(dottedCandidate)
    }

    private fun normalizeVisitorDate(raw: String): NormalizedVisitorDate? {
        val res = normalizeExcelDateResult(raw)
        if (res.value.isBlank()) return null
        return if (res.isIso) {
            NormalizedVisitorDate(
                dateIso = res.value,
                displayDate = OpsDateTime.formatForDisplay(res.value),
                monthKey = OpsDateTime.monthKeyOf(res.value).orEmpty(),
                needsReview = res.needsReview
            )
        } else {
            NormalizedVisitorDate(
                dateIso = res.value,
                displayDate = res.value,
                monthKey = OpsDateTime.monthKeyOf(res.value).orEmpty(),
                needsReview = true
            )
        }
    }

    fun parseDurationPlayed(raw: String): Double {
        val clean = cleanCellText(raw).uppercase(Locale.ROOT)
        if (clean.isBlank()) return 0.0
        clean.toDoubleOrNull()?.let { return it.coerceAtLeast(0.0) }
        Regex("""^(\d{1,2}):(\d{2})$""").find(clean)?.let { m ->
            val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val mins = m.groupValues[2].toDoubleOrNull() ?: 0.0
            return (h + mins / 60.0).coerceAtLeast(0.0)
        }
        val hours = Regex("""(\d+(?:\.\d+)?)\s*(?:HOURS?|HRS?|H)\b""").find(clean)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        val mins = Regex("""(\d+(?:\.\d+)?)\s*(?:MINUTES?|MINS?|M)\b""").find(clean)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        return (hours + (mins / 60.0)).coerceAtLeast(0.0)
    }

    internal fun inferKeyStatusFromRemarksAndReturnDate(
        purpose: String,
        issuedTo: String,
        dateIn: String,
        remarks: String
    ): String {
        val trimmedRemark = cleanCellText(remarks)
        val remarkLower = trimmedRemark.lowercase(Locale.ROOT)
        val isMoveIn = com.example.data.db.KeyStatus.isMoveInPurpose(purpose)
        com.example.data.db.KeyStatus.canonicalOrNull(trimmedRemark)?.let { canonical ->
            return if (canonical == com.example.data.db.KeyStatus.ISSUED && isMoveIn) {
                com.example.data.db.KeyStatus.ISSUED_TO_TENANT
            } else {
                canonical
            }
        }
        return when {
            remarkLower.contains("not yet returned") && dateIn.isBlank() ->
                com.example.data.db.KeyStatus.NOT_YET_RETURNED
            Regex("""\b\d*\s*keys?\s+returned\b""").containsMatchIn(remarkLower) ||
                remarkLower.contains("handed over to pm") ||
                remarkLower.contains("cylinder fixed") ->
                com.example.data.db.KeyStatus.RETURNED
            Regex("""\bkeys?\s+issued\s+to\s+(?:tenant|client)\b""").containsMatchIn(remarkLower) ||
                remarkLower.contains("with waseef care team") ->
                com.example.data.db.KeyStatus.ISSUED_TO_TENANT
            dateIn.isNotBlank() && !remarkLower.contains("not yet returned") ->
                com.example.data.db.KeyStatus.RETURNED
            isMoveIn && (issuedTo.trim().startsWith("T-", ignoreCase = true) ||
                Regex("""\b\d*\s*keys?\s+issued\b""").containsMatchIn(remarkLower)) ->
                com.example.data.db.KeyStatus.ISSUED_TO_TENANT
            Regex("""\b\d*\s*keys?\s+issued\b""").containsMatchIn(remarkLower) && dateIn.isBlank() ->
                com.example.data.db.KeyStatus.ISSUED
            else -> ""
        }
    }
}
