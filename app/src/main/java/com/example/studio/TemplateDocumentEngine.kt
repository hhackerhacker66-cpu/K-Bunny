package com.example.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.data.model.PaperSize
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

enum class PhotocopyFilter(val label: String) {
    BW_XEROX("B&W Crisp Xerox"),
    GRAYSCALE("Grayscale Copy"),
    COLOR_ENHANCED("Color Copy"),
    ORIGINAL("Original")
}

enum class PrintableTemplateType(val label: String, val subtitle: String) {
    RULED_NOTEBOOK("Ruled Notebook", "College / wide ruled writing sheet"),
    GRAPH_GRID("Graph Grid", "5mm / 10mm engineering grid paper"),
    MONTHLY_CALENDAR("Monthly Calendar", "Real calendar dates for any month"),
    DAILY_TODO("Daily Planner", "Priorities, checkboxes & notes"),
    MUSIC_STAFF("Music Staff", "10 crisp 5-line notation staves"),
    CALLIGRAPHY("Calligraphy Guide", "Slanted handwriting practice sheet")
}

data class InvoiceLineItem(
    val description: String,
    val quantity: Int = 1,
    val unitPrice: Double = 0.0
) {
    val lineTotal: Double get() = quantity.coerceAtLeast(0) * unitPrice.coerceAtLeast(0.0)
}

data class InvoiceData(
    val businessName: String = "EASY PRINT STUDIO",
    val businessAddress: String = "Main Road, City Center • Ph: +91 98765 43210",
    val customerName: String = "Walk-in Customer",
    val invoiceNumber: String = "INV-2026-001",
    val invoiceDate: String = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()),
    val currencySymbol: String = "₹",
    val taxPercent: Double = 0.0,
    val notes: String = "Thank you for your business!",
    val accentColor: Int = Color.rgb(29, 78, 216),
    val items: List<InvoiceLineItem> = listOf(
        InvoiceLineItem("A4 Color Printing", 5, 10.0),
        InvoiceLineItem("Passport Photo Set (8 pcs)", 1, 80.0),
        InvoiceLineItem("ID Card Lamination", 2, 30.0)
    )
) {
    val subtotal: Double get() = items.sumOf { it.lineTotal }
    val taxAmount: Double get() = subtotal * (taxPercent.coerceIn(0.0, 50.0) / 100.0)
    val grandTotal: Double get() = subtotal + taxAmount
}

enum class NoticeFrameStyle(val label: String) {
    BANNER("Header Banner"),
    DOUBLE_FRAME("Double Frame"),
    CLEAN_BORDER("Clean Border"),
    MINIMAL("Minimal")
}

data class NoticePosterData(
    val headline: String = "NOTICE",
    val body: String = "Please keep this area clean.\nThank you for your cooperation.",
    val footer: String = "",
    val qrContent: String = "",
    val paperSize: PaperSize = PaperSize.A4,
    val accentColor: Int = Color.rgb(29, 78, 216),
    val frameStyle: NoticeFrameStyle = NoticeFrameStyle.BANNER,
    val centered: Boolean = true,
    val textScale: Float = 1.0f
)

/**
 * 100% Offline Canvas & PDF Document Generator for Easy Print.
 * Renders real high-resolution printable sheets for Photocopy, ID 2-in-1 Copy,
 * Printable Paper Forms, Business Invoices, and Custom Notices/Labels.
 */
object TemplateDocumentEngine {

    private fun pagePixels(paperSize: PaperSize, dpi: Int): Pair<Int, Int> {
        val w = ((paperSize.widthMm / 25.4f) * dpi).roundToInt().coerceIn(480, 2600)
        val h = ((paperSize.heightMm / 25.4f) * dpi).roundToInt().coerceIn(640, 3600)
        return w to h
    }

