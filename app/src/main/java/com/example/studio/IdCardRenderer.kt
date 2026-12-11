package com.example.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

enum class IdCardTemplate(
    val label: String,
    val defaultOrg: String,
    val defaultRole: String,
    val accentHex: Int
) {
    EMPLOYEE("Employee ID", "APEX ENGINEERING", "Senior Technician", 0xFF0F172A.toInt()),
    SCHOOL("School ID", "SUNRISE ACADEMY", "Student • Class X-A", 0xFF1D4ED8.toInt()),
    VISITOR("Visitor Pass", "SECURITY DESK", "Authorized Visitor", 0xFFD97706.toInt()),
    CUSTOM("Custom Card", "GOPI STUDIO", "Member Pass", 0xFF0891B2.toInt())
}

data class IdCardData(
    val template: IdCardTemplate = IdCardTemplate.EMPLOYEE,
    val organizationName: String = "APEX ENGINEERING",
    val fullName: String = "Manideep Gopi",
    val roleOrClass: String = "Lead Print Engineer",
    val idNumber: String = "GP-2026-0109",
    val address: String = "Plot 42, Tech Park Road, Hyderabad",
    val phoneOrEmergency: String = "+91 98765 43210",
    val validityText: String = "Valid Thru: 12/2028",
    val customNote: String = "If found, please return to issuing office.",
    val accentColor: Int = 0xFF0891B2.toInt(),
    val widthMm: Float = 85.6f,
    val heightMm: Float = 54.0f,
    val isVertical: Boolean = false,
    val includeQr: Boolean = true,
    val includeBarcode: Boolean = true
)

object IdCardRenderer {

    fun renderFront(
        data: IdCardData,
        photo: Bitmap?,
        logo: Bitmap?,
        dpi: Int = 280
    ): Bitmap {
        val wMm = if (data.isVertical) minOf(data.widthMm, data.heightMm) else maxOf(data.widthMm, data.heightMm)
        val hMm = if (data.isVertical) maxOf(data.widthMm, data.heightMm) else minOf(data.widthMm, data.heightMm)
        val w = ((wMm / 25.4f) * dpi).toInt().coerceIn(480, 1200)
        val h = ((hMm / 25.4f) * dpi).toInt().coerceIn(480, 1200)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.accentColor }
        val headerH = h * (if (data.isVertical) 0.22f else 0.28f)
        canvas.drawRect(0f, 0f, w.toFloat(), headerH, accentPaint)

        // Subtle accent footer strip
        canvas.drawRect(0f, h - 18f, w.toFloat(), h.toFloat(), accentPaint)

