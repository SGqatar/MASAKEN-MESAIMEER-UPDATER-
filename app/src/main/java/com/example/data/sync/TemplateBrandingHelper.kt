package com.example.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream

/**
 * Produces crisp JPEG header logo bytes for official Waseef / Masaken Mesaimeer
 * Excel templates (WSF-PMD-F-07 Key Register and Padel & Football Court logs).
 */
object TemplateBrandingHelper {

    fun buildWaseefHeaderLogoJpeg(context: Context): ByteArray? = runCatching {
        val extractor = DocxTemplateLogoExtractor(context)
        val (_, customWaseef) = extractor.loadLogoBitmaps()

        val width = 260
        val height = 112
        val outBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.drawColor(Color.WHITE)

        if (customWaseef != null) {
            val bw = customWaseef.width.toFloat().coerceAtLeast(1f)
            val bh = customWaseef.height.toFloat().coerceAtLeast(1f)
            val pad = 8f
            val boxW = width - pad * 2f
            val boxH = height - pad * 2f
            val scale = minOf(boxW / bw, boxH / bh)
            val dw = bw * scale
            val dh = bh * scale
            val left = (width - dw) / 2f
            val top = (height - dh) / 2f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(customWaseef, null, RectF(left, top, left + dw, top + dh), paint)
        } else {
            val cx = width / 2f
            val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#D59B27")
                style = Paint.Style.FILL
            }
            val navyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D3E6E")
                style = Paint.Style.FILL
            }
            val leftWing = Path().apply {
                moveTo(cx - 42f, 16f)
                quadTo(cx - 14f, 24f, cx - 3f, 44f)
                quadTo(cx - 24f, 34f, cx - 42f, 16f)
                close()
            }
            val rightWing = Path().apply {
                moveTo(cx + 42f, 16f)
                quadTo(cx + 14f, 24f, cx + 3f, 44f)
                quadTo(cx + 24f, 34f, cx + 42f, 16f)
                close()
            }
            canvas.drawPath(leftWing, goldPaint)
            canvas.drawPath(rightWing, navyPaint)

            val arPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D3E6E")
                textSize = 24f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("وصيف", cx, 74f, arPaint)

            val enPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D3E6E")
                textSize = 20f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("Waseef", cx, 98f, enPaint)
        }

        val baos = ByteArrayOutputStream()
        outBmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
        outBmp.recycle()
        baos.toByteArray()
    }.getOrNull()
}