    /**
     * Builds a Paint with photocopy filter + brightness/darkness + contrast color matrix.
     */
    private fun photocopyPaint(filter: PhotocopyFilter, darkness: Float, contrast: Float): Paint {
        val cm = when (filter) {
            PhotocopyFilter.ORIGINAL -> ColorMatrix()
            PhotocopyFilter.COLOR_ENHANCED -> ColorMatrix(
                floatArrayOf(
                    1.15f, 0f, 0f, 0f, -8f,
                    0f, 1.15f, 0f, 0f, -8f,
                    0f, 0f, 1.15f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            PhotocopyFilter.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            PhotocopyFilter.BW_XEROX -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            2.8f, 0f, 0f, 0f, -235f,
                            0f, 2.8f, 0f, 0f, -235f,
                            0f, 0f, 2.8f, 0f, -235f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }
        // darkness in [-60..60]: positive = darker ink, negative = lighter
        val brightShift = -darkness
        val c = contrast.coerceIn(0.6f, 1.8f)
        val translate = (-0.5f * c + 0.5f) * 255f + brightShift
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, translate,
                    0f, c, 0f, 0f, translate,
                    0f, 0f, c, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }

    /**
     * Renders a single document photocopy cleanly centered onto the selected paper sheet.
     */
    fun renderSinglePhotocopySheet(
        source: Bitmap,
        paperSize: PaperSize = PaperSize.A4,
        filter: PhotocopyFilter = PhotocopyFilter.BW_XEROX,
        darkness: Float = 0f,
        contrast: Float = 1.0f,
        rotationDegrees: Int = 0,
        dpi: Int = 180
    ): Bitmap {
        val (w, h) = pagePixels(paperSize, dpi)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val margin = (w * 0.045f)
        val availW = w - margin * 2
        val availH = h - margin * 2

        val rotated = if (rotationDegrees % 360 != 0) {
            val m = android.graphics.Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else source

        val scale = min(availW / rotated.width, availH / rotated.height)
        val dw = rotated.width * scale
        val dh = rotated.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f

        val paint = photocopyPaint(filter, darkness, contrast)
        canvas.drawBitmap(rotated, null, RectF(left, top, left + dw, top + dh), paint)
        if (rotated !== source) rotated.recycle()
        return out
    }

    /**
     * Renders Front & Back of an ID card (Aadhaar, PAN, License, Student ID) onto ONE A4/A5 sheet
     * at realistic CR80 aspect ratio with crisp dashed cut-guide frames.
     */
    fun renderIdTwoInOneCopySheet(
        front: Bitmap?,
        back: Bitmap?,
        paperSize: PaperSize = PaperSize.A4,
        filter: PhotocopyFilter = PhotocopyFilter.BW_XEROX,
        darkness: Float = 0f,
        contrast: Float = 1.0f,
        frontRotation: Int = 0,
        backRotation: Int = 0,
        showCutGuides: Boolean = true,
        dpi: Int = 180
    ): Bitmap {
        val (w, h) = pagePixels(paperSize, dpi)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        // Realistic ID card size on sheet (~96mm x 60mm scaled gently for readable photocopy)
        val cardW = (w * 0.52f).coerceAtMost(w * 0.78f)
        val cardH = cardW / 1.586f
        val cx = w / 2f
        val topY1 = h * 0.14f
        val topY2 = topY1 + cardH + h * 0.08f

        val paint = photocopyPaint(filter, darkness, contrast)
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(150, 160, 175)
            style = Paint.Style.STROKE
            strokeWidth = (dpi / 90f).coerceAtLeast(1.5f)
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 130, 145)
            textSize = (dpi * 0.09f).coerceAtLeast(14f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        fun drawSlot(bmp: Bitmap?, rot: Int, topY: Float, slotLabel: String) {
            val rect = RectF(cx - cardW / 2f, topY, cx + cardW / 2f, topY + cardH)
            if (bmp != null) {
                val r = if (rot % 360 != 0) {
                    val m = android.graphics.Matrix().apply { postRotate(rot.toFloat()) }
                    Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                } else bmp
                val pad = 4f
                val innerW = rect.width() - pad * 2
                val innerH = rect.height() - pad * 2
                val scale = min(innerW / r.width, innerH / r.height)
                val dw = r.width * scale
                val dh = r.height * scale
                val l = rect.centerX() - dw / 2f
                val t = rect.centerY() - dh / 2f
                canvas.drawBitmap(r, null, RectF(l, t, l + dw, t + dh), paint)
                if (r !== bmp) r.recycle()
            } else {
                val placeholderBg = Paint().apply { color = Color.rgb(245, 247, 250) }
                canvas.drawRoundRect(rect, 12f, 12f, placeholderBg)
                canvas.drawText(slotLabel, rect.centerX(), rect.centerY() + labelPaint.textSize * 0.35f, labelPaint)
            }
            if (showCutGuides) {
                canvas.drawRoundRect(rect, 10f, 10f, guidePaint)
            }
        }

        drawSlot(front, frontRotation, topY1, "FRONT SIDE (Tap to Capture / Select)")
        drawSlot(back, backRotation, topY2, "BACK SIDE (Tap to Capture / Select)")

        return out
    }

    /**
     * Renders any built-in printable paper form / template at crisp resolution.
     */
    fun renderPrintableTemplate(
        type: PrintableTemplateType,
        paperSize: PaperSize = PaperSize.A4,
        monthZeroBased: Int = Calendar.getInstance().get(Calendar.MONTH),
        year: Int = Calendar.getInstance().get(Calendar.YEAR),
        wideSpacing: Boolean = false,
        titleText: String = "",
        dpi: Int = 150
    ): Bitmap {
        val (w, h) = pagePixels(paperSize, dpi)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        when (type) {
            PrintableTemplateType.RULED_NOTEBOOK -> drawRuledNotebook(c, w, h, wideSpacing, titleText, dpi)
            PrintableTemplateType.GRAPH_GRID -> drawGraphGrid(c, w, h, wideSpacing, dpi)
            PrintableTemplateType.MONTHLY_CALENDAR -> drawMonthlyCalendar(c, w, h, monthZeroBased, year, dpi)
            PrintableTemplateType.DAILY_TODO -> drawDailyTodo(c, w, h, titleText, dpi)
            PrintableTemplateType.MUSIC_STAFF -> drawMusicStaff(c, w, h, titleText, dpi)
            PrintableTemplateType.CALLIGRAPHY -> drawCalligraphyGuide(c, w, h, dpi)
        }
        return bmp
    }

    private fun drawRuledNotebook(c: Canvas, w: Int, h: Int, wide: Boolean, title: String, dpi: Int) {
        val lineSpacing = ((if (wide) 9.0f else 7.1f) / 25.4f) * dpi
        val topHeader = h * 0.105f
        val leftMargin = w * 0.135f

        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(186, 212, 240)
            strokeWidth = (dpi / 110f).coerceAtLeast(1.2f)
        }
        val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(235, 130, 140)
            strokeWidth = (dpi / 95f).coerceAtLeast(1.5f)
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 65, 81)
            textSize = (dpi * 0.13f).coerceAtLeast(18f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 130, 145)
            textSize = (dpi * 0.085f).coerceAtLeast(13f)
        }

        // Top header bar & Date box
        c.drawText(title.ifBlank { "NOTES" }, leftMargin + 10f, topHeader * 0.62f, headerPaint)
        c.drawText("DATE: ____ / ____ / ______", w - w * 0.34f, topHeader * 0.62f, subPaint)

        // Double horizontal header divider
        c.drawLine(0f, topHeader, w.toFloat(), topHeader, marginPaint)
        c.drawLine(0f, topHeader + 4f, w.toFloat(), topHeader + 4f, marginPaint)

        // Horizontal ruled lines
        var y = topHeader + lineSpacing
        while (y < h - h * 0.04f) {
            c.drawLine(0f, y, w.toFloat(), y, rulePaint)
            y += lineSpacing
        }

        // Double vertical red margin line
        c.drawLine(leftMargin, 0f, leftMargin, h.toFloat(), marginPaint)
        c.drawLine(leftMargin + 4f, 0f, leftMargin + 4f, h.toFloat(), marginPaint)
    }