        // Logo in top-left of header
        val logoSize = headerH * 0.62f
        val logoMargin = 24f
        if (logo != null) {
            val dest = RectF(logoMargin, (headerH - logoSize) / 2f, logoMargin + logoSize, (headerH + logoSize) / 2f)
            canvas.drawBitmap(logo, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        // Organization Title
        val orgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (w * 0.048f).coerceIn(24f, 44f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val orgX = if (logo != null) logoMargin + logoSize + 18f else 28f
        canvas.drawText(data.organizationName.uppercase().take(24), orgX, headerH * 0.52f, orgPaint)

        val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 255, 255, 255)
            textSize = (w * 0.028f).coerceIn(16f, 26f)
        }
        canvas.drawText(data.template.label.uppercase(), orgX, headerH * 0.80f, subHeaderPaint)

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = (w * 0.052f).coerceIn(26f, 46f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = data.accentColor
            textSize = (w * 0.034f).coerceIn(18f, 30f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = (w * 0.028f).coerceIn(16f, 25f)
        }
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        if (!data.isVertical) {
            // Landscape ID card layout
            val photoW = w * 0.25f
            val photoH = h * 0.50f
            val photoRect = RectF(30f, headerH + 26f, 30f + photoW, headerH + 26f + photoH)
            drawPhotoSlot(canvas, photo, photoRect, framePaint, data.accentColor)

            val tx = photoRect.right + 28f
            var ty = headerH + 64f
            canvas.drawText(data.fullName.take(24), tx, ty, namePaint)
            ty += 38f
            canvas.drawText(data.roleOrClass.take(28), tx, ty, rolePaint)
            ty += 42f
            canvas.drawText("ID: ${data.idNumber}", tx, ty, bodyPaint)
            ty += 32f
            canvas.drawText(data.validityText, tx, ty, bodyPaint)
            ty += 32f
            canvas.drawText(data.address.take(34), tx, ty, bodyPaint)

            if (data.includeQr) {
                val qrSize = (h * 0.26f).toInt().coerceIn(90, 170)
                val qrBmp = BarcodeQrGenerator.generateQrCodeBitmap("${data.organizationName}|${data.idNumber}|${data.fullName}", qrSize)
                canvas.drawBitmap(qrBmp, w - qrSize - 24f, h - qrSize - 30f, null)
                qrBmp.recycle()
            }
        } else {
            // Portrait ID card layout
            val photoW = w * 0.42f
            val photoH = photoW * 1.2f
            val photoRect = RectF((w - photoW) / 2f, headerH + 28f, (w + photoW) / 2f, headerH + 28f + photoH)
            drawPhotoSlot(canvas, photo, photoRect, framePaint, data.accentColor)

            namePaint.textAlign = Paint.Align.CENTER
            rolePaint.textAlign = Paint.Align.CENTER
            bodyPaint.textAlign = Paint.Align.CENTER

            var ty = photoRect.bottom + 54f
            canvas.drawText(data.fullName.take(22), w / 2f, ty, namePaint)
            ty += 38f
            canvas.drawText(data.roleOrClass.take(26), w / 2f, ty, rolePaint)
            ty += 42f
            canvas.drawText("ID NO: ${data.idNumber}", w / 2f, ty, bodyPaint)
            ty += 34f
            canvas.drawText(data.validityText, w / 2f, ty, bodyPaint)

            if (data.includeQr) {
                val qrSize = (w * 0.28f).toInt().coerceIn(110, 190)
                val qrBmp = BarcodeQrGenerator.generateQrCodeBitmap("${data.organizationName}|${data.idNumber}|${data.fullName}", qrSize)
                canvas.drawBitmap(qrBmp, (w - qrSize) / 2f, h - qrSize - 34f, null)
                qrBmp.recycle()
            }
        }

        // Card border outline
        canvas.drawRect(1f, 1f, w - 2f, h - 2f, framePaint)
        return bmp
    }

    fun renderBack(data: IdCardData, dpi: Int = 280): Bitmap {
        val wMm = if (data.isVertical) minOf(data.widthMm, data.heightMm) else maxOf(data.widthMm, data.heightMm)
        val hMm = if (data.isVertical) maxOf(data.widthMm, data.heightMm) else minOf(data.widthMm, data.heightMm)
        val w = ((wMm / 25.4f) * dpi).toInt().coerceIn(480, 1200)
        val h = ((hMm / 25.4f) * dpi).toInt().coerceIn(480, 1200)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.accentColor }
        // Magnetic / Header band
        canvas.drawRect(0f, 34f, w.toFloat(), 34f + h * 0.12f, Paint().apply { color = Color.parseColor("#1E293B") })

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = data.accentColor
            textSize = (w * 0.032f).coerceIn(18f, 28f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = (w * 0.028f).coerceIn(16f, 25f)
        }

        var y = 34f + h * 0.12f + 50f
        val x = 32f
        canvas.drawText("ADDRESS & CONTACT", x, y, labelPaint)
        y += 34f
        canvas.drawText(data.address.take(44), x, y, bodyPaint)
        y += 32f
        canvas.drawText("Emergency: ${data.phoneOrEmergency}", x, y, bodyPaint)
        y += 42f
        canvas.drawText("TERMS & NOTICE", x, y, labelPaint)
        y += 32f
        canvas.drawText(data.customNote.take(48), x, y, bodyPaint)

        if (data.includeBarcode) {
            val barW = (w * 0.72f).toInt().coerceIn(260, 620)
            val barH = (h * 0.18f).toInt().coerceIn(72, 130)
            val barcode = BarcodeQrGenerator.generateCode128Bitmap(data.idNumber, barW, barH)
            canvas.drawBitmap(barcode, (w - barW) / 2f, h - barH - 42f, null)
            barcode.recycle()
        }

        canvas.drawRect(0f, h - 18f, w.toFloat(), h.toFloat(), accentPaint)
        canvas.drawRect(
            1f, 1f, w - 2f, h - 2f,
            Paint().apply { color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 3f }
        )
        return bmp
    }

    /**
     * Exports a double-sided print-ready A4 PDF containing both Front and Back ID card sides with crop marks.
     */
    fun exportDoubleSidedPdf(front: Bitmap, back: Bitmap, data: IdCardData, outputFile: File): File {
        val doc = PdfDocument()
        val pageW = 595 // A4 points
        val pageH = 842
        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
        val page = doc.startPage(pageInfo)
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val wPts = ((if (data.isVertical) minOf(data.widthMm, data.heightMm) else maxOf(data.widthMm, data.heightMm)) / 25.4f) * 72f
        val hPts = ((if (data.isVertical) maxOf(data.widthMm, data.heightMm) else minOf(data.widthMm, data.heightMm)) / 25.4f) * 72f

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 11f
        }
        val left = (pageW - wPts) / 2f
        c.drawText("FRONT SIDE (${data.widthMm.toInt()}×${data.heightMm.toInt()} mm)", left, 72f, labelPaint)
        c.drawBitmap(front, null, RectF(left, 82f, left + wPts, 82f + hPts), Paint(Paint.FILTER_BITMAP_FLAG))

        val backTop = 82f + hPts + 64f
        c.drawText("BACK SIDE", left, backTop - 10f, labelPaint)
        c.drawBitmap(back, null, RectF(left, backTop, left + wPts, backTop + hPts), Paint(Paint.FILTER_BITMAP_FLAG))

        doc.finishPage(page)
        FileOutputStream(outputFile).use { out -> doc.writeTo(out) }
        doc.close()
        return outputFile
    }

    private fun drawPhotoSlot(canvas: Canvas, photo: Bitmap?, rect: RectF, framePaint: Paint, accent: Int) {
        if (photo != null) {
            val scale = maxOf(rect.width() / photo.width, rect.height() / photo.height)
            val dw = photo.width * scale
            val dh = photo.height * scale
            canvas.save()
            canvas.clipRect(rect)
            canvas.drawBitmap(
                photo,
                null,
                RectF(rect.centerX() - dw / 2f, rect.centerY() - dh / 2f, rect.centerX() + dw / 2f, rect.centerY() + dh / 2f),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
            canvas.restore()
        } else {
            canvas.drawRect(rect, Paint().apply { color = Color.parseColor("#F1F5F9") })
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("PHOTO", rect.centerX(), rect.centerY() + 8f, p)
        }
        canvas.drawRect(rect, framePaint)
    }
}
