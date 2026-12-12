package com.example.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import com.example.data.OpsDateTime
import com.example.data.SiteUnitCatalog
import com.example.data.db.KahramaaMovementType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

data class KahramaaPdfInput(
    val unitCode: String,
    val page2UnitLabel: String = "",
    val clusterArea: String = "",
    val buildingNo: String = "",
    val apartmentNo: String = "",
    val movementType: String = KahramaaMovementType.MOVE_OUT,
    val readingDateOrdinal: String = OpsDateTime.todayKahramaaOrdinalDate(),
    val parentMeterNumber: String = "",
    val electricMeterNumber: String = "",
    val electricReadingKwh: String = "",
    val waterMeterNumber: String = "",
    val waterReadingM3: String = "",
    val representativeName: String = "",
    val electricPhotoPath: String = "",
    val waterPhotoPath: String = ""
)

class KahramaaPdfGenerator(
    private val context: Context,
    private val logoExtractor: DocxTemplateLogoExtractor
) {

    suspend fun generatePdfBytes(input: KahramaaPdfInput): ByteArray = withContext(Dispatchers.IO) {
        val parts = SiteUnitCatalog.parseKahramaaUnitParts(input.unitCode)
        val cluster = input.clusterArea.trim().ifBlank { parts.clusterArea }
        val building = input.buildingNo.trim().ifBlank { parts.buildingNo }
        val apartment = input.apartmentNo.trim().ifBlank { parts.apartmentNo }
        val page2Unit = input.page2UnitLabel.trim().ifBlank { parts.page2UnitLabel }
        val isMoveIn = KahramaaMovementType.normalize(input.movementType) == KahramaaMovementType.MOVE_IN
        val dateText = input.readingDateOrdinal.trim().ifBlank { OpsDateTime.todayKahramaaOrdinalDate() }

        val (customLeftLogo, customRightLogo) = logoExtractor.loadLogoBitmaps()
        val electricBmp = decodePhotoForPdf(input.electricPhotoPath)
        val waterBmp = decodePhotoForPdf(input.waterPhotoPath)

        val pdf = PdfDocument()
        try {
            // Page 1
            val page1Info = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, 1).create()
            val page1 = pdf.startPage(page1Info)
            drawPage1(
                canvas = page1.canvas,
                leftLogo = customLeftLogo,
                rightLogo = customRightLogo,
                dateText = dateText,
                cluster = cluster,
                building = building,
                apartment = apartment,
                isMoveIn = isMoveIn,
                parentMeter = input.parentMeterNumber.trim(),
                electricMeter = input.electricMeterNumber.trim(),
                electricReading = input.electricReadingKwh.trim(),
                waterMeter = input.waterMeterNumber.trim(),
                waterReading = input.waterReadingM3.trim(),
                representativeName = input.representativeName.trim()
            )
            pdf.finishPage(page1)

            // Page 2
            val page2Info = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, 2).create()
            val page2 = pdf.startPage(page2Info)
            drawPage2(
                canvas = page2.canvas,
                leftLogo = customLeftLogo,
                rightLogo = customRightLogo,
                page2Unit = page2Unit,
                electricMeter = input.electricMeterNumber.trim(),
                waterMeter = input.waterMeterNumber.trim(),
                electricBitmap = electricBmp,
                waterBitmap = waterBmp
            )
            pdf.finishPage(page2)

            val baos = ByteArrayOutputStream()
            pdf.writeTo(baos)
            baos.toByteArray()
        } finally {
            pdf.close()
            customLeftLogo?.recycle()
            customRightLogo?.recycle()
            electricBmp?.recycle()
            waterBmp?.recycle()
        }
    }

    private fun drawPage1(
        canvas: Canvas,
        leftLogo: Bitmap?,
        rightLogo: Bitmap?,
        dateText: String,
        cluster: String,
        building: String,
        apartment: String,
        isMoveIn: Boolean,
        parentMeter: String,
        electricMeter: String,
        electricReading: String,
        waterMeter: String,
        waterReading: String,
        representativeName: String
    ) {
        canvas.drawColor(Color.WHITE)
        drawHeaderBlock(canvas, leftLogo, rightLogo)

        // Date row (right aligned): Date    3rd-DECEMBER-2026    التاريخ
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 10f
            typeface = Typeface.SANS_SERIF
        }
        val boldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val arabicDate = "التاريخ"
        val arabicWidth = bodyPaint.measureText(arabicDate)
        val arabicX = MARGIN_RIGHT - 16f - arabicWidth
        canvas.drawText(arabicDate, arabicX, 118f, bodyPaint)

        val dateValWidth = bodyPaint.measureText(dateText)
        val dateValX = arabicX - 28f - dateValWidth
        canvas.drawText(dateText, dateValX, 118f, bodyPaint)

        val dateLabel = "Date"
        val dateLabelWidth = bodyPaint.measureText(dateLabel)
        canvas.drawText(dateLabel, dateValX - 16f - dateLabelWidth, 118f, bodyPaint)

        // Greeting
        canvas.drawText("Dear Tenant,", CONTENT_LEFT, 160f, bodyPaint)

        // Unit info table (2 columns x 3 rows)
        val infoTop = 176f
        val infoRowH = 20f
        val infoCol1W = 115f
        val infoRight = MARGIN_RIGHT
        val infoRows = listOf(
            "Cluster Area:" to cluster,
            "Building No:" to building,
            "Apartment No:" to apartment
        )
        infoRows.forEachIndexed { idx, (label, value) ->
            val top = infoTop + idx * infoRowH
            val bottom = top + infoRowH
            drawFilledCell(canvas, CONTENT_LEFT, top, CONTENT_LEFT + infoCol1W, bottom, COLOR_CELL_LIGHT_GRAY)
            drawFilledCell(canvas, CONTENT_LEFT + infoCol1W, top, infoRight, bottom, Color.WHITE)
            drawCellText(canvas, label, CONTENT_LEFT + 6f, top, bottom, boldPaint)
            drawCellText(canvas, value, CONTENT_LEFT + infoCol1W + 6f, top, bottom, bodyPaint)
        }

        // Assignment body paragraph with bold "Outstanding Bill"
        val paraText = "Kindly find the below Kahramaa Meter Assignment of your respective flat. You may proceed with your cancellation and payment of the Outstanding Bill in Kahramaa Service Centers using the assigned premises details."
        val spannable = SpannableStringBuilder(paraText)
        val boldTarget = "Outstanding Bill"
        val startIdx = paraText.indexOf(boldTarget)
        if (startIdx >= 0) {
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                startIdx,
                startIdx + boldTarget.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        val textPaint = TextPaint(bodyPaint).apply {
            textSize = 10f
        }
        val paraLayout = StaticLayout.Builder
            .obtain(spannable, 0, spannable.length, textPaint, (infoRight - CONTENT_LEFT).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2.5f, 1.0f)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(CONTENT_LEFT, 256f)
        paraLayout.draw(canvas)
        canvas.restore()

        // 4-column Meter Reading Table
        val tblLeft = 40f
        val tblRight = 556f
        val c1 = tblLeft + 114f // KAHRAMAA METERS
        val c2 = c1 + 174f      // METER N0.
        val c3 = c2 + 114f      // READING -> Move In
        val tblTop = 324f
        val rowH1 = 26f
        val rowH2 = 30f

        // Header Row 1
        drawFilledCell(canvas, tblLeft, tblTop, c1, tblTop + rowH1, COLOR_CELL_HEADER_GRAY)
        drawFilledCell(canvas, c1, tblTop, c2, tblTop + rowH1, COLOR_CELL_HEADER_GRAY)
        drawFilledCell(canvas, c2, tblTop, tblRight, tblTop + rowH1, COLOR_CELL_HEADER_GRAY)
        drawCenteredText(canvas, "KAHRAMAA METERS", tblLeft, c1, tblTop, tblTop + rowH1, boldPaint)
        drawCenteredText(canvas, "METER N0.", c1, c2, tblTop, tblTop + rowH1, boldPaint)
        drawCenteredText(canvas, "READING", c2, tblRight, tblTop, tblTop + rowH1, boldPaint)

        // Row 2: Parent Meter Number | <value> | Move In | Move Out
        val r2Top = tblTop + rowH1
        val r2Bot = r2Top + rowH2
        drawFilledCell(canvas, tblLeft, r2Top, c1, r2Bot, Color.WHITE)
        drawFilledCell(canvas, c1, r2Top, c2, r2Bot, Color.WHITE)
        drawFilledCell(canvas, c2, r2Top, c3, r2Bot, Color.WHITE)
        drawFilledCell(canvas, c3, r2Top, tblRight, r2Bot, Color.WHITE)
        drawCenteredText(canvas, "Parent Meter Number", tblLeft, c1, r2Top, r2Bot, bodyPaint)
        drawCenteredText(canvas, parentMeter, c1, c2, r2Top, r2Bot, bodyPaint)
        drawCenteredText(canvas, "Move In", c2, c3, r2Top, r2Bot, bodyPaint)
        drawCenteredText(canvas, "Move Out", c3, tblRight, r2Top, r2Bot, bodyPaint)

        // Row 3: Electric Meter (KWH)
        val r3Top = r2Bot
        val r3Bot = r3Top + rowH2
        drawFilledCell(canvas, tblLeft, r3Top, c1, r3Bot, Color.WHITE)
        drawFilledCell(canvas, c1, r3Top, c2, r3Bot, Color.WHITE)
        drawFilledCell(canvas, c2, r3Top, c3, r3Bot, Color.WHITE)
        drawFilledCell(canvas, c3, r3Top, tblRight, r3Bot, Color.WHITE)
        drawCellText(canvas, "Electric Meter (KWH)", tblLeft + 6f, r3Top, r3Bot, bodyPaint)
        drawCenteredText(canvas, electricMeter, c1, c2, r3Top, r3Bot, bodyPaint)
        if (isMoveIn) {
            drawCenteredText(canvas, electricReading, c2, c3, r3Top, r3Bot, bodyPaint)
        } else {
            drawCenteredText(canvas, electricReading, c3, tblRight, r3Top, r3Bot, bodyPaint)
        }

        // Row 4: Water Meter (m³)
        val r4Top = r3Bot
        val r4Bot = r4Top + rowH2
        drawFilledCell(canvas, tblLeft, r4Top, c1, r4Bot, Color.WHITE)
        drawFilledCell(canvas, c1, r4Top, c2, r4Bot, Color.WHITE)
        drawFilledCell(canvas, c2, r4Top, c3, r4Bot, Color.WHITE)
        drawFilledCell(canvas, c3, r4Top, tblRight, r4Bot, Color.WHITE)
        drawCellText(canvas, "Water Meter (m\u00B3)", tblLeft + 6f, r4Top, r4Bot, bodyPaint)
        drawCenteredText(canvas, waterMeter, c1, c2, r4Top, r4Bot, bodyPaint)
        if (isMoveIn) {
            drawCenteredText(canvas, waterReading, c2, c3, r4Top, r4Bot, bodyPaint)
        } else {
            drawCenteredText(canvas, waterReading, c3, tblRight, r4Top, r4Bot, bodyPaint)
        }

        // Note line
        val notePaint = Paint(bodyPaint).apply { textSize = 8.4f }
        canvas.drawText(
            "Note: Ensure to capture a clear image of the meters showing the meter barcode and meter reading.",
            CONTENT_LEFT,
            r4Bot + 24f,
            notePaint
        )

        // Sign-off block
        canvas.drawText("Best Regards,", CONTENT_LEFT, r4Bot + 64f, bodyPaint)

        val sigCenterX = 198f
        val sigBluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SIGNATURE_BLUE
            textSize = 8.2f
            typeface = Typeface.SANS_SERIF
            textAlign = Paint.Align.CENTER
        }
        val sigY = r4Bot + 100f
        canvas.drawText("(Signature over printed name)", sigCenterX, sigY, sigBluePaint)

        val repTitlePaint = Paint(bodyPaint).apply {
            textAlign = Paint.Align.CENTER
            textSize = 10f
        }
        if (representativeName.isNotBlank()) {
            val repNamePaint = Paint(boldPaint).apply {
                textAlign = Paint.Align.CENTER
                textSize = 9.5f
            }
            canvas.drawText(representativeName, sigCenterX, sigY + 13f, repNamePaint)
            canvas.drawText("Property Management Representative", sigCenterX, sigY + 26f, repTitlePaint)
        } else {
            canvas.drawText("Property Management Representative", sigCenterX, sigY + 14f, repTitlePaint)
        }

        // Dashed cut line
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(3.5f, 3f), 0f)
        }
        val dashY = 630f
        canvas.drawLine(14f, dashY, A4_WIDTH_PT - 14f, dashY, dashPaint)

        drawFooterBlock(canvas, pageNumber = 1, totalPages = 2)
    }

    private fun drawPage2(
        canvas: Canvas,
        leftLogo: Bitmap?,
        rightLogo: Bitmap?,
        page2Unit: String,
        electricMeter: String,
        waterMeter: String,
        electricBitmap: Bitmap?,
        waterBitmap: Bitmap?
    ) {
        canvas.drawColor(Color.WHITE)
        drawHeaderBlock(canvas, leftLogo, rightLogo)

        val boxLeft = 72f
        val boxRight = 523f
        val boxMid = (boxLeft + boxRight) / 2f
        val bannerTop = 86f
        val bannerBot = 114f
        val hdrBot = 148f
        val photoBoxBot = 626f

        // Outer box & UNIT NO banner
        drawFilledCell(canvas, boxLeft, bannerTop, boxRight, bannerBot, COLOR_PAGE2_BANNER_BLUE)
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        drawCellText(
            canvas,
            "UNIT NO: ${page2Unit.ifBlank { "MM-" }}",
            boxLeft + 6f,
            bannerTop,
            bannerBot,
            bannerPaint
        )

        // Twin meter headers
        drawFilledCell(canvas, boxLeft, bannerBot, boxMid, hdrBot, COLOR_PAGE2_SUBHEADER_BLUE)
        drawFilledCell(canvas, boxMid, bannerBot, boxRight, hdrBot, COLOR_PAGE2_SUBHEADER_BLUE)
        val subHdrPaint = Paint(bannerPaint).apply { textSize = 10.5f }
        drawCellText(
            canvas,
            "ELECTRIC METER NO: $electricMeter",
            boxLeft + 6f,
            bannerBot,
            hdrBot,
            subHdrPaint
        )
        drawCellText(
            canvas,
            "WATER METER NO: $waterMeter",
            boxMid + 6f,
            bannerBot,
            hdrBot,
            subHdrPaint
        )

        // Photo enclosure cells
        drawFilledCell(canvas, boxLeft, hdrBot, boxMid, photoBoxBot, Color.WHITE)
        drawFilledCell(canvas, boxMid, hdrBot, boxRight, photoBoxBot, Color.WHITE)

        val leftPhotoRect = RectF(boxLeft + 6f, hdrBot + 18f, boxMid - 6f, photoBoxBot - 48f)
        val rightPhotoRect = RectF(boxMid + 6f, hdrBot + 18f, boxRight - 6f, photoBoxBot - 48f)

        drawPhotoFrame(canvas, leftPhotoRect, electricBitmap, "No electric meter photo")
        drawPhotoFrame(canvas, rightPhotoRect, waterBitmap, "No water meter photo")

        drawFooterBlock(canvas, pageNumber = 2, totalPages = 2)
    }

    private fun drawPhotoFrame(
        canvas: Canvas,
        frameRect: RectF,
        bitmap: Bitmap?,
        emptyText: String
    ) {
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        if (bitmap == null) {
            canvas.drawRect(frameRect, borderPaint)
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY
                textSize = 9.5f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                emptyText,
                frameRect.centerX(),
                frameRect.centerY() + 3f,
                placeholderPaint
            )
            return
        }

        // Aspect-fit (center-inside) so barcodes and LCD digits are never clipped
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(frameRect.width() / bw, frameRect.height() / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = frameRect.left + (frameRect.width() - drawW) / 2f
        val top = frameRect.top + (frameRect.height() - drawH) / 2f
        val destRect = RectF(left, top, left + drawW, top + drawH)
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, null, destRect, imgPaint)
        canvas.drawRect(destRect, borderPaint)
    }

    private fun drawHeaderBlock(
        canvas: Canvas,
        leftLogo: Bitmap?,
        rightLogo: Bitmap?
    ) {
        val top = 28f
        val mid = 52f
        val bot = 78f
        val left = 36f
        val col1R = 108f
        val col2R = 490f
        val right = 559f

        drawFilledCell(canvas, left, top, col1R, bot, Color.WHITE)
        drawFilledCell(canvas, col1R, top, col2R, mid, COLOR_HEADER_BLUE)
        drawFilledCell(canvas, col1R, mid, col2R, bot, COLOR_HEADER_CREAM)
        drawFilledCell(canvas, col2R, top, right, bot, Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(titlePaint).apply {
            textSize = 11.4f
        }
        drawCenteredText(canvas, "MASAKEN MESAIMEER PROJECT", col1R, col2R, top, mid, titlePaint)
        drawCenteredText(canvas, "Kahramaa Meter Assignment Form \u2013 Move In/Out", col1R, col2R, mid, bot, subtitlePaint)

        val leftRect = RectF(left + 5f, top + 4f, col1R - 5f, bot - 4f)
        if (leftLogo != null) {
            drawLogoAspectFit(canvas, leftLogo, leftRect)
        } else {
            drawFallbackMasakenLogo(canvas, leftRect)
        }

        val rightRect = RectF(col2R + 5f, top + 4f, right - 5f, bot - 4f)
        if (rightLogo != null) {
            drawLogoAspectFit(canvas, rightLogo, rightRect)
        } else {
            drawFallbackWaseefLogo(canvas, rightRect)
        }
    }

    private fun drawLogoAspectFit(canvas: Canvas, bmp: Bitmap, box: RectF) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(box.width() / bw, box.height() / bh)
        val dw = bw * scale
        val dh = bh * scale
        val l = box.left + (box.width() - dw) / 2f
        val t = box.top + (box.height() - dh) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
    }

    private fun drawFallbackMasakenLogo(canvas: Canvas, box: RectF) {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B5B2A8")
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
        }
        val cx = box.centerX()
        val cy = box.centerY()
        val roofPath = Path().apply {
            moveTo(box.left + 8f, cy - 3f)
            lineTo(cx, box.top + 3f)
            lineTo(box.right - 8f, cy - 3f)
        }
        canvas.drawPath(roofPath, strokePaint)
        val arabicPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A877D")
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("مساكن", cx, cy + 5f, arabicPaint)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A877D")
            textSize = 5.4f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("MASAKEN", cx, box.bottom - 3f, subPaint)
    }

    private fun drawFallbackWaseefLogo(canvas: Canvas, box: RectF) {
        val cx = box.centerX()
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D59B27")
            style = Paint.Style.FILL
        }
        val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D3E6E")
            style = Paint.Style.FILL
        }
        // Stylized Waseef dual wing/swoosh mark
        val leftWing = Path().apply {
            moveTo(cx - 14f, box.top + 5f)
            quadTo(cx - 4f, box.top + 8f, cx - 1f, box.top + 15f)
            quadTo(cx - 8f, box.top + 11f, cx - 14f, box.top + 5f)
            close()
        }
        val rightWing = Path().apply {
            moveTo(cx + 14f, box.top + 5f)
            quadTo(cx + 4f, box.top + 8f, cx + 1f, box.top + 15f)
            quadTo(cx + 8f, box.top + 11f, cx + 14f, box.top + 5f)
            close()
        }
        canvas.drawPath(leftWing, goldPaint)
        canvas.drawPath(rightWing, navyPaint)

        val arPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D3E6E")
            textSize = 10f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("وصيف", cx, box.top + 27f, arPaint)
        val enPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D3E6E")
            textSize = 8.4f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.SANS_SERIF
        }
        canvas.drawText("Waseef", cx, box.bottom - 3f, enPaint)
    }

    private fun drawFooterBlock(canvas: Canvas, pageNumber: Int, totalPages: Int) {
        val top = 772f
        val bot = 804f
        val xs = floatArrayOf(31f, 94f, 250f, 302f, 355f, 405f, 469f, 501f, 563f)
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 8.6f
            typeface = Typeface.SANS_SERIF
        }
        for (i in 0 until xs.size - 1) {
            drawFilledCell(canvas, xs[i], top, xs[i + 1], bot, Color.WHITE)
        }
        drawCellText(canvas, "Doc No:", xs[0] + 6f, top, bot, cellPaint)
        drawCellText(canvas, "WSF-MM-PMD-KMA", xs[1] + 6f, top, bot, cellPaint)
        drawCellText(canvas, "Revision", xs[2] + 6f, top, bot, cellPaint)
        drawCenteredText(canvas, "02", xs[3], xs[4], top, bot, cellPaint)
        // Two-line "Revision / Date:"
        canvas.drawText("Revision", xs[4] + 5f, top + 13f, cellPaint)
        canvas.drawText("Date:", xs[4] + 5f, top + 24f, cellPaint)
        drawCenteredText(canvas, "March 12,2023", xs[5], xs[6], top, bot, cellPaint)
        drawCellText(canvas, "Page", xs[6] + 5f, top, bot, cellPaint)
        drawCenteredText(canvas, formatFooterPageLabel(pageNumber, totalPages), xs[7], xs[8], top, bot, cellPaint)
    }

    private fun drawFilledCell(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        fillColor: Int
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
        }
        canvas.drawRect(left, top, right, bottom, fill)
        canvas.drawRect(left, top, right, bottom, stroke)
    }

    private fun drawCellText(
        canvas: Canvas,
        text: String,
        x: Float,
        cellTop: Float,
        cellBottom: Float,
        paint: Paint
    ) {
        val fm = paint.fontMetrics
        val baseline = (cellTop + cellBottom) / 2f - (fm.ascent + fm.descent) / 2f
        val leftAligned = Paint(paint).apply { textAlign = Paint.Align.LEFT }
        canvas.drawText(text, x, baseline, leftAligned)
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        cellLeft: Float,
        cellRight: Float,
        cellTop: Float,
        cellBottom: Float,
        paint: Paint
    ) {
        val fm = paint.fontMetrics
        val baseline = (cellTop + cellBottom) / 2f - (fm.ascent + fm.descent) / 2f
        val centered = Paint(paint).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(text, (cellLeft + cellRight) / 2f, baseline, centered)
    }

    private fun decodePhotoForPdf(path: String): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!LocalFolderArchiveManager.isWithinAppStorage(context, file)) return null
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                MAX_PDF_PHOTO_DIM_PX
            )
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val rotationDegrees = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        return if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
    }

    companion object {
        const val A4_WIDTH_PT = 595
        const val A4_HEIGHT_PT = 842
        private const val CONTENT_LEFT = 40f
        private const val MARGIN_RIGHT = 556f
        private const val MAX_PDF_PHOTO_DIM_PX = 1400

        private val COLOR_HEADER_BLUE = Color.parseColor("#95B3D7")
        private val COLOR_HEADER_CREAM = Color.parseColor("#F9F4DF")
        private val COLOR_CELL_LIGHT_GRAY = Color.parseColor("#F2F2F2")
        private val COLOR_CELL_HEADER_GRAY = Color.parseColor("#D9D9D9")
        private val COLOR_SIGNATURE_BLUE = Color.parseColor("#1F4E79")
        private val COLOR_PAGE2_BANNER_BLUE = Color.parseColor("#BDD7EE")
        private val COLOR_PAGE2_SUBHEADER_BLUE = Color.parseColor("#DDEBF7")

        fun buildSuggestedPdfFileName(unitCode: String, movementType: String): String {
            val cleanUnit = SiteUnitCatalog.parseKahramaaUnitParts(unitCode).canonicalUnitKey
                .replace(Regex("""[^A-Za-z0-9_-]"""), "_")
                .ifBlank { "UNIT" }
            val moveSuffix = if (KahramaaMovementType.normalize(movementType) == KahramaaMovementType.MOVE_IN) {
                "MoveIn"
            } else {
                "MoveOut"
            }
            return "Kahramaa_${cleanUnit}_${moveSuffix}.pdf"
        }

        internal fun formatFooterPageLabel(pageNumber: Int, totalPages: Int): String =
            "$pageNumber | $totalPages"
    }
}