    private fun drawGraphGrid(c: Canvas, w: Int, h: Int, tenMm: Boolean, dpi: Int) {
        val margin = w * 0.055f
        val stepMm = if (tenMm) 10f else 5f
        val stepPx = (stepMm / 25.4f) * dpi
        val minorPaint = Paint().apply {
            color = Color.rgb(208, 226, 242)
            strokeWidth = (dpi / 150f).coerceAtLeast(1f)
        }
        val majorPaint = Paint().apply {
            color = Color.rgb(120, 168, 212)
            strokeWidth = (dpi / 85f).coerceAtLeast(1.8f)
        }
        val borderPaint = Paint().apply {
            color = Color.rgb(75, 115, 160)
            style = Paint.Style.STROKE
            strokeWidth = (dpi / 75f).coerceAtLeast(2f)
        }

        val left = margin
        val top = margin
        val right = w - margin
        val bottom = h - margin

        var col = 0
        var x = left
        while (x <= right + 0.5f) {
            c.drawLine(x, top, x, bottom, if (col % 5 == 0) majorPaint else minorPaint)
            x += stepPx
            col++
        }

        var row = 0
        var y = top
        while (y <= bottom + 0.5f) {
            c.drawLine(left, y, right, y, if (row % 5 == 0) majorPaint else minorPaint)
            y += stepPx
            row++
        }
        c.drawRect(left, top, right, bottom, borderPaint)
    }

