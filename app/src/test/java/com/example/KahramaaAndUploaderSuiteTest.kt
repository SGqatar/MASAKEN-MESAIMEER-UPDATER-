package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.OperationsRepository
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KahramaaMovementType
import com.example.data.db.KahramaaReadingEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MasakenDatabase
import com.example.data.sync.DocxTemplateLogoExtractor
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.KahramaaPdfGenerator
import com.example.data.sync.KahramaaPdfInput
import com.example.data.sync.WorkbookSyncManager
import com.example.data.sync.XlsxEngine
import com.example.notifications.OpsReminderScheduler
import com.example.security.DbKeyManager
import com.example.ui.components.OpsSuggestionEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Implements(PdfDocument::class)
class TestShadowPdfDocument {
    private var pagesCount = 0

    @Implementation
    fun __constructor__() {
        pagesCount = 0
    }

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        pagesCount++
        val canvas = Canvas(Bitmap.createBitmap(pageInfo.pageWidth, pageInfo.pageHeight, Bitmap.Config.ARGB_8888))
        return ReflectionHelpers.callConstructor(
            PdfDocument.Page::class.java,
            ReflectionHelpers.ClassParameter.from(Canvas::class.java, canvas),
            ReflectionHelpers.ClassParameter.from(PdfDocument.PageInfo::class.java, pageInfo)
        )
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page) {
        // no-op for JVM test
    }

    @Implementation
    fun writeTo(out: OutputStream) {
        out.write("%PDF-1.4\n%Pages:$pagesCount\n1 0 obj << /Type /Page /Count $pagesCount >> endobj\n%%EOF\n".toByteArray(Charsets.US_ASCII))
    }

    @Implementation
    fun close() {
        // no-op
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [TestShadowPdfDocument::class])
class KahramaaAndUploaderSuiteTest {

    private lateinit var context: Context
    private lateinit var db: MasakenDatabase
    private lateinit var repository: OperationsRepository
    private lateinit var syncManager: WorkbookSyncManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DbKeyManager.clearCachedPassphraseForTest()
        db = Room.inMemoryDatabaseBuilder(context, MasakenDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = OperationsRepository(
            db = db,
            scheduler = OpsReminderScheduler(context),
            actorProvider = { "uid_test" to "Mr. Charles" },
            onQueueCloudSync = {}
        )
        syncManager = WorkbookSyncManager(context, db, workbookAiAnalyzer = null)
    }

    @After
    fun tearDown() {
        DocxTemplateLogoExtractor(context).resetToDefault()
        db.close()
    }