    private fun drawMonthlyCalendar(c: Canvas, w: Int, h: Int, monthZeroBased: Int, year: Int, dpi: Int) {
        val m = monthZeroBased.coerceIn(0, 11)
        val y = year.coerceIn(1970, 2100)
        val margin = w * 0.06f
        val monthName = DateFormatSymbols(Locale.US).months[m].uppercase(Locale.US)

        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(29, 78, 216)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (dpi * 0.24f).coerceAtLeast(28f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val bannerRect = RectF(margin, margin, w - margin, margin + h * 0.085f)
        c.drawRoundRect(bannerRect, 14f, 14f, bannerPaint)
        c.drawText("$monthName  $y", w / 2f, bannerRect.centerY() + titlePaint.textSize * 0.34f, titlePaint)

        val days = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        val gridTop = bannerRect.bottom + h * 0.025f
        val headerH = h * 0.042f
        val gridW = w - margin * 2
        val cellW = gridW / 7f

        val dayHdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (dpi * 0.095f).coerceAtLeast(13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val weekendHdrBg = Paint().apply { color = Color.rgb(239, 246, 255) }
        val borderPaint = Paint().apply {
            color = Color.rgb(180, 194, 212)
            style = Paint.Style.STROKE
            strokeWidth = (dpi / 110f).coerceAtLeast(1.2f)
        }

        days.forEachIndexed { i, d ->
            val r = RectF(margin + i * cellW, gridTop, margin + (i + 1) * cellW, gridTop + headerH)
            if (i == 0 || i == 6) c.drawRect(r, weekendHdrBg)
            c.drawRect(r, borderPaint)
            c.drawText(d, r.centerX(), r.centerY() + dayHdrPaint.textSize * 0.35f, dayHdrPaint)
        }

        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val firstDayOffset = cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        val maxDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val rows = 6
        val cellsTop = gridTop + headerH
        val cellsTotalH = h * 0.58f
        val cellH = cellsTotalH / rows

        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (dpi * 0.11f).coerceAtLeast(15f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val weekendCellBg = Paint().apply { color = Color.rgb(248, 250, 252) }

        var dayCounter = 1
        for (row in 0 until rows) {
            for (col in 0 until 7) {
                val cellIndex = row * 7 + col
                val rect = RectF(
                    margin + col * cellW,
                    cellsTop + row * cellH,
                    margin + (col + 1) * cellW,
                    cellsTop + (row + 1) * cellH
                )
                if (col == 0 || col == 6) c.drawRect(rect, weekendCellBg)
                c.drawRect(rect, borderPaint)
                if (cellIndex >= firstDayOffset && dayCounter <= maxDays) {
                    c.drawText(
                        dayCounter.toString(),
                        rect.left + cellW * 0.12f,
                        rect.top + numPaint.textSize * 1.25f,
                        numPaint
                    )
                    dayCounter++
                }
            }
        }

        // Bottom Notes section
        val notesTop = cellsTop + cellsTotalH + h * 0.03f
        val notesBottom = h - margin
        val notesRect = RectF(margin, notesTop, w - margin, notesBottom)
        c.drawRoundRect(notesRect, 12f, 12f, borderPaint)
        val notesTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(29, 78, 216)
            textSize = (dpi * 0.095f).coerceAtLeast(14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        c.drawText("MONTHLY NOTES & GOALS", notesRect.left + 16f, notesRect.top + notesTitle.textSize * 1.5f, notesTitle)
        val linePaint = Paint().apply {
            color = Color.rgb(215, 224, 236)
            strokeWidth = 1.2f
        }
        var ly = notesRect.top + notesTitle.textSize * 2.8f
        val step = (notesRect.height() - notesTitle.textSize * 3f) / 4f
        repeat(4) {
            if (ly < notesRect.bottom - 10f) {
                c.drawLine(notesRect.left + 16f, ly, notesRect.right - 16f, ly, linePaint)
                ly += step
            }
        }
    }

    private fun drawDailyTodo(c: Canvas, w: Int, h: Int, title: String, dpi: Int) {
        val margin = w * 0.065f
        val accent = Color.rgb(5, 150, 105)
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val headerRect = RectF(margin, margin, w - margin, margin + h * 0.08f)
        c.drawRoundRect(headerRect, 14f, 14f, headerBg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (dpi * 0.19f).coerceAtLeast(22f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 252, 231)
            textSize = (dpi * 0.095f).coerceAtLeast(13f)
            textAlign = Paint.Align.RIGHT
        }
        c.drawText(title.ifBlank { "DAILY PLANNER & CHECKLIST" }, headerRect.left + 20f, headerRect.centerY() + titlePaint.textSize * 0.32f, titlePaint)
        c.drawText("DATE: ____ / ____ / ______", headerRect.right - 20f, headerRect.centerY() + datePaint.textSize * 0.35f, datePaint)

        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = (dpi * 0.11f).coerceAtLeast(15f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val linePaint = Paint().apply { color = Color.rgb(203, 213, 225); strokeWidth = 1.5f }
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }

        // Top 3 Priorities
        var y = headerRect.bottom + h * 0.04f
        c.drawText("TOP 3 PRIORITIES", margin, y, sectionPaint)
        y += h * 0.025f
        val prioStep = h * 0.045f
        for (i in 1..3) {
            val numCircle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(209, 250, 229)
            }
            val r = (dpi * 0.075f).coerceAtLeast(12f)
            c.drawCircle(margin + r, y + r, r, numCircle)
            val np = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                textSize = r * 1.2f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            c.drawText(i.toString(), margin + r, y + r * 1.42f, np)
            c.drawLine(margin + r * 2.8f, y + r * 1.6f, w - margin, y + r * 1.6f, linePaint)
            y += prioStep
        }

        // Tasks checklist
        y += h * 0.025f
        c.drawText("ACTION CHECKLIST", margin, y, sectionPaint)
        y += h * 0.025f
        val checkSize = (dpi * 0.11f).coerceAtLeast(16f)
        val taskStep = h * 0.038f
        repeat(12) {
            c.drawRoundRect(margin, y, margin + checkSize, y + checkSize, 4f, 4f, boxPaint)
            c.drawLine(margin + checkSize + 14f, y + checkSize, w - margin, y + checkSize, linePaint)
            y += taskStep
        }

        // Notes box
        y += h * 0.02f
        val notesRect = RectF(margin, y, w - margin, h - margin)
        if (notesRect.height() > 50f) {
            c.drawRoundRect(notesRect, 12f, 12f, boxPaint)
            c.drawText("NOTES & REMINDERS", notesRect.left + 14f, notesRect.top + sectionPaint.textSize * 1.4f, sectionPaint)
        }
    }

    private fun drawMusicStaff(c: Canvas, w: Int, h: Int, title: String, dpi: Int) {
        val marginX = w * 0.075f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (dpi * 0.18f).coerceAtLeast(22f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            strokeWidth = (dpi / 120f).coerceAtLeast(1.2f)
        }
        c.drawText(title.ifBlank { "MUSIC MANUSCRIPT" }, w / 2f, h * 0.075f, titlePaint)

        val startY = h * 0.12f
        val staffCount = 10
        val usableH = h - startY - h * 0.06f
        val slotH = usableH / staffCount
        val lineGap = (slotH * 0.115f).coerceAtLeast(6f)

        for (s in 0 until staffCount) {
            val baseY = startY + s * slotH
            for (l in 0 until 5) {
                val ly = baseY + l * lineGap
                c.drawLine(marginX, ly, w - marginX, ly, linePaint)
            }
            // Start and end barlines
            c.drawLine(marginX, baseY, marginX, baseY + 4 * lineGap, linePaint)
            c.drawLine(w - marginX, baseY, w - marginX, baseY + 4 * lineGap, linePaint)
        }
    }

    private fun drawCalligraphyGuide(c: Canvas, w: Int, h: Int, dpi: Int) {
        val marginX = w * 0.065f
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 64, 175)
            strokeWidth = (dpi / 95f).coerceAtLeast(1.6f)
        }
        val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(147, 197, 253)
            strokeWidth = (dpi / 120f).coerceAtLeast(1.2f)
            pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }
        val slantPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 1f
        }

        val rows = 9
        val startY = h * 0.07f
        val rowH = (h - startY * 2) / rows
        val band = rowH * 0.22f

        for (r in 0 until rows) {
            val top = startY + r * rowH
            val asc = top
            val xH = top + band
            val base = top + band * 2
            val desc = top + band * 3

            // Diagonal 55-degree slant guide lines
            var sx = marginX
            val dx = (desc - asc) * 0.65f
            while (sx < w - marginX) {
                val endX = (sx + dx).coerceAtMost(w - marginX)
                c.drawLine(sx, desc, endX, asc, slantPaint)
                sx += w * 0.045f
            }

            c.drawLine(marginX, asc, w - marginX, asc, dashedPaint)
            c.drawLine(marginX, xH, w - marginX, xH, dashedPaint)
            c.drawLine(marginX, base, w - marginX, base, basePaint)
            c.drawLine(marginX, desc, w - marginX, desc, dashedPaint)
        }
    }

    /**
     * Renders a crisp, print-ready A4 Business Invoice / Receipt.
     */
    fun renderBusinessInvoice(data: InvoiceData, paperSize: PaperSize = PaperSize.A4, dpi: Int = 150): Bitmap {
        val (w, h) = pagePixels(paperSize, dpi)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val margin = w * 0.065f
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.accentColor }
        val lightAccentBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(24, Color.red(data.accentColor), Color.green(data.accentColor), Color.blue(data.accentColor))
        }
        val headerRect = RectF(0f, 0f, w.toFloat(), h * 0.135f)
        c.drawRect(headerRect, accentPaint)

        val bizPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (dpi * 0.21f).coerceAtLeast(24f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val addrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 255, 255, 255)
            textSize = (dpi * 0.088f).coerceAtLeast(12f)
        }
        val invTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (dpi * 0.22f).coerceAtLeast(26f)
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        c.drawText(data.businessName.ifBlank { "INVOICE" }, margin, h * 0.062f, bizPaint)
        c.drawText(data.businessAddress, margin, h * 0.098f, addrPaint)
        c.drawText("INVOICE", w - margin, h * 0.075f, invTagPaint)

        // Bill-To and Invoice metadata block
        var y = headerRect.bottom + h * 0.035f
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = (dpi * 0.085f).coerceAtLeast(12f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (dpi * 0.105f).coerceAtLeast(14f)
        }
        val boldBodyPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rightBodyPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBoldPaint = Paint(boldBodyPaint).apply { textAlign = Paint.Align.RIGHT }

        c.drawText("BILL TO", margin, y, labelPaint)
        c.drawText("INVOICE NO: ${data.invoiceNumber}", w - margin, y, Paint(labelPaint).apply { textAlign = Paint.Align.RIGHT })
        y += bodyPaint.textSize * 1.45f
        c.drawText(data.customerName.ifBlank { "Customer" }, margin, y, boldBodyPaint)
        c.drawText("Date: ${data.invoiceDate}", w - margin, y, rightBodyPaint)

        // Table Header
        y += h * 0.045f
        val tableH = h * 0.042f
        val tblHdrRect = RectF(margin, y, w - margin, y + tableH)
        c.drawRoundRect(tblHdrRect, 8f, 8f, lightAccentBg)

        val colDesc = margin + 12f
        val colQty = w * 0.58f
        val colPrice = w * 0.74f
        val colTotal = w - margin - 12f

        val thPaint = Paint(boldBodyPaint).apply { color = data.accentColor; textSize = (dpi * 0.092f).coerceAtLeast(13f) }
        val thRight = Paint(thPaint).apply { textAlign = Paint.Align.RIGHT }
        val thY = tblHdrRect.centerY() + thPaint.textSize * 0.34f
        c.drawText("DESCRIPTION", colDesc, thY, thPaint)
        c.drawText("QTY", colQty, thY, thRight)
        c.drawText("RATE", colPrice, thY, thRight)
        c.drawText("AMOUNT", colTotal, thY, thRight)

        y = tblHdrRect.bottom + h * 0.014f
        val rowH = h * 0.044f
        val dividerPaint = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 1.4f }

        data.items.take(12).forEach { item ->
            val ry = y + rowH * 0.62f
            c.drawText(item.description.take(36), colDesc, ry, bodyPaint)
            c.drawText(item.quantity.toString(), colQty, ry, rightBodyPaint)
            c.drawText(String.format(Locale.US, "%s%.2f", data.currencySymbol, item.unitPrice), colPrice, ry, rightBodyPaint)
            c.drawText(String.format(Locale.US, "%s%.2f", data.currencySymbol, item.lineTotal), colTotal, ry, rightBoldPaint)
            y += rowH
            c.drawLine(margin, y, w - margin, y, dividerPaint)
        }

        // Totals Summary Box
        y += h * 0.03f
        val boxLeft = w * 0.54f
        val summaryLineH = bodyPaint.textSize * 1.85f
        c.drawText("Subtotal", boxLeft, y, bodyPaint)
        c.drawText(String.format(Locale.US, "%s%.2f", data.currencySymbol, data.subtotal), colTotal, y, rightBodyPaint)

        if (data.taxPercent > 0.0) {
            y += summaryLineH
            c.drawText(String.format(Locale.US, "Tax / GST (%.1f%%)", data.taxPercent), boxLeft, y, bodyPaint)
            c.drawText(String.format(Locale.US, "%s%.2f", data.currencySymbol, data.taxAmount), colTotal, y, rightBodyPaint)
        }

        y += summaryLineH * 0.7f
        val grandRect = RectF(boxLeft - 14f, y, w - margin, y + h * 0.052f)
        c.drawRoundRect(grandRect, 10f, 10f, accentPaint)
        val grandLabel = Paint(boldBodyPaint).apply { color = Color.WHITE; textSize = (dpi * 0.12f).coerceAtLeast(16f) }
        val grandVal = Paint(grandLabel).apply { textAlign = Paint.Align.RIGHT }
        val gy = grandRect.centerY() + grandLabel.textSize * 0.35f
        c.drawText("GRAND TOTAL", boxLeft, gy, grandLabel)
        c.drawText(String.format(Locale.US, "%s%.2f", data.currencySymbol, data.grandTotal), colTotal, gy, grandVal)

        // Notes & Signature Footer
        val footerY = h - margin - h * 0.07f
        c.drawLine(margin, footerY - h * 0.02f, w - margin, footerY - h * 0.02f, dividerPaint)
        c.drawText(data.notes, margin, footerY + 12f, bodyPaint)
        c.drawLine(w - margin - w * 0.28f, footerY + h * 0.045f, w - margin, footerY + h * 0.045f, Paint().apply {
            color = Color.rgb(100, 116, 139); strokeWidth = 1.5f
        })
        c.drawText("Authorized Signature", w - margin, footerY + h * 0.068f, Paint(labelPaint).apply { textAlign = Paint.Align.RIGHT })

        return bmp
    }

    /**
     * Renders a crisp Notice / Shop Sign / Wi-Fi Card / Shipping Label with optional QR code.
     */
    fun renderNoticePoster(data: NoticePosterData, dpi: Int = 150): Bitmap {
        val (w, h) = pagePixels(data.paperSize, dpi)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val margin = w * 0.07f
        val accentStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = data.accentColor
            style = Paint.Style.STROKE
            strokeWidth = (dpi / 32f).coerceAtLeast(4f)
        }
        val accentFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.accentColor }

        when (data.frameStyle) {
            NoticeFrameStyle.CLEAN_BORDER -> {
                c.drawRoundRect(margin, margin, w - margin, h - margin, 18f, 18f, accentStroke)
            }
            NoticeFrameStyle.DOUBLE_FRAME -> {
                c.drawRoundRect(margin, margin, w - margin, h - margin, 18f, 18f, accentStroke)
                val inner = margin + (dpi * 0.09f)
                val thin = Paint(accentStroke).apply { strokeWidth = accentStroke.strokeWidth * 0.45f }
                c.drawRoundRect(inner, inner, w - inner, h - inner, 12f, 12f, thin)
            }
            NoticeFrameStyle.BANNER -> {
                c.drawRoundRect(margin, margin, w - margin, h - margin, 18f, 18f, accentStroke)
                val bannerH = h * 0.16f
                c.drawRoundRect(margin, margin, w - margin, margin + bannerH, 18f, 18f, accentFill)
            }
            NoticeFrameStyle.MINIMAL -> Unit
        }

        val scale = data.textScale.coerceIn(0.65f, 1.6f)
        val align = if (data.centered) Paint.Align.CENTER else Paint.Align.LEFT
        val textX = if (data.centered) w / 2f else margin + w * 0.06f

        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (data.frameStyle == NoticeFrameStyle.BANNER) Color.WHITE else data.accentColor
            textSize = (dpi * 0.34f * scale).coerceIn(26f, 110f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = align
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (dpi * 0.165f * scale).coerceIn(16f, 54f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = align
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = (dpi * 0.11f * scale).coerceIn(13f, 32f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = align
        }

        val headlineY = if (data.frameStyle == NoticeFrameStyle.BANNER) {
            margin + (h * 0.16f) / 2f + headlinePaint.textSize * 0.34f
        } else {
            margin + h * 0.15f
        }
        c.drawText(data.headline.ifBlank { "NOTICE" }, textX, headlineY, headlinePaint)

        // Wrap body text cleanly within margins
        val maxLineW = w - (margin + w * 0.06f) * 2
        val wrappedLines = wrapText(data.body, bodyPaint, maxLineW)
        var bodyY = if (data.frameStyle == NoticeFrameStyle.BANNER) {
            margin + h * 0.24f
        } else {
            headlineY + headlinePaint.textSize * 1.15f
        }
        val lineHeight = bodyPaint.textSize * 1.48f
        val maxBodyY = if (data.qrContent.isNotBlank()) h * 0.62f else h - margin - h * 0.12f
        for (line in wrappedLines) {
            if (bodyY > maxBodyY) break
            c.drawText(line, textX, bodyY, bodyPaint)
            bodyY += lineHeight
        }

        // Optional scannable QR code
        if (data.qrContent.isNotBlank()) {
            val qrSize = (min(w, h) * 0.26f).roundToInt().coerceIn(120, 420)
            val qrBmp = BarcodeQrGenerator.generateQrCodeBitmap(data.qrContent.trim(), qrSize)
            val qrTop = (maxOf(bodyY + 18f, h * 0.61f)).coerceAtMost(h - margin - qrSize - h * 0.08f)
            val qrLeft = (w - qrSize) / 2f
            c.drawBitmap(qrBmp, qrLeft, qrTop, null)
            qrBmp.recycle()
        }

        if (data.footer.isNotBlank()) {
            c.drawText(data.footer, textX, h - margin - h * 0.045f, footerPaint)
        }

        return bmp
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        text.split("\n").forEach { paragraph ->
            if (paragraph.isBlank()) {
                result.add("")
                return@forEach
            }
            val words = paragraph.split(Regex("\\s+"))
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) result.add(current)
                    current = word
                }
            }
            if (current.isNotEmpty()) result.add(current)
        }
        return result
    }

    /**
     * Writes a rendered sheet Bitmap directly into a clean single-page PDF file sized to [paperSize].
     * Uses Android's native [PdfDocument] first, with a pure-Kotlin PDF-1.4 JPEG fallback if unavailable.
     */
    fun exportBitmapToSinglePagePdf(bitmap: Bitmap, paperSize: PaperSize, outputFile: File): File {
        val nativeOk = runCatching {
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(paperSize.widthPoints, paperSize.heightPoints, 1).create()
            val page = doc.startPage(pageInfo)
            page.canvas.drawColor(Color.WHITE)
            page.canvas.drawBitmap(
                bitmap,
                null,
                RectF(0f, 0f, paperSize.widthPoints.toFloat(), paperSize.heightPoints.toFloat()),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            doc.finishPage(page)
            FileOutputStream(outputFile).use { doc.writeTo(it) }
            doc.close()
        }.isSuccess

        if (!nativeOk) {
            writePureKotlinSinglePagePdf(bitmap, paperSize, outputFile)
        }
        return outputFile
    }

    private fun writePureKotlinSinglePagePdf(bitmap: Bitmap, paperSize: PaperSize, outputFile: File) {
        val jpegBaos = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, jpegBaos)
        val jpegBytes = jpegBaos.toByteArray()
        val pageW = paperSize.widthPoints
        val pageH = paperSize.heightPoints
        val contentStream = "q\n$pageW 0 0 $pageH 0 0 cm\n/Im0 Do\nQ\n".toByteArray(Charsets.US_ASCII)

        val out = java.io.ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))

        writeAscii("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        offsets.add(out.size())
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        offsets.add(out.size())
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        offsets.add(out.size())
        writeAscii(
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageW $pageH] " +
                "/Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>\nendobj\n"
        )
        offsets.add(out.size())
        writeAscii(
            "4 0 obj\n<< /Type /XObject /Subtype /Image /Width ${bitmap.width} /Height ${bitmap.height} " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpegBytes.size} >>\nstream\n"
        )
        out.write(jpegBytes)
        writeAscii("\nendstream\nendobj\n")
        offsets.add(out.size())
        writeAscii("5 0 obj\n<< /Length ${contentStream.size} >>\nstream\n")
        out.write(contentStream)
        writeAscii("endstream\nendobj\n")

        val xrefStart = out.size()
        writeAscii("xref\n0 ${offsets.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        offsets.forEach { off ->
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")

        FileOutputStream(outputFile).use { it.write(out.toByteArray()) }
    }
}