    @Test
    fun `kahramaa ordinal dates handle all day suffixes accurately`() {
        assertEquals("1st-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-01"))
        assertEquals("2nd-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-02"))
        assertEquals("3rd-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-03"))
        assertEquals("11th-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-11"))
        assertEquals("12th-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-12"))
        assertEquals("13th-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-13"))
        assertEquals("21st-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-21"))
        assertEquals("22nd-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-22"))
        assertEquals("23rd-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-23"))
        assertEquals("31st-DECEMBER-2026", OpsDateTime.formatKahramaaOrdinalDate("2026-12-31"))
        assertTrue(OpsDateTime.todayKahramaaOrdinalDate().isNotBlank())
    }

    @Test
    fun `parseKahramaaUnitParts decomposes M-D20-11 into Page 1 and Page 2 labels`() {
        val parts = SiteUnitCatalog.parseKahramaaUnitParts("m-d20-11")
        assertEquals("D", parts.clusterArea)
        assertEquals("M-D20", parts.buildingNo)
        assertEquals("11", parts.apartmentNo)
        assertEquals("M-D20-11", parts.canonicalUnitKey)
        assertEquals("MM-D20-11", parts.page2UnitLabel)

        val partsMm = SiteUnitCatalog.parseKahramaaUnitParts("MM-A04-16")
        assertEquals("A", partsMm.clusterArea)
        assertEquals("M-A04", partsMm.buildingNo)
        assertEquals("16", partsMm.apartmentNo)
        assertEquals("M-A04-16", partsMm.canonicalUnitKey)
        assertEquals("MM-A04-16", partsMm.page2UnitLabel)
    }

    @Test
    fun `docx logo extractor imports header logos and resets cleanly`() = runBlocking {
        val extractor = DocxTemplateLogoExtractor(context)
        assertFalse(extractor.hasCustomLogos())

        val pngBytes = createTinyPngBytes()
        val docxBytes = createSyntheticDocxBytes(pngBytes, pngBytes)
        val result = extractor.importFromStream(ByteArrayInputStream(docxBytes))
        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrNull())
        assertTrue(extractor.hasCustomLogos())

        val (leftBmp, rightBmp) = extractor.loadLogoBitmaps()
        assertNotNull(leftBmp)
        assertNotNull(rightBmp)
        leftBmp?.recycle()
        rightBmp?.recycle()

        assertTrue(extractor.resetToDefault())
        assertFalse(extractor.hasCustomLogos())
    }

    @Test
    fun `kahramaa pdf generator creates valid 2 page PDF`() = runBlocking {
        val extractor = DocxTemplateLogoExtractor(context)
        val generator = KahramaaPdfGenerator(context, extractor)
        val pdfBytes = generator.generatePdfBytes(
            KahramaaPdfInput(
                unitCode = "M-D20-11",
                movementType = KahramaaMovementType.MOVE_OUT,
                readingDateOrdinal = "3rd-DECEMBER-2026",
                electricMeterNumber = "1046462",
                electricReadingKwh = "00086091",
                waterMeterNumber = "967285",
                waterReadingM3 = "00547.737",
                representativeName = "MR. CHARLES"
            )
        )
        assertTrue(pdfBytes.size > 40)
        val header = pdfBytes.take(5).toByteArray().toString(Charsets.US_ASCII)
        assertEquals("%PDF-", header)
        val asciiDump = pdfBytes.toString(Charsets.ISO_8859_1)
        assertTrue(asciiDump.contains("/Type /Page") && asciiDump.contains("Pages:2"))
        assertEquals(
            "Kahramaa_M-D20-11_MoveOut.pdf",
            KahramaaPdfGenerator.buildSuggestedPdfFileName("M-D20-11", KahramaaMovementType.MOVE_OUT)
        )
        assertEquals(
            "Kahramaa_M-D20-11_MoveIn.pdf",
            KahramaaPdfGenerator.buildSuggestedPdfFileName("MM-D20-11", KahramaaMovementType.MOVE_IN)
        )
    }

    @Test
    fun `repository saves kahramaa reading fills blanks without overwriting mismatches`() = runBlocking {
        // Seed master with only electricity meter populated
        db.kahramaaDao().upsertSafe(
            KahramaaAccountEntity(
                unitCode = "M-D20-11",
                kahramaaNumber = "",
                electricityMeterNumber = "1046462",
                waterMeterNumber = "",
                status = "ACTIVE"
            )
        )

        val saved1 = repository.saveKahramaaReading(
            KahramaaReadingEntity(
                id = "kmr_test_1",
                unitCode = "M-D20-11",
                movementType = KahramaaMovementType.MOVE_OUT,
                readingDateIso = "2026-12-03",
                parentMeterNumber = "99001122",
                electricMeterNumber = "9999999", // different from existing master
                electricReadingKwh = "00086091",
                waterMeterNumber = "967285",
                waterReadingM3 = "00547.737",
                representativeName = "MR. CHARLES"
            ),
            updateMasterBlankMeters = true,
            overwriteMasterMeters = false
        ).getOrThrow()

        assertEquals("MM-D20-11", saved1.page2UnitLabel)
        assertEquals("3rd-DECEMBER-2026", saved1.readingDateOrdinal)

        val masterAfter1 = db.kahramaaDao().getByUnitCode("M-D20-11")
        assertNotNull(masterAfter1)
        // Blank fields auto-filled; existing electric meter NOT overwritten!
        assertEquals("99001122", masterAfter1!!.kahramaaNumber)
        assertEquals("967285", masterAfter1.waterMeterNumber)
        assertEquals("1046462", masterAfter1.electricityMeterNumber)

        // Explicit overwrite updates master
        repository.saveKahramaaReading(
            saved1.copy(id = "kmr_test_2", electricMeterNumber = "2046462"),
            updateMasterBlankMeters = true,
            overwriteMasterMeters = true
        ).getOrThrow()
        val masterAfter2 = db.kahramaaDao().getByUnitCode("M-D20-11")
        assertEquals("2046462", masterAfter2!!.electricityMeterNumber)

        val undo = repository.softDeleteKahramaaReading("kmr_test_1")
        assertNotNull(undo)
        assertTrue(db.kahramaaReadingDao().getAllOnce().none { it.id == "kmr_test_1" })
    }

    @Test
    fun `xlsx engine respects date styles vs raw integers merges subheaders and sheet overrides`() {
        val xlsxBytes = createComplexTestXlsx()
        val bundle = ByteArrayInputStream(xlsxBytes).use { input ->
            XlsxEngine.readXlsx(input = input)
        }

        // Verify Kahramaa sheet kept large integer meter numbers as raw integers (NOT dates)
        assertEquals(1, bundle.kahramaaAccounts.size)
        val km = bundle.kahramaaAccounts.first()
        assertEquals("M-D20-11", km.unitCode)
        assertEquals("1046462", km.electricityMeterNumber)
        assertEquals("967285", km.waterMeterNumber)

        // Verify Keys sheet converted style-14 Excel date serial 46359 -> 2026-12-03 while keeping SI integer
        assertEquals(1, bundle.keys.size)
        val key = bundle.keys.first()
        assertEquals(1690, key.si)
        assertEquals("2026-12-03", key.dateOut)
        assertEquals("M-D20-11", key.flatUnitLocation)

        // Verify ignoring a sheet skips it cleanly
        val ignoredBundle = ByteArrayInputStream(xlsxBytes).use { input ->
            XlsxEngine.readXlsx(
                input = input,
                ignoredSheetPaths = setOf("xl/worksheets/sheet2.xml")
            )
        }
        assertEquals(1, ignoredBundle.keys.size)
        assertEquals(0, ignoredBundle.kahramaaAccounts.size)
    }

    @Test
    fun `workbook sync manager computes cross-app correspondence insights accurately`() = runBlocking {
        // Pre-existing DB has unreturned key SI 1690 and unit M-D20-11 missing water meter
        db.keyRegisterDao().upsertSafe(
            KeyRegisterEntity(
                si = 1690,
                dateOut = "2026-12-01",
                timeOut = "09:00",
                flatUnitLocation = "M-D20-11",
                keyCardType = "ORIGINAL",
                purpose = "MAINTENANCE",
                issuedBy = "MR. CHARLES",
                issuedTo = "ALI",
                qidOrNote = "123",
                dateIn = "",
                timeIn = "",
                returnedBy = "",
                remarks = "",
                status = KeyStatus.NOT_YET_RETURNED
            )
        )
        db.kahramaaDao().upsertSafe(
            KahramaaAccountEntity(
                unitCode = "M-D20-11",
                kahramaaNumber = "KM-1",
                electricityMeterNumber = "1046462",
                waterMeterNumber = ""
            )
        )

        val incomingBundle = ImportedWorkbookBundle(
            keys = listOf(
                KeyRegisterEntity(
                    si = 1690,
                    dateOut = "2026-12-01",
                    timeOut = "09:00",
                    flatUnitLocation = "M-D20-11",
                    keyCardType = "ORIGINAL",
                    purpose = "MAINTENANCE",
                    issuedBy = "MR. CHARLES",
                    issuedTo = "ALI",
                    qidOrNote = "123",
                    dateIn = "2026-12-03",
                    timeIn = "14:00",
                    returnedBy = "ALI",
                    remarks = "RETURNED",
                    status = KeyStatus.RETURNED
                )
            ),
            kahramaaAccounts = listOf(
                KahramaaAccountEntity(
                    unitCode = "M-D20-11",
                    kahramaaNumber = "KM-1",
                    electricityMeterNumber = "9999999", // conflict with 1046462
                    waterMeterNumber = "967285"       // populates previously missing water meter
                )
            )
        )

        val preview = syncManager.buildDiffPreview("TestCrossApp.xlsx", incomingBundle)
        assertTrue(preview.correspondenceInsights.any { it.contains("Closes", ignoreCase = true) })
        assertTrue(preview.correspondenceInsights.any { it.contains("missing Electric/Water", ignoreCase = true) })
        assertTrue(preview.correspondenceInsights.any { it.contains("Meter serial conflict", ignoreCase = true) })
    }

    @Test
    fun `suggestion engine predicts Kahramaa units meters and MR representatives in caps`() {
        val accounts = listOf(
            KahramaaAccountEntity(
                unitCode = "M-D20-11",
                electricityMeterNumber = "1046462",
                waterMeterNumber = "967285"
            )
        )
        val readings = listOf(
            KahramaaReadingEntity(
                id = "r1",
                unitCode = "M-D20-11",
                electricMeterNumber = "1046462",
                waterMeterNumber = "967285",
                representativeName = "MR. CHARLES"
            )
        )

        val units = OpsSuggestionEngine.suggestKahramaaUnits("M-D20", accounts, readings)
        assertTrue(units.contains("M-D20-11"))

        val elec = OpsSuggestionEngine.suggestKahramaaMeters("", "M-D20-11", true, accounts, readings)
        assertEquals("1046462", elec.first())

        val reps = OpsSuggestionEngine.suggestKahramaaRepresentatives("MR. C", readings, emptyList(), "Charles")
        assertTrue(reps.any { it == "MR. CHARLES" })
    }

    private fun createTinyPngBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.BLUE)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun createSyntheticDocxBytes(img1: ByteArray, img2: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addEntry(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            addEntry(
                "word/_rels/header1.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image2.png"/>
                </Relationships>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            addEntry("word/media/image1.png", img1)
            addEntry("word/media/image2.png", img2)
        }
        return baos.toByteArray()
    }

    private fun createComplexTestXlsx(): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addXml(path: String, xml: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addXml(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>""".trimIndent()
            )
            addXml(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>""".trimIndent()
            )
            addXml(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="Key Register" sheetId="1" r:id="rId1"/>
                    <sheet name="Kahramaa Meters" sheetId="2" r:id="rId2"/>
                  </sheets>
                </workbook>""".trimIndent()
            )
            addXml(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""".trimIndent()
            )
            addXml(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <cellXfs count="2">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
                    <xf numFmtId="14" fontId="0" fillId="0" borderId="0" applyNumberFormat="1"/>
                  </cellXfs>
                </styleSheet>""".trimIndent()
            )
            // Sheet 1: Key Register with merged banner row + date style 1 (46359 = 2026-12-03 in Excel 1900 epoch)
            addXml(
                "xl/worksheets/sheet1.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1"><c r="A1" t="inlineStr"><is><t>MASAKEN KEY REGISTER</t></is></c></row>
                    <row r="2">
                      <c r="A2" t="inlineStr"><is><t>SI</t></is></c>
                      <c r="B2" t="inlineStr"><is><t>Date Out</t></is></c>
                      <c r="C2" t="inlineStr"><is><t>Flat / Unit</t></is></c>
                      <c r="D2" t="inlineStr"><is><t>Key Type</t></is></c>
                      <c r="E2" t="inlineStr"><is><t>Issued By</t></is></c>
                      <c r="F2" t="inlineStr"><is><t>Issued To</t></is></c>
                      <c r="G2" t="inlineStr"><is><t>Status</t></is></c>
                    </row>
                    <row r="3">
                      <c r="A3"><v>1690</v></c>
                      <c r="B3" s="1"><v>46359</v></c>
                      <c r="C3" t="inlineStr"><is><t>M-D20-11</t></is></c>
                      <c r="D3" t="inlineStr"><is><t>ORIGINAL</t></is></c>
                      <c r="E3" t="inlineStr"><is><t>MR. CHARLES</t></is></c>
                      <c r="F3" t="inlineStr"><is><t>ALI</t></is></c>
                      <c r="G3" t="inlineStr"><is><t>UNRETURNED</t></is></c>
                    </row>
                  </sheetData>
                  <mergeCells count="1"><mergeCell ref="A1:G1"/></mergeCells>
                </worksheet>""".trimIndent()
            )
            // Sheet 2: Kahramaa Meters with raw integer meter serials (s="0")
            addXml(
                "xl/worksheets/sheet2.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="inlineStr"><is><t>Unit</t></is></c>
                      <c r="B1" t="inlineStr"><is><t>Electricity Meter</t></is></c>
                      <c r="C1" t="inlineStr"><is><t>Water Meter</t></is></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="inlineStr"><is><t>M-D20-11</t></is></c>
                      <c r="B2" s="0"><v>1046462</v></c>
                      <c r="C2" s="0"><v>967285</v></c>
                    </row>
                  </sheetData>
                </worksheet>""".trimIndent()
            )
        }
        return baos.toByteArray()
    }
}
